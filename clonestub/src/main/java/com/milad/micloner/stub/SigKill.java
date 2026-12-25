package com.milad.micloner.stub;

import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Base64;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;

/**
 * v1.8.0 "Bypass signature check" (research/signature-and-protection-bypass).
 *
 * An app that verifies its own signing certificate asks the platform for it — through
 * {@code getPackageInfo(myPackage, GET_SIGNATURES)} (→ {@link PackageInfo#signatures}) or, on API 28+,
 * {@code getPackageInfo(myPackage, GET_SIGNING_CERTIFICATES)} (→ {@link PackageInfo#signingInfo}) — and compares it
 * to a value baked in by the original developer. After Mi Cloner re-signs the clone with its own key, that value no
 * longer matches, so such an app crashes or refuses to run (README "Known limits": "apps that check their own
 * signature do not work in a repackaged clone").
 *
 * This runtime makes the platform report the <b>original</b> certificate for the clone's own package, so the app's
 * self-check passes while every other package keeps reporting the truth. Two independent points are covered, both
 * public API, both defensive (nothing here may ever crash the app):
 *
 * <ol>
 *   <li><b>{@link PackageInfo#CREATOR}</b> — almost every {@code getPackageInfo} result crosses a Binder and is rebuilt
 *       by this Creator. We wrap it so a {@link PackageInfo} for our own package gets the original signature put back
 *       (MT-Manager technique, Mufanc). This catches the common path with no hidden-API use.</li>
 *   <li><b>ActivityThread.sPackageManager / ApplicationPackageManager.mPM</b> — a dynamic {@link Proxy} over
 *       {@code IPackageManager} / the {@code PackageManager} that fixes signatures on any {@code getPackageInfo}
 *       returned without a Binder round-trip (same process, cached). Best-effort; skipped silently if the hidden
 *       fields are not reachable.</li>
 * </ol>
 *
 * Framework classes only, no AndroidX, no Kotlin: it runs inside arbitrary apps (API 21+). Installed by
 * {@link StubFactory} before the app's own {@code Application} is constructed, so it is in place before
 * {@code attachBaseContext}, where many checks run.
 */
public final class SigKill {
    private SigKill() { }

    private static final String TAG = "MiClonerSig";
    private static volatile boolean installed;
    private static volatile String selfPackage;
    private static volatile Signature[] fakeSigs;
    private static volatile long fakeInstallTimeMs;
    private static volatile String spoofInstallerPkg;

    private static void log(String m) { try { android.util.Log.i(TAG, m); } catch (Throwable ignored) { } }
    private static void warn(String m, Throwable t) { try { android.util.Log.w(TAG, m, t); } catch (Throwable ignored) { } }

    /**
     * Install the spoof for {@code pkg} (the clone's own package name) using {@code origSigB64} — the original signing
     * certificate(s), each base64 DER, joined by ';' (as baked into {@code micloner/stub.properties} by the engine).
     * Idempotent and fully guarded.
     */
    public static synchronized void install(String pkg, String origSigB64) {
        installInfo(pkg, origSigB64, 0L, null);
    }

    /**
     * Extended installer for v2.8.0: signature spoof (optional), fake install/update time (#6), and installer source
     * spoof (#1) at the {@code IPackageManager} / {@code PackageInfo.CREATOR} boundary.
     */
    public static synchronized void installInfo(String pkg, String origSigB64, long installTimeMs, String installerPkg) {
        try {
            if (pkg == null || pkg.length() == 0) return;
            boolean wantSig = origSigB64 != null && origSigB64.length() > 0;
            boolean wantTime = installTimeMs > 0L;
            boolean wantInst = installerPkg != null && installerPkg.trim().length() > 0;
            if (!wantSig && !wantTime && !wantInst) return;
            selfPackage = pkg;
            if (wantSig && fakeSigs == null) {
                Signature[] sigs = parse(origSigB64);
                if (sigs != null && sigs.length > 0) fakeSigs = sigs;
            }
            if (wantTime) fakeInstallTimeMs = installTimeMs;
            if (wantInst) spoofInstallerPkg = installerPkg.trim();
            if (installed) return;
            installed = true;
            hookCreator();
            hookPackageManager();
            log("pm spoof installed for " + pkg + " (sig=" + (fakeSigs != null) + ", time=" + wantTime + ", installer=" + wantInst + ")");
        } catch (Throwable t) {
            warn("installInfo failed", t);
        }
    }

    private static Signature[] parse(String b64) {
        try {
            String[] parts = b64.split(";");
            java.util.ArrayList<Signature> out = new java.util.ArrayList<Signature>();
            for (String p : parts) {
                p = p.trim();
                if (p.length() == 0) continue;
                byte[] der = Base64.decode(p, Base64.DEFAULT);
                if (der != null && der.length > 0) out.add(new Signature(der));
            }
            return out.toArray(new Signature[0]);
        } catch (Throwable t) { warn("parse origSig", t); return null; }
    }

    private static boolean isSelf(String pkg) { return pkg != null && pkg.equals(selfPackage); }

    /** Put the original signature and/or fake install/update time back into a PackageInfo for our own package. */
    static PackageInfo fix(PackageInfo pi) {
        try {
            if (pi == null || !isSelf(pi.packageName)) return pi;
            long ft = fakeInstallTimeMs;
            if (ft > 0L) {
                pi.firstInstallTime = ft;
                pi.lastUpdateTime = ft;
            }
            Signature[] sigs = fakeSigs;
            if (sigs == null || sigs.length == 0) return pi;
            // Legacy GET_SIGNATURES field: only when the caller asked for it (it is otherwise null).
            if (pi.signatures != null && pi.signatures.length > 0) pi.signatures = sigs.clone();
            // API 28+ GET_SIGNING_CERTIFICATES field.
            if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) {
                SigningInfo spoofed = buildSigningInfo(sigs);
                if (spoofed != null) pi.signingInfo = spoofed;
            }
        } catch (Throwable t) { warn("fix", t); }
        return pi;
    }

    /**
     * Build a {@link SigningInfo} that reports {@code sigs}. SigningInfo has no public constructor, so everything here
     * is reflective (it compiles against the public SDK): build a {@code SigningDetails} from our signatures, then make
     * a SigningInfo wrapping it — either through a {@code SigningInfo(SigningDetails)} constructor, or by allocating an
     * empty SigningInfo and setting its {@code mSigningDetails} field. Best-effort; returns null on any version it
     * cannot shape, and the caller then leaves the real signingInfo in place (no crash).
     */
    private static SigningInfo buildSigningInfo(Signature[] sigs) {
        try {
            Object details = buildSigningDetails(sigs);
            if (details == null) return null;
            // Prefer SigningInfo(SigningDetails …).
            for (java.lang.reflect.Constructor<?> c : SigningInfo.class.getDeclaredConstructors()) {
                Class<?>[] pt = c.getParameterTypes();
                if (pt.length == 1 && pt[0].isInstance(details)) {
                    try { c.setAccessible(true); return (SigningInfo) c.newInstance(details); } catch (Throwable ignored) { }
                }
            }
            // Fall back to an empty SigningInfo with mSigningDetails spliced in.
            SigningInfo si = null;
            try {
                java.lang.reflect.Constructor<SigningInfo> c0 = SigningInfo.class.getDeclaredConstructor();
                c0.setAccessible(true);
                si = c0.newInstance();
            } catch (Throwable ignored) { }
            if (si == null) return null;
            Field detailsField = findField(SigningInfo.class, "mSigningDetails");
            if (detailsField == null) return null;
            detailsField.setAccessible(true);
            detailsField.set(si, details);
            return si;
        } catch (Throwable t) { warn("buildSigningInfo", t); return null; }
    }

    private static Object buildSigningDetails(Signature[] sigs) {
        Object details = null;
        try {
            Class<?> sd = Class.forName("android.content.pm.SigningDetails");
            // SigningDetails(Signature[] signatures, int signatureSchemeVersion) — API 31+; older is PackageParser$SigningDetails.
            try {
                java.lang.reflect.Constructor<?> c = sd.getDeclaredConstructor(Signature[].class, int.class);
                c.setAccessible(true);
                details = c.newInstance(sigs, 3);
            } catch (Throwable ignored) { }
            if (details == null) {
                java.lang.reflect.Constructor<?>[] cs = sd.getDeclaredConstructors();
                for (java.lang.reflect.Constructor<?> c : cs) {
                    Class<?>[] pt = c.getParameterTypes();
                    if (pt.length >= 1 && pt[0] == Signature[].class) {
                        Object[] args = new Object[pt.length];
                        args[0] = sigs;
                        for (int i = 1; i < pt.length; i++) args[i] = pt[i] == int.class ? Integer.valueOf(3) : null;
                        c.setAccessible(true);
                        try { details = c.newInstance(args); break; } catch (Throwable ignored) { }
                    }
                }
            }
        } catch (Throwable t) { warn("buildSigningDetails", t); }
        if (details == null) {
            try {
                Class<?> sd = Class.forName("android.content.pm.PackageParser$SigningDetails");
                java.lang.reflect.Constructor<?> c = sd.getDeclaredConstructor(Signature[].class, int.class);
                c.setAccessible(true);
                details = c.newInstance(sigs, 3);
            } catch (Throwable ignored) { }
        }
        // v1.9.9: whatever constructor shaped it, force the signer array ourselves so getApkContentsSigners() and
        // getSigningCertificateHistory() both report the original certificate on every OEM / API variant, and clear any
        // past-signing-certificate field so the platform does not flag a false key rotation.
        if (details != null) forceSignatures(details, sigs);
        return details;
    }

    /**
     * Pin the signer array on a SigningDetails to {@code sigs}. getApkContentsSigners() returns
     * {@code mSigningDetails.getSignatures()}, so overwriting every Signature[] "current signers" field guarantees the
     * spoofed value survives regardless of which constructor built the object. The past/rotation arrays are nulled so
     * getSigningCertificateHistory() falls back to the current signers and hasPastSigningCertificates() stays false.
     */
    private static void forceSignatures(Object signingDetails, Signature[] sigs) {
        for (String name : new String[] { "mSignatures", "signatures" }) {
            try {
                Field f = findField(signingDetails.getClass(), name);
                if (f != null && f.getType() == Signature[].class) { f.setAccessible(true); f.set(signingDetails, sigs.clone()); }
            } catch (Throwable ignored) { }
        }
        for (String name : new String[] { "mPastSigningCertificates", "pastSigningCertificates" }) {
            try {
                Field f = findField(signingDetails.getClass(), name);
                if (f != null && f.getType() == Signature[].class) { f.setAccessible(true); f.set(signingDetails, null); }
            } catch (Throwable ignored) { }
        }
    }

    private static Field findField(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try { return k.getDeclaredField(name); } catch (Throwable ignored) { }
        }
        return null;
    }

    // -------------------------------------------------------------------------------------------------------------
    // 1) PackageInfo.CREATOR wrapper
    // -------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void hookCreator() {
        try {
            final Field f = PackageInfo.class.getField("CREATOR");
            final Parcelable.Creator<PackageInfo> original = (Parcelable.Creator<PackageInfo>) f.get(null);
            if (original instanceof Wrapped) return;
            Parcelable.Creator<PackageInfo> wrapper = new Wrapped(original);
            f.setAccessible(true);
            clearFinal(f);
            f.set(null, wrapper);
            if (f.get(null) instanceof Wrapped) log("PackageInfo.CREATOR wrapped");
            else warn("PackageInfo.CREATOR not writable", null);
        } catch (Throwable t) { warn("hookCreator", t); }
    }

    private static void clearFinal(Field f) {
        // ART generally lets setAccessible(true) + set() write a static final field. Try to clear the modifier too,
        // ignoring failure (the modifiers field is hidden on API 28+; the direct set usually still works on ART).
        try {
            Field mod = Field.class.getDeclaredField("accessFlags");
            mod.setAccessible(true);
            mod.setInt(f, f.getModifiers() & ~java.lang.reflect.Modifier.FINAL);
        } catch (Throwable ignored) {
            try {
                Field mod = Field.class.getDeclaredField("modifiers");
                mod.setAccessible(true);
                mod.setInt(f, f.getModifiers() & ~java.lang.reflect.Modifier.FINAL);
            } catch (Throwable ignored2) { }
        }
    }

    private static final class Wrapped implements Parcelable.Creator<PackageInfo> {
        private final Parcelable.Creator<PackageInfo> base;
        Wrapped(Parcelable.Creator<PackageInfo> base) { this.base = base; }
        @Override public PackageInfo createFromParcel(Parcel source) { return fix(base.createFromParcel(source)); }
        @Override public PackageInfo[] newArray(int size) { return base.newArray(size); }
    }

    // -------------------------------------------------------------------------------------------------------------
    // 2) PackageManager proxy (same-process, no Binder round-trip)
    // -------------------------------------------------------------------------------------------------------------

    private static void hookPackageManager() {
        try {
            Class<?> atClass = Class.forName("android.app.ActivityThread");
            Method currentAt = atClass.getDeclaredMethod("currentActivityThread");
            currentAt.setAccessible(true);
            Object at = currentAt.invoke(null);
            if (at == null) return;
            Field sPm = findField(atClass, "sPackageManager");
            if (sPm == null) return;
            sPm.setAccessible(true);
            Object ipm = sPm.get(null);
            if (ipm == null || ipm instanceof ProxyMarker) return;
            Class<?> ipmClass = Class.forName("android.content.pm.IPackageManager");
            Object proxy = Proxy.newProxyInstance(SigKill.class.getClassLoader(), new Class<?>[] { ipmClass, ProxyMarker.class },
                    new PmHandler(ipm));
            sPm.set(null, proxy);
            // Also replace the cached mPM inside the process's ApplicationPackageManager, if already created.
            try {
                Field mPm = findField(Class.forName("android.app.ApplicationPackageManager"), "mPM");
                // nothing to set here without an instance; new PackageManager instances read sPackageManager.
                if (mPm != null) log("IPackageManager proxied");
            } catch (Throwable ignored) { }
        } catch (Throwable t) {
            // hidden-API blocked or shape changed: the CREATOR wrapper already covers the Binder path.
            log("PM proxy skipped: " + t.getClass().getSimpleName());
        }
    }

    /** Marks our proxy so install is idempotent. */
    private interface ProxyMarker { }

    private static final class PmHandler implements InvocationHandler {
        private final Object real;
        PmHandler(Object real) { this.real = real; }
        @Override public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            // v1.9.9: hasSigningCertificate(...) for our own package must answer true for the ORIGINAL cert, whatever
            // the real (re-signed) clone would say. The modern RASP path is
            // getPackageInfo(GET_SIGNING_CERTIFICATES) → signingInfo.getApkContentsSigners() → compare; some SDKs use
            // PackageManager.hasSigningCertificate(pkg, digest, type) directly, which never crosses the CREATOR path,
            // so it is answered here. Args: (String pkg, byte[] cert, int type) or (int uid, byte[] cert, int type).
            if ("hasSigningCertificate".equals(name) && args != null && args.length == 3
                    && args[1] instanceof byte[] && args[2] instanceof Integer) {
                try {
                    boolean self = (args[0] instanceof String && isSelf((String) args[0]))
                            || (args[0] instanceof Integer && ((Integer) args[0]).intValue() == android.os.Process.myUid());
                    if (self) {
                        Boolean spoof = certMatches((byte[]) args[1], (Integer) args[2]);
                        if (spoof != null && spoof.booleanValue()) return Boolean.TRUE;
                    }
                } catch (Throwable ignored) { }
            }
            if ("getInstallerPackageName".equals(name) && args != null && args.length >= 1 && args[0] instanceof String) {
                String fake = spoofInstallerPkg;
                if (fake != null && isSelf((String) args[0])) return fake;
            }
            if ("getInstallSourceInfo".equals(name) && Build.VERSION.SDK_INT >= 30 && args != null && args.length >= 1 && args[0] instanceof String) {
                String fake = spoofInstallerPkg;
                if (fake != null && isSelf((String) args[0])) {
                    try {
                        Class<?> cls = Class.forName("android.content.pm.InstallSourceInfo");
                        for (java.lang.reflect.Constructor<?> c : cls.getDeclaredConstructors()) {
                            Class<?>[] pt = c.getParameterTypes();
                            if (pt.length == 4 && pt[0] == String.class && pt[2] == String.class && pt[3] == String.class) {
                                c.setAccessible(true);
                                return c.newInstance(fake, null, fake, fake);
                            }
                            if (pt.length == 5 && pt[0] == String.class && pt[2] == String.class && pt[3] == String.class && pt[4] == int.class) {
                                c.setAccessible(true);
                                return c.newInstance(fake, null, fake, fake, Integer.valueOf(2));
                            }
                        }
                    } catch (Throwable ignored) { }
                }
            }
            Object result;
            try { result = method.invoke(real, args); }
            catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause() != null ? e.getCause() : e; }
            try {
                if (result instanceof PackageInfo) return fix((PackageInfo) result);
            } catch (Throwable ignored) { }
            return result;
        }
    }

    /** True when {@code cert} (raw X.509 DER, or its SHA-256) equals one of our spoofed original signatures. */
    private static Boolean certMatches(byte[] cert, int type) {
        try {
            Signature[] sigs = fakeSigs;
            if (sigs == null || cert == null) return null;
            for (Signature s : sigs) {
                byte[] der = s.toByteArray();
                byte[] mine = der;
                if (type == 1 /* CERT_INPUT_SHA256 */) mine = java.security.MessageDigest.getInstance("SHA-256").digest(der);
                if (java.util.Arrays.equals(mine, cert)) return Boolean.TRUE;
            }
            return Boolean.FALSE;
        } catch (Throwable t) { warn("certMatches", t); return null; }
    }
}
