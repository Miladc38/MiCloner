package com.milad.micloner.installer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface InstallState {
    data class Writing(val fraction: Float) : InstallState
    data object WaitingForUser : InstallState
    data class Success(val packageName: String) : InstallState
    data class Failure(val status: Int, val message: String) : InstallState
}

/** Status broadcasts from PackageInstaller land here (key: session id, or a negative request id for uninstalls). */
internal object InstallEvents {
    val events = MutableSharedFlow<Pair<Int, Intent>>(extraBufferCapacity = 16)
    const val EXTRA_REQ = "mc_req"
}

/**
 * The system's latest "confirm install/uninstall" screen. Kept so the UI (or a notification) can re-open it
 * when it could not be started from the background.
 */
object PendingConfirm {
    @Volatile var intent: Intent? = null
        internal set
    fun reopen(context: Context): Boolean = intent?.let { runCatching { context.startActivity(Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess } ?: false
    fun clear() { intent = null }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val req = intent.getIntExtra(InstallEvents.EXTRA_REQ, 0)
        val sessionId = if (req != 0) req else intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            else intent.getParcelableExtra(Intent.EXTRA_INTENT)
            confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            PendingConfirm.intent = confirm
            // Uninstalls open their dialog right away; installs decide in the flow (Shizuku may approve silently).
            if (req != 0) runCatching { context.startActivity(confirm) }
        } else {
            PendingConfirm.intent = null
        }
        InstallEvents.events.tryEmit(sessionId to intent)
    }
}

/**
 * Installs base + every split APK in ONE PackageInstaller session (required for split apps,
 * and so all parts share the same signature check).
 */
class SessionInstaller(private val context: Context) {
    /**
     * v1.4.1 (research/12 #7): on Android 14+ ask to become the clone's update owner on its FIRST install, so another
     * store/installer can't silently replace a clone (it needs the user's OK). Shell (Shizuku) installs are exempt.
     */
    @Volatile var requestUpdateOwnership: Boolean = true

    val canRequestInstalls: Boolean
        get() = context.packageManager.canRequestPackageInstalls()

    fun unknownSourcesSettingsIntent(): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * @param approver called when the system asks for confirmation; returning true means it was approved
     *   another way (Shizuku setPermissionsResult) so no dialog is shown.
     */
    fun install(apks: List<File>, packageName: String, approver: (suspend (Int) -> Boolean)? = null): Flow<InstallState> = callbackFlow {
        val pi = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= 34) setPackageSource(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE)
            if (Build.VERSION.SDK_INT >= 34 && requestUpdateOwnership) runCatching { setRequestUpdateOwnership(true) }
            setSize(apks.sumOf { it.length() })
        }
        val sessionId = try {
            pi.createSession(params)
        } catch (t: Throwable) {
            trySend(InstallState.Failure(-1, t.message ?: "createSession failed")); close(); return@callbackFlow
        }
        val listener = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val (_, intent) = InstallEvents.events.filter { it.first == sessionId }.first {
                val s = it.second.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
                if (s == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    val approved = approver?.let { a -> runCatching { a(sessionId) }.getOrDefault(false) } ?: false
                    if (!approved) {
                        trySend(InstallState.WaitingForUser)
                        PendingConfirm.reopen(context)
                    } else {
                        // Watchdog: if the silent approval didn't finish the session, fall back to the dialog.
                        this@callbackFlow.launch {
                            kotlinx.coroutines.delay(20_000)
                            if (!isClosedForSend) { trySend(InstallState.WaitingForUser); PendingConfirm.reopen(context) }
                        }
                    }
                    false
                } else true
            }
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
            if (status == PackageInstaller.STATUS_SUCCESS) send(InstallState.Success(packageName))
            else send(InstallState.Failure(status, describe(status, msg)))
            close()
        }
        try {
            withContext(Dispatchers.IO) {
                pi.openSession(sessionId).use { session ->
                    val total = apks.sumOf { it.length() }.coerceAtLeast(1)
                    var done = 0L
                    for ((i, apk) in apks.withIndex()) {
                        session.openWrite("part_$i.apk", 0, apk.length()).use { out ->
                            apk.inputStream().use { input ->
                                val buf = ByteArray(1 shl 16)
                                while (true) {
                                    val n = input.read(buf); if (n < 0) break
                                    out.write(buf, 0, n); done += n
                                    session.setStagingProgress(done.toFloat() / total)
                                }
                            }
                            session.fsync(out)
                        }
                        trySend(InstallState.Writing(done.toFloat() / total))
                    }
                    val intent = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val pending = PendingIntent.getBroadcast(context, sessionId, intent, flags)
                    session.commit(pending.intentSender)
                }
            }
        } catch (t: Throwable) {
            runCatching { pi.abandonSession(sessionId) }
            listener.cancel()
            trySend(InstallState.Failure(-1, t.message ?: t.javaClass.simpleName))
            close()
        }
        awaitClose { }
    }

    /**
     * Uninstalls through PackageInstaller (system confirmation dialog), suspending until the user answered.
     * @return true when the package is gone.
     */
    suspend fun uninstall(packageName: String): Boolean = kotlinx.coroutines.coroutineScope {
        val req = -(1 + (System.nanoTime() and 0x3fffffff).toInt())
        val result = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            InstallEvents.events.filter { it.first == req }.first {
                it.second.getIntExtra(PackageInstaller.EXTRA_STATUS, -999) != PackageInstaller.STATUS_PENDING_USER_ACTION
            }
        }
        val intent = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName).putExtra(InstallEvents.EXTRA_REQ, req)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val pending = PendingIntent.getBroadcast(context, req, intent, flags)
        try {
            context.packageManager.packageInstaller.uninstall(packageName, pending.intentSender)
        } catch (t: Throwable) { result.cancel(); return@coroutineScope false }
        val status = result.await().second.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        status == PackageInstaller.STATUS_SUCCESS
    }

    /** System uninstall dialog (needs REQUEST_DELETE_PACKAGES). */
    fun uninstallIntent(packageName: String): Intent =
        Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        fun describe(status: Int, raw: String): String {
            val hint = when {
                raw.contains("CONFLICTING_PROVIDER") -> "conflicting_provider"
                raw.contains("DUPLICATE_PERMISSION") -> "duplicate_permission"
                raw.contains("UPDATE_INCOMPATIBLE") -> "update_incompatible"
                raw.contains("DEPRECATED_SDK_VERSION") -> "deprecated_sdk"
                raw.contains("INSUFFICIENT_STORAGE") || status == PackageInstaller.STATUS_FAILURE_STORAGE -> "storage"
                status == PackageInstaller.STATUS_FAILURE_ABORTED -> "aborted"
                status == PackageInstaller.STATUS_FAILURE_BLOCKED -> "blocked"
                status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "incompatible"
                status == PackageInstaller.STATUS_FAILURE_CONFLICT -> "conflict"
                status == PackageInstaller.STATUS_FAILURE_INVALID -> "invalid"
                else -> "failure"
            }
            return "$hint|$raw"
        }
    }
}
