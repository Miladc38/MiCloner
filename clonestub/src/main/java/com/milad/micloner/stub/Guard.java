package com.milad.micloner.stub;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;

/**
 * Caller check on the binder thread: the calling uid must belong to Mi Cloner (package name baked in at clone
 * time) AND that package must be signed with the certificate whose SHA-256 was baked in at clone time.
 * Layered on top of the provider's signature-level permission.
 */
final class Guard {
    private Guard() {}

    static void check(Context ctx) {
        int uid = Binder.getCallingUid();
        StubConfig cfg = StubConfig.get(Guard.class.getClassLoader());
        if (cfg.hostCertSha256 == null || cfg.hostCertSha256.length() < 64) throw new SecurityException("helper not configured");
        PackageManager pm = ctx.getPackageManager();
        String[] pkgs = pm.getPackagesForUid(uid);
        boolean match = false;
        if (pkgs != null) for (String p : pkgs) if (cfg.hostPackage.equals(p)) match = true;
        if (!match) throw new SecurityException("caller is not Mi Cloner");
        boolean signed;
        try {
            signed = pm.hasSigningCertificate(cfg.hostPackage, StubConfig.unhex(cfg.hostCertSha256), PackageManager.CERT_INPUT_SHA256);
        } catch (Throwable t) {
            signed = false;
        }
        if (!signed) throw new SecurityException("Mi Cloner signature mismatch");
    }
}
