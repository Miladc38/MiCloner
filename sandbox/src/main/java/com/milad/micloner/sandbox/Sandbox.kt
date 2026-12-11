package com.milad.micloner.sandbox

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.CrossProfileApps
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.os.UserManager

/**
 * v1.7.2: the Container / Sandbox engine is gone. What is left is only what an existing Mi Cloner work profile
 * (made by 1.4–1.7.1) needs so it is never orphaned: the profile-owner receiver and a bridge that removes the
 * profile on request (Settings → Storage → "Remove old work profile").
 */
class SandboxAdminReceiver : DeviceAdminReceiver()

/** Runs INSIDE the old work profile; reached from the personal side through the cross-profile intent filter. */
class SandboxBridgeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mgr = LegacyProfile(this)
        if (intent.getStringExtra(LegacyProfile.EXTRA_OP) == LegacyProfile.OP_REMOVE_PROFILE && mgr.isProfileOwner) {
            // a profile owner wiping its own managed profile removes that profile (and only it)
            runCatching { getSystemService(DevicePolicyManager::class.java).wipeData(0) }
        }
        finish()
    }
}

class LegacyProfile(private val context: Context) {
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val um = context.getSystemService(UserManager::class.java)
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    val admin = ComponentName(context, SandboxAdminReceiver::class.java)

    val isProfileOwner: Boolean get() = runCatching { dpm.isProfileOwnerApp(context.packageName) }.getOrDefault(false)

    /** The old work profile in which Mi Cloner is profile owner, seen from the personal side. */
    fun ourProfile(): UserHandle? = runCatching {
        if (isProfileOwner) return null
        if (Build.VERSION.SDK_INT >= 28) {
            context.getSystemService(CrossProfileApps::class.java).targetUserProfiles.firstOrNull()
        } else um.userProfiles.firstOrNull { u ->
            u != Process.myUserHandle() && launcherApps.getActivityList(context.packageName, u).isNotEmpty()
        }
    }.getOrNull()

    fun exists(): Boolean = ourProfile() != null

    /** Asks Mi Cloner inside the old profile to remove that profile. */
    fun requestRemoval(activity: Activity): Boolean = runCatching {
        activity.startActivity(Intent(ACTION_BRIDGE).addCategory(Intent.CATEGORY_DEFAULT).putExtra(EXTRA_OP, OP_REMOVE_PROFILE))
        true
    }.getOrDefault(false)

    /**
     * v1.5.0 #67 launcher icon switch: [active] is the alias the user picked; every other one in [all] is switched off.
     * The bridge stays enabled only inside the old profile, and the profile copy shows no launcher icon.
     */
    fun syncComponents(active: String, all: List<String>) {
        val pm = context.packageManager
        val inProfile = isProfileOwner
        fun set(cls: String, enabled: Boolean) = runCatching {
            pm.setComponentEnabledSetting(
                ComponentName(context.packageName, cls),
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        set(SandboxBridgeActivity::class.java.name, inProfile)
        for (a in (all + LAUNCHER_ALIAS).distinct()) {
            val want = !inProfile && a == active
            val now = runCatching { pm.getComponentEnabledSetting(ComponentName(context.packageName, a)) }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            val isOn = now == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || (now == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && a == LAUNCHER_ALIAS)
            if (want != isOn) set(a, want)
        }
    }

    companion object {
        const val ACTION_BRIDGE = "com.milad.micloner.sandbox.ACTION_BRIDGE"
        const val EXTRA_OP = "op"
        const val OP_REMOVE_PROFILE = "remove_profile"
        const val LAUNCHER_ALIAS = "com.milad.micloner.Launcher"
    }
}
