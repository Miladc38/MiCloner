package com.milad.micloner.rt;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.Vibrator;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewManager;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.webkit.WebSettings;
import android.webkit.WebView;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLConnection;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TimeZone;

/**
 * v1.7.7 runtime of the "Remove ads" and "Allow screenshots" code patches (research/18).
 *
 * Mi Cloner's engine rewrites call sites and ad-SDK entry points in the clone's own dex so that they call these static
 * methods instead; this class is added to the clone as its own small classesN.dex (micloner-rt.dex). Framework classes
 * only, no AndroidX, no Kotlin: it runs inside arbitrary apps (API 21+).
 *
 * Rules:
 *  - an ad request ends through the SDK's OWN failure (or dismiss) callback, posted on the main thread a moment later,
 *    so an app that waits for an ad ("watch an ad to connect", rewarded flows) continues instead of waiting forever;
 *  - nothing here throws into the app, except the network wrappers, which throw exactly the exception the wrapped
 *    framework call declares (UnknownHostException / IOException) for an ad host, so the SDK takes its own error path;
 *  - every wrapper calls the original framework method with only FLAG_SECURE (0x2000) taken out.
 */
public final class CloneRt {
    private CloneRt() { }

    public static final int FLAG_SECURE = 0x2000;
    private static final String TAG = "MiClonerRt";
    private static final String NO_FILL = "No fill";
    private static final int NO_FILL_CODE = 3;   // AdMob ERROR_CODE_NO_FILL; harmless for other SDKs
    private static final long DELAY_MS = 120;
    private static Handler main;
    private static final ArrayList<Object> remembered = new ArrayList<Object>();

    private static void log(String m) { try { android.util.Log.i(TAG, m); } catch (Throwable ignored) { } }

    private static void post(Runnable r) {
        try {
            synchronized (CloneRt.class) { if (main == null) main = new Handler(Looper.getMainLooper()); }
            main.postDelayed(r, DELAY_MS);
        } catch (Throwable t) { log("post: " + t); }
    }

    // =========================================================================================================
    // Ads: failure through the SDK's own callbacks
    // =========================================================================================================

    /**
     * Obfuscated AdMob full-screen load (InterstitialAd / RewardedAd / RewardedInterstitialAd / AppOpenAd .load): the
     * engine found the callback's failure method [method] (onAdFailedToLoad) and the LoadAdError class [errClass] by
     * structure. Builds LoadAdError(3, "No fill", "No fill", null, …) and calls it.
     */
    public static void failLoad(final Object cb, final String method, final String errClass) {
        if (cb == null) return;
        post(new Runnable() {
            @Override public void run() {
                try {
                    Class<?> ec = Class.forName(errClass, false, cb.getClass().getClassLoader());
                    Object err = build(ec, null, null, 0);
                    Method m = findOne(cb.getClass(), method, ec);
                    if (m == null) { log("failLoad: no " + method + " on " + cb.getClass().getName()); return; }
                    m.invoke(cb, err);
                    log("ad load ended (no fill) via " + cb.getClass().getName() + "." + method);
                } catch (Throwable t) { log("failLoad: " + t); }
            }
        });
    }

    /** Calls the first of [names] ("a|b|c", in priority order) that [target] has, with built arguments. */
    public static void failNamed(final Object target, final String names, final String hint) {
        if (target == null) return;
        post(new Runnable() { @Override public void run() { callFirst(target, names, hint, null); } });
    }

    /** Like [failNamed], for SDK objects that keep their listener in a field (setListener(...) then loadAd()). */
    public static void failFields(final Object self, final String names, final String hint) {
        if (self == null) return;
        post(new Runnable() {
            @Override public void run() {
                try {
                    IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<Object, Boolean>();
                    if (!walk(self, self, names, hint, seen, 0)) log("failFields: no listener with " + names + " on " + self.getClass().getName());
                } catch (Throwable t) { log("failFields: " + t); }
            }
        });
    }

    /** Ad SDKs with one global listener (Adivery.addGlobalListener …): kept here instead of in the SDK. */
    public static void remember(Object listener) {
        if (listener == null) return;
        synchronized (remembered) { if (!remembered.contains(listener)) remembered.add(listener); }
    }

    public static void failRemembered(final String names, final String hint) {
        post(new Runnable() {
            @Override public void run() {
                Object[] ls;
                synchronized (remembered) { ls = remembered.toArray(); }
                for (Object l : ls) callFirst(l, names, hint, null);
            }
        });
    }

    /** Banner / native views: the view collapses to nothing (GONE = 0 × 0) and its listener gets the failure. */
    public static void collapse(final Object view, final String names) {
        try {
            if (view instanceof View) {
                final View v = (View) view;
                Runnable r = new Runnable() {
                    @Override public void run() {
                        try {
                            v.setVisibility(View.GONE);
                            ViewGroup.LayoutParams lp = v.getLayoutParams();
                            if (lp != null) { lp.width = 0; lp.height = 0; v.setLayoutParams(lp); }
                            v.setMinimumHeight(0); v.setMinimumWidth(0);
                        } catch (Throwable ignored) { }
                    }
                };
                if (Looper.myLooper() == Looper.getMainLooper()) r.run(); else post(r);
            }
        } catch (Throwable ignored) { }
        if (names != null && names.length() > 0) failFields(view, names, null);
    }

    private static boolean walk(Object self, Object o, String names, String hint, IdentityHashMap<Object, Boolean> seen, int depth) {
        if (o == null || depth > 3 || seen.containsKey(o) || seen.size() > 400) return false;
        seen.put(o, Boolean.TRUE);
        if (o != self && !framework(o.getClass()) && callFirst(o, names, hint, self)) return true;
        if (o instanceof Collection) {
            for (Object e : ((Collection<?>) o).toArray()) if (walk(self, e, names, hint, seen, depth + 1)) return true;
            return false;
        }
        if (o instanceof Map) {
            for (Object e : ((Map<?, ?>) o).values().toArray()) if (walk(self, e, names, hint, seen, depth + 1)) return true;
            return false;
        }
        if (framework(o.getClass())) return false;
        for (Class<?> c = o.getClass(); c != null && c != Object.class && !framework(c); c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                Class<?> t = f.getType();
                if (t.isPrimitive() || t == String.class || Modifier.isStatic(f.getModifiers()) && depth > 0) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(Modifier.isStatic(f.getModifiers()) ? null : o);
                    if (v != null && walk(self, v, names, hint, seen, depth + 1)) return true;
                } catch (Throwable ignored) { }
            }
        }
        return false;
    }

    private static boolean framework(Class<?> c) {
        String n = c.getName();
        return n.startsWith("java.") || n.startsWith("javax.") || n.startsWith("android.") || n.startsWith("kotlin.")
            || n.startsWith("kotlinx.") || n.startsWith("dalvik.") || n.startsWith("com.android.") || n.startsWith("sun.")
            || n.startsWith("libcore.");
    }

    private static boolean callFirst(Object target, String names, String hint, Object self) {
        if (target == null || names == null) return false;
        for (String name : names.split("\\|")) {
            if (name.length() == 0) continue;
            Method m = findByName(target.getClass(), name);
            if (m == null) continue;
            try {
                Class<?>[] pt = m.getParameterTypes();
                Object[] args = new Object[pt.length];
                boolean hinted = false;
                for (int i = 0; i < pt.length; i++) {
                    if (pt[i] == String.class && !hinted && hint != null) { args[i] = hint; hinted = true; continue; }
                    args[i] = build(pt[i], self, null, 0);
                }
                m.setAccessible(true);
                m.invoke(target, args);
                log("ad ended via " + target.getClass().getName() + "." + name);
                return true;
            } catch (java.lang.reflect.InvocationTargetException t) {
                // the app's own callback ran and threw: swallowed here, never re-thrown or double-fired
                log("callback " + name + ": " + t.getCause());
                return true;
            } catch (Throwable t) {
                // reflection mismatch (wrong overload / inaccessible): try next callback name
                log("callback invoke " + name + ": " + t);
            }
        }
        return false;
    }

    private static Method findByName(Class<?> c, String name) {
        Method best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (!m.getName().equals(name)) continue;
                int mod = m.getModifiers();
                if (Modifier.isStatic(mod) || m.isBridge() || m.isSynthetic()) continue;
                int s = scoreCallback(m);
                if (s > bestScore) { bestScore = s; best = m; }
            }
            for (Class<?> i : k.getInterfaces()) {
                Method m = findInInterface(i, name);
                if (m != null) {
                    int s = scoreCallback(m) - 5; // prefer concrete override when available
                    if (s > bestScore) { bestScore = s; best = m; }
                }
            }
        }
        return best;
    }

    private static int scoreCallback(Method m) {
        Class<?>[] p = m.getParameterTypes();
        int s = Modifier.isPublic(m.getModifiers()) ? 20 : 0;
        if (m.getReturnType() == void.class) s += 10;
        if (p.length == 1) s += 8;
        else if (p.length == 2) s += 6;
        else if (p.length == 0) s += 5;
        else s -= p.length * 4;
        for (Class<?> t : p) {
            if (t == String.class || t == int.class || t == Integer.class || t.isEnum()) s += 2;
        }
        return s;
    }

    private static Method findInInterface(Class<?> i, String name) {
        Method best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Method m : i.getMethods()) {
            if (!m.getName().equals(name)) continue;
            if (Modifier.isStatic(m.getModifiers()) || m.isBridge() || m.isSynthetic()) continue;
            int s = scoreCallback(m);
            if (s > bestScore) { bestScore = s; best = m; }
        }
        return best;
    }

    private static Method findOne(Class<?> c, String name, Class<?> arg) {
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (m.getName().equals(name) && p.length == 1 && p[0].isAssignableFrom(arg)) { m.setAccessible(true); return m; }
            }
        }
        return null;
    }

    /** A harmless value of type [t]: codes = 3, text = "No fill", enums = their NO_FILL-like constant, interfaces = a proxy. */
    static Object build(Class<?> t, Object self, String hint, int depth) {
        if (t == int.class || t == Integer.class) return NO_FILL_CODE;
        if (t == long.class || t == Long.class) return 0L;
        if (t == boolean.class || t == Boolean.class) return Boolean.FALSE;
        if (t == short.class || t == Short.class) return (short) 0;
        if (t == byte.class || t == Byte.class) return (byte) 0;
        if (t == float.class || t == Float.class) return 0f;
        if (t == double.class || t == Double.class) return 0d;
        if (t == char.class || t == Character.class) return (char) 0;
        if (t == String.class || t == CharSequence.class) return hint != null ? hint : NO_FILL;
        if (self != null && t.isInstance(self)) return self;
        try {
            if (t.isEnum()) {
                Object[] cs = t.getEnumConstants();
                if (cs == null || cs.length == 0) return null;
                for (String want : new String[] { "NO_FILL", "NO_AD", "NO_ADS", "NO_FILL_ERROR", "NO_AD_AVAILABLE", "SKIPPED", "INTERNAL_ERROR" })
                    for (Object c : cs) if (((Enum<?>) c).name().equals(want)) return c;
                return cs[0];
            }
            if (t.isInterface()) {
                return Proxy.newProxyInstance(t.getClassLoader(), new Class<?>[] { t }, new InvocationHandler() {
                    @Override public Object invoke(Object p, Method m, Object[] a) {
                        String n = m.getName();
                        if (n.equals("equals")) return a != null && a.length == 1 && p == a[0];
                        if (n.equals("hashCode")) return System.identityHashCode(p);
                        if (n.equals("toString")) return NO_FILL;
                        Class<?> r = m.getReturnType();
                        if (r == void.class) return null;
                        if (r.isPrimitive() || r == String.class || r == CharSequence.class) return build(r, null, null, 9);
                        return null;
                    }
                });
            }
            if (depth > 2 || t.isArray() || Modifier.isAbstract(t.getModifiers()) || framework(t)) return null;
            Constructor<?>[] cs = t.getDeclaredConstructors();
            java.util.Arrays.sort(cs, new java.util.Comparator<Constructor<?>>() {
                @Override public int compare(Constructor<?> a, Constructor<?> b) { return score(b) - score(a); }
            });
            for (Constructor<?> c : cs) {
                try {
                    Class<?>[] p = c.getParameterTypes();
                    Object[] args = new Object[p.length];
                    // nested objects (cause, ResponseInfo …) stay null: no SDK code runs while the error is built
                    for (int i = 0; i < p.length; i++) args[i] = simple(p[i]) ? build(p[i], null, null, depth + 1) : null;
                    c.setAccessible(true);
                    return c.newInstance(args);
                } catch (Throwable ignored) { }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static boolean simple(Class<?> t) {
        return t.isPrimitive() || t == String.class || t == CharSequence.class || t.isEnum() || t.isInterface()
            || t == Integer.class || t == Long.class || t == Boolean.class;
    }

    /** Prefers (int, String, String, …) constructors — the shape of AdMob's LoadAdError / AdError and most SDK errors. */
    private static int score(Constructor<?> c) {
        Class<?>[] p = c.getParameterTypes();
        int s = 0;
        if (p.length > 0 && p[0] == int.class) s += 4;
        if (p.length > 1 && p[1] == String.class) s += 3;
        if (p.length > 2 && p[2] == String.class) s += 2;
        return s * 10 - p.length;
    }

    // =========================================================================================================
    // Ads: the app's own "wait for the ad" texts and dialogs (v1.7.8, research/19)
    // =========================================================================================================

    private static final String AD_WAIT_ASSET = "micloner/rt-adwait.txt";
    private static volatile int[] adWaitIds;
    private static final java.util.WeakHashMap<View, Boolean> hiddenByUs = new java.util.WeakHashMap<View, Boolean>();

    /** Resource ids of the app's ad-wait strings, written into the clone by the engine (assets/micloner/rt-adwait.txt). */
    private static int[] adWaitIds(android.content.Context c) {
        int[] ids = adWaitIds;
        if (ids != null) return ids;
        ArrayList<Integer> out = new ArrayList<Integer>();
        InputStream in = null;
        try {
            in = c.getAssets().open(AD_WAIT_ASSET);
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(in, "UTF-8"));
            for (String l; (l = r.readLine()) != null; ) {
                l = l.trim();
                if (l.startsWith("0x")) try { out.add((int) Long.parseLong(l.substring(2), 16)); } catch (NumberFormatException ignored) { }
            }
        } catch (Throwable t) { log("adwait ids: " + t); }
        finally { if (in != null) try { in.close(); } catch (Throwable ignored) { } }
        ids = new int[out.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = out.get(i);
        adWaitIds = ids;
        return ids;
    }

    private static String norm(CharSequence cs) { return cs == null ? "" : cs.toString().trim(); }

    private static volatile String adWaitCacheKey;
    private static volatile java.util.HashSet<String> adWaitTexts;

    /** [cs] is one of the app's ad-wait strings in the current language (cached per Configuration). */
    static boolean isAdWait(android.content.Context c, CharSequence cs) {
        if (c == null || cs == null) return false;
        String s = norm(cs);
        if (s.length() == 0) return false;
        try {
            android.content.res.Resources res = c.getResources();
            String key = res.getConfiguration().locale + "|" + res.getConfiguration().uiMode;
            java.util.HashSet<String> set = adWaitTexts;
            if (set == null || !key.equals(adWaitCacheKey)) {
                set = new java.util.HashSet<String>();
                for (int id : adWaitIds(c)) {
                    CharSequence v = null;
                    try { v = res.getText(id); } catch (Throwable ignored) { }
                    if (v != null) {
                        String nv = norm(v);
                        if (nv.length() > 0) set.add(nv);
                    }
                }
                adWaitCacheKey = key;
                adWaitTexts = set;
            }
            return set.contains(s);
        } catch (Throwable ignored) { }
        return false;
    }

    private static boolean isAdWaitId(android.content.Context c, int id) {
        if (c == null) return false;
        for (int x : adWaitIds(c)) if (x == id) return true;
        return false;
    }

    /** TextView.setText(CharSequence) in a method that loads an ad-wait string. */
    public static void adText(final android.widget.TextView tv, CharSequence cs) {
        if (tv == null) return;
        tv.setText(cs);
        try { applyAdWait(tv, isAdWait(tv.getContext(), cs)); } catch (Throwable t) { log("adText: " + t); }
    }

    /** TextView.setText(int) in a method that loads an ad-wait string. */
    public static void adTextRes(final android.widget.TextView tv, int resId) {
        if (tv == null) return;
        tv.setText(resId);
        try { applyAdWait(tv, isAdWaitId(tv.getContext(), resId) || isAdWait(tv.getContext(), tv.getText())); } catch (Throwable t) { log("adTextRes: " + t); }
    }

    /**
     * Ad-wait text: the view goes GONE, and its parent box too when nothing else in it is visible (MaxRay's
     * "Connecting… do not leave the screen … watching the ad" box). Re-checked once after the current frame, for apps that
     * make the box visible after setting the text. Any other text later on the same view makes that view visible again;
     * the box itself is left to the app, which sets it per state.
     */
    private static void applyAdWait(final android.widget.TextView tv, boolean adWait) {
        if (adWait) {
            hide(tv);
            hideEmptyParent(tv);
            final CharSequence now = tv.getText();
            tv.post(new Runnable() {
                @Override public void run() {
                    try {
                        if (tv.getText() != now) return;
                        hide(tv);
                        hideEmptyParent(tv);
                    } catch (Throwable ignored) { }
                }
            });
            log("ad-wait text hidden");
        } else {
            synchronized (hiddenByUs) {
                if (hiddenByUs.remove(tv) != null && tv.getVisibility() == View.GONE) tv.setVisibility(View.VISIBLE);
                // the box (parent) is left as the app sets it: apps show/hide it themselves around their own texts
                Object p = tv.getParent();
                if (p instanceof View) hiddenByUs.remove((View) p);
            }
        }
    }

    private static void hide(View v) {
        if (v.getVisibility() == View.GONE) return;
        synchronized (hiddenByUs) { hiddenByUs.put(v, Boolean.TRUE); }
        v.setVisibility(View.GONE);
    }

    private static void hideEmptyParent(View v) {
        Object p = v.getParent();
        if (!(p instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) p;
        if (g.getId() == android.R.id.content || !(g.getParent() instanceof ViewGroup)) return;   // never the screen itself
        for (int i = 0; i < g.getChildCount(); i++) {
            View k = g.getChildAt(i);
            if (k != v && k.getVisibility() == View.VISIBLE) return;
        }
        hide(g);
    }

    /** Dialog.show() in a method that loads an ad-wait string: not shown when its text is an ad-wait text. */
    public static void adDialogShow(android.app.Dialog d) {
        if (d == null) return;
        boolean skip = false;
        try {
            if (Build.VERSION.SDK_INT >= 21) d.create();
            Window w = d.getWindow();
            if (w != null) skip = containsAdWait(d.getContext(), w.getDecorView(), 0);
        } catch (Throwable t) { log("adDialogShow: " + t); }
        if (skip) { log("ad-wait dialog not shown"); return; }
        d.show();
    }

    /** AlertDialog.Builder.show() in a method that loads an ad-wait string. */
    public static android.app.AlertDialog adBuilderShow(android.app.AlertDialog.Builder b) {
        if (b == null) return null;
        android.app.AlertDialog d;
        try { d = b.create(); } catch (Throwable t) { return b.show(); }
        adDialogShow(d);
        return d;
    }

    private static boolean containsAdWait(android.content.Context c, View v, int depth) {
        if (v == null || depth > 12) return false;
        if (v instanceof android.widget.TextView && isAdWait(c, ((android.widget.TextView) v).getText())) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (containsAdWait(c, g.getChildAt(i), depth + 1)) return true;
        }
        return false;
    }

    // =========================================================================================================
    // Ads: network layer (only the hosts in AdHosts; every other host goes through untouched)
    // =========================================================================================================

    public static boolean isAdHost(String host) { return AdHosts.matches(host); }

    private static boolean isBlockedUrl(URL u) {
        if (u == null) return false;
        return AdHosts.matches(u.getHost()) || AdHosts.matchesUrl(u.toString());
    }

    public static InetAddress[] allByName(String host) throws UnknownHostException {
        if (AdHosts.matches(host)) { log("blocked " + host); throw new UnknownHostException(host); }
        return InetAddress.getAllByName(host);
    }

    public static InetAddress byName(String host) throws UnknownHostException {
        if (AdHosts.matches(host)) { log("blocked " + host); throw new UnknownHostException(host); }
        return InetAddress.getByName(host);
    }

    public static URLConnection open(URL u) throws IOException {
        if (isBlockedUrl(u)) { log("blocked " + u.getHost()); throw new UnknownHostException(u.getHost()); }
        return u.openConnection();
    }

    public static URLConnection open(URL u, java.net.Proxy p) throws IOException {
        if (isBlockedUrl(u)) { log("blocked " + u.getHost()); throw new UnknownHostException(u.getHost()); }
        return u.openConnection(p);
    }

    public static InputStream openStream(URL u) throws IOException {
        if (isBlockedUrl(u)) { log("blocked " + u.getHost()); throw new UnknownHostException(u.getHost()); }
        return u.openStream();
    }

    public static void loadUrl(WebView w, String url) {
        if (url != null && AdHosts.matchesUrl(url)) { log("blocked web " + url); return; }
        w.loadUrl(url);
    }

    public static void loadUrl(WebView w, String url, Map<String, String> headers) {
        if (url != null && AdHosts.matchesUrl(url)) { log("blocked web " + url); return; }
        w.loadUrl(url, headers);
    }

    public static void loadDataWithBaseURL(WebView w, String baseUrl, String data, String mimeType, String encoding, String historyUrl) {
        if (baseUrl != null && AdHosts.matchesUrl(baseUrl)) { log("blocked web base " + baseUrl); return; }
        w.loadDataWithBaseURL(baseUrl, data, mimeType, encoding, historyUrl);
    }

    // =========================================================================================================
    // Screenshots: FLAG_SECURE and friends
    // =========================================================================================================

    public static int unsecure(int flags) { return flags & ~FLAG_SECURE; }

    public static void setFlags(Window w, int flags, int mask) { w.setFlags(flags & ~FLAG_SECURE, mask); }

    public static void addFlags(Window w, int flags) {
        int f = flags & ~FLAG_SECURE;
        if (f != 0 || flags == 0) w.addFlags(f);
    }

    public static void setAttributes(Window w, WindowManager.LayoutParams lp) {
        if (lp != null) lp.flags &= ~FLAG_SECURE;
        w.setAttributes(lp);
    }

    public static void addView(ViewManager wm, View v, ViewGroup.LayoutParams lp) {
        if (lp instanceof WindowManager.LayoutParams) ((WindowManager.LayoutParams) lp).flags &= ~FLAG_SECURE;
        wm.addView(v, lp);
    }

    public static void updateViewLayout(ViewManager wm, View v, ViewGroup.LayoutParams lp) {
        if (lp instanceof WindowManager.LayoutParams) ((WindowManager.LayoutParams) lp).flags &= ~FLAG_SECURE;
        wm.updateViewLayout(v, lp);
    }

    public static void setSecure(SurfaceView v, boolean secure) { v.setSecure(false); }

    public static void recents(Activity a, boolean enabled) { if (Build.VERSION.SDK_INT >= 33) a.setRecentsScreenshotEnabled(true); }

    public static void contentSensitivity(View v, int mode) {
        if (Build.VERSION.SDK_INT >= 35) v.setContentSensitivity(View.CONTENT_SENSITIVITY_NOT_SENSITIVE);
    }

    /** Activity.(un)registerScreenCaptureCallback (Android 14 screenshot detection): not registered. */
    public static void noCapture(Object activity, Object executor, Object callback) { }

    public static void noCapture(Object activity, Object callback) { }

    /** WindowManager.addScreenRecordingCallback (Android 15): not registered; reports "not being recorded" (0). */
    public static int noRecording(Object wm, Object executor, Object callback) { return 0; }

    public static void noRecording(Object wm, Object callback) { }

    // =========================================================================================================
    // v2.6.2 runtime config (micloner/rt.properties — standalone, zero dependency on StubConfig)
    // =========================================================================================================

    public static final String RT_PROPS_PATH = "micloner/rt.properties";
    public static final String RT_OVERLAY_PATH = "no_backup/micloner/rt_overlay.properties";
    public static final String[] RT_OVERLAY_KEYS = {
        "id.android", "hide.devOptions", "hide.mockLocation", "net.userAgent",
        "loc.lat", "loc.lng", "installer.pkg",
        "bat.level", "bat.charging", "bat.temp",
        "op.mcc", "op.mnc", "op.name", "op.country",
        "time.offsetMs", "time.freeze",
    };
    public static volatile String dataDir;
    public static volatile String apkPath;
    private static volatile Properties rtProps;
    private static volatile String cachedSelfPkg;

    private static void ensurePathsFromActivityThread() {
        if (dataDir != null) return;
        try {
            Class<?> atClass = Class.forName("android.app.ActivityThread");
            Object at = atClass.getDeclaredMethod("currentActivityThread").invoke(null);
            if (at == null) return;
            Field fBound = atClass.getDeclaredField("mBoundApplication");
            fBound.setAccessible(true);
            Object bound = fBound.get(at);
            if (bound == null) return;
            Field fInfo = bound.getClass().getDeclaredField("appInfo");
            fInfo.setAccessible(true);
            android.content.pm.ApplicationInfo ai = (android.content.pm.ApplicationInfo) fInfo.get(bound);
            if (ai != null) {
                if (dataDir == null && ai.dataDir != null) dataDir = ai.dataDir;
                if (apkPath == null && ai.sourceDir != null) apkPath = ai.sourceDir;
                if (cachedSelfPkg == null && ai.packageName != null) cachedSelfPkg = ai.packageName;
            }
        } catch (Throwable ignored) { }
    }

    private static void applyOverlay(Properties p) {
        ensurePathsFromActivityThread();
        String dir = dataDir;
        if (dir == null || dir.length() == 0) return;
        try {
            File f = new File(dir, RT_OVERLAY_PATH);
            if (!f.isFile()) return;
            String apk = apkPath;
            if (apk != null) {
                long built = new File(apk).lastModified();
                if (built > 0 && f.lastModified() < built) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                    return;
                }
            }
            Properties o = new Properties();
            InputStream in = new FileInputStream(f);
            try { o.load(in); } finally { in.close(); }
            if (!"1".equals(o.getProperty("overlay"))) return;
            for (String k : RT_OVERLAY_KEYS) {
                String v = o.getProperty(k);
                if (v != null) {
                    if (v.length() == 0) p.remove(k); else p.setProperty(k, v);
                }
            }
        } catch (Throwable t) {
            log("rt_overlay: " + t);
        }
    }

    private static Properties props() {
        Properties p = rtProps;
        if (p != null) return p;
        synchronized (CloneRt.class) {
            p = rtProps;
            if (p != null) return p;
            p = new Properties();
            InputStream in = null;
            try {
                ClassLoader cl = CloneRt.class.getClassLoader();
                if (cl != null) in = cl.getResourceAsStream(RT_PROPS_PATH);
                if (in != null) p.load(in);
            } catch (Throwable t) {
                log("rt.properties: " + t);
            } finally {
                if (in != null) try { in.close(); } catch (Throwable ignored) { }
            }
            applyOverlay(p);
            rtProps = p;
            return p;
        }
    }

    public static void reloadProps() {
        synchronized (CloneRt.class) {
            rtProps = null;
            cachedFakeLoc = null;
            fakeLocLoaded = false;
            timeConfigLoaded = false;
        }
    }

    private static String selfPackage() {
        String s = cachedSelfPkg;
        if (s != null && s.length() > 0) return s;
        String prop = props().getProperty("self.pkg", "").trim();
        if (prop.length() > 0) { cachedSelfPkg = prop; return prop; }
        ensurePathsFromActivityThread();
        s = cachedSelfPkg;
        if (s != null && s.length() > 0) return s;
        try {
            Class<?> atClass = Class.forName("android.app.ActivityThread");
            Object name = atClass.getDeclaredMethod("currentPackageName").invoke(null);
            if (name instanceof String && ((String) name).length() > 0) {
                cachedSelfPkg = (String) name;
                return cachedSelfPkg;
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static String spoofedAndroidId() {
        String v = props().getProperty("id.android", "").trim();
        return v.length() > 0 ? v : null;
    }

    private static boolean hideDevOptions() { return "1".equals(props().getProperty("hide.devOptions")); }

    private static boolean hideMockSetting() { return "1".equals(props().getProperty("hide.mockLocation")); }

    private static String customUserAgent() {
        String v = props().getProperty("net.userAgent", "").trim();
        return v.length() > 0 ? v : null;
    }

    private static boolean isDevOptionKey(String name) {
        return "adb_enabled".equals(name)
            || "development_settings_enabled".equals(name)
            || "adb_wifi_enabled".equals(name);
    }

    private static boolean isMockLocationKey(String name) {
        return "mock_location".equals(name);
    }

    private static boolean shouldZeroSetting(String name) {
        if (name == null) return false;
        return (hideDevOptions() && isDevOptionKey(name))
            || (hideMockSetting() && isMockLocationKey(name));
    }

    // =========================================================================================================
    // #1 Private in-process clipboard (copy/paste inside the clone works; host clipboard is never read/written)
    // =========================================================================================================

    private static ClipData sLocalClip;
    private static final ArrayList<ClipboardManager.OnPrimaryClipChangedListener> sClipListeners =
        new ArrayList<ClipboardManager.OnPrimaryClipChangedListener>();

    private static void notifyLocalClipChanged() {
        final Object[] ls;
        synchronized (sClipListeners) { ls = sClipListeners.toArray(); }
        if (ls.length == 0) return;
        Runnable r = new Runnable() {
            @Override public void run() {
                for (Object l : ls) {
                    try { ((ClipboardManager.OnPrimaryClipChangedListener) l).onPrimaryClipChanged(); }
                    catch (Throwable ignored) { }
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) r.run(); else post(r);
    }

    public static void clipSetPrimary(ClipboardManager cm, ClipData clip) {
        synchronized (CloneRt.class) { sLocalClip = clip; }
        notifyLocalClipChanged();
    }

    public static void clipSetText(ClipboardManager cm, CharSequence text) {
        ClipData c = text == null ? null : ClipData.newPlainText("", text);
        clipSetPrimary(cm, c);
    }

    public static ClipData clipGetPrimary(ClipboardManager cm) {
        synchronized (CloneRt.class) { return sLocalClip; }
    }

    public static ClipDescription clipGetDescription(ClipboardManager cm) {
        ClipData c;
        synchronized (CloneRt.class) { c = sLocalClip; }
        return c != null ? c.getDescription() : null;
    }

    public static boolean clipHasPrimary(ClipboardManager cm) {
        synchronized (CloneRt.class) { return sLocalClip != null; }
    }

    public static CharSequence clipGetText(ClipboardManager cm) {
        ClipData c;
        synchronized (CloneRt.class) { c = sLocalClip; }
        if (c == null || c.getItemCount() <= 0) return null;
        return c.getItemAt(0).getText();
    }

    public static void clipClearPrimary(ClipboardManager cm) {
        synchronized (CloneRt.class) { sLocalClip = null; }
        notifyLocalClipChanged();
    }

    public static void clipAddListener(ClipboardManager cm, ClipboardManager.OnPrimaryClipChangedListener l) {
        if (l == null) return;
        synchronized (sClipListeners) { if (!sClipListeners.contains(l)) sClipListeners.add(l); }
    }

    public static void clipRemoveListener(ClipboardManager cm, ClipboardManager.OnPrimaryClipChangedListener l) {
        if (l == null) return;
        synchronized (sClipListeners) { sClipListeners.remove(l); }
    }

    // =========================================================================================================
    // #2 Unique Android ID / #10 Hide Dev Options & ADB / #13 Hide mock_location (Settings.Secure & Global)
    // =========================================================================================================

    public static String secureGetString(ContentResolver cr, String name) {
        if ("android_id".equals(name)) {
            String fake = spoofedAndroidId();
            if (fake != null) return fake;
        }
        if (shouldZeroSetting(name)) return "0";
        return Settings.Secure.getString(cr, name);
    }

    public static int secureGetInt(ContentResolver cr, String name, int def) {
        if (shouldZeroSetting(name)) return 0;
        return Settings.Secure.getInt(cr, name, def);
    }

    public static int secureGetInt(ContentResolver cr, String name) throws Settings.SettingNotFoundException {
        if (shouldZeroSetting(name)) return 0;
        return Settings.Secure.getInt(cr, name);
    }

    public static long secureGetLong(ContentResolver cr, String name, long def) {
        if (shouldZeroSetting(name)) return 0L;
        return Settings.Secure.getLong(cr, name, def);
    }

    public static long secureGetLong(ContentResolver cr, String name) throws Settings.SettingNotFoundException {
        if (shouldZeroSetting(name)) return 0L;
        return Settings.Secure.getLong(cr, name);
    }

    public static float secureGetFloat(ContentResolver cr, String name, float def) {
        if (shouldZeroSetting(name)) return 0f;
        return Settings.Secure.getFloat(cr, name, def);
    }

    public static float secureGetFloat(ContentResolver cr, String name) throws Settings.SettingNotFoundException {
        if (shouldZeroSetting(name)) return 0f;
        return Settings.Secure.getFloat(cr, name);
    }

    public static String globalGetString(ContentResolver cr, String name) {
        if (shouldZeroSetting(name)) return "0";
        return Settings.Global.getString(cr, name);
    }

    public static int globalGetInt(ContentResolver cr, String name, int def) {
        if (shouldZeroSetting(name)) return 0;
        return Settings.Global.getInt(cr, name, def);
    }

    public static int globalGetInt(ContentResolver cr, String name) throws Settings.SettingNotFoundException {
        if (shouldZeroSetting(name)) return 0;
        return Settings.Global.getInt(cr, name);
    }

    public static long globalGetLong(ContentResolver cr, String name, long def) {
        if (shouldZeroSetting(name)) return 0L;
        return Settings.Global.getLong(cr, name, def);
    }

    public static long globalGetLong(ContentResolver cr, String name) throws Settings.SettingNotFoundException {
        if (shouldZeroSetting(name)) return 0L;
        return Settings.Global.getLong(cr, name);
    }

    public static float globalGetFloat(ContentResolver cr, String name, float def) {
        if (shouldZeroSetting(name)) return 0f;
        return Settings.Global.getFloat(cr, name, def);
    }

    public static float globalGetFloat(ContentResolver cr, String name) throws Settings.SettingNotFoundException {
        if (shouldZeroSetting(name)) return 0f;
        return Settings.Global.getFloat(cr, name);
    }

    // =========================================================================================================
    // #12 Hide VPN status (client-side Java checks only; servers still see VPN IP)
    // =========================================================================================================

    public static boolean ncHasTransport(NetworkCapabilities nc, int transport) {
        if (transport == NetworkCapabilities.TRANSPORT_VPN) return false;
        return nc != null && nc.hasTransport(transport);
    }

    public static boolean ncHasCapability(NetworkCapabilities nc, int capability) {
        if (capability == NetworkCapabilities.NET_CAPABILITY_NOT_VPN) return true;
        return nc != null && nc.hasCapability(capability);
    }

    @SuppressWarnings("deprecation")
    public static NetworkInfo cmGetNetworkInfo(ConnectivityManager cm, int networkType) {
        if (networkType == ConnectivityManager.TYPE_VPN) return null;
        return cm != null ? cm.getNetworkInfo(networkType) : null;
    }

    // =========================================================================================================
    // #13 Hide mock location signals
    // =========================================================================================================

    public static boolean locIsFromMockProvider(Location loc) { return false; }

    public static boolean locIsMock(Location loc) { return false; }

    // =========================================================================================================
    // #17 Disable vibration (no Shizuku / no root)
    // =========================================================================================================

    public static boolean vibHas(Vibrator v) { return false; }

    public static void vibNoop(Vibrator v, long ms) { }

    public static void vibNoop(Vibrator v, long[] pattern, int repeat) { }

    public static void vibNoop(Vibrator v, long ms, Object attrs) { }

    public static void vibNoop(Vibrator v, long[] pattern, int repeat, Object attrs) { }

    public static void vibNoop(Vibrator v, Object effect) { }

    public static void vibNoop(Vibrator v, Object effect, Object attrs) { }

    public static boolean hapticNoop(View v, int feedbackConstant) { return false; }

    public static boolean hapticNoop(View v, int feedbackConstant, int flags) { return false; }

    // =========================================================================================================
    // #25 Block WakeLocks (battery saver)
    // =========================================================================================================

    public static void wlAcquire(PowerManager.WakeLock wl) { }

    public static void wlAcquire(PowerManager.WakeLock wl, long timeout) { }

    public static void wlRelease(PowerManager.WakeLock wl) { }

    public static void wlRelease(PowerManager.WakeLock wl, int flags) { }

    public static boolean wlIsHeld(PowerManager.WakeLock wl) { return false; }

    // =========================================================================================================
    // #32 WebView User-Agent override (reuses net.userAgent from micloner/rt.properties)
    // =========================================================================================================

    public static void webSetUserAgent(WebSettings ws, String ua) {
        if (ws == null) return;
        String custom = customUserAgent();
        ws.setUserAgentString(custom != null ? custom : ua);
    }

    public static String webGetUserAgent(WebSettings ws) {
        String custom = customUserAgent();
        if (custom != null) return custom;
        return ws != null ? ws.getUserAgentString() : "";
    }

    public static String webGetDefaultUserAgent(Context c) {
        String custom = customUserAgent();
        if (custom != null) return custom;
        return WebSettings.getDefaultUserAgent(c);
    }

    // =========================================================================================================
    // Fake location (Java Location & LocationManager.getLastKnownLocation; reads loc.lat / loc.lng from rt.properties)
    // =========================================================================================================

    private static volatile double[] cachedFakeLoc;
    private static volatile boolean fakeLocLoaded;

    private static double[] fakeCoords() {
        if (fakeLocLoaded) return cachedFakeLoc;
        synchronized (CloneRt.class) {
            if (fakeLocLoaded) return cachedFakeLoc;
            double[] out = null;
            try {
                String sLat = props().getProperty("loc.lat", "").trim();
                String sLng = props().getProperty("loc.lng", "").trim();
                if (sLat.length() > 0 && sLng.length() > 0) {
                    double la = Double.parseDouble(sLat);
                    double ln = Double.parseDouble(sLng);
                    if (!Double.isNaN(la) && !Double.isInfinite(la) && la >= -90.0 && la <= 90.0
                        && !Double.isNaN(ln) && !Double.isInfinite(ln) && ln >= -180.0 && ln <= 180.0) {
                        out = new double[] { la, ln };
                    }
                }
            } catch (Throwable t) {
                log("fakeCoords: " + t);
            }
            cachedFakeLoc = out;
            fakeLocLoaded = true;
            return out;
        }
    }

    public static double locGetLatitude(Location loc) {
        double[] c = fakeCoords();
        if (c != null) return c[0];
        return loc != null ? loc.getLatitude() : 0.0;
    }

    public static double locGetLongitude(Location loc) {
        double[] c = fakeCoords();
        if (c != null) return c[1];
        return loc != null ? loc.getLongitude() : 0.0;
    }

    public static Location lmGetLastKnownLocation(LocationManager lm, String provider) {
        double[] c = fakeCoords();
        if (c != null) {
            String p = (provider != null && provider.length() > 0) ? provider : LocationManager.GPS_PROVIDER;
            Location fake = new Location(p);
            fake.setLatitude(c[0]);
            fake.setLongitude(c[1]);
            fake.setAccuracy(5.0f);
            fake.setAltitude(0.0);
            fake.setSpeed(0.0f);
            fake.setTime(System.currentTimeMillis());
            if (Build.VERSION.SDK_INT >= 17) {
                try { fake.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos()); } catch (Throwable ignored) { }
            }
            return fake;
        }
        return lm != null ? lm.getLastKnownLocation(provider) : null;
    }

    // =========================================================================================================
    // v2.8.0 #1 Installer Source Spoof (default: com.android.vending)
    // =========================================================================================================

    private static String installerPkg() {
        String v = props().getProperty("installer.pkg", "").trim();
        return v.length() > 0 ? v : null;
    }

    @SuppressWarnings("deprecation")
    public static String pmGetInstallerPackageName(PackageManager pm, String pkg) {
        String fake = installerPkg();
        String self = selfPackage();
        if (fake != null && (pkg == null || (self != null && self.equals(pkg)))) return fake;
        return pm != null ? pm.getInstallerPackageName(pkg) : null;
    }

    public static InstallSourceInfo pmGetInstallSourceInfo(PackageManager pm, String pkg) throws PackageManager.NameNotFoundException {
        if (Build.VERSION.SDK_INT >= 30) {
            String fake = installerPkg();
            String self = selfPackage();
            if (fake != null && (pkg == null || (self != null && self.equals(pkg)))) {
                try {
                    for (Constructor<?> c : InstallSourceInfo.class.getDeclaredConstructors()) {
                        Class<?>[] pt = c.getParameterTypes();
                        if (pt.length == 4 && pt[0] == String.class && pt[2] == String.class && pt[3] == String.class) {
                            c.setAccessible(true);
                            return (InstallSourceInfo) c.newInstance(fake, null, fake, fake);
                        }
                        if (pt.length == 5 && pt[0] == String.class && pt[2] == String.class && pt[3] == String.class && pt[4] == int.class) {
                            c.setAccessible(true);
                            return (InstallSourceInfo) c.newInstance(fake, null, fake, fake, Integer.valueOf(2));
                        }
                    }
                } catch (Throwable t) {
                    log("installSourceInfo: " + t);
                }
            }
        }
        return pm.getInstallSourceInfo(pkg);
    }

    // =========================================================================================================
    // v2.8.0 #2 Hide Accessibility Services
    // =========================================================================================================

    public static boolean accIsEnabled(AccessibilityManager am) { return false; }

    public static boolean accIsTouchExplorationEnabled(AccessibilityManager am) { return false; }

    public static List<android.accessibilityservice.AccessibilityServiceInfo> accGetEnabledList(AccessibilityManager am, int feedbackTypeFlags) {
        return Collections.emptyList();
    }

    @SuppressWarnings("deprecation")
    public static List<android.accessibilityservice.AccessibilityServiceInfo> accGetInstalledList(AccessibilityManager am) {
        return Collections.emptyList();
    }

    // =========================================================================================================
    // v2.8.0 #3 Fake Battery (level, charging, temperature)
    // =========================================================================================================

    private static int fakeBatLevel() {
        try {
            String v = props().getProperty("bat.level", "").trim();
            if (v.length() > 0) return Math.max(0, Math.min(100, Integer.parseInt(v)));
        } catch (Throwable ignored) { }
        return -1;
    }

    private static Boolean fakeBatCharging() {
        String v = props().getProperty("bat.charging", "").trim();
        if ("1".equals(v)) return Boolean.TRUE;
        if ("0".equals(v)) return Boolean.FALSE;
        return null;
    }

    private static int fakeBatTempTenths() {
        try {
            String v = props().getProperty("bat.temp", "").trim();
            if (v.length() > 0) return Integer.parseInt(v) * 10;
        } catch (Throwable ignored) { }
        return Integer.MIN_VALUE;
    }

    public static int batGetIntProperty(BatteryManager bm, int id) {
        if (id == BatteryManager.BATTERY_PROPERTY_CAPACITY) {
            int lv = fakeBatLevel();
            if (lv >= 0) return lv;
        } else if (id == BatteryManager.BATTERY_PROPERTY_STATUS && Build.VERSION.SDK_INT >= 26) {
            Boolean ch = fakeBatCharging();
            if (ch != null) return ch.booleanValue() ? BatteryManager.BATTERY_STATUS_CHARGING : BatteryManager.BATTERY_STATUS_DISCHARGING;
        }
        return bm != null ? bm.getIntProperty(id) : Integer.MIN_VALUE;
    }

    public static boolean batIsCharging(BatteryManager bm) {
        Boolean ch = fakeBatCharging();
        if (ch != null) return ch.booleanValue();
        return bm != null && Build.VERSION.SDK_INT >= 23 && bm.isCharging();
    }

    public static int intentGetIntExtra(Intent it, String name, int def) {
        if (it == null) return def;
        if ("level".equals(name) || "scale".equals(name) || "status".equals(name) || "plugged".equals(name) || "temperature".equals(name)) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(it.getAction())) {
                if ("level".equals(name)) {
                    int lv = fakeBatLevel();
                    if (lv >= 0) return lv;
                } else if ("scale".equals(name)) {
                    if (fakeBatLevel() >= 0) return 100;
                } else if ("status".equals(name)) {
                    Boolean ch = fakeBatCharging();
                    if (ch != null) return ch.booleanValue() ? BatteryManager.BATTERY_STATUS_CHARGING : BatteryManager.BATTERY_STATUS_DISCHARGING;
                } else if ("plugged".equals(name)) {
                    Boolean ch = fakeBatCharging();
                    if (ch != null) return ch.booleanValue() ? BatteryManager.BATTERY_PLUGGED_USB : 0;
                } else if ("temperature".equals(name)) {
                    int t = fakeBatTempTenths();
                    if (t != Integer.MIN_VALUE) return t;
                }
            }
        }
        return it.getIntExtra(name, def);
    }

    // =========================================================================================================
    // v2.8.0 #4 Fake Operator / SIM (MCC, MNC, carrier name, country ISO)
    // =========================================================================================================

    private static String opMccMnc() {
        String mcc = props().getProperty("op.mcc", "").trim();
        String mnc = props().getProperty("op.mnc", "").trim();
        String combined = mcc + mnc;
        return combined.length() >= 5 ? combined : null;
    }

    private static String opName() {
        String v = props().getProperty("op.name", "").trim();
        return v.length() > 0 ? v : null;
    }

    private static String opCountry() {
        String v = props().getProperty("op.country", "").trim().toLowerCase(Locale.US);
        return v.length() == 2 ? v : null;
    }

    public static String telGetSimOperator(TelephonyManager tm) {
        String v = opMccMnc();
        if (v != null) return v;
        return tm != null ? tm.getSimOperator() : "";
    }

    public static String telGetNetworkOperator(TelephonyManager tm) {
        String v = opMccMnc();
        if (v != null) return v;
        return tm != null ? tm.getNetworkOperator() : "";
    }

    public static String telGetSimOperatorName(TelephonyManager tm) {
        String v = opName();
        if (v != null) return v;
        return tm != null ? tm.getSimOperatorName() : "";
    }

    public static String telGetNetworkOperatorName(TelephonyManager tm) {
        String v = opName();
        if (v != null) return v;
        return tm != null ? tm.getNetworkOperatorName() : "";
    }

    public static String telGetSimCountryIso(TelephonyManager tm) {
        String v = opCountry();
        if (v != null) return v;
        return tm != null ? tm.getSimCountryIso() : "";
    }

    public static String telGetNetworkCountryIso(TelephonyManager tm) {
        String v = opCountry();
        if (v != null) return v;
        return tm != null ? tm.getNetworkCountryIso() : "";
    }

    public static int telGetSimState(TelephonyManager tm) {
        if (opMccMnc() != null || opName() != null || opCountry() != null) return TelephonyManager.SIM_STATE_READY;
        return tm != null ? tm.getSimState() : TelephonyManager.SIM_STATE_UNKNOWN;
    }

    // =========================================================================================================
    // v2.8.0 #5 Hide Wi-Fi Info (SSID / BSSID / MAC / scan results)
    // =========================================================================================================

    public static String wifiGetSSID(WifiInfo wi) { return "<unknown ssid>"; }

    public static String wifiGetBSSID(WifiInfo wi) { return "02:00:00:00:00:00"; }

    public static String wifiGetMacAddress(WifiInfo wi) { return "02:00:00:00:00:00"; }

    public static int wifiGetNetworkId(WifiInfo wi) { return -1; }

    public static List<ScanResult> wifiGetScanResults(WifiManager wm) { return Collections.emptyList(); }

    @SuppressWarnings("deprecation")
    public static List<WifiConfiguration> wifiGetConfiguredNetworks(WifiManager wm) { return Collections.emptyList(); }

    // =========================================================================================================
    // v2.8.0 #7 Fake / Freeze Date & Time (Java System.currentTimeMillis & Calendar.getInstance)
    // =========================================================================================================

    private static volatile boolean timeConfigLoaded;
    private static volatile long timeOffsetMs;
    private static volatile boolean timeFreeze;
    private static volatile long frozenAtMs;

    private static void ensureTimeConfig() {
        if (timeConfigLoaded) return;
        synchronized (CloneRt.class) {
            if (timeConfigLoaded) return;
            long off = 0L;
            boolean frz = false;
            try {
                String sOff = props().getProperty("time.offsetMs", "").trim();
                if (sOff.length() > 0) off = Long.parseLong(sOff);
                frz = "1".equals(props().getProperty("time.freeze"));
            } catch (Throwable ignored) { }
            timeOffsetMs = off;
            timeFreeze = frz;
            frozenAtMs = System.currentTimeMillis() + off;
            timeConfigLoaded = true;
        }
    }

    public static long timeNow() {
        ensureTimeConfig();
        return timeFreeze ? frozenAtMs : (System.currentTimeMillis() + timeOffsetMs);
    }

    public static Calendar calNow() {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(timeNow());
        return c;
    }

    public static Calendar calNow(TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(timeNow());
        return c;
    }

    public static Calendar calNow(Locale locale) {
        Calendar c = Calendar.getInstance(locale);
        c.setTimeInMillis(timeNow());
        return c;
    }

    public static Calendar calNow(TimeZone tz, Locale locale) {
        Calendar c = Calendar.getInstance(tz, locale);
        c.setTimeInMillis(timeNow());
        return c;
    }

    // =========================================================================================================
    // v2.8.0 #8 Disable Logcat (Java/Kotlin android.util.Log only)
    // =========================================================================================================

    public static int logZero(String tag, String msg) { return 0; }

    public static int logZero(String tag, String msg, Throwable tr) { return 0; }

    public static int logZero(String tag, Throwable tr) { return 0; }

    public static int logPrintlnZero(int priority, String tag, String msg) { return 0; }

    public static boolean logIsLoggable(String tag, int level) { return false; }

    // =========================================================================================================
    // v2.8.0 #9 Hide Proxy System Properties
    // =========================================================================================================

    private static boolean isProxyProp(String key) {
        if (key == null) return false;
        return "http.proxyHost".equals(key)
            || "http.proxyPort".equals(key)
            || "https.proxyHost".equals(key)
            || "https.proxyPort".equals(key)
            || "socksProxyHost".equals(key)
            || "socksProxyPort".equals(key)
            || "http.nonProxyHosts".equals(key);
    }

    public static String sysGetProperty(String key) {
        if (isProxyProp(key)) return null;
        return System.getProperty(key);
    }

    public static String sysGetProperty(String key, String def) {
        if (isProxyProp(key)) return def;
        return System.getProperty(key, def);
    }

    // =========================================================================================================
    // v2.8.0 #10 Disable Sentry Telemetry
    // =========================================================================================================

    public static void sentryNoop() { }

    public static void sentryNoop(Object a) { }

    public static void sentryNoop(Object a, Object b) { }

    public static void sentryNoop(Object a, boolean b) { }

    public static void sentryNoop(Object a, Object b, Object c) { }

    public static boolean sentryIsEnabled() { return false; }

    // =========================================================================================================
    // v2.8.0 #15 Disable Audio Focus (Java AudioManager only)
    // =========================================================================================================

    @SuppressWarnings("deprecation")
    public static int amRequestFocus(AudioManager am, AudioManager.OnAudioFocusChangeListener l, int streamType, int durationHint) {
        return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    public static int amRequestFocus(AudioManager am, AudioFocusRequest req) {
        return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    @SuppressWarnings("deprecation")
    public static int amAbandonFocus(AudioManager am, AudioManager.OnAudioFocusChangeListener l) {
        return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    public static int amAbandonFocusRequest(AudioManager am, AudioFocusRequest req) {
        return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    // =========================================================================================================
    // v2.8.0 #24 Disable WebView JavaScript
    // =========================================================================================================

    public static void webSetJsEnabled(WebSettings ws, boolean enabled) {
        if (ws != null) ws.setJavaScriptEnabled(false);
    }

    // =========================================================================================================
    // v2.8.0 #25 Block Play Store Redirects / Store Update Intents
    // =========================================================================================================

    private static boolean isPlayStoreIntent(Intent i) {
        if (i == null) return false;
        String action = i.getAction();
        if (action != null && !Intent.ACTION_VIEW.equals(action)) return false;
        Uri data = i.getData();
        if (data != null) {
            String scheme = data.getScheme();
            if ("market".equalsIgnoreCase(scheme)) return true;
            String host = data.getHost();
            String path = data.getPath();
            if (host != null) {
                String h = host.toLowerCase(Locale.US);
                if (("play.google.com".equals(h) || "market.android.com".equals(h))
                    && (path == null || path.startsWith("/store/apps") || path.startsWith("/details"))) {
                    return true;
                }
            }
        }
        String pkg = i.getPackage();
        if ("com.android.vending".equals(pkg) && Intent.ACTION_VIEW.equals(action)) return true;
        return false;
    }

    public static void actStartActivity(Activity a, Intent intent) {
        if (isPlayStoreIntent(intent)) { log("blocked Play Store intent: " + intent.getData()); return; }
        if (a != null) a.startActivity(intent);
    }

    public static void actStartActivity(Activity a, Intent intent, Bundle opts) {
        if (isPlayStoreIntent(intent)) { log("blocked Play Store intent: " + intent.getData()); return; }
        if (a != null) a.startActivity(intent, opts);
    }

    public static void actStartActivityForResult(Activity a, Intent intent, int reqCode) {
        if (isPlayStoreIntent(intent)) { log("blocked Play Store intent: " + intent.getData()); return; }
        if (a != null) a.startActivityForResult(intent, reqCode);
    }

    public static void actStartActivityForResult(Activity a, Intent intent, int reqCode, Bundle opts) {
        if (isPlayStoreIntent(intent)) { log("blocked Play Store intent: " + intent.getData()); return; }
        if (a != null) a.startActivityForResult(intent, reqCode, opts);
    }

    public static void ctxStartActivity(Context c, Intent intent) {
        if (isPlayStoreIntent(intent)) { log("blocked Play Store intent: " + intent.getData()); return; }
        if (c != null) c.startActivity(intent);
    }

    public static void ctxStartActivity(Context c, Intent intent, Bundle opts) {
        if (isPlayStoreIntent(intent)) { log("blocked Play Store intent: " + intent.getData()); return; }
        if (c != null) c.startActivity(intent, opts);
    }
}
