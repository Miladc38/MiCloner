package com.milad.micloner.loader;

import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Mi Cloner "Repackage – loader" runtime (v1.7.0).
 *
 * A loader-mode clone keeps every dex file of the app byte-for-byte; only the manifest (package, authorities,
 * permissions) and the resource table's package field are renamed. Code that still names the ORIGINAL package, a
 * provider authority or one of the app's own permissions is redirected here, at the binder boundary, to the clone's
 * names: activity / task manager calls (intents, provider lookups, broadcasts) and package manager queries. Only names
 * that belong to the app itself are mapped; results come back unchanged from the system.
 *
 * Everything is best effort and wrapped: a failure leaves the app running exactly like a manifest-only clone.
 */
public final class Redirect {
    private static final String TAG = "MiClonerLoader";
    private static volatile boolean installed;

    static String orig;
    static String self;
    static final Map<String, String> AUTH = new HashMap<>();
    static final Map<String, String> PERM = new HashMap<>();
    static int rewrites;
    /** v1.7.2 "Sign in through the browser": Google Play Services looks absent to this clone's package queries. */
    static boolean browserSignIn;
    static final String GMS = "com.google.android.gms";

    private Redirect() { }

    /** Called once per process by the clone's helper (StubFactory), before the app's Application exists. */
    public static synchronized void install(Properties p, String selfPackage) {
        if (installed) return;
        installed = true;
        try {
            orig = p.getProperty("loader.orig", "");
            self = selfPackage;
            if (orig.length() == 0 || self == null || orig.equals(self)) return;
            parseMap(p.getProperty("loader.auth", ""), AUTH);
            parseMap(p.getProperty("loader.perm", ""), PERM);
            browserSignIn = "1".equals(p.getProperty("signin.browser", "0"));
            int n = 0;
            if (hookSingleton("android.app.ActivityManager", "IActivityManagerSingleton", "android.app.IActivityManager")) n++;
            if (android.os.Build.VERSION.SDK_INT >= 29
                    && hookSingleton("android.app.ActivityTaskManager", "IActivityTaskManagerSingleton", "android.app.IActivityTaskManager")) n++;
            if (hookPackageManager()) n++;
            Log.i(TAG, "redirect " + orig + " → " + self + " (" + AUTH.size() + " authorities, " + PERM.size() + " permissions, " + n + " binders)");
        } catch (Throwable t) {
            Log.w(TAG, "redirect not installed", t);
        }
    }

    static void parseMap(String s, Map<String, String> out) {
        if (s == null || s.length() == 0) return;
        for (String pair : s.split(";")) {
            int i = pair.indexOf('=');
            if (i <= 0 || i == pair.length() - 1) continue;
            out.put(pair.substring(0, i), pair.substring(i + 1));
        }
    }

    // ------------------------------------------------------------------ mapping (pure, unit-tested on the JVM)

    /** A name used by the app: its own package, one of its authorities or permissions → the clone's name. */
    static String mapName(String s) {
        if (s == null) return null;
        if (s.equals(orig)) return self;
        String a = AUTH.get(s);
        if (a != null) return a;
        String q = PERM.get(s);
        if (q != null) return q;
        // "auth1;auth2" lists
        if (s.indexOf(';') > 0) {
            String[] parts = s.split(";");
            boolean changed = false;
            for (int i = 0; i < parts.length; i++) {
                String m = AUTH.get(parts[i]);
                if (m != null) { parts[i] = m; changed = true; }
            }
            if (changed) return join(parts);
        }
        return s;
    }

    private static String join(String[] parts) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < parts.length; i++) { if (i > 0) b.append(';'); b.append(parts[i]); }
        return b.toString();
    }

    static Uri mapUri(Uri u) {
        if (u == null) return null;
        String auth = u.getAuthority();
        if (auth == null) return u;
        String m = AUTH.get(auth);
        if (m == null && auth.equals(orig)) m = self;
        return m == null ? u : u.buildUpon().authority(m).build();
    }

    /** Explicit targets, package scope, data / clip URIs and the selector of an intent the app sends. */
    static void mapIntent(Intent in) {
        if (in == null) return;
        ComponentName c = in.getComponent();
        if (c != null && orig.equals(c.getPackageName())) { in.setComponent(new ComponentName(self, c.getClassName())); rewrites++; }
        if (orig.equals(in.getPackage())) { in.setPackage(self); rewrites++; }
        Uri d = in.getData();
        Uri md = mapUri(d);
        if (md != d) { in.setDataAndType(md, in.getType()); rewrites++; }
        ClipData clip = in.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                ClipData.Item it = clip.getItemAt(i);
                Uri u = it.getUri();
                Uri mu = mapUri(u);
                if (mu != u) {
                    ClipData.Item n = new ClipData.Item(it.getText(), it.getHtmlText(), it.getIntent(), mu);
                    try { setClipItem(clip, i, n); rewrites++; } catch (Throwable ignored) { }
                }
            }
        }
        Intent sel = in.getSelector();
        if (sel != null) mapIntent(sel);
    }

    private static void setClipItem(ClipData clip, int i, ClipData.Item item) throws Exception {
        for (Field f : HiddenApiBypass.getInstanceFields(ClipData.class)) {
            if ("mItems".equals(f.getName())) {
                f.setAccessible(true);
                @SuppressWarnings("unchecked") List<ClipData.Item> items = (List<ClipData.Item>) f.get(clip);
                items.set(i, item);
                return;
            }
        }
    }

    static void mapArgs(Object[] args) {
        if (args == null) return;
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a instanceof String) {
                String m = mapName((String) a);
                if (m != a) { args[i] = m; rewrites++; }
            } else if (a instanceof String[]) {
                // v1.7.1: map into a copy; the array may be one of the app's own constants
                String[] arr = (String[]) a;
                String[] copy = null;
                for (int k = 0; k < arr.length; k++) {
                    String m = mapName(arr[k]);
                    if (m != arr[k]) { if (copy == null) copy = arr.clone(); copy[k] = m; rewrites++; }
                }
                if (copy != null) args[i] = copy;
            } else if (a instanceof Intent) {
                mapIntent((Intent) a);
            } else if (a instanceof Intent[]) {
                for (Intent in : (Intent[]) a) mapIntent(in);
            } else if (a instanceof Uri) {
                Uri m = mapUri((Uri) a);
                if (m != a) { args[i] = m; rewrites++; }
            } else if (a instanceof ComponentName) {
                ComponentName c = (ComponentName) a;
                if (orig.equals(c.getPackageName())) { args[i] = new ComponentName(self, c.getClassName()); rewrites++; }
            }
        }
    }

    // ------------------------------------------------------------------ binder proxies

    /**
     * Package-manager answer for Play Services when [browserSignIn] is on: "not installed". Google's client libraries
     * then report Play Services as missing and apps that support it sign in through the browser (OAuth in a Custom Tab),
     * where the account page itself is used instead of the Play Services account picker. Returns NO_CHANGE otherwise.
     */
    static final Object NO_CHANGE = new Object();
    static Object hiddenAnswer(String method, Object[] args) {
        if (!browserSignIn || args == null || args.length == 0 || !GMS.equals(args[0])) return NO_CHANGE;
        switch (method) {
            case "getPackageInfo":
            case "getApplicationInfo":
            case "getPackageInfoVersioned":
                return null;
            case "getPackageUid":
                return -1;
            case "isPackageAvailable":
                return false;
            default:
                return NO_CHANGE;
        }
    }

    static final class Handler implements InvocationHandler {
        final Object base;
        final boolean packageManager;
        Handler(Object base) { this(base, false); }
        Handler(Object base, boolean packageManager) { this.base = base; this.packageManager = packageManager; }
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String n = method.getName();
            if (packageManager) {
                Object h = hiddenAnswer(n, args);
                if (h != NO_CHANGE) {
                    Class<?> rt = method.getReturnType();
                    if (h == null && rt.isPrimitive()) return rt == boolean.class ? Boolean.FALSE : (Object) Integer.valueOf(-1);
                    return h;
                }
            }
            if (!"asBinder".equals(n) && !"toString".equals(n) && !"hashCode".equals(n) && !"equals".equals(n)) {
                try { mapArgs(args); } catch (Throwable t) { Log.w(TAG, "map " + n, t); }
            }
            try {
                return method.invoke(base, args);
            } catch (InvocationTargetException e) {
                throw e.getCause() != null ? e.getCause() : e;
            }
        }
    }

    private static Field staticField(Class<?> c, String name) {
        for (Field f : HiddenApiBypass.getStaticFields(c)) if (name.equals(f.getName())) { f.setAccessible(true); return f; }
        return null;
    }

    private static Field instanceField(Class<?> c, String name) {
        for (Field f : HiddenApiBypass.getInstanceFields(c)) if (name.equals(f.getName())) { f.setAccessible(true); return f; }
        return null;
    }

    private static boolean hookSingleton(String holderClass, String fieldName, String ifaceName) {
        try {
            Class<?> holder = Class.forName(holderClass);
            Class<?> iface = Class.forName(ifaceName);
            Field sf = staticField(holder, fieldName);
            if (sf == null) return false;
            Object singleton = sf.get(null);
            if (singleton == null) return false;
            Class<?> sc = Class.forName("android.util.Singleton");
            Object inst = HiddenApiBypass.invoke(sc, singleton, "get");
            if (inst == null || Proxy.isProxyClass(inst.getClass())) return false;
            Field mi = instanceField(sc, "mInstance");
            if (mi == null) return false;
            Object proxy = Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, new Handler(inst));
            mi.set(singleton, proxy);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "hook " + holderClass, t);
            return false;
        }
    }

    private static boolean hookPackageManager() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object pm = HiddenApiBypass.invoke(at, null, "getPackageManager");
            if (pm == null || Proxy.isProxyClass(pm.getClass())) return false;
            Class<?> iface = Class.forName("android.content.pm.IPackageManager");
            Object proxy = Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, new Handler(pm, true));
            Field f = staticField(at, "sPackageManager");
            if (f == null) return false;
            f.set(null, proxy);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "hook package manager", t);
            return false;
        }
    }

    /** For diagnostics: how many names were redirected in this process so far. */
    public static int rewriteCount() { return rewrites; }
}
