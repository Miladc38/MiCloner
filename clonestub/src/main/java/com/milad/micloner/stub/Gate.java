package com.milad.micloner.stub;

import android.app.Activity;
import android.os.SystemClock;
import android.view.View;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;


/**
 * v1.5.0 #38/#39 in-clone lock state (one per process). Locked at process start; unlocked by {@link GateActivity};
 * locked again after the chosen time in the background or when the screen turns off. Never throws.
 */
public final class Gate {
    private Gate() { }

    private static volatile boolean unlocked;
    /** elapsedRealtime when the last screen of the app was left (0 = in the foreground / never). */
    private static volatile long backgroundSince;
    /** GateActivity is on screen (avoid stacking several). */
    static volatile boolean showing;
    /** Activities whose content is hidden until unlock. */
    private static final ArrayList<WeakReference<Activity>> hidden = new ArrayList<WeakReference<Activity>>();

    static boolean isUnlocked() { return unlocked; }

    static void wentBackground() { backgroundSince = SystemClock.elapsedRealtime(); }

    /** Called when the app comes back to the foreground: applies the timeout. */
    static void cameForeground(StubConfig cfg) {
        long since = backgroundSince;
        backgroundSince = 0;
        if (!unlocked || since == 0) return;
        long away = SystemClock.elapsedRealtime() - since;
        if (away >= cfg.lockTimeoutSec * 1000L) unlocked = false;
    }

    static void lockNow() { unlocked = false; }

    static boolean needsLock(StubConfig cfg) { return cfg.lockEnabled() && !unlocked; }

    static void hide(Activity a) {
        try {
            View d = a.getWindow() == null ? null : a.getWindow().peekDecorView();
            if (d != null) d.setAlpha(0f);
            synchronized (hidden) { hidden.add(new WeakReference<Activity>(a)); }
        } catch (Throwable ignored) { }
    }

    static void unlock() {
        unlocked = true;
        backgroundSince = 0;
        synchronized (hidden) {
            for (Iterator<WeakReference<Activity>> it = hidden.iterator(); it.hasNext(); ) {
                Activity a = it.next().get();
                it.remove();
                if (a == null) continue;
                try {
                    View d = a.getWindow() == null ? null : a.getWindow().peekDecorView();
                    if (d != null) d.animate().alpha(1f).setDuration(160).start();
                } catch (Throwable ignored) { }
            }
        }
    }

    // ---- PIN / code ------------------------------------------------------------------------------------------

    public static boolean verify(String pin, String stored) { return PinCheck.verify(pin, stored); }

    // ---- wrong-PIN cool-down (PIN pad only; the calculator never blocks) ---------------------------------------

    private static int fails;
    private static long blockedUntilWall;

    static long blockedForMs(File noBackup) {
        long until = blockedUntilWall;
        if (until == 0) {
            try {
                File f = new File(noBackup, "micloner/lock_block");
                if (f.isFile()) until = Long.parseLong(Fs.readSmall(f).trim());
            } catch (Throwable ignored) { }
            blockedUntilWall = until;
        }
        long left = until - System.currentTimeMillis();
        return left > 0 ? left : 0;
    }

    /** @return the block time started (ms), or 0. */
    static long failed(File noBackup) {
        fails++;
        if (fails < 5) return 0;
        long ms = fails >= 10 ? 5 * 60000L : 30000L;
        blockedUntilWall = System.currentTimeMillis() + ms;
        try {
            File d = new File(noBackup, "micloner");
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
            Fs.writeAtomic(new File(d, "lock_block"), String.valueOf(blockedUntilWall));
        } catch (Throwable ignored) { }
        return ms;
    }

    static void succeeded(File noBackup) {
        fails = 0;
        blockedUntilWall = 0;
        try { //noinspection ResultOfMethodCallIgnored
            new File(noBackup, "micloner/lock_block").delete(); } catch (Throwable ignored) { }
    }
}
