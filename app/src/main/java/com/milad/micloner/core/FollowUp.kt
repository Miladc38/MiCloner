package com.milad.micloner.core

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL

/**
 * v1.7.5 #12: checks behind options that need a follow-up step. An option is only shown as on once the step it
 * depends on has really happened (a PIN set, a rebuild installed, a permission granted, a fingerprint enrolled …);
 * on back, cancel or failure it stays as it was. Each outcome is written to the diagnostics events.
 */
object FollowUp {
    /** A fingerprint / face is enrolled (what the in-clone lock's "Fingerprint or face too" uses). */
    fun canUseBiometric(context: Context): Boolean =
        runCatching { BiometricManager.from(context).canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS }.getOrDefault(false)

    /** Biometric or the screen lock can verify the user (what Mi Cloner's own lock gate uses). */
    fun canVerifyUser(context: Context): Boolean =
        runCatching { BiometricManager.from(context).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS }.getOrDefault(false)

    /** The installed clone declares [permission] in its manifest (so a setting that needs it works without a rebuild). */
    fun cloneDeclares(context: Context, clonePackage: String, permission: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(clonePackage, android.content.pm.PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.contains(permission) == true
    }.getOrDefault(false)

    fun log(context: Context, tag: String, message: String) = DiagnosticsLog.event(context, tag, message)
}

/**
 * v1.7.5 #12: a change that waits for a rebuild (e.g. "Fingerprint or face too" on a clone without USE_BIOMETRIC).
 * Nothing is saved when it is asked for; the clone's record changes only when the rebuild is installed. This keeps
 * the outcome visible in Diagnostics: "applied", or "reverted" with the reason (editor closed, build failed).
 */
object FollowUpPending {
    private enum class St { WAITING, BUILDING }
    private class P(val what: String, @Volatile var st: St)
    private val map = java.util.concurrent.ConcurrentHashMap<String, P>()

    fun expect(context: Context, pkg: String, what: String) {
        map[pkg] = P(what, St.WAITING)
        FollowUp.log(context, "lock", "$pkg $what waiting for rebuild")
    }
    fun building(pkg: String) { map[pkg]?.st = St.BUILDING }
    fun applied(context: Context, pkg: String) {
        map.remove(pkg)?.let { FollowUp.log(context, "lock", "$pkg ${it.what} applied (rebuild installed)") }
    }
    fun failed(context: Context, pkg: String) {
        map.remove(pkg)?.let { FollowUp.log(context, "lock", "$pkg ${it.what} reverted (rebuild failed)") }
    }
    /** The editor was left without starting the rebuild. */
    fun editorClosed(context: Context, pkg: String) {
        val p = map[pkg] ?: return
        if (p.st == St.WAITING) { map.remove(pkg); FollowUp.log(context, "lock", "$pkg ${p.what} reverted (cancelled)") }
    }
}
