package com.milad.micloner.stub;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.Process;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.Map;

/**
 * v1.3 device profile (research/07 B.2/B.5): sets {@code android.os.Build} brand/model/fingerprint fields from
 * {@code assets/micloner/identity.json} for Java readers, before the app's Application is created, and sets
 * {@code http.agent}. Never runs on Android 8.x (no factory), on Android 17+ when the clone targets API 37+
 * (static final fields are locked there), in isolated / app-zygote / data-helper processes, or in Google
 * Play services processes. Every step is wrapped: it can never crash the clone.
 *
 * VERSION.* and Build.ID stay real; the fingerprint is rebuilt with the real release + build id.
 */
public final class IdentityApplier {
    public static final String PATH = "assets/micloner/identity.json";
    private static volatile boolean done;
    /** What happened (for logcat / the ID probe). */
    public static volatile String status = "not run";

    private IdentityApplier() { }

    public static void apply(ClassLoader cl, ApplicationInfo ai) {
        if (done) return;
        done = true;
        try {
            if (Build.VERSION.SDK_INT < 28) { status = "skipped: Android < 9"; return; }
            int target = ai != null ? ai.targetSdkVersion : 0;
            if (Build.VERSION.SDK_INT >= 37 && target >= 37) { status = "skipped: Android 17+ with targetSdk " + target; return; }
            if (StubFactory.isIsolated()) { status = "skipped: isolated process"; return; }
            String proc = Application.getProcessName();
            if (proc != null && (proc.endsWith(":micloner_data") || proc.startsWith("com.google.android.gms") || proc.startsWith("com.android.vending"))) {
                status = "skipped: process " + proc; return;
            }
            String json = read(cl);
            if (json == null) { status = "no profile"; return; }
            Map<String, Object> root = Json.obj(Json.parse(json));
            Map<String, Object> b = Json.obj(root.get("build"));
            String release = Build.VERSION.RELEASE;
            String id = Build.ID;
            int n = 0;
            n += set("MANUFACTURER", Json.str(b, "MANUFACTURER"));
            n += set("BRAND", Json.str(b, "BRAND"));
            n += set("MODEL", Json.str(b, "MODEL"));
            n += set("DEVICE", Json.str(b, "DEVICE"));
            n += set("PRODUCT", Json.str(b, "PRODUCT"));
            n += set("BOARD", Json.str(b, "BOARD"));
            n += set("HARDWARE", Json.str(b, "HARDWARE"));
            n += set("SERIAL", Json.str(root, "serial"));
            String brand = Json.str(b, "BRAND"), product = Json.str(b, "PRODUCT"), device = Json.str(b, "DEVICE"), inc = Json.str(b, "INCREMENTAL");
            if (brand != null && product != null && device != null && inc != null) {
                n += set("FINGERPRINT", brand + "/" + product + "/" + device + ":" + release + "/" + id + "/" + inc + ":user/release-keys");
            }
            try {
                String vm = System.getProperty("java.vm.version");
                System.setProperty("http.agent", "Dalvik/" + (vm == null ? "2.1.0" : vm) + " (Linux; U; Android " + release + "; " + Build.MODEL + " Build/" + id + ")");
            } catch (Throwable ignored) { }
            status = "applied " + n + " field(s)";
            android.util.Log.i("MiClonerStub", "device profile " + status + " in " + proc);
        } catch (Throwable t) {
            status = "failed: " + t;
            try { android.util.Log.w("MiClonerStub", "device profile not applied", t); } catch (Throwable ignored) { }
        }
    }

    private static int set(String name, String value) {
        if (value == null || value.length() == 0) return 0;
        try {
            Field f = Build.class.getDeclaredField(name);
            f.setAccessible(true);
            f.set(null, value);
            return 1;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String read(ClassLoader cl) {
        try {
            InputStream in = cl == null ? null : cl.getResourceAsStream(PATH);
            if (in == null) in = IdentityApplier.class.getClassLoader().getResourceAsStream(PATH);
            if (in == null) return null;
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                return new String(out.toByteArray(), "UTF-8");
            } finally { in.close(); }
        } catch (Throwable t) {
            return null;
        }
    }
}
