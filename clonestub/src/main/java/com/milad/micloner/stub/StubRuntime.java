package com.milad.micloner.stub;

import android.app.Activity;
import android.app.Application;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;

/**
 * v1.5.0 runtime options inside a clone (research/13 #14 #15 #23 #25 #27 #38 #39), registered by {@link StubFactory}
 * on the app's own Application before it is attached. Hook-free: only public SDK calls on the app's own windows.
 * Every callback is wrapped; nothing here may ever crash the app (API 28–36).
 */
public final class StubRuntime implements Application.ActivityLifecycleCallbacks {
    private static final int TAG_LISTENERS = 0x7e7e0002;
    private final StubConfig cfg;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int started;
    private boolean receiverOn;
    private boolean batteryAsked;
    private boolean volumeApplied;
    private boolean welcomeShown;
    private boolean timerStarted;
    private final ArrayList<WeakReference<Activity>> live = new ArrayList<WeakReference<Activity>>();

    StubRuntime(StubConfig cfg) { this.cfg = cfg; }

    private static void log(String m, Throwable t) { try { android.util.Log.w("MiClonerStub", m, t); } catch (Throwable ignored) { } }

    private boolean isGate(Activity a) { return a instanceof GateActivity; }

    private void applyStartVolume(Context c) {
        try {
            if (cfg.startVolume < 0 && !cfg.muteOnStart) return;
            android.media.AudioManager am = (android.media.AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
            int target = cfg.muteOnStart ? 0 : Math.round(max * (cfg.startVolume / 100f));
            target = Math.max(0, Math.min(max, target));
            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0);
        } catch (Throwable t) { log("startVolume", t); }
    }

    private void showWelcome(Activity a) {
        try {
            if (cfg.welcomeMessage.length() == 0 || a.isFinishing()) return;
            new android.app.AlertDialog.Builder(a)
                .setMessage(cfg.welcomeMessage)
                .setPositiveButton(android.R.string.ok, null)
                .show();
        } catch (Throwable t) {
            try { android.widget.Toast.makeText(a, cfg.welcomeMessage, android.widget.Toast.LENGTH_LONG).show(); } catch (Throwable ignored) { }
        }
    }

    private void startExitTimer(final Context app) {
        try {
            if (cfg.exitTimerMinutes <= 0) return;
            long totalMs = cfg.exitTimerMinutes * 60_000L;
            if (totalMs > 10_000L) {
                main.postDelayed(new Runnable() {
                    @Override public void run() {
                        try { android.widget.Toast.makeText(app, "Closing in 10s...", android.widget.Toast.LENGTH_SHORT).show(); }
                        catch (Throwable ignored) { }
                    }
                }, totalMs - 10_000L);
            }
            main.postDelayed(new Runnable() {
                @Override public void run() {
                    try { exitApp(true); } catch (Throwable ignored) { }
                }
            }, totalMs);
        } catch (Throwable t) { log("exitTimer", t); }
    }

    private void askIgnoreBattery(Activity a) {
        try {
            if (Build.VERSION.SDK_INT < 23) return;
            android.os.PowerManager pm = (android.os.PowerManager) a.getSystemService(Context.POWER_SERVICE);
            String pkg = a.getPackageName();
            if (pm != null && pm.isIgnoringBatteryOptimizations(pkg)) return;
            java.io.File dir = a.getNoBackupFilesDir();
            if (dir == null || (!dir.isDirectory() && !dir.mkdirs())) return;
            java.io.File marker = new java.io.File(dir, "micloner_battery_asked");
            if (marker.exists()) return;
            try { java.io.FileOutputStream o = new java.io.FileOutputStream(marker); try { o.write('1'); } finally { o.close(); } } catch (Throwable ignored) { }
            Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:" + pkg));
            a.startActivity(i);
        } catch (Throwable t) { log("battery prompt", t); }
    }

    // ---- lifecycle -------------------------------------------------------------------------------------------

    private void created(Activity a) {
        try {
            synchronized (live) { live.add(new WeakReference<Activity>(a)); }
            ensureReceiver(a.getApplicationContext());
            Window w = a.getWindow();
            if (w == null) return;
            if (cfg.uiAllowShots) w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            if (cfg.uiAllowScreenSleep) w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            // #15 / #38: blank Recents preview (API 33 has a real switch; older phones use FLAG_SECURE while paused)
            if ((cfg.uiHideRecents || cfg.lockEnabled()) && Build.VERSION.SDK_INT >= 33) a.setRecentsScreenshotEnabled(false);
        } catch (Throwable t) { log("v15 created", t); }
    }

    @Override public void onActivityPreCreated(Activity a, Bundle b) { created(a); }
    @Override public void onActivityCreated(Activity a, Bundle b) { if (Build.VERSION.SDK_INT < 29) created(a); }

    @Override public void onActivityStarted(Activity a) {
        try {
            if (started++ == 0 && cfg.lockEnabled()) Gate.cameForeground(cfg);
            if (!isGate(a) && Gate.needsLock(cfg)) showGate(a);
        } catch (Throwable t) { log("v15 started", t); }
    }

    @Override public void onActivityResumed(Activity a) {
        try {
            Window w = a.getWindow();
            if (w == null) return;
            if (cfg.uiAllowShots) w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            if (cfg.uiAllowScreenSleep) {
                w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                clearViewKeepScreenOn(w.getDecorView(), 0);
                final WeakReference<Activity> ref = new WeakReference<Activity>(a);
                main.postDelayed(new Runnable() {
                    @Override public void run() {
                        try {
                            Activity act = ref.get();
                            if (act == null || act.isFinishing()) return;
                            Window win = act.getWindow();
                            if (win != null) {
                                win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                                clearViewKeepScreenOn(win.getDecorView(), 0);
                            }
                        } catch (Throwable ignored) { }
                    }
                }, 400);
            }
            if (Build.VERSION.SDK_INT < 33 && (cfg.uiHideRecents || cfg.lockEnabled()) && !cfg.uiSecure && !isGate(a)) {
                // remove the flag we set in onPause (pre-33 Recents trick); never touch an app that asked for it itself
                Object mine = w.getDecorView().getTag(0x7e7e0003);
                if (Boolean.TRUE.equals(mine)) { w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE); w.getDecorView().setTag(0x7e7e0003, null); }
            }
            if (cfg.uiAllowShots) { sweepSecure(); main.postDelayed(new Runnable() { @Override public void run() { sweepSecure(); } }, 400); }
            if (cfg.uiAllowShots || cfg.uiAllowScreenSleep || cfg.noAutofill || cfg.noExtractUi) installListeners(a, w);
            if (cfg.noAutofill || cfg.noExtractUi) patchTextTree(w.getDecorView(), cfg.noAutofill, cfg.noExtractUi);
            if (!isGate(a) && Gate.needsLock(cfg)) { showGate(a); return; }
            if (!isGate(a)) {
                if (!volumeApplied && (cfg.muteOnStart || cfg.startVolume >= 0)) { volumeApplied = true; applyStartVolume(a); }
                if (!welcomeShown && cfg.welcomeMessage.length() > 0) { welcomeShown = true; showWelcome(a); }
                if (!timerStarted && cfg.exitTimerMinutes > 0) { timerStarted = true; startExitTimer(a.getApplicationContext()); }
                if (cfg.askBatteryUnrestricted && !batteryAsked) { batteryAsked = true; askIgnoreBattery(a); }
            }
        } catch (Throwable t) { log("v15 resumed", t); }
    }

    @Override public void onActivityPaused(Activity a) {
        try {
            if (Build.VERSION.SDK_INT < 33 && (cfg.uiHideRecents || cfg.lockEnabled()) && !isGate(a)) {
                Window w = a.getWindow();
                if (w != null && (w.getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) == 0) {
                    w.getDecorView().setTag(0x7e7e0003, Boolean.TRUE);
                    w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                }
            }
        } catch (Throwable t) { log("v15 paused", t); }
    }

    @Override public void onActivityStopped(Activity a) {
        try {
            if (--started <= 0) {
                started = 0;
                if (a.isChangingConfigurations()) return;
                if (cfg.lockEnabled()) Gate.wentBackground();
                if (cfg.clearNotifsOnExit) clearNotifications(a.getApplicationContext());
                if (cfg.clearCacheOnExit) StubUi.clearCache(a.getApplicationInfo(), Application.getProcessName());
                if (cfg.clearWebCookiesOnExit) clearWebCookies();
            }
        } catch (Throwable t) { log("v15 stopped", t); }
    }

    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }

    @Override public void onActivityDestroyed(Activity a) {
        synchronized (live) {
            for (Iterator<WeakReference<Activity>> it = live.iterator(); it.hasNext(); ) {
                Activity x = it.next().get();
                if (x == null || x == a) it.remove();
            }
        }
    }

    // ---- #38 lock -------------------------------------------------------------------------------------------

    private void showGate(Activity a) {
        Gate.hide(a);
        if (Gate.showing) return;
        Gate.showing = true;
        try {
            Intent i = new Intent(a, GateActivity.class).putExtra(GateActivity.EXTRA_MODE, GateActivity.MODE_RELOCK)
                    .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            a.startActivity(i);
            a.overridePendingTransition(0, 0);
        } catch (Throwable t) {
            // The gate could not be shown (should not happen: it is declared in the clone's manifest). Never leave a
            // blank app behind.
            Gate.showing = false;
            Gate.unlock();
            log("gate", t);
        }
    }

    // ---- #14 / #27 listeners --------------------------------------------------------------------------------

    private void installListeners(final Activity a, final Window w) {
        final View decor = w.getDecorView();
        if (decor.getTag(TAG_LISTENERS) != null) return;
        decor.setTag(TAG_LISTENERS, Boolean.TRUE);
        ViewTreeObserver vto = decor.getViewTreeObserver();
        if (cfg.uiAllowShots || cfg.uiAllowScreenSleep) {
            // apps that set FLAG_SECURE / FLAG_KEEP_SCREEN_ON later (a screen at a time) get it cleared again on layout
            vto.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override public void onGlobalLayout() {
                    try {
                        int flags = w.getAttributes().flags;
                        if (cfg.uiAllowShots && (flags & WindowManager.LayoutParams.FLAG_SECURE) != 0 && !Boolean.TRUE.equals(decor.getTag(0x7e7e0003)))
                            w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
                        if (cfg.uiAllowScreenSleep && (flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0)
                            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    } catch (Throwable ignored) { }
                }
            });
            vto.addOnWindowFocusChangeListener(new ViewTreeObserver.OnWindowFocusChangeListener() {
                @Override public void onWindowFocusChanged(boolean hasFocus) {
                    try {
                        if (hasFocus) {
                            if (cfg.uiAllowShots) w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
                            if (cfg.uiAllowScreenSleep) w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        }
                    } catch (Throwable ignored) { }
                    // focus moved to a dialog / popup window of this app: its window gets the same treatment
                    if (cfg.uiAllowShots && !hasFocus) main.postDelayed(new Runnable() { @Override public void run() { sweepSecure(); } }, 150);
                }
            });
        }
        if (cfg.noAutofill || cfg.noExtractUi) {
            vto.addOnGlobalFocusChangeListener(new ViewTreeObserver.OnGlobalFocusChangeListener() {
                @Override public void onGlobalFocusChanged(View oldFocus, View newFocus) {
                    try { if (newFocus instanceof TextView) patchTextField((TextView) newFocus, true, cfg.noAutofill, cfg.noExtractUi); } catch (Throwable ignored) { }
                }
            });
        }
    }

    /** Clears View.keepScreenOn across the view hierarchy using public SDK calls (bounded depth). */
    private static void clearViewKeepScreenOn(View v, int depth) {
        if (v == null || depth > 60) return;
        try {
            if (v.getKeepScreenOn()) v.setKeepScreenOn(false);
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) clearViewKeepScreenOn(g.getChildAt(i), depth + 1);
            }
        } catch (Throwable ignored) { }
    }

    /**
     * v1.7.7 runtime fallback of "Allow screenshots" for windows that are not an activity's own (Dialog, PopupWindow,
     * overlays) and for FLAG_SECURE values computed at run time that the dex patch could not see: every window of this
     * process is listed through WindowManagerGlobal and any FLAG_SECURE is cleared with updateViewLayout. Reflection on a
     * framework list; on a phone that refuses it nothing happens (the dex patch still covers the app's own calls).
     */
    private void sweepSecure() {
        try {
            Class<?> g = Class.forName("android.view.WindowManagerGlobal");
            Object inst = g.getMethod("getInstance").invoke(null);
            java.lang.reflect.Field fv = g.getDeclaredField("mViews"); fv.setAccessible(true);
            java.lang.reflect.Field fp = g.getDeclaredField("mParams"); fp.setAccessible(true);
            Object[] views, params;
            Object lock = null;
            try { java.lang.reflect.Field fl = g.getDeclaredField("mLock"); fl.setAccessible(true); lock = fl.get(inst); } catch (Throwable ignored) { }
            synchronized (lock != null ? lock : g) {
                views = ((java.util.List<?>) fv.get(inst)).toArray();
                params = ((java.util.List<?>) fp.get(inst)).toArray();
            }
            for (int i = 0; i < Math.min(views.length, params.length); i++) {
                if (!(views[i] instanceof View) || !(params[i] instanceof WindowManager.LayoutParams)) continue;
                View v = (View) views[i];
                WindowManager.LayoutParams lp = (WindowManager.LayoutParams) params[i];
                if ((lp.flags & WindowManager.LayoutParams.FLAG_SECURE) == 0) continue;
                if (Boolean.TRUE.equals(v.getTag(0x7e7e0003))) continue;   // our own pre-33 Recents trick
                lp.flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
                try {
                    WindowManager wm = (WindowManager) v.getContext().getSystemService(Context.WINDOW_SERVICE);
                    if (wm != null && v.isAttachedToWindow()) wm.updateViewLayout(v, lp);
                } catch (Throwable ignored) { }
            }
        } catch (Throwable t) { log("v177 sweep", t); }
    }

    // ---- #27 autofill off + incognito keyboard / v2.8.0 #14 IME_FLAG_NO_EXTRACT_UI ----------------------------

    private static void patchTextTree(View root, boolean noAutofill, boolean noExtractUi) {
        try {
            if (noAutofill && Build.VERSION.SDK_INT >= 26) root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            walk(root, 0, noAutofill, noExtractUi);
        } catch (Throwable ignored) { }
    }

    private static void walk(View v, int depth, boolean noAutofill, boolean noExtractUi) {
        if (depth > 60) return;
        if (v instanceof TextView) patchTextField((TextView) v, false, noAutofill, noExtractUi);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), depth + 1, noAutofill, noExtractUi);
        }
    }

    private static void patchTextField(TextView t, boolean focused, boolean noAutofill, boolean noExtractUi) {
        try {
            if (!t.onCheckIsTextEditor()) return;
            if (noAutofill && Build.VERSION.SDK_INT >= 26) t.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            int o = t.getImeOptions();
            int want = o;
            if (noAutofill) want |= EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            if (noExtractUi) want |= EditorInfo.IME_FLAG_NO_EXTRACT_UI;
            if (o != want) {
                t.setImeOptions(want);
                if (focused && (t.getInputType() & InputType.TYPE_MASK_CLASS) != 0) {
                    InputMethodManager imm = (InputMethodManager) t.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.restartInput(t);
                }
            }
        } catch (Throwable ignored) { }
    }

    // ---- #24 clear WebView cookies ---------------------------------------------------------------------------

    @SuppressWarnings("deprecation")
    private static void clearWebCookies() {
        try {
            android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
            if (cm != null) {
                if (Build.VERSION.SDK_INT >= 21) cm.removeAllCookies(null);
                else cm.removeAllCookie();
                cm.flush();
            }
        } catch (Throwable t) { log("webCookies", t); }
    }

    // ---- #25 clear notifications ----------------------------------------------------------------------------

    private static void clearNotifications(Context c) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancelAll();
        } catch (Throwable t) { log("notifications", t); }
    }

    // ---- #23 / #38 screen off ---------------------------------------------------------------------------------

    private void ensureReceiver(Context app) {
        if (receiverOn || !(cfg.exitOnScreenOff || (cfg.lockEnabled() && cfg.lockOnScreenOff))) return;
        receiverOn = true;
        try {
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    try {
                        if (!Intent.ACTION_SCREEN_OFF.equals(i.getAction())) return;
                        if (cfg.lockEnabled() && cfg.lockOnScreenOff) Gate.lockNow();
                        if (cfg.exitOnScreenOff) exitApp(false);
                    } catch (Throwable t) { log("screen off", t); }
                }
            };
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(r, f);
        } catch (Throwable t) { log("receiver", t); }
    }

    private void exitApp(final boolean force) {
        final ArrayList<Activity> all = new ArrayList<Activity>();
        synchronized (live) { for (WeakReference<Activity> w : live) { Activity a = w.get(); if (a != null) all.add(a); } }
        for (Activity a : all) {
            try { a.finishAndRemoveTask(); } catch (Throwable ignored) { try { a.finish(); } catch (Throwable ignored2) { } }
        }
        // give onPause/onStop a moment to save state, then end the process like "Exit app on screen off"
        main.postDelayed(new Runnable() {
            @Override public void run() {
                try { if (force || started == 0) Process.killProcess(Process.myPid()); } catch (Throwable ignored) { }
            }
        }, 700);
    }
}
