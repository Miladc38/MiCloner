package com.milad.micloner.stub;

import android.app.Activity;
import android.app.AppComponentFactory;
import android.app.Application;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Environment;
import android.os.Process;

import java.io.File;
import java.util.LinkedHashMap;

/**
 * Injected as {@code android:appComponentFactory} (API 28+). It chains to the app's own factory (if any) and:
 * <ul>
 *   <li>in the helper process {@code :micloner_data} returns a bare {@link Application}, so none of the app's
 *       code runs next to the data operation;</li>
 *   <li>in every other process refuses to start while a data operation is running (the fence), and repairs an
 *       interrupted import (journal recovery) before the app touches its files.</li>
 * </ul>
 */
public class StubFactory extends AppComponentFactory {
    private static volatile ApplicationInfo sInfo;
    private AppComponentFactory delegate;
    private boolean delegateLoaded;

    private AppComponentFactory delegate(ClassLoader cl) {
        if (!delegateLoaded) {
            delegateLoaded = true;
            String n = StubConfig.get(cl).origFactory;
            if (n != null && n.length() > 0) {
                try {
                    delegate = (AppComponentFactory) cl.loadClass(n).newInstance();
                } catch (Throwable t) {
                    android.util.Log.w("MiClonerStub", "original factory " + n + " failed", t);
                }
            }
        }
        return delegate;
    }

    /** Isolated / app-zygote processes have no data dir access: never touch files there, only delegate. */
    static boolean isIsolated() {
        try { return android.os.Build.VERSION.SDK_INT >= 28 && Process.isIsolated(); } catch (Throwable t) { return false; }
    }

    static boolean isDataProcess() {
        String p = Application.getProcessName();
        return p != null && p.endsWith(":micloner_data");
    }

    private static boolean ignoreCrashes(ClassLoader cl) {
        try { return StubConfig.get(cl).ignoreBenignCrashes; } catch (Throwable t) { return false; }
    }

    private static boolean own(String className) { return className != null && className.startsWith("com.milad.micloner.stub."); }

    @Override
    public ClassLoader instantiateClassLoader(ClassLoader cl, ApplicationInfo aInfo) {
        sInfo = aInfo;
        if (aInfo != null) {
            StubConfig.dataDir = aInfo.dataDir;
            StubConfig.apkPath = aInfo.sourceDir;
            forwardRtPaths(aInfo.dataDir, aInfo.sourceDir);
        }
        // v1.7.1: record crashes from the earliest point (a failure while the app's own factory or class loader starts)
        if (!isDataProcess() && !isIsolated()) CrashRecorder.install(aInfo, ignoreCrashes(cl));
        if (!isDataProcess()) IdentityApplier.apply(cl, aInfo);
        if (!isDataProcess() && !isIsolated()) {
            StubConfig cfg = StubConfig.get(cl);
            try { StubUi.applyTimeZone(cfg); } catch (Throwable ignored) { }
            try { StubUi.applyNetworkProps(cfg); } catch (Throwable ignored) { }
        }
        // v1.7.0 loader-mode clones: runtime name redirect before any app code runs
        if (!isDataProcess() && !isIsolated()) LoaderBridge.maybeInstall(cl, aInfo);
        // v1.8.0 "Bypass signature check" + v2.8.0 install time / installer spoof: install before any app code runs.
        if (!isDataProcess() && !isIsolated()) maybeBypassSig(cl, aInfo);
        AppComponentFactory d = delegate(cl);
        return d != null ? d.instantiateClassLoader(cl, aInfo) : super.instantiateClassLoader(cl, aInfo);
    }

    @Override
    public Application instantiateApplication(ClassLoader cl, String className)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        if (isDataProcess()) return new Application();
        boolean isolated = isIsolated();
        if (!isolated) guardStartup();
        // v1.3.2 S10: record uncaught exceptions (chained; the previous handler always runs).
        if (!isolated) CrashRecorder.install(sInfo, ignoreCrashes(cl));
        if (!isolated) LoaderBridge.maybeInstall(cl, sInfo);
        IdentityApplier.apply(cl, sInfo);
        StubConfig cfg = StubConfig.get(cl);
        if (!isolated) try { StubUi.applyTimeZone(cfg); } catch (Throwable ignored) { }
        if (!isolated) try { StubUi.applyNetworkProps(cfg); } catch (Throwable ignored) { }
        // v1.8.0 + v2.8.0 backup install point (idempotent).
        if (!isolated && (cfg.bypassSig || cfg.fakeInstallTimeMs > 0L || cfg.spoofInstallerPkg.length() > 0)) {
            try {
                SigKill.installInfo(sInfo != null ? sInfo.packageName : null, cfg.bypassSig ? cfg.origSig : null,
                        cfg.fakeInstallTimeMs, cfg.spoofInstallerPkg);
            } catch (Throwable ignored) { }
        }
        if (!isolated && cfg.incognito) StubUi.incognito(sInfo, Application.getProcessName());
        else if (!isolated && cfg.clearCache) StubUi.clearCache(sInfo, Application.getProcessName());
        AppComponentFactory d = delegate(cl);
        Application app = d != null ? d.instantiateApplication(cl, className) : super.instantiateApplication(cl, className);
        // v1.3 runtime options: callbacks list exists from construction, registering before attach() is safe.
        if (!isolated && cfg.anyUi() && app != null) {
            try { app.registerActivityLifecycleCallbacks(new StubUi(cfg)); } catch (Throwable t) { android.util.Log.w("MiClonerStub", "ui options", t); }
        }
        // v1.5.0 runtime options (#14 #15 #23 #25 #27 #38 #39)
        if (!isolated && cfg.anyRuntime() && app != null) {
            try { app.registerActivityLifecycleCallbacks(new StubRuntime(cfg)); } catch (Throwable t) { android.util.Log.w("MiClonerStub", "v15 options", t); }
        }
        return app;
    }

    @Override
    public Activity instantiateActivity(ClassLoader cl, String className, Intent intent)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        AppComponentFactory d = own(className) ? null : delegate(cl);
        return d != null ? d.instantiateActivity(cl, className, intent) : super.instantiateActivity(cl, className, intent);
    }

    @Override
    public BroadcastReceiver instantiateReceiver(ClassLoader cl, String className, Intent intent)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        AppComponentFactory d = own(className) ? null : delegate(cl);
        return d != null ? d.instantiateReceiver(cl, className, intent) : super.instantiateReceiver(cl, className, intent);
    }

    @Override
    public Service instantiateService(ClassLoader cl, String className, Intent intent)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        AppComponentFactory d = own(className) ? null : delegate(cl);
        return d != null ? d.instantiateService(cl, className, intent) : super.instantiateService(cl, className, intent);
    }

    @Override
    public ContentProvider instantiateProvider(ClassLoader cl, String className)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        AppComponentFactory d = own(className) ? null : delegate(cl);
        return d != null ? d.instantiateProvider(cl, className) : super.instantiateProvider(cl, className);
    }

    private static void forwardRtPaths(String dataDir, String apkPath) {
        try {
            Class<?> rt = Class.forName("com.milad.micloner.rt.CloneRt");
            rt.getField("dataDir").set(null, dataDir);
            rt.getField("apkPath").set(null, apkPath);
        } catch (Throwable ignored) { }
    }

    /** v1.8.0 + v2.8.0 install PackageManager spoofs (self package only) before any app code runs. Never crashes the app. */
    private static void maybeBypassSig(ClassLoader cl, ApplicationInfo aInfo) {
        try {
            StubConfig cfg = StubConfig.get(cl);
            if (!cfg.bypassSig && cfg.fakeInstallTimeMs <= 0L && cfg.spoofInstallerPkg.length() == 0) return;
            String pkg = aInfo != null ? aInfo.packageName : Application.getProcessName();
            SigKill.installInfo(pkg, cfg.bypassSig ? cfg.origSig : null, cfg.fakeInstallTimeMs, cfg.spoofInstallerPkg);
        } catch (Throwable t) {
            android.util.Log.w("MiClonerStub", "bypass signature", t);
        }
    }

    /** Fence check + crash recovery; must never crash the app itself. */
    private static void guardStartup() {
        try {
            String proc = Application.getProcessName();
            String pkg = proc == null ? null : (proc.contains(":") ? proc.substring(0, proc.indexOf(':')) : proc);
            ApplicationInfo ai = sInfo;
            File ce = ai != null && ai.dataDir != null ? new File(ai.dataDir)
                    : (pkg == null ? null : new File("/data/user/" + (Process.myUid() / 100000) + "/" + pkg));
            if (ce == null) return;
            if (Fence.isActive(ce)) {
                // A live helper refreshes the fence every few seconds; a crashed one lets it expire within
                // Fence.TTL_MS, so the clone can never be locked out for long.
                android.util.Log.w("MiClonerStub", "data operation running; refusing to start " + proc);
                Process.killProcess(Process.myPid());
                System.exit(0);
            }
            LinkedHashMap<String, File> roots = new LinkedHashMap<String, File>();
            roots.put("ce", ce);
            if (ai != null && ai.deviceProtectedDataDir != null) roots.put("de", new File(ai.deviceProtectedDataDir));
            String p = ai != null ? ai.packageName : pkg;
            if (p != null) {
                try {
                    roots.put("ext", new File(Environment.getExternalStorageDirectory(), "Android/data/" + p));
                } catch (Throwable ignored) { }
            }
            if (Importer.hasLeftovers(roots)) Importer.recover(roots);
        } catch (Throwable t) {
            android.util.Log.w("MiClonerStub", "startup guard", t);
        }
    }
}
