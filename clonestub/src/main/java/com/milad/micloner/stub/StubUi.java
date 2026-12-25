package com.milad.micloner.stub;

import android.app.Activity;
import android.app.Application;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * v1.3 runtime clone options without hooks (research/08 §2.2): registered on the app's own Application by
 * {@link StubFactory} before it is attached; every callback is wrapped so it can never crash the clone.
 * prevent screenshots (FLAG_SECURE), keep screen on, full screen (+ notch area), per-clone UI language (API 33+).
 */
public final class StubUi implements Application.ActivityLifecycleCallbacks {
    private final StubConfig cfg;
    private boolean localeDone;

    StubUi(StubConfig cfg) { this.cfg = cfg; }

    private static void log(String m, Throwable t) { try { android.util.Log.w("MiClonerStub", m, t); } catch (Throwable ignored) { } }

    private static volatile boolean tzApplied;
    private static volatile boolean netApplied;

    /** v2.5.2 Java/Kotlin process-default timezone (StubConfig already validates the ID so Java never falls back to GMT). */
    static void applyTimeZone(StubConfig cfg) {
        if (tzApplied || cfg == null) return;
        tzApplied = true;
        if (cfg.timeZone.length() == 0) return;
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(cfg.timeZone));
        } catch (Throwable t) { log("timeZone", t); }
    }

    /** v2.5.0 Java-stack User-Agent and HTTP/SOCKS proxy (applied before app code runs; after IdentityApplier). */
    static void applyNetworkProps(StubConfig cfg) {
        if (netApplied || cfg == null) return;
        netApplied = true;
        boolean hasProxy = cfg.proxyHost.length() > 0 && cfg.proxyPort >= 1 && cfg.proxyPort <= 65535;
        if (cfg.userAgent.length() == 0 && !hasProxy) return;
        try {
            if (cfg.userAgent.length() > 0) System.setProperty("http.agent", cfg.userAgent);
        } catch (Throwable t) { log("userAgent", t); }
        try {
            if (hasProxy) {
                String port = String.valueOf(cfg.proxyPort);
                if ("socks".equals(cfg.proxyType)) {
                    System.setProperty("socksProxyHost", cfg.proxyHost);
                    System.setProperty("socksProxyPort", port);
                } else {
                    System.setProperty("http.proxyHost", cfg.proxyHost);
                    System.setProperty("http.proxyPort", port);
                    System.setProperty("https.proxyHost", cfg.proxyHost);
                    System.setProperty("https.proxyPort", port);
                }
            }
        } catch (Throwable t) { log("proxy", t); }
    }

    @SuppressWarnings("deprecation")
    private void early(Activity a) {
        try {
            if (cfg.fontScale >= 0.6f && cfg.fontScale <= 2.0f) {
                android.content.res.Resources res = a.getResources();
                android.content.res.Configuration c = new android.content.res.Configuration(res.getConfiguration());
                if (Math.abs(c.fontScale - cfg.fontScale) > 0.01f) {
                    c.fontScale = cfg.fontScale;
                    res.updateConfiguration(c, res.getDisplayMetrics());
                }
            }
        } catch (Throwable t) { log("fontScale", t); }
        try {
            Window w = a.getWindow();
            if (cfg.uiSecure && w != null) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            if (cfg.uiMaxBrightness && w != null) {
                WindowManager.LayoutParams lp = w.getAttributes();
                if (lp.screenBrightness != 1f) { lp.screenBrightness = 1f; w.setAttributes(lp); }
            }
            // Note: do NOT call w.getDecorView() here — installing the decor view inside onActivityCreated() can crash
            // apps that call requestWindowFeature() afterwards. Force Dark is applied in the manifest and in resumed().
            if (cfg.uiFullscreen && cfg.uiCutout && w != null && Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            }
        } catch (Throwable t) { log("ui flags", t); }
        if (!localeDone && cfg.locale.length() > 0) { localeDone = true; applyLocale(a); }
    }

    /** Sets the app's own UI language once per chosen value (a later change in system settings is respected). */
    private void applyLocale(Activity a) {
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            File marker = new File(a.getNoBackupFilesDir(), "micloner_locale");
            String applied = null;
            if (marker.isFile()) {
                FileInputStream in = new FileInputStream(marker);
                try { byte[] b = new byte[64]; int n = in.read(b); if (n > 0) applied = new String(b, 0, n, "UTF-8"); } finally { in.close(); }
            }
            if (cfg.locale.equals(applied)) return;
            android.app.LocaleManager lm = a.getSystemService(android.app.LocaleManager.class);
            if (lm == null) return;
            lm.setApplicationLocales(android.os.LocaleList.forLanguageTags(cfg.locale));
            FileOutputStream out = new FileOutputStream(marker);
            try { out.write(cfg.locale.getBytes("UTF-8")); } finally { out.close(); }
        } catch (Throwable t) { log("locale", t); }
    }

    private void resumed(final Activity a) {
        try {
            Window w = a.getWindow();
            if (w == null) return;
            if (cfg.uiKeepScreenOn) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (cfg.uiSecure) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            if (cfg.uiMaxBrightness) {
                WindowManager.LayoutParams lp = w.getAttributes();
                if (lp.screenBrightness != 1f) { lp.screenBrightness = 1f; w.setAttributes(lp); }
            }
            if (cfg.uiForceDark && Build.VERSION.SDK_INT >= 29) w.getDecorView().setForceDarkAllowed(true);
            applyBarColors(w);
            if (cfg.uiFullscreen) {
                hideBars(w);
                final View decor = w.getDecorView();
                Object tag = decor.getTag(0x7e7e0001);
                if (tag == null && Build.VERSION.SDK_INT >= 18) {
                    decor.setTag(0x7e7e0001, Boolean.TRUE);
                    final Window win = w;
                    decor.getViewTreeObserver().addOnWindowFocusChangeListener(new ViewTreeObserver.OnWindowFocusChangeListener() {
                        @Override public void onWindowFocusChanged(boolean hasFocus) { if (hasFocus) hideBars(win); }
                    });
                }
            }
        } catch (Throwable t) { log("ui resume", t); }
    }

    @SuppressWarnings("deprecation")
    private void applyBarColors(Window w) {
        if (!cfg.hasStatusBarColor && !cfg.hasNavBarColor) return;
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                if (cfg.hasStatusBarColor) {
                    w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
                    w.setStatusBarColor(cfg.statusBarColor);
                    setBarAppearance(w, true, isLightColor(cfg.statusBarColor));
                }
                if (cfg.hasNavBarColor) {
                    w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
                    w.setNavigationBarColor(cfg.navBarColor);
                    setBarAppearance(w, false, isLightColor(cfg.navBarColor));
                }
            }
        } catch (Throwable t) { log("barColors", t); }
    }

    private static boolean isLightColor(int color) {
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        return (0.299 * r + 0.587 * g + 0.114 * b) > 160.0;
    }

    @SuppressWarnings("deprecation")
    private static void setBarAppearance(Window w, boolean status, boolean darkIcons) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    int bit = status
                        ? android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        : android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(darkIcons ? bit : 0, bit);
                }
            } else {
                int vis = w.getDecorView().getSystemUiVisibility();
                int bit = status ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
                if (bit != 0) w.getDecorView().setSystemUiVisibility(darkIcons ? (vis | bit) : (vis & ~bit));
            }
        } catch (Throwable ignored) { }
    }

    @SuppressWarnings("deprecation")
    private static void hideBars(Window w) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    c.hide(android.view.WindowInsets.Type.systemBars());
                    c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                }
            } else {
                w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            }
        } catch (Throwable t) { log("bars", t); }
    }

    @Override public void onActivityPreCreated(Activity a, Bundle b) { early(a); }
    @Override public void onActivityCreated(Activity a, Bundle b) { if (Build.VERSION.SDK_INT < 29) early(a); }
    @Override public void onActivityStarted(Activity a) { }
    @Override public void onActivityResumed(Activity a) { resumed(a); }
    @Override public void onActivityPaused(Activity a) { }
    @Override public void onActivityStopped(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
    @Override public void onActivityDestroyed(Activity a) { }

    // ---- clear cache at start (research/08 §2.1 #20) ----------------------------------------------------------

    /** Deletes the contents of cache/ (CE + DE) when only the main process of the clone is running. */
    static void clearCache(android.content.pm.ApplicationInfo ai, String proc) {
        try {
            if (ai == null || proc == null || !proc.equals(ai.packageName)) return;
            if (otherProcessRunning(ai.packageName)) return;
            if (ai.dataDir != null) wipe(new File(ai.dataDir, "cache"));
            if (Build.VERSION.SDK_INT >= 24 && ai.deviceProtectedDataDir != null) wipe(new File(ai.deviceProtectedDataDir, "cache"));
        } catch (Throwable t) { log("clear cache", t); }
    }

    /**
     * v1.5.0 #24 incognito: the app starts with empty data every time. Removes everything in the CE and DE data
     * directories and the app's external Android/data folder, except native libraries, the compiled-code cache and
     * Mi Cloner's own files (no_backup/micloner*). Same guards as clear cache: main process only, nothing else of
     * the app running (so an open database is never pulled away).
     */
    static void incognito(android.content.pm.ApplicationInfo ai, String proc) {
        try {
            if (ai == null || proc == null || !proc.equals(ai.packageName)) return;
            if (otherProcessRunning(ai.packageName)) return;
            if (ai.dataDir != null) wipeData(new File(ai.dataDir));
            if (Build.VERSION.SDK_INT >= 24 && ai.deviceProtectedDataDir != null) wipeData(new File(ai.deviceProtectedDataDir));
            try {
                File ext = new File(android.os.Environment.getExternalStorageDirectory(), "Android/data/" + ai.packageName);
                if (ext.isDirectory()) wipe(ext);
            } catch (Throwable ignored) { }
        } catch (Throwable t) { log("incognito", t); }
    }

    private static void wipeData(File root) {
        File[] kids = root.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            String n = k.getName();
            if (n.equals("lib") || n.equals("code_cache") || n.startsWith(".micloner") || n.startsWith("micloner")) continue;
            if (n.equals("no_backup")) {
                File[] nb = k.listFiles();
                if (nb != null) for (File x : nb) if (!x.getName().startsWith("micloner")) del(x);
                continue;
            }
            del(k);
        }
    }

    private static boolean otherProcessRunning(String pkg) {
        File[] ps = new File("/proc").listFiles();
        if (ps == null) return true; // can't tell: be safe
        int me = android.os.Process.myPid();
        for (File p : ps) {
            String n = p.getName();
            if (n.isEmpty() || !Character.isDigit(n.charAt(0))) continue;
            if (n.equals(String.valueOf(me))) continue;
            try {
                FileInputStream in = new FileInputStream(new File(p, "cmdline"));
                byte[] b = new byte[256]; int r;
                try { r = in.read(b); } finally { in.close(); }
                if (r <= 0) continue;
                int end = 0; while (end < r && b[end] != 0) end++;
                String cmd = new String(b, 0, end, "UTF-8");
                if (cmd.equals(pkg) || cmd.startsWith(pkg + ":")) return true;
            } catch (Throwable ignored) { }
        }
        return false;
    }

    private static void wipe(File dir) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) del(k);
    }

    private static void del(File f) {
        try {
            boolean link;
            if (Build.VERSION.SDK_INT >= 26) {
                link = Fs.isLink(f);
            } else {
                File p = f.getParentFile();
                File canon = p == null ? f.getCanonicalFile() : new File(p.getCanonicalFile(), f.getName());
                link = !canon.getCanonicalPath().equals(canon.getAbsolutePath());
            }
            if (f.isDirectory() && !link) { File[] kids = f.listFiles(); if (kids != null) for (File k : kids) del(k); }
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        } catch (Throwable ignored) { }
    }
}
