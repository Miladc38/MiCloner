package com.milad.micloner.stub;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.provider.Settings;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * v2.3.4 richer clone diagnostics. The existing {@link CrashRecorder} only catches UNCAUGHT exceptions, but many
 * failures are NOT crashes: a protection ("environment") screen that detects root / developer mode / an emulator /
 * a repackaged build, shows its own message, and then calls {@code finish()} / {@code System.exit()}. Nothing throws,
 * so the crash log is empty and we were blind to WHY the clone stopped.
 *
 * This helper, which already runs inside the clone from the earliest point, records:
 *   - a TIMELINE of how far the clone got (class loader → application → first activity) and which bypasses engaged;
 *   - the LAST activity shown before exit (often the detection / "error" screen itself — the single biggest clue);
 *   - an ENVIRONMENT SNAPSHOT of the exact signals a RASP inspects (developer options, adb, root binaries, emulator
 *     build props, debuggable flag, debugger attached, install source), so we can see which one is hot.
 *
 * It is attached to every crash file, and on a quick/abnormal exit it is written as a SESSION diagnostic into the same
 * crash directory, so Mi Cloner surfaces it through the existing "crashes" channel with no new plumbing. No root is
 * required (the helper reads its own process), and nothing leaves the phone.
 */
final class Breadcrumbs {
    private static final long START = System.currentTimeMillis();
    private static final List<String> TRAIL = new ArrayList<String>();
    private static volatile String lastActivity = "";
    private static volatile Context ctx;
    private static volatile ApplicationInfo info;
    private static volatile boolean crashWritten;   // CrashRecorder already dumped this session → skip the exit dump
    private static volatile boolean exitHookInstalled;
    private static volatile boolean lifecycleBound;

    private Breadcrumbs() { }

    static synchronized void note(String s) {
        if (s == null) return;
        if (TRAIL.size() < 200) TRAIL.add((System.currentTimeMillis() - START) + "ms  " + s);
    }

    static void markCrashWritten() { crashWritten = true; }

    /** Called as early as the class loader, when only ApplicationInfo is known. */
    static void bind(ApplicationInfo ai) {
        if (ai != null) info = ai;
        installExitHook();
    }

    /** Called once the Application exists: capture a usable Context and watch activities. */
    static void bindApp(Application app) {
        if (app == null) return;
        ctx = app.getApplicationContext();
        if (info == null) try { info = app.getApplicationInfo(); } catch (Throwable ignored) { }
        installExitHook();
        if (lifecycleBound) return;
        lifecycleBound = true;
        try {
            app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                public void onActivityCreated(Activity a, Bundle b) { String n = a.getClass().getName(); lastActivity = n; note("activity created: " + n); }
                public void onActivityStarted(Activity a) { }
                public void onActivityResumed(Activity a) { lastActivity = a.getClass().getName(); }
                public void onActivityPaused(Activity a) { }
                public void onActivityStopped(Activity a) { }
                public void onActivitySaveInstanceState(Activity a, Bundle b) { }
                public void onActivityDestroyed(Activity a) { }
            });
        } catch (Throwable ignored) { }
    }

    private static synchronized void installExitHook() {
        if (exitHookInstalled) return;
        exitHookInstalled = true;
        try {
            Runtime.getRuntime().addShutdownHook(new Thread("micloner-diag") {
                @Override public void run() { onExit(); }
            });
        } catch (Throwable ignored) { }
    }

    /** On shutdown: if no crash was recorded but the clone died quickly or ended on a detection-looking screen,
     *  save a SESSION diagnostic so the silent block is no longer invisible. */
    private static void onExit() {
        try {
            if (crashWritten) return;
            long up = System.currentTimeMillis() - START;
            boolean quick = up < 60_000L;                 // a block screen usually appears and exits within a minute
            boolean suspicious = looksLikeBlock(lastActivity);
            if (!quick && !suspicious) return;            // a normal long session: nothing to report
            File dir = CrashRecorder.dir(info);
            if (dir == null || (!dir.isDirectory() && !dir.mkdirs())) return;
            String body = "===== SESSION DIAGNOSTIC (no crash) =====\n"
                    + "time: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()) + "\n"
                    + "uptime: " + up + " ms" + (quick ? "  (exited quickly)" : "") + "\n"
                    + (suspicious ? "note: last screen looks like a protection/error screen\n" : "")
                    + dump();
            File f = new File(dir, System.currentTimeMillis() + ".session.txt");
            FileOutputStream o = new FileOutputStream(f);
            try { o.write(body.getBytes("UTF-8")); } finally { o.close(); }
            File[] all = dir.listFiles();
            if (all != null && all.length > 8) { java.util.Arrays.sort(all); for (int i = 0; i < all.length - 8; i++) all[i].delete(); }
        } catch (Throwable ignored) { }
    }

    private static boolean looksLikeBlock(String n) {
        if (n == null) return false;
        String s = n.toLowerCase(Locale.US);
        return s.contains("error") || s.contains("block") || s.contains("security") || s.contains("tamper")
                || s.contains("root") || s.contains("detect") || s.contains("integrity") || s.contains("forbid")
                || s.contains("warning") || s.contains("emulator");
    }

    /** The timeline + last screen + environment snapshot, appended to crash and session files. */
    static String dump() {
        StringBuilder sb = new StringBuilder();
        sb.append("--- clone timeline ---\n");
        synchronized (Breadcrumbs.class) { for (String s : TRAIL) sb.append("  ").append(s).append('\n'); }
        sb.append("last activity: ").append(lastActivity.isEmpty() ? "(none reached)" : lastActivity).append('\n');
        sb.append("--- environment the clone sees (what a RASP checks) ---\n");
        sb.append(env());
        return sb.toString();
    }

    /** Snapshot of the exact signals a protection screen inspects. Every probe is isolated so one failure can't hide the rest. */
    private static String env() {
        StringBuilder sb = new StringBuilder();
        line(sb, "developer options on", devSetting(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED));
        line(sb, "adb enabled", devSetting(Settings.Global.ADB_ENABLED));
        line(sb, "debuggable app", flag(ApplicationInfo.FLAG_DEBUGGABLE));
        line(sb, "debugger attached", bool(safeDebuggerAttached()));
        line(sb, "root binary present", rootBinary());
        line(sb, "likely emulator", emulator());
        line(sb, "install source", installer());
        line(sb, "Build.FINGERPRINT", safe(android.os.Build.FINGERPRINT));
        line(sb, "Build.MODEL / HARDWARE / PRODUCT",
                safe(android.os.Build.MODEL) + " / " + safe(android.os.Build.HARDWARE) + " / " + safe(android.os.Build.PRODUCT));
        line(sb, "Build.TAGS", safe(android.os.Build.TAGS));
        return sb.toString();
    }

    private static void line(StringBuilder sb, String k, String v) { sb.append("  ").append(k).append(": ").append(v).append('\n'); }

    private static String devSetting(String key) {
        try {
            if (ctx == null) return "?";
            return String.valueOf(Settings.Global.getInt(ctx.getContentResolver(), key, 0));
        } catch (Throwable t) { return "?"; }
    }

    private static String flag(int f) {
        try { return bool(info != null && (info.flags & f) != 0); } catch (Throwable t) { return "?"; }
    }

    private static boolean safeDebuggerAttached() {
        try { return android.os.Debug.isDebuggerConnected(); } catch (Throwable t) { return false; }
    }

    private static String rootBinary() {
        String[] paths = {"/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
                "/system/app/Superuser.apk", "/data/adb/magisk", "/data/adb/modules"};
        try { for (String p : paths) if (new File(p).exists()) return "yes (" + p + ")"; } catch (Throwable ignored) { }
        return "no";
    }

    private static String emulator() {
        try {
            String fp = low(android.os.Build.FINGERPRINT), model = low(android.os.Build.MODEL),
                    hw = low(android.os.Build.HARDWARE), prod = low(android.os.Build.PRODUCT);
            boolean e = fp.contains("generic") || fp.contains("unknown") || fp.contains("emulator")
                    || model.contains("emulator") || model.contains("android sdk") || model.contains("sdk_gphone")
                    || hw.contains("goldfish") || hw.contains("ranchu") || hw.contains("vbox")
                    || prod.contains("sdk") || prod.contains("emulator");
            return bool(e);
        } catch (Throwable t) { return "?"; }
    }

    private static String installer() {
        try {
            if (ctx == null || info == null) return "?";
            String s = ctx.getPackageManager().getInstallerPackageName(info.packageName);
            return s == null ? "null (sideloaded)" : s;
        } catch (Throwable t) { return "?"; }
    }

    private static String bool(boolean b) { return b ? "yes" : "no"; }
    private static String low(String s) { return s == null ? "" : s.toLowerCase(Locale.US); }
    private static String safe(String s) { return s == null ? "(null)" : s; }
}
