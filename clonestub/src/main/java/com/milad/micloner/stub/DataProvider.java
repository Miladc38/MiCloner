package com.milad.micloner.stub;

import android.app.ActivityManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mi Cloner's data helper inside a clone, running in its own process {@code :micloner_data}.
 * Protocol (all calls verified by {@link Guard}):
 * <pre>
 *   call("info")                         → Bundle{json}
 *   call("begin", extras{op})            → kills the app's other processes, writes the fence → Bundle{token}
 *   openFile("/export/TOKEN?opts", "r")   → plain TAR stream (data + index), errors via closeWithError
 *   openFile("/import/TOKEN", "w")        → TAR in; staged + hashed into .micloner_stage
 *   call("progress")                     → Bundle{files, bytes}
 *   call("commit", TOKEN)                → verify staging vs index, journaled swap → Bundle{ok, error}
 *   call("abort", TOKEN) / call("end", TOKEN)
 * </pre>
 * The helper never writes outside the clone's own storage; encryption happens in Mi Cloner.
 */
public final class DataProvider extends ContentProvider {
    public static final int STUB_VERSION = 7;

    private static final Object LOCK = new Object();
    private static String token;
    private static String op;
    private static Thread stager;
    private static Importer importer;
    private static Importer.Result stageResult;
    private static Throwable stageError;
    private static volatile int progFiles;
    private static volatile long progBytes;
    private static volatile long lastFence;
    /** Bumped on every begin/end; a delayed self-exit only fires if no new session started meanwhile. */
    private static volatile int generation;

    @Override public boolean onCreate() { return true; }

    private LinkedHashMap<String, File> roots() {
        Context c = getContext();
        LinkedHashMap<String, File> r = new LinkedHashMap<String, File>();
        r.put("ce", new File(c.getApplicationInfo().dataDir));
        try {
            r.put("de", c.createDeviceProtectedStorageContext().getDataDir());
        } catch (Throwable ignored) { }
        try {
            File ext = c.getExternalFilesDir(null);
            if (ext != null) r.put("ext", ext.getParentFile());
        } catch (Throwable ignored) { }
        return r;
    }

    private File ce() { return new File(getContext().getApplicationInfo().dataDir); }

    private void refreshFence() {
        long now = System.currentTimeMillis();
        if (now - lastFence > 10000) {
            lastFence = now;
            String t = token;
            if (t != null) Fence.write(ce(), t);
        }
    }

    // ============================================================================================ call

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Guard.check(getContext());
        Bundle b = new Bundle();
        try {
            if ("info".equals(method)) {
                b.putString("json", info());
            } else if ("begin".equals(method)) {
                String o = extras == null ? null : extras.getString("op");
                if (!"export".equals(o) && !"import".equals(o)) throw new IllegalArgumentException("bad op");
                synchronized (LOCK) {
                    if (stager != null && stager.isAlive()) throw new IllegalStateException("busy");
                    token = newToken();
                    op = o;
                    generation++;
                    stageResult = null; stageError = null; importer = null;
                    progFiles = 0; progBytes = 0;
                }
                lastFence = 0;
                refreshFence();
                int killed = killSiblings();
                Importer.recover(roots());
                b.putString("token", token);
                b.putInt("killed", killed);
            } else if ("crashes".equals(method)) {
                // v1.3.2 S10: read-only, same caller check as every other method (Guard above)
                b.putString("text", CrashRecorder.readAll(getContext().getApplicationInfo()));
            } else if ("clearCache".equals(method)) {
                // v1.5.0 #49: the app's cache folders only (like "Clear cache" in App info); data stays untouched
                LinkedHashMap<String, File> rs = roots();
                long freed = 0;
                for (String r : new String[]{"ce", "de", "ext"}) {
                    File root = rs.get(r);
                    if (root == null) continue;
                    File cache = new File(root, "cache");
                    if (!Fs.isDir(cache)) continue;
                    freed += dirSize(cache);
                    String[] names = Fs.sortedNames(cache);
                    for (String n : names) Fs.deleteQuietly(new File(cache, n));
                }
                b.putLong("freed", freed);
            } else if ("lockSet".equals(method)) {
                // v1.7.1: lock on / off / changed after install, no rebuild (read by StubConfig at the next start)
                java.util.Properties o = new java.util.Properties();
                o.setProperty("overlay", "1");
                if (extras != null) for (String k : StubConfig.LOCK_KEYS) {
                    String v = extras.getString(k);
                    if (v != null) o.setProperty(k, v);
                }
                File f = new File(ce(), StubConfig.LOCK_OVERLAY);
                File d = f.getParentFile();
                if (d != null && !d.isDirectory() && !d.mkdirs()) throw new IOException("mkdir " + d);
                java.io.StringWriter w = new java.io.StringWriter();
                o.store(w, "Mi Cloner lock");
                Fs.writeAtomic(f, w.toString());
                // the app's running processes restart with the new lock on their next start
                b.putInt("killed", killSiblings());
                b.putBoolean("ok", true);
            } else if ("lockClear".equals(method)) {
                // back to the lock the clone was built with
                File f = new File(ce(), StubConfig.LOCK_OVERLAY);
                b.putBoolean("ok", !f.exists() || f.delete());
                b.putInt("killed", killSiblings());
            } else if ("rtSet".equals(method)) {
                // v2.8.0 #26: live CloneRt overlay (location, UA, Android ID, battery, operator, time) without rebuild
                java.util.Properties o = new java.util.Properties();
                o.setProperty("overlay", "1");
                if (extras != null) for (String k : extras.keySet()) {
                    if (k == null || "overlay".equals(k)) continue;
                    String v = extras.getString(k);
                    if (v != null) o.setProperty(k, v);
                }
                File f = new File(ce(), "no_backup/micloner/rt_overlay.properties");
                File d = f.getParentFile();
                if (d != null && !d.isDirectory() && !d.mkdirs()) throw new IOException("mkdir " + d);
                java.io.StringWriter w = new java.io.StringWriter();
                o.store(w, "Mi Cloner runtime overlay");
                Fs.writeAtomic(f, w.toString());
                b.putInt("killed", killSiblings());
                b.putBoolean("ok", true);
            } else if ("rtClear".equals(method)) {
                File f = new File(ce(), "no_backup/micloner/rt_overlay.properties");
                b.putBoolean("ok", !f.exists() || f.delete());
                b.putInt("killed", killSiblings());
            } else if ("clearCrashes".equals(method)) {
                b.putInt("cleared", CrashRecorder.clear(getContext().getApplicationInfo()));
            } else if ("progress".equals(method)) {
                b.putInt("files", progFiles);
                b.putLong("bytes", progBytes);
            } else if ("commit".equals(method)) {
                checkToken(arg, "import");
                Thread t;
                synchronized (LOCK) { t = stager; }
                if (t != null) t.join(30 * 60 * 1000L);
                if (t != null && t.isAlive()) throw new IllegalStateException("staging still running");
                if (stageError != null) {
                    if (importer != null) importer.abort();
                    b.putBoolean("ok", false);
                    b.putString("error", stageError.getClass().getSimpleName() + ": " + stageError.getMessage());
                    b.putString("trace", trace(stageError));
                } else if (stageResult == null || importer == null) {
                    b.putBoolean("ok", false);
                    b.putString("error", "nothing staged");
                } else {
                    refreshFence();
                    try {
                        importer.commit();
                        b.putBoolean("ok", true);
                        b.putInt("files", stageResult.files);
                        b.putLong("bytes", stageResult.bytes);
                    } catch (Throwable ce) {
                        try { Importer.recover(roots()); } catch (Throwable ignored) { }
                        b.putBoolean("ok", false);
                        b.putString("error", "commit: " + ce.getClass().getSimpleName() + ": " + ce.getMessage());
                        b.putString("trace", trace(ce));
                    }
                }
            } else if ("prefsList".equals(method)) {
                b.putString("json", Json.write(prefsList(roots())));
            } else if ("prefsRead".equals(method)) {
                String root = req(extras, "root");
                String name = req(extras, "name");
                File f = resolvePrefsFile(roots(), root, name, false);
                Map<String, Object> out = Json.map();
                out.put("root", root);
                out.put("name", name);
                if (!Fs.isFile(f)) {
                    out.put("encrypted", false);
                    out.put("size", 0L);
                    out.put("entries", new ArrayList<Object>());
                } else {
                    if (f.length() > 1024 * 1024) {
                        throw new IllegalStateException("Preferences file too large (>1 MB) for live preview");
                    }
                    String xml = Fs.readSmall(f);
                    boolean enc = PrefsXml.looksEncrypted(xml);
                    out.put("encrypted", enc);
                    out.put("size", f.length());
                    out.put("entries", enc ? new ArrayList<Object>() : PrefsXml.toJsonList(PrefsXml.parse(xml)));
                }
                b.putString("json", Json.write(out));
            } else if ("prefsWrite".equals(method)) {
                String root = req(extras, "root");
                String name = req(extras, "name");
                String key = req(extras, "key");
                String type = req(extras, "type");
                String value = extras == null ? "" : extras.getString("value", "");
                String originalKey = extras == null ? null : extras.getString("originalKey");
                List<String> setValues = null;
                if (PrefsXml.TYPE_STRING_SET.equals(type)) {
                    setValues = new ArrayList<String>();
                    String sv = extras == null ? "[]" : extras.getString("setValuesJson", "[]");
                    for (Object item : Json.arr(Json.parse(sv))) setValues.add(item == null ? "" : String.valueOf(item));
                }
                File f = resolvePrefsFile(roots(), root, name, true);
                int killed = killSiblings();
                List<PrefsXml.Entry> entries;
                if (Fs.isFile(f)) {
                    String existing = Fs.readSmall(f);
                    if (PrefsXml.looksEncrypted(existing)) throw new IllegalStateException("EncryptedSharedPreferences is read-only");
                    entries = PrefsXml.parse(existing);
                } else {
                    entries = new ArrayList<PrefsXml.Entry>();
                }
                List<PrefsXml.Entry> updated = PrefsXml.put(entries, originalKey, new PrefsXml.Entry(key, type, value, setValues));
                Fs.writeAtomic(f, PrefsXml.serialize(updated));
                b.putBoolean("ok", true);
                b.putInt("killed", killed);
                b.putInt("count", updated.size());
            } else if ("prefsDelete".equals(method)) {
                String root = req(extras, "root");
                String name = req(extras, "name");
                String key = req(extras, "key");
                File f = resolvePrefsFile(roots(), root, name, false);
                if (!Fs.isFile(f)) throw new FileNotFoundException("Preferences file not found: " + name);
                int killed = killSiblings();
                String existing = Fs.readSmall(f);
                if (PrefsXml.looksEncrypted(existing)) throw new IllegalStateException("EncryptedSharedPreferences is read-only");
                List<PrefsXml.Entry> entries = PrefsXml.parse(existing);
                boolean removed = PrefsXml.remove(entries, key);
                if (removed) Fs.writeAtomic(f, PrefsXml.serialize(entries));
                b.putBoolean("ok", true);
                b.putBoolean("removed", removed);
                b.putInt("killed", killed);
                b.putInt("count", entries.size());
            } else if ("dbList".equals(method)) {
                b.putString("json", Json.write(DbHelper.listDbs(roots())));
            } else if ("dbTables".equals(method)) {
                File f = resolveDbFile(roots(), req(extras, "root"), req(extras, "name"));
                b.putString("json", Json.write(DbHelper.listTables(f)));
            } else if ("dbQuery".equals(method)) {
                File f = resolveDbFile(roots(), req(extras, "root"), req(extras, "name"));
                String table = req(extras, "table");
                String search = extras == null ? null : extras.getString("search");
                int limit = extras == null ? 50 : extras.getInt("limit", 50);
                int offset = extras == null ? 0 : extras.getInt("offset", 0);
                b.putString("json", Json.write(DbHelper.queryRows(f, table, search, limit, offset)));
            } else if ("dbGetRow".equals(method)) {
                File f = resolveDbFile(roots(), req(extras, "root"), req(extras, "name"));
                String table = req(extras, "table");
                long rowid = reqLong(extras, "rowid");
                b.putString("json", Json.write(DbHelper.getRow(f, table, rowid)));
            } else if ("dbUpdate".equals(method)) {
                File f = resolveDbFile(roots(), req(extras, "root"), req(extras, "name"));
                String table = req(extras, "table");
                long rowid = reqLong(extras, "rowid");
                String valuesJson = req(extras, "valuesJson");
                int killed = killSiblings();
                int updated = DbHelper.updateRow(f, table, rowid, valuesJson);
                b.putBoolean("ok", true);
                b.putInt("affected", updated);
                b.putInt("killed", killed);
            } else if ("dbInsert".equals(method)) {
                File f = resolveDbFile(roots(), req(extras, "root"), req(extras, "name"));
                String table = req(extras, "table");
                String valuesJson = extras == null ? "[]" : extras.getString("valuesJson", "[]");
                int killed = killSiblings();
                long rowid = DbHelper.insertRow(f, table, valuesJson);
                b.putBoolean("ok", true);
                b.putLong("rowid", rowid);
                b.putInt("killed", killed);
            } else if ("dbDelete".equals(method)) {
                File f = resolveDbFile(roots(), req(extras, "root"), req(extras, "name"));
                String table = req(extras, "table");
                long rowid = reqLong(extras, "rowid");
                int killed = killSiblings();
                int deleted = DbHelper.deleteRow(f, table, rowid);
                b.putBoolean("ok", true);
                b.putInt("affected", deleted);
                b.putInt("killed", killed);
            } else if ("dbExec".equals(method)) {
                File f = resolveDbFile(roots(), req(extras, "root"), req(extras, "name"));
                String sql = req(extras, "sql");
                int killed = DbHelper.isReadOnlySql(sql) ? 0 : killSiblings();
                Map<String, Object> res = DbHelper.execSql(f, sql);
                res.put("killed", killed);
                b.putString("json", Json.write(res));
                b.putBoolean("ok", true);
            } else if ("abort".equals(method)) {
                if (importer != null) importer.abort();
                endSession(false);
                b.putBoolean("ok", true);
            } else if ("end".equals(method)) {
                endSession(true);
                b.putBoolean("ok", true);
            } else {
                throw new IllegalArgumentException("unknown method " + method);
            }
        } catch (SecurityException se) {
            throw se;
        } catch (Throwable t) {
            b.putBoolean("ok", false);
            b.putString("error", t.getClass().getSimpleName() + ": " + t.getMessage());
            b.putString("trace", trace(t));
        }
        return b;
    }

    private void checkToken(String t, String expectOp) {
        synchronized (LOCK) {
            if (token == null || t == null || !token.equals(t)) throw new SecurityException("bad session token");
            if (expectOp != null && !expectOp.equals(op)) throw new SecurityException("wrong operation");
        }
    }

    private void endSession(boolean exitSoon) {
        final int gen;
        synchronized (LOCK) { token = null; op = null; importer = null; stager = null; gen = ++generation; }
        Fence.clear(ce());
        if (exitSoon) {
            // Free the process a little later, but only if Mi Cloner did not start another session meanwhile
            // (1.2.0 killed itself after 600 ms unconditionally; an import that followed the safety backup within
            // that window lost its helper mid-call → "helper_died: null").
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                public void run() {
                    synchronized (LOCK) {
                        if (generation != gen || token != null) return;
                    }
                    Process.killProcess(Process.myPid());
                }
            }, 5000);
        }
    }

    static String trace(Throwable t) {
        java.io.StringWriter w = new java.io.StringWriter();
        t.printStackTrace(new java.io.PrintWriter(w));
        String s = w.toString();
        return s.length() > 6000 ? s.substring(0, 6000) : s;
    }

    private static String newToken() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        return Index.hex(b);
    }

    /** Kills every other process of this app (same uid) and waits until they are gone. */
    private int killSiblings() {
        int killed = 0;
        try {
            ActivityManager am = (ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> ps = am.getRunningAppProcesses();
            List<Integer> pids = new ArrayList<Integer>();
            if (ps != null) for (ActivityManager.RunningAppProcessInfo p : ps) {
                if (p.pid != Process.myPid() && p.uid == Process.myUid()) {
                    Process.killProcess(p.pid);
                    pids.add(p.pid);
                    killed++;
                }
            }
            long until = System.currentTimeMillis() + 5000;
            for (int pid : pids) {
                while (new File("/proc/" + pid).exists() && System.currentTimeMillis() < until) Thread.sleep(50);
            }
        } catch (Throwable ignored) { }
        return killed;
    }

    // ============================================================================================ info

    private String info() throws Exception {
        Context c = getContext();
        Map<String, Object> m = Json.map();
        m.put("stubVersion", STUB_VERSION);
        m.put("package", c.getPackageName());
        PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
        m.put("versionCode", Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : (long) pi.versionCode);
        m.put("versionName", pi.versionName);
        m.put("targetSdk", c.getApplicationInfo().targetSdkVersion);
        m.put("sdk", Build.VERSION.SDK_INT);
        LinkedHashMap<String, File> roots = roots();
        Exporter.Options all = new Exporter.Options();
        all.includeCache = false;
        Exporter.Stats s = new Exporter(roots, all).scan();
        Map<String, Object> rs = Json.map();
        for (Map.Entry<String, long[]> e : s.perRoot.entrySet()) {
            Map<String, Object> r = Json.map();
            r.put("files", e.getValue()[0]);
            r.put("bytes", e.getValue()[1]);
            rs.put(e.getKey(), r);
        }
        m.put("roots", rs);
        m.put("files", s.files);
        m.put("bytes", s.bytes);
        long cache = dirSize(new File(roots.get("ce"), "cache"));
        if (roots.get("ext") != null) cache += dirSize(new File(roots.get("ext"), "cache"));
        m.put("cacheBytes", cache);
        m.put("noBackupBytes", dirSize(new File(roots.get("ce"), "no_backup")));
        List<Object> aliases = new ArrayList<Object>();
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            for (String a : Collections.list(ks.aliases())) aliases.add(a);
        } catch (Throwable ignored) { }
        m.put("keystoreAliases", aliases);
        m.put("encryptedPrefs", encryptedPrefs(roots));
        return Json.write(m);
    }

    private static long dirSize(File f) {
        if (Fs.isLink(f)) return 0;
        if (f.isFile()) return f.length();
        long s = 0;
        File[] l = f.listFiles();
        if (l != null) for (File x : l) s += dirSize(x);
        return s;
    }

    private static String req(Bundle extras, String key) {
        String v = extras == null ? null : extras.getString(key);
        if (v == null || v.isEmpty()) throw new IllegalArgumentException("Missing argument: " + key);
        return v;
    }

    private static long reqLong(Bundle extras, String key) {
        if (extras == null || !extras.containsKey(key)) throw new IllegalArgumentException("Missing argument: " + key);
        return extras.getLong(key);
    }

    private static File resolvePrefsFile(Map<String, File> roots, String root, String name, boolean mkdirs) throws IOException {
        if (!PrefsXml.isSafeRoot(root)) throw new SecurityException("Invalid root: " + root);
        if (!PrefsXml.isSafePrefsFileName(name)) throw new SecurityException("Invalid prefs filename: " + name);
        File base = roots.get(root);
        if (base == null) throw new FileNotFoundException("Storage root unavailable: " + root);
        File dir = new File(base, "shared_prefs");
        if (mkdirs && !dir.exists() && !dir.mkdirs()) throw new IOException("mkdir " + dir);
        File target = new File(dir, name);
        if (Fs.isLink(target)) throw new SecurityException("Symlink rejected: " + name);
        return target;
    }

    private static File resolveDbFile(Map<String, File> roots, String root, String name) throws FileNotFoundException {
        if (!PrefsXml.isSafeRoot(root)) throw new SecurityException("Invalid root: " + root);
        if (!PrefsXml.isSafeDbFileName(name)) throw new SecurityException("Invalid database filename: " + name);
        File base = roots.get(root);
        if (base == null) throw new FileNotFoundException("Storage root unavailable: " + root);
        File target = new File(new File(base, "databases"), name);
        if (!Fs.isFile(target)) throw new FileNotFoundException("Database not found: " + name);
        return target;
    }

    private static List<Object> prefsList(Map<String, File> roots) {
        List<Object> out = new ArrayList<Object>();
        for (String r : new String[]{"ce", "de"}) {
            File root = roots.get(r);
            if (root == null) continue;
            File dir = new File(root, "shared_prefs");
            if (!Fs.isDir(dir)) continue;
            for (String name : Fs.sortedNames(dir)) {
                if (!PrefsXml.isSafePrefsFileName(name)) continue;
                File p = new File(dir, name);
                if (!Fs.isFile(p)) continue;
                boolean enc = false;
                boolean tooLarge = p.length() > 1024 * 1024;
                int count = -1;
                if (!tooLarge) {
                    try {
                        String xml = Fs.readSmall(p);
                        enc = PrefsXml.looksEncrypted(xml);
                        if (!enc) count = PrefsXml.parse(xml).size();
                    } catch (Throwable ignored) { }
                }
                Map<String, Object> m = Json.map();
                m.put("root", r);
                m.put("name", name);
                m.put("size", p.length());
                m.put("encrypted", enc);
                m.put("tooLarge", tooLarge);
                m.put("entryCount", count);
                out.add(m);
            }
        }
        return out;
    }

    private static List<Object> encryptedPrefs(Map<String, File> roots) {
        List<Object> out = new ArrayList<Object>();
        for (String r : new String[]{"ce", "de"}) {
            File root = roots.get(r);
            if (root == null) continue;
            File[] prefs = new File(root, "shared_prefs").listFiles();
            if (prefs == null) continue;
            for (File p : prefs) {
                if (!p.isFile() || p.length() > 512 * 1024) continue;
                try {
                    String s = Fs.readSmall(p);
                    if (PrefsXml.looksEncrypted(s)) out.add(r + "/shared_prefs/" + p.getName());
                } catch (Throwable ignored) { }
            }
        }
        return out;
    }

    // ============================================================================================ pipes

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Guard.check(getContext());
        List<String> seg = uri.getPathSegments();
        if (seg.size() != 2) throw new FileNotFoundException("bad uri");
        final String what = seg.get(0);
        final String t = seg.get(1);
        try {
            if ("export".equals(what)) {
                checkToken(t, "export");
                final Exporter.Options opts = Exporter.Options.parse(uri.getQuery());
                final ParcelFileDescriptor[] p = ParcelFileDescriptor.createReliablePipe();
                final LinkedHashMap<String, File> roots = roots();
                Thread th = new Thread(new Runnable() {
                    public void run() {
                        OutputStream out = new BufferedOutputStream(new FileOutputStream(p[1].getFileDescriptor()), 256 * 1024);
                        try {
                            new Exporter(roots, opts).export(out, new Exporter.Listener() {
                                public void onProgress(int files, long bytes) {
                                    progFiles = files; progBytes = bytes; refreshFence();
                                }
                            });
                            out.flush();
                            p[1].close();
                        } catch (Throwable e) {
                            android.util.Log.e("MiClonerStub", "export failed", e);
                            try { p[1].closeWithError("export failed: " + e.getClass().getSimpleName() + ": " + e.getMessage()); } catch (IOException ignored) { }
                        }
                    }
                }, "micloner-export");
                th.start();
                return p[0];
            } else if ("import".equals(what)) {
                checkToken(t, "import");
                final ParcelFileDescriptor[] p = ParcelFileDescriptor.createReliablePipe();
                final Importer imp = new Importer(roots());
                Thread th = new Thread(new Runnable() {
                    public void run() {
                        InputStream in = new FileInputStream(p[0].getFileDescriptor());
                        try {
                            Importer.Result r = imp.stage(new java.io.BufferedInputStream(in, 256 * 1024), new Importer.Listener() {
                                public void onProgress(int files, long bytes) {
                                    progFiles = files; progBytes = bytes; refreshFence();
                                }
                            });
                            synchronized (LOCK) { stageResult = r; }
                            p[0].close();
                        } catch (Throwable e) {
                            synchronized (LOCK) { stageError = e; }
                            imp.abort();
                            android.util.Log.e("MiClonerStub", "import staging failed", e);
                            try { p[0].closeWithError("import failed: " + e.getClass().getSimpleName() + ": " + e.getMessage()); } catch (IOException ignored) { }
                        }
                    }
                }, "micloner-import");
                synchronized (LOCK) { importer = imp; stager = th; stageResult = null; stageError = null; }
                th.start();
                return p[1];
            }
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        throw new FileNotFoundException("unknown " + what);
    }

    // Unused ContentProvider surface.
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
