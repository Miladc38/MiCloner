package com.milad.micloner.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.milad.micloner.R
import com.milad.micloner.data.CloneRecord
import com.milad.micloner.engine.ManifestTweaks
import com.milad.micloner.lock.LockGateActivity
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Locked clones have no launcher entry of their own (LAUNCHER category replaced in the manifest). Their
 * home-screen entry is a pinned shortcut owned by Mi Cloner that opens [LockGateActivity].
 */
object LockShortcuts {
    private fun id(pkg: String) = "lock_$pkg"

    fun gateIntent(context: Context, pkg: String): Intent =
        Intent(context, LockGateActivity::class.java).setAction(Intent.ACTION_VIEW)
            .putExtra(LockGateActivity.EXTRA_PKG, pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    private fun info(context: Context, pkg: String, label: String, icon: Bitmap?): ShortcutInfoCompat {
        val bmp = icon ?: runCatching { IconRenderer.drawableToBitmap(context.packageManager.getApplicationIcon(pkg)) }.getOrNull()
        return ShortcutInfoCompat.Builder(context, id(pkg))
            .setShortLabel(label.ifBlank { pkg })
            .setIcon(bmp?.let { IconCompat.createWithBitmap(it) } ?: IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(gateIntent(context, pkg))
            .build()
    }

    /** Updates an existing pinned shortcut, or asks the launcher to pin a new one. */
    fun publish(context: Context, pkg: String, label: String, icon: Bitmap?, forcePin: Boolean = false) {
        runCatching {
            val info = info(context, pkg, label, icon)
            val pinned = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED).any { it.id == id(pkg) }
            if (pinned) {
                ShortcutManagerCompat.enableShortcuts(context, listOf(info))
                ShortcutManagerCompat.updateShortcuts(context, listOf(info))
            }
            if ((!pinned || forcePin) && ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
                ShortcutManagerCompat.requestPinShortcut(context, info, null)
            } else if (!pinned) {
                Toast.makeText(context, R.string.lock_no_pin_support, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun remove(context: Context, pkg: String) {
        runCatching {
            val pinned = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED).any { it.id == id(pkg) }
            if (pinned) ShortcutManagerCompat.disableShortcuts(context, listOf(id(pkg)), context.getString(R.string.lock_shortcut_disabled))
        }
    }

    /** Explicit intent for a locked clone's (hidden) launcher activity, or its normal launch intent. */
    fun launchIntent(context: Context, pkg: String): Intent? {
        val pm = context.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(ManifestTweaks.LOCKED_CATEGORY).setPackage(pkg)
        @Suppress("DEPRECATION")
        val ri = if (Build.VERSION.SDK_INT >= 33) pm.queryIntentActivities(q, android.content.pm.PackageManager.ResolveInfoFlags.of(0))
        else pm.queryIntentActivities(q, 0)
        val act = ri.firstOrNull()?.activityInfo
        if (act != null) {
            return Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(act.packageName, act.name))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        return pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Opens a clone, through the lock gate when it is locked. */
    fun open(context: Context, record: CloneRecord?, pkg: String): Boolean = runCatching {
        if (record?.locked == true) context.startActivity(gateIntent(context, pkg))
        else context.startActivity(launchIntent(context, pkg) ?: return false)
        true
    }.getOrDefault(false)
}

/** Salted SHA-256 for the clone-lock PIN ("salt:hash", hex). */
object PinHash {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun sha(salt: String, pin: String) = hex(MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()))
    fun make(pin: String): String {
        val salt = hex(ByteArray(16).also { SecureRandom().nextBytes(it) })
        return "$salt:${sha(salt, pin)}"
    }
    fun verify(pin: String, stored: String?): Boolean {
        val parts = stored?.split(':') ?: return false
        if (parts.size != 2) return false
        return MessageDigest.isEqual(sha(parts[0], pin).toByteArray(), parts[1].toByteArray())
    }
}
