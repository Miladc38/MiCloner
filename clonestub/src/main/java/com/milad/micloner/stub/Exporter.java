package com.milad.micloner.stub;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Streams the clone's data roots ("ce", "de", "ext", …) as a TAR: a directory entry per root, then every
 * entry in a stable order, then {@link Index#INDEX_PATH} with the SHA-256 of every file. Run with every other
 * process of the app dead so databases, -wal and -shm files are copied as one consistent set.
 */
public final class Exporter {

    public static final class Options {
        public boolean includeCache = false;
        public boolean includeNoBackup = true;
        public boolean includeExternal = true;

        public static Options parse(String q) {
            Options o = new Options();
            if (q == null) return o;
            for (String kv : q.split("&")) {
                int eq = kv.indexOf('=');
                if (eq < 0) continue;
                String k = kv.substring(0, eq), v = kv.substring(eq + 1);
                boolean b = "1".equals(v) || "true".equals(v);
                if (k.equals("cache")) o.includeCache = b;
                else if (k.equals("nobackup")) o.includeNoBackup = b;
                else if (k.equals("ext")) o.includeExternal = b;
            }
            return o;
        }

        public String toQuery() {
            return "cache=" + (includeCache ? 1 : 0) + "&nobackup=" + (includeNoBackup ? 1 : 0) + "&ext=" + (includeExternal ? 1 : 0);
        }
    }

    public interface Listener {
        /** Called after each file; also the place to refresh the fence. */
        void onProgress(int filesDone, long bytesDone);
    }

    public static final class Stats {
        public int files;
        public long bytes;
        public final Map<String, long[]> perRoot = new LinkedHashMap<String, long[]>();
    }

    private final LinkedHashMap<String, File> roots;
    private final Options options;

    public Exporter(LinkedHashMap<String, File> roots, Options options) {
        this.roots = new LinkedHashMap<String, File>();
        for (Map.Entry<String, File> e : roots.entrySet()) {
            if (e.getValue() == null) continue;
            if (e.getKey().equals("ext") && !options.includeExternal) continue;
            this.roots.put(e.getKey(), e.getValue());
        }
        this.options = options;
    }

    /** Default exclusions (relative to a root): see research §2.7. */
    public boolean excluded(String root, String rel, boolean isDir) {
        String top = rel.contains("/") ? rel.substring(0, rel.indexOf('/')) : rel;
        if (top.startsWith(".micloner")) return true;
        if (!rel.contains("/")) {
            if (rel.equals("lib") && !root.equals("ext")) return true;
            if (rel.equals("code_cache")) return true;
            if (rel.equals("cache") && !options.includeCache) return true;
            if (rel.equals("no_backup") && !options.includeNoBackup) return true;
        }
        if (rel.equals("shared_prefs/com.google.android.gms.appid.xml")) return true;
        if (!options.includeCache && isDir && top.startsWith("app_webview")) {
            String name = rel.substring(rel.lastIndexOf('/') + 1);
            if (name.equals("Cache") || name.equals("Code Cache") || name.equals("GPUCache")) return true;
        }
        return false;
    }

    public Stats scan() {
        Stats s = new Stats();
        for (Map.Entry<String, File> e : roots.entrySet()) {
            long[] acc = new long[2];
            if (Fs.isDir(e.getValue())) scanDir(e.getKey(), e.getValue(), "", acc);
            s.perRoot.put(e.getKey(), acc);
            s.files += (int) acc[0];
            s.bytes += acc[1];
        }
        return s;
    }

    private void scanDir(String root, File dir, String rel, long[] acc) {
        for (String n : Fs.sortedNames(dir)) {
            File f = new File(dir, n);
            String r = rel.isEmpty() ? n : rel + "/" + n;
            boolean d = Fs.isDir(f);
            if (excluded(root, r, d)) continue;
            if (d) scanDir(root, f, r, acc);
            else if (Fs.isFile(f)) { acc[0]++; acc[1] += f.length(); }
        }
    }

    /** Writes the whole archive (data + index) and returns the index. */
    public Index export(OutputStream out, Listener listener) throws IOException {
        Tar.Writer w = new Tar.Writer(out);
        Index ix = new Index();
        int[] files = {0};
        long[] bytes = {0};
        for (Map.Entry<String, File> e : roots.entrySet()) {
            File dir = e.getValue();
            if (!Fs.isDir(dir)) continue;
            w.putDir(e.getKey() + "/", 0700, dir.lastModified() / 1000);
            Index.Row row = new Index.Row();
            row.path = e.getKey() + "/"; row.type = "d"; row.mode = 0700;
            ix.rows.add(row);
            walk(w, ix, e.getKey(), dir, "", files, bytes, listener);
        }
        w.putBytes(Index.INDEX_PATH, ix.toJson().getBytes(Tar.UTF8), System.currentTimeMillis() / 1000);
        w.finish();
        return ix;
    }

    private void walk(Tar.Writer w, Index ix, String root, File dir, String rel, int[] files, long[] bytes,
                      Listener listener) throws IOException {
        for (String n : Fs.sortedNames(dir)) {
            File f = new File(dir, n);
            String r = rel.isEmpty() ? n : rel + "/" + n;
            String ap = root + "/" + r;
            if (Fs.isLink(f)) {
                String target = Files.readSymbolicLink(f.toPath()).toString();
                if (excluded(root, r, false)) continue;
                if (!Fs.linkStaysInside(root, r, target)) { ix.skipped.add(ap + " (symlink outside)"); continue; }
                w.putSymlink(ap, target, f.lastModified() / 1000);
                Index.Row row = new Index.Row();
                row.path = ap; row.type = "l"; row.link = target;
                ix.rows.add(row);
                continue;
            }
            boolean d = f.isDirectory();
            if (excluded(root, r, d)) continue;
            if (d) {
                int mode = 0700;
                w.putDir(ap + "/", mode, f.lastModified() / 1000);
                Index.Row row = new Index.Row();
                row.path = ap + "/"; row.type = "d"; row.mode = mode;
                ix.rows.add(row);
                walk(w, ix, root, f, r, files, bytes, listener);
            } else if (Fs.isFile(f)) {
                long size = f.length();
                long mtime = f.lastModified();
                int mode = f.canExecute() ? 0700 : 0600;
                InputStream in;
                try {
                    in = new FileInputStream(f);
                } catch (FileNotFoundException ex) {
                    ix.skipped.add(ap + " (unreadable)");
                    continue;
                }
                MessageDigest md = sha256();
                try {
                    w.putFile(ap, size, mode, mtime / 1000, in, md, null);
                    if (in.read() >= 0) throw new IOException("file changed while reading (grew): " + ap);
                } finally {
                    in.close();
                }
                Index.Row row = new Index.Row();
                row.path = ap; row.type = "f"; row.size = size; row.mode = mode; row.mtimeMs = mtime;
                row.sha256 = Index.hex(md.digest());
                ix.rows.add(row);
                files[0]++;
                bytes[0] += size;
                if (listener != null) listener.onProgress(files[0], bytes[0]);
            } else {
                ix.skipped.add(ap + " (special file)");
            }
        }
    }

    public static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
