package com.milad.micloner.stub;

import java.io.InputStream;
import java.util.Properties;

/**
 * Per-clone settings baked in at clone time as the APK entry {@value #PATH} (read as a Java resource, so it is
 * available even before any Context exists, e.g. inside {@link StubFactory}).
 */
public final class StubConfig {
    public static final String PATH = "micloner/stub.properties";

    public final String hostPackage;
    /** SHA-256 of Mi Cloner's signing certificate, lowercase hex without separators. */
    public final String hostCertSha256;
    /** The app's own appComponentFactory (absolute class name) or empty. */
    public final String origFactory;
    public final int stubVersion;
    // v1.3 runtime options (research/08 §2.1 #13, 16, 17, 18, 20)
    public final boolean uiSecure, uiKeepScreenOn, uiFullscreen, uiCutout, clearCache;
    /** BCP-47 tag or empty (system default). */
    public final String locale;
    // v1.5.0 runtime options (research/13 #14 #15 #23 #24 #25 #27 #38 #39)
    /** #14 clear FLAG_SECURE so screenshots / recordings work. */
    public final boolean uiAllowShots;
    /** #15 blank preview in Recents (screenshots still allowed). */
    public final boolean uiHideRecents;
    /** #23 finish the app and end its process when the screen turns off. */
    public final boolean exitOnScreenOff;
    /** #24 start with empty data every time (except native libs / code cache). */
    public final boolean incognito;
    /** #25 cancel the app's notifications when its last screen is left. */
    public final boolean clearNotifsOnExit;
    /** #27 no autofill popups + keyboards asked not to learn. */
    public final boolean noAutofill;
    /** v1.6.0 lock type: "pin", "pattern" or empty (no lock). Legacy "lock.mode" (pin / bio) is mapped here. */
    public final String lockType;
    /** Fingerprint / face as a shortcut in front of the PIN or pattern. */
    public final boolean lockBio;
    /** Kept for older call sites: "bio" when [lockBio], else [lockType]. */
    public final String lockMode;
    /** "salt:iterations:hash" (PBKDF2-HMAC-SHA256, hex) of the clone's own PIN, or empty. */
    public final String lockPin;
    /** v1.6.0 hash of the clone's pattern ({@link PatternCodec#secret}), or empty. */
    public final String lockPattern;
    /** v1.6.0 hash of the calculator disguise's own code (separate from the PIN), or empty. */
    public final String gateCode;
    /** Lock again after this many seconds in the background (0 = every time). */
    public final int lockTimeoutSec;
    public final boolean lockOnScreenOff;
    /** #39 calculator disguise: the launcher entry is a working calculator; code + "=" opens the app. */
    public final boolean calcGate;
    /** v1.7.0 "Repackage – loader" clone: names the app's code still uses are redirected at runtime (assets/micloner/loader.dex). */
    public final boolean loader;
    /** v1.7.0 all properties as read (the loader runtime takes its maps from here). */
    public final Properties raw;
    /** v1.7.2 "Ignore crashes": known harmless crashes on background threads are recorded and the app keeps running. */
    public final boolean ignoreBenignCrashes;
    /** v1.8.0 "Bypass signature check": make the clone report the original signing certificate to its own code. */
    public final boolean bypassSig;
    /** v1.8.0 the original signing certificate(s), base64 DER joined by ';' (empty = off). Used by {@link SigKill}. */
    public final String origSig;
    // v2.5.0 App Cloner runtime options (all off/default)
    public final boolean uiMaxBrightness, uiForceDark, clearCacheOnExit, askBatteryUnrestricted;
    /** 0 = keep system font scale. */
    public final float fontScale;
    /** Custom Java http.agent property (empty = keep). */
    public final String userAgent;
    /** Per-clone Java proxy: "http" or "socks", host, port (0 = off). */
    public final String proxyType, proxyHost;
    public final int proxyPort;
    // v2.5.2 options (#18 allow screen to sleep, #22 per-clone Java timezone)
    public final boolean uiAllowScreenSleep;
    public final String timeZone;
    // v2.8.0 options (#1 installer, #6 install time, #12 bar colors, #14 no extract UI, #15 audio, #16 welcome, #17 exit timer, #24 webview cookies)
    public final long fakeInstallTimeMs;
    public final String spoofInstallerPkg;
    public final boolean hasStatusBarColor;
    public final int statusBarColor;
    public final boolean hasNavBarColor;
    public final int navBarColor;
    public final boolean noExtractUi;
    public final boolean muteOnStart;
    public final int startVolume; // -1 = keep, 0..100 = percent
    public final String welcomeMessage;
    public final int exitTimerMinutes; // 0 = off
    public final boolean clearWebCookiesOnExit;

    private StubConfig(Properties p) {
        hostPackage = p.getProperty("hostPackage", "com.milad.micloner");
        hostCertSha256 = p.getProperty("hostCert", "");
        origFactory = p.getProperty("origFactory", "");
        int v = 0;
        try { v = Integer.parseInt(p.getProperty("stubVersion", "0")); } catch (NumberFormatException ignored) { }
        stubVersion = v;
        uiSecure = "1".equals(p.getProperty("ui.secure"));
        ignoreBenignCrashes = "1".equals(p.getProperty("crash.ignoreBenign"));
        uiKeepScreenOn = "1".equals(p.getProperty("ui.keepScreenOn"));
        uiFullscreen = "1".equals(p.getProperty("ui.fullscreen"));
        uiCutout = "1".equals(p.getProperty("ui.cutout"));
        clearCache = "1".equals(p.getProperty("start.clearCache"));
        locale = p.getProperty("locale", "");
        uiAllowShots = "1".equals(p.getProperty("ui.allowShots"));
        uiHideRecents = "1".equals(p.getProperty("ui.hideRecents"));
        exitOnScreenOff = "1".equals(p.getProperty("run.exitOnScreenOff"));
        incognito = "1".equals(p.getProperty("start.incognito"));
        clearNotifsOnExit = "1".equals(p.getProperty("run.clearNotifsOnExit"));
        noAutofill = "1".equals(p.getProperty("ui.noAutofill"));
        lockPin = p.getProperty("lock.pin", "");
        lockPattern = p.getProperty("lock.pattern", "");
        boolean calcOn = "1".equals(p.getProperty("gate.calc"));
        String code = p.getProperty("gate.code", "");
        String type = p.getProperty("lock.type");
        boolean bio;
        if (type != null) {
            bio = "1".equals(p.getProperty("lock.bio"));
        } else {
            // 1.5.0 clones: one PIN for both; the calculator alone guarded the app when it was on.
            String legacy = p.getProperty("lock.mode", "");
            if (calcOn && code.length() == 0) { code = lockPin; type = ""; bio = false; }
            else { type = ("pin".equals(legacy) || "bio".equals(legacy)) ? "pin" : ""; bio = "bio".equals(legacy); }
        }
        if ("pin".equals(type) && lockPin.length() == 0) type = "";
        if ("pattern".equals(type) && lockPattern.length() == 0) type = "";
        if (!"pin".equals(type) && !"pattern".equals(type)) type = "";
        lockType = type;
        lockBio = bio && type.length() > 0;
        lockMode = lockBio ? "bio" : type;
        gateCode = code;
        int t = 0;
        try { t = Integer.parseInt(p.getProperty("lock.timeoutSec", "0")); } catch (NumberFormatException ignored) { }
        lockTimeoutSec = Math.max(0, t);
        lockOnScreenOff = "1".equals(p.getProperty("lock.onScreenOff"));
        calcGate = calcOn && gateCode.length() > 0;
        loader = "1".equals(p.getProperty("loader"));
        origSig = p.getProperty("sig.orig", "");
        bypassSig = "1".equals(p.getProperty("sig.bypass")) && origSig.length() > 0;
        uiMaxBrightness = "1".equals(p.getProperty("ui.maxBrightness"));
        uiForceDark = "1".equals(p.getProperty("ui.forceDark"));
        clearCacheOnExit = "1".equals(p.getProperty("run.clearCacheOnExit"));
        askBatteryUnrestricted = "1".equals(p.getProperty("run.askBatteryUnrestricted"));
        float fs = 0f;
        try { fs = Float.parseFloat(p.getProperty("ui.fontScale", "0")); } catch (NumberFormatException ignored) { }
        fontScale = (fs >= 0.6f && fs <= 2.0f) ? fs : 0f;
        userAgent = p.getProperty("net.userAgent", "").trim();
        String pt = p.getProperty("net.proxyType", "http").trim();
        proxyType = "socks".equalsIgnoreCase(pt) ? "socks" : "http";
        proxyHost = p.getProperty("net.proxyHost", "").trim();
        int pp = 0;
        try { pp = Integer.parseInt(p.getProperty("net.proxyPort", "0")); } catch (NumberFormatException ignored) { }
        proxyPort = (pp >= 1 && pp <= 65535) ? pp : 0;
        uiAllowScreenSleep = "1".equals(p.getProperty("ui.allowScreenSleep")) && !uiKeepScreenOn;
        String rawTz = p.getProperty("ui.timeZone", "").trim();
        timeZone = isValidTimeZoneId(rawTz) ? rawTz : "";
        long it = 0L;
        try { it = Long.parseLong(p.getProperty("install.time", "0").trim()); } catch (NumberFormatException ignored) { }
        fakeInstallTimeMs = Math.max(0L, it);
        spoofInstallerPkg = p.getProperty("installer.pkg", "").trim();
        Integer sb = parseArgb(p.getProperty("ui.statusBarColor", ""));
        hasStatusBarColor = sb != null;
        statusBarColor = sb != null ? sb.intValue() : 0;
        Integer nb = parseArgb(p.getProperty("ui.navBarColor", ""));
        hasNavBarColor = nb != null;
        navBarColor = nb != null ? nb.intValue() : 0;
        noExtractUi = "1".equals(p.getProperty("ui.noExtractUi"));
        muteOnStart = "1".equals(p.getProperty("audio.muteOnStart"));
        int sv = -1;
        try {
            String svs = p.getProperty("audio.startVolume", "").trim();
            if (svs.length() > 0) sv = Math.max(-1, Math.min(100, Integer.parseInt(svs)));
        } catch (NumberFormatException ignored) { }
        startVolume = muteOnStart ? 0 : sv;
        welcomeMessage = p.getProperty("start.welcomeMessage", "").trim();
        int et = 0;
        try { et = Integer.parseInt(p.getProperty("run.exitTimerMin", "0").trim()); } catch (NumberFormatException ignored) { }
        exitTimerMinutes = Math.max(0, Math.min(1440, et));
        clearWebCookiesOnExit = "1".equals(p.getProperty("run.clearWebCookiesOnExit"));
        raw = p;
    }

    private static Integer parseArgb(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.length() == 0) return null;
        try {
            if (t.startsWith("#")) t = t.substring(1);
            if (t.length() == 6) return (int) (0xFF000000L | Long.parseLong(t, 16));
            if (t.length() == 8) return (int) Long.parseLong(t, 16);
        } catch (Throwable ignored) { }
        return null;
    }

    public boolean anyUi() {
        return uiSecure || uiKeepScreenOn || uiFullscreen || locale.length() > 0 || uiMaxBrightness || uiForceDark || fontScale > 0f
            || hasStatusBarColor || hasNavBarColor;
    }

    /** In-clone lock is on (a calculator disguise also re-locks through it). */
    public boolean lockEnabled() { return calcGate || hasLock(); }

    /** A PIN or pattern lock is set (the calculator disguise is separate). */
    public boolean hasLock() { return lockType.length() > 0; }

    /** Any v1.5.0+ runtime option that needs the lifecycle callbacks. */
    public boolean anyRuntime() {
        return uiAllowShots || uiAllowScreenSleep || uiHideRecents || exitOnScreenOff || clearNotifsOnExit || noAutofill || lockEnabled()
                || clearCacheOnExit || askBatteryUnrestricted
                || noExtractUi || muteOnStart || startVolume >= 0 || welcomeMessage.length() > 0 || exitTimerMinutes > 0 || clearWebCookiesOnExit;
    }

    private static volatile StubConfig cached;
    /** v1.7.1: the clone's data dir, set by {@link StubFactory} before the first {@link #get} (lock overlay). */
    static volatile String dataDir;
    /** The installed APK; a lock overlay older than it belongs to the build before and is ignored. */
    static volatile String apkPath;

    /** v1.7.1 lock settings changed after install (written by the helper, {@link #LOCK_KEYS} only). */
    static final String LOCK_OVERLAY = "no_backup/micloner/lock.properties";
    static final String[] LOCK_KEYS = {"lock.type", "lock.pin", "lock.pattern", "lock.bio", "lock.timeoutSec", "lock.onScreenOff", "lock.mode"};

    public static StubConfig get(ClassLoader cl) {
        StubConfig c = cached;
        if (c != null) return c;
        Properties p = new Properties();
        try {
            InputStream in = cl == null ? null : cl.getResourceAsStream(PATH);
            if (in != null) try { p.load(in); } finally { in.close(); }
        } catch (Throwable ignored) { }
        applyOverlay(p, dataDir);
        c = new StubConfig(p);
        cached = c;
        return c;
    }

    /** Lock keys from the overlay replace the baked-in ones (a present but empty lock.type turns the lock off). */
    static void applyOverlay(Properties p, String dir) {
        if (dir == null) return;
        try {
            java.io.File f = new java.io.File(dir, LOCK_OVERLAY);
            if (!f.isFile()) return;
            String apk = apkPath;
            if (apk != null) { long built = new java.io.File(apk).lastModified(); if (built > 0 && f.lastModified() < built) { f.delete(); return; } }
            Properties o = new Properties();
            InputStream in = new java.io.FileInputStream(f);
            try { o.load(in); } finally { in.close(); }
            if (!"1".equals(o.getProperty("overlay"))) return;
            for (String k : LOCK_KEYS) {
                String v = o.getProperty(k);
                if (v == null) p.remove(k); else p.setProperty(k, v);
            }
        } catch (Throwable ignored) { }
    }

    public static boolean isValidTimeZoneId(String id) {
        if (id == null) return false;
        String s = id.trim();
        if (s.length() == 0) return false;
        if ("UTC".equals(s) || "GMT".equals(s)) return true;
        if (s.matches("^GMT[+-](?:(?:0?[0-9]|1[0-3])(?::[0-5][0-9])?|14(?::00)?)$")) return true;
        for (String avail : java.util.TimeZone.getAvailableIDs()) {
            if (avail.equals(s)) return true;
        }
        return false;
    }

    public static byte[] unhex(String s) {
        s = s.replace(":", "").trim();
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }
}
