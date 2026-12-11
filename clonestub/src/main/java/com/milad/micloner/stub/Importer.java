package com.milad.micloner.stub;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Import side of the helper:
 * <ol>
 *   <li>{@link #stage}: extracts a TAR into {@code <root>/.micloner_stage} (same filesystem as the root),
 *       hashing every file while writing it, then compares everything against the archive's index.</li>
 *   <li>{@link #commit}: journaled swap. Journals for every root are written first (PREPARED), then a commit
 *       marker; only then is each root swapped: every old top-level entry moves to {@code .micloner_old}, every
 *       staged entry moves in (rename(2) only). A crash at any point is repaired by {@link #recover}: before the
 *       marker exists → roll back (staging deleted, data untouched); after → roll forward.</li>
 * </ol>
 * Nothing outside the staging directories is touched until the whole archive has been verified.
 */
public final class Importer {
    public static final String STAGE = ".micloner_stage";
    public static final String OLD = ".micloner_old";
    public static final String TXN = ".micloner_txn";
    public static final String MARKER = ".micloner_commit";
    /** Top-level entries a swap never moves (system-managed). */
    static final Set<String> KEEP = new HashSet<String>();
    static { KEEP.add("lib"); KEEP.add("code_cache"); }

    static final int PREPARED = 1, MOVE_OLD = 2, MOVE_NEW = 3, COMMITTED = 4;

    /** Test hook: throw from here to simulate a crash at a given step. */
    public interface FaultHook { void at(String step) throws IOException; }

    public interface Listener { void onProgress(int filesDone, long bytesDone); }

    public static final class Result {
        public int files;
        public long bytes;
        public final List<String> roots = new ArrayList<String>();
    }

    private final LinkedHashMap<String, File> roots;
    private FaultHook fault;
    private boolean verified;
    private final Set<String> presentRoots = new LinkedHashSet<String>();

    public Importer(LinkedHashMap<String, File> roots) {
        this.roots = new LinkedHashMap<String, File>();
        for (Map.Entry<String, File> e : roots.entrySet()) if (e.getValue() != null) this.roots.put(e.getKey(), e.getValue());
    }

    public void setFaultHook(FaultHook f) { this.fault = f; }

    private void fault(String step) throws IOException { if (fault != null) fault.at(step); }

    // ============================================================================================ staging

    public Result stage(InputStream tarStream, Listener listener) throws IOException {
        recover(roots);
        abort();
        Tar.Reader r = new Tar.Reader(tarStream);
        Map<String, String[]> staged = new LinkedHashMap<String, String[]>(); // path -> {type, size, sha}
        Index index = null;
        Result res = new Result();
        byte[] buf = new byte[256 * 1024];
        Tar.Entry e;
        while ((e = r.next()) != null) {
            if (index != null) throw new IOException("data after index");
            if (e.path.startsWith(Index.META_DIR)) {
                if (e.path.equals(Index.INDEX_PATH)) {
                    index = Index.parse(new String(r.readAllData(64 * 1024 * 1024), Tar.UTF8));
                }
                continue; // manifest and other metadata are not data
            }
            String[] split = Index.split(e.path, roots.keySet());
            String root = split[0], rel = split[1];
            File rootDir = roots.get(root);
            File stage = new File(rootDir, STAGE);
            if (presentRoots.add(root)) {
                if (!Fs.isDir(rootDir) && !rootDir.mkdirs()) throw new IOException("cannot create " + rootDir);
                Fs.deleteTree(stage);
                if (!stage.mkdir()) throw new IOException("cannot create staging in " + rootDir);
            }
            if (rel.isEmpty()) {
                staged.put(root + "/", new String[]{"d", "0", null});
                continue;
            }
            String top = rel.contains("/") ? rel.substring(0, rel.indexOf('/')) : rel;
            if (top.startsWith(".micloner") || (KEEP.contains(top) && !root.equals("ext"))) {
                throw new SecurityException("reserved path in archive: " + e.path);
            }
            File dest = new File(stage, rel);
            Fs.checkNoLinkParents(stage, dest);
            File parent = dest.getParentFile();
            if (!Fs.isDir(parent) && !parent.mkdirs()) throw new IOException("mkdir failed: " + parent);
            Fs.checkNoLinkParents(stage, dest);
            if (e.isDir()) {
                if (Fs.exists(dest) && !Fs.isDir(dest)) throw new IOException("type clash: " + e.path);
                if (!Fs.isDir(dest) && !dest.mkdir()) throw new IOException("mkdir failed: " + dest);
                staged.put(root + "/" + rel + "/", new String[]{"d", "0", null});
            } else if (e.isSymlink()) {
                if (!Fs.linkStaysInside(root, rel, e.linkTarget)) throw new SecurityException("symlink escapes root: " + e.path);
                if (Fs.exists(dest)) throw new IOException("duplicate entry: " + e.path);
                Files.createSymbolicLink(dest.toPath(), Paths.get(e.linkTarget));
                staged.put(root + "/" + rel, new String[]{"l", "0", e.linkTarget});
            } else if (e.isFile()) {
                if (Fs.exists(dest)) throw new IOException("duplicate entry: " + e.path);
                MessageDigest md = Exporter.sha256();
                InputStream in = r.data();
                FileOutputStream out = new FileOutputStream(dest);
                long n = 0;
                try {
                    int k;
                    while ((k = in.read(buf)) > 0) {
                        md.update(buf, 0, k);
                        out.write(buf, 0, k);
                        n += k;
                    }
                    out.flush();
                    out.getFD().sync();
                } finally {
                    out.close();
                }
                if (n != e.size) throw new IOException("short entry: " + e.path);
                if ((e.mode & 0100) != 0) dest.setExecutable(true, true);
                if (e.mtime > 0) dest.setLastModified(e.mtime * 1000);
                staged.put(root + "/" + rel, new String[]{"f", Long.toString(n), Index.hex(md.digest())});
                res.files++;
                res.bytes += n;
                if (listener != null) listener.onProgress(res.files, res.bytes);
            } else {
                throw new IOException("unsupported entry type '" + e.type + "': " + e.path);
            }
        }
        if (index == null) throw new IOException("archive has no index (truncated?)");
        verifyAgainst(index, staged);
        res.roots.addAll(presentRoots);
        verified = true;
        return res;
    }

    private static void verifyAgainst(Index index, Map<String, String[]> staged) throws IOException {
        Map<String, Index.Row> rows = index.byPath();
        for (Index.Row row : rows.values()) {
            String[] s = staged.get(row.path);
            if (s == null) throw new IOException("missing from archive: " + row.path);
            if (!s[0].equals(row.type)) throw new IOException("type mismatch: " + row.path);
            if ("f".equals(row.type)) {
                if (Long.parseLong(s[1]) != row.size) throw new IOException("size mismatch: " + row.path);
                if (!s[2].equals(row.sha256)) throw new IOException("checksum mismatch: " + row.path);
            }
            if ("l".equals(row.type) && !s[2].equals(row.link)) throw new IOException("link mismatch: " + row.path);
        }
        for (String p : staged.keySet()) if (!rows.containsKey(p)) throw new IOException("not in index: " + p);
    }

    /** Deletes staging directories (existing data untouched). */
    public void abort() {
        for (File root : roots.values()) Fs.deleteQuietly(new File(root, STAGE));
        verified = false;
    }

    // ============================================================================================ commit

    public void commit() throws IOException {
        if (!verified) throw new IllegalStateException("stage() did not verify");
        List<File> swap = new ArrayList<File>();
        List<Boolean> extFlags = new ArrayList<Boolean>();
        for (String r : presentRoots) { swap.add(roots.get(r)); extFlags.add(r.equals("ext")); }
        if (swap.isEmpty()) throw new IOException("nothing to import");
        for (File root : swap) writeState(root, PREPARED);
        fault("prepared");
        StringBuilder sb = new StringBuilder();
        for (File root : swap) sb.append(root.getAbsolutePath()).append('\n');
        Fs.writeAtomic(new File(swap.get(0), MARKER), sb.toString());
        fault("marked");
        for (int i = 0; i < swap.size(); i++) swapRoot(swap.get(i), extFlags.get(i), PREPARED, fault);
        for (File root : swap) cleanup(root);
        fault("cleaned");
        new File(swap.get(0), MARKER).delete();
        verified = false;
    }

    private static boolean reserved(String name) { return name.startsWith(".micloner"); }

    private static void swapRoot(File root, boolean ext, int state, FaultHook fault) throws IOException {
        File old = new File(root, OLD);
        File stage = new File(root, STAGE);
        if (state <= PREPARED) { writeState(root, MOVE_OLD); state = MOVE_OLD; }
        if (state == MOVE_OLD) {
            if (!Fs.isDir(old) && !old.mkdir()) throw new IOException("cannot create " + old);
            for (String n : Fs.sortedNames(root)) {
                if (reserved(n) || (!ext && KEEP.contains(n))) continue;
                File dst = new File(old, n);
                if (Fs.exists(dst)) Fs.deleteTree(dst);
                Fs.move(new File(root, n), dst);
                if (fault != null) fault.at("old:" + n);
            }
            writeState(root, MOVE_NEW); state = MOVE_NEW;
        }
        if (state == MOVE_NEW) {
            for (String n : Fs.sortedNames(stage)) {
                File dst = new File(root, n);
                if (Fs.exists(dst)) {
                    // Can only be an old entry that slipped back (e.g. recreated); park it with the old data.
                    File parked = new File(old, n);
                    if (Fs.exists(parked)) Fs.deleteTree(parked);
                    if (!Fs.isDir(old)) old.mkdir();
                    Fs.move(dst, parked);
                }
                Fs.move(new File(stage, n), dst);
                if (fault != null) fault.at("new:" + n);
            }
            writeState(root, COMMITTED);
        }
    }

    private static void cleanup(File root) throws IOException {
        Fs.deleteTree(new File(root, OLD));
        Fs.deleteTree(new File(root, STAGE));
        new File(root, TXN).delete();
        Fs.syncDir(root);
    }

    private static void writeState(File root, int state) throws IOException {
        Fs.writeAtomic(new File(root, TXN), "state=" + state + "\nverified=1\n");
    }

    private static int readState(File root) {
        File f = new File(root, TXN);
        if (!f.isFile()) return 0;
        try {
            for (String line : Fs.readSmall(f).split("\n")) {
                if (line.startsWith("state=")) return Integer.parseInt(line.substring(6).trim());
            }
        } catch (Throwable ignored) { }
        return -1;
    }

    /**
     * Crash recovery; idempotent and safe to call at every process start (unless an operation is running,
     * which the fence tells). Ends in "all old" or "all new", never a mix.
     */
    public static void recover(Map<String, File> roots) throws IOException {
        boolean marker = false;
        File markerFile = null;
        for (File root : roots.values()) {
            if (root == null) continue;
            File m = new File(root, MARKER);
            if (m.isFile()) { marker = true; markerFile = m; }
        }
        for (Map.Entry<String, File> en : roots.entrySet()) {
            File root = en.getValue();
            if (root == null || !Fs.isDir(root)) continue;
            int st = readState(root);
            if (st == 0) {
                Fs.deleteTree(new File(root, STAGE));
                Fs.deleteTree(new File(root, OLD));
                continue;
            }
            if (st == -1) st = marker ? MOVE_OLD : PREPARED;
            if (st >= MOVE_OLD || marker) {
                if (st < COMMITTED) swapRoot(root, "ext".equals(en.getKey()), st, null);
                cleanup(root);
            } else {
                // Prepared but never decided: roll back.
                Fs.deleteTree(new File(root, STAGE));
                Fs.deleteTree(new File(root, OLD));
                new File(root, TXN).delete();
            }
        }
        if (markerFile != null) markerFile.delete();
    }

    /** True when some root still holds a journal, staging or marker (useful for UI/tests). */
    public static boolean hasLeftovers(Map<String, File> roots) {
        for (File root : roots.values()) {
            if (root == null) continue;
            for (String n : new String[]{STAGE, OLD, TXN, MARKER}) if (Fs.exists(new File(root, n))) return true;
        }
        return false;
    }
}
