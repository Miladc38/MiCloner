package com.milad.micloner.stub;

import android.app.Application;
import android.content.pm.ApplicationInfo;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * v1.3.2 (research/09 S10): records uncaught exceptions of the clone to no_backup/micloner/crash/<time>.txt (last 5,
 * ≤ 64 KB each), then calls the previous default handler, so the app (and any crash library it uses) behaves
 * exactly as before. v1.7.2: with "Ignore crashes" on, a known harmless crash of a background thread ([BENIGN]) is
 * recorded and the process keeps running. Mi Cloner reads them through the helper provider ("crashes"). Nothing leaves the phone.
 */
final class CrashRecorder implements Thread.UncaughtExceptionHandler {
    private static volatile boolean installed;
    private final Thread.UncaughtExceptionHandler previous;
    private final File dir;
    /** v1.7.2 App Cloner "Ignore crashes" (per clone, off by default). */
    private final boolean ignoreBenign;

    /**
     * Crash messages App Cloner documents as harmless for clones, plus framework-side failures of a background thread
     * that leave the app itself in a usable state. Matched only on threads other than the main thread.
     */
    static final String[] BENIGN = {
            "conflicts with requested",                // "Abusive '1000' conflicts with requested '1000'"
            "android.os.DeadObjectException",
            "android.os.DeadSystemException",
            "CannotDeliverBroadcastException",
    };

    private CrashRecorder(Thread.UncaughtExceptionHandler previous, File dir, boolean ignoreBenign) {
        this.previous = previous; this.dir = dir; this.ignoreBenign = ignoreBenign;
    }

    /** Pure check (unit-tested): is [e] on a background thread one of the known harmless crashes? */
    static boolean isBenign(boolean mainThread, Throwable e) {
        if (mainThread || e == null) return false;
        for (Throwable c = e; c != null; c = c.getCause() == c ? null : c.getCause()) {
            String s = c.getClass().getName() + ": " + c.getMessage();
            for (String b : BENIGN) if (s.contains(b)) return true;
        }
        return false;
    }

    static File dir(ApplicationInfo ai) {
        if (ai == null || ai.dataDir == null) return null;
        return new File(ai.dataDir, "no_backup/micloner/crash");
    }

    static void install(ApplicationInfo ai) { install(ai, false); }

    static void install(ApplicationInfo ai, boolean ignoreBenign) {
        if (installed) return;
        File d = dir(ai);
        if (d == null) return;
        installed = true;
        try {
            Thread.setDefaultUncaughtExceptionHandler(new CrashRecorder(Thread.getDefaultUncaughtExceptionHandler(), d, ignoreBenign));
        } catch (Throwable ignored) { }
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        try { write(t, e); } catch (Throwable ignored) { }
        boolean main = android.os.Looper.getMainLooper() != null && t == android.os.Looper.getMainLooper().getThread();
        if (ignoreBenign && isBenign(main, e)) return; // the background thread ends; the app keeps running
        if (previous != null) previous.uncaughtException(t, e);
        else { android.os.Process.killProcess(android.os.Process.myPid()); System.exit(10); }
    }

    private void write(Thread t, Throwable e) throws Exception {
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("time: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
        pw.println("process: " + Application.getProcessName());
        pw.println("thread: " + t.getName());
        e.printStackTrace(pw);
        // v2.3.4: attach the clone timeline + environment snapshot, so a crash says WHERE and in WHAT environment it hit.
        try { pw.println(); pw.println(Breadcrumbs.dump()); } catch (Throwable ignored) { }
        pw.flush();
        Breadcrumbs.markCrashWritten();
        String s = sw.toString();
        if (s.length() > 64 * 1024) s = s.substring(0, 64 * 1024) + "\n…(truncated)";
        File f = new File(dir, System.currentTimeMillis() + ".txt");
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(s.getBytes("UTF-8")); } finally { o.close(); }
        File[] all = dir.listFiles();
        if (all != null && all.length > 5) {
            Arrays.sort(all);
            for (int i = 0; i < all.length - 5; i++) all[i].delete();
        }
    }

    /** Newest first, separated by a marker line; ≤ 5 × 64 KB. */
    static String readAll(ApplicationInfo ai) {
        File d = dir(ai);
        File[] all = d == null ? null : d.listFiles();
        if (all == null || all.length == 0) return "";
        Arrays.sort(all);
        StringBuilder sb = new StringBuilder();
        for (int i = all.length - 1; i >= 0; i--) {
            try {
                byte[] b = java.nio.file.Files.readAllBytes(all[i].toPath());
                sb.append("----- crash ").append(all[i].getName()).append(" -----\n").append(new String(b, "UTF-8")).append('\n');
            } catch (Throwable ignored) { }
        }
        return sb.toString();
    }

    static int clear(ApplicationInfo ai) {
        File d = dir(ai);
        File[] all = d == null ? null : d.listFiles();
        int n = 0;
        if (all != null) for (File f : all) if (f.delete()) n++;
        return n;
    }
}
