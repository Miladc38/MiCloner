package com.milad.micloner.stub;

import android.content.pm.ApplicationInfo;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * v1.7.0 "Repackage – loader": loads assets/micloner/loader.dex of a loader-mode clone (Android 9+) in its own class
 * loader (parent = boot class path, so the app's own libraries never mix with it) and starts the runtime redirect.
 * Never throws: on any failure the clone simply runs without it.
 */
final class LoaderBridge {
    static final String ASSET = "assets/micloner/loader.dex";
    private static volatile boolean done;

    private LoaderBridge() { }

    static void maybeInstall(ClassLoader cl, ApplicationInfo ai) {
        if (done) return;
        try {
            if (Build.VERSION.SDK_INT < 28 || ai == null || ai.sourceDir == null) return;
            StubConfig cfg = StubConfig.get(cl);
            if (!cfg.loader) return;
            done = true;
            byte[] dex = read(ai.sourceDir, ASSET);
            if (dex == null) { android.util.Log.w("MiClonerStub", "loader.dex missing"); return; }
            ClassLoader l = new dalvik.system.InMemoryDexClassLoader(ByteBuffer.wrap(dex), String.class.getClassLoader());
            Class<?> r = l.loadClass("com.milad.micloner.loader.Redirect");
            r.getMethod("install", Properties.class, String.class).invoke(null, cfg.raw, ai.packageName);
        } catch (Throwable t) {
            android.util.Log.w("MiClonerStub", "loader", t);
        }
    }

    private static byte[] read(String apk, String name) throws Exception {
        ZipFile z = new ZipFile(apk);
        try {
            ZipEntry e = z.getEntry(name);
            if (e == null) return null;
            InputStream in = z.getInputStream(e);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.max(e.getSize(), 1024));
                byte[] b = new byte[16384];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
                return out.toByteArray();
            } finally { in.close(); }
        } finally { z.close(); }
    }
}
