package com.milad.micloner.installer

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.VersionedPackage
import android.os.Build
import android.os.IBinder
import android.os.IInterface
import android.os.Process
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.io.File

/**
 * Shizuku state for the UI (installed / running / permission) plus the binder plumbing used by
 * [ShizukuInstaller]. Never required: every caller falls back to the normal PackageInstaller flow.
 */
object ShizukuBridge {
    const val MANAGER_PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 7341

    enum class Status { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY, UNSUPPORTED }

    private val _status = MutableStateFlow(Status.NOT_RUNNING)
    val status: StateFlow<Status> = _status.asStateFlow()
    private var appContext: Context? = null
    private var initialized = false
    // v1.7.5 #12: the answer to Mi Cloner's own permission request (true = granted), for "commit only on success"
    private val _permissionResults = kotlinx.coroutines.flow.MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
    val permissionResults: kotlinx.coroutines.flow.SharedFlow<Boolean> = _permissionResults

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        appContext = context.applicationContext
        runCatching {
            Shizuku.addBinderReceivedListenerSticky { refresh() }
            Shizuku.addBinderDeadListener { refresh() }
            Shizuku.addRequestPermissionResultListener { code, result ->
                refresh()
                if (code == REQUEST_CODE) _permissionResults.tryEmit(result == PackageManager.PERMISSION_GRANTED)
            }
        }
        refresh()
    }

    fun refresh() { _status.value = compute() }

    val isReady: Boolean get() = compute() == Status.READY

    private fun compute(): Status = try {
        when {
            !Shizuku.pingBinder() -> if (managerInstalled()) Status.NOT_RUNNING else Status.NOT_INSTALLED
            Shizuku.isPreV11() -> Status.UNSUPPORTED
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> Status.READY
            else -> Status.NO_PERMISSION
        }
    } catch (t: Throwable) {
        if (managerInstalled()) Status.NOT_RUNNING else Status.NOT_INSTALLED
    }

    fun managerInstalled(): Boolean = runCatching {
        appContext!!.packageManager.getPackageInfo(MANAGER_PACKAGE, 0); true
    }.getOrDefault(false)

    /** Shows Shizuku's permission dialog (no-op when not running). */
    fun requestPermission(): Boolean = runCatching {
        if (!Shizuku.pingBinder() || Shizuku.isPreV11()) return false
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return true
        Shizuku.requestPermission(REQUEST_CODE); false
    }.getOrDefault(false)

    fun serverVersion(): Int? = runCatching { if (Shizuku.pingBinder()) Shizuku.getVersion() else null }.getOrNull()
    fun isRoot(): Boolean = runCatching { Shizuku.getUid() == 0 }.getOrDefault(false)

    fun openManager(context: Context): Boolean = runCatching {
        val i = context.packageManager.getLaunchIntentForPackage(MANAGER_PACKAGE) ?: return false
        context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrDefault(false)

    /** HyperOS / MIUI need extra developer options for shell installs. */
    val isXiaomi: Boolean get() = Build.MANUFACTURER.lowercase().let { it.contains("xiaomi") || it.contains("redmi") || it.contains("poco") } ||
        runCatching { Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, "ro.miui.ui.version.name") as String }
            .getOrDefault("").isNotEmpty()

    // ---- binder plumbing ------------------------------------------------------------------------------------

    @Volatile private var bypassed = false
    internal fun allowHiddenApis() {
        if (!bypassed && Build.VERSION.SDK_INT >= 28) { runCatching { HiddenApiBypass.addHiddenApiExemptions("") }; bypassed = true }
    }

    internal fun asInterface(className: String, binder: IBinder): Any =
        Class.forName("$className\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!

    internal fun wrapped(service: String): IBinder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService(service))

    /** IPackageInstaller whose calls run as the Shizuku server (shell or root). */
    internal fun packageInstaller(): Any {
        allowHiddenApis()
        val ipm = asInterface("android.content.pm.IPackageManager", wrapped("package"))
        val raw = ipm.javaClass.getMethod("getPackageInstaller").invoke(ipm) as IInterface
        return asInterface("android.content.pm.IPackageInstaller", ShizukuBinderWrapper(raw.asBinder()))
    }

    internal val userId: Int get() = Process.myUid() / 100000
}

/**
 * Silent installs/uninstalls through Shizuku (research/05 §5):
 * - [installShell]: session created as the shell (installer "com.android.shell", installer of record set to
 *   Mi Cloner so later updates stay silent even without Shizuku). On HyperOS this needs "Install via USB".
 * - [approve]: the non-ADB path — Mi Cloner's own session, confirmation answered by
 *   IPackageInstaller.setPermissionsResult(id, true) through Shizuku (vvb2060 / InstallerX approach).
 */
class ShizukuInstaller(private val context: Context) {

    fun installShell(apks: List<File>, packageName: String): Flow<InstallState> = callbackFlow {
        val sessionId: Int
        val session: PackageInstaller.Session
        try {
            val ipi = ShizukuBridge.packageInstaller()
            val root = ShizukuBridge.isRoot()
            val installerPkg = if (root) context.packageName else "com.android.shell"
            val pi = newPackageInstaller(ipi, installerPkg)
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(packageName)
                setInstallReason(PackageManager.INSTALL_REASON_USER)
                setSize(apks.sumOf { it.length() })
                runCatching {
                    val f = PackageInstaller.SessionParams::class.java.getDeclaredField("installFlags").apply { isAccessible = true }
                    var flags = f.getInt(this) or 0x00000002 /*REPLACE_EXISTING*/ or 0x00000004 /*ALLOW_TEST*/
                    if (Build.VERSION.SDK_INT >= 34) flags = flags or 0x01000000 /*BYPASS_LOW_TARGET_SDK_BLOCK*/
                    f.setInt(this, flags)
                }
                // Keep Mi Cloner as installer of record (like `pm install -i`), so later updates are silent anyway.
                if (!root) runCatching {
                    PackageInstaller.SessionParams::class.java.getDeclaredField("installerPackageName").apply { isAccessible = true }
                        .set(this, context.packageName)
                }
            }
            sessionId = try {
                pi.createSession(params)
            } catch (se: SecurityException) {
                // Some builds refuse a foreign installer name for shell sessions; retry with the default.
                runCatching {
                    PackageInstaller.SessionParams::class.java.getDeclaredField("installerPackageName").apply { isAccessible = true }.set(params, null)
                }
                pi.createSession(params)
            }
            val rawSession = ipi.javaClass.getMethod("openSession", Int::class.javaPrimitiveType).invoke(ipi, sessionId) as IInterface
            val wrappedSession = ShizukuBridge.asInterface("android.content.pm.IPackageInstallerSession", ShizukuBinderWrapper(rawSession.asBinder()))
            session = PackageInstaller.Session::class.java
                .getDeclaredConstructor(Class.forName("android.content.pm.IPackageInstallerSession"))
                .apply { isAccessible = true }.newInstance(wrappedSession)
        } catch (t: Throwable) {
            val c = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
            trySend(InstallState.Failure(-1, "shizuku|${c.javaClass.simpleName}: ${c.message}")); close(); return@callbackFlow
        }
        val listener = launch {
            val (_, intent) = InstallEvents.events.filter { it.first == sessionId }.first {
                val s = it.second.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
                if (s == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    // HyperOS may still ask; try approving as shell, else show the dialog.
                    if (!approve(sessionId)) { trySend(InstallState.WaitingForUser); PendingConfirm.reopen(context) }
                    false
                } else true
            }
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
            if (status == PackageInstaller.STATUS_SUCCESS) send(InstallState.Success(packageName))
            else send(InstallState.Failure(status, SessionInstaller.describe(status, msg)))
            close()
        }
        try {
            withContext(Dispatchers.IO) {
                session.use { s ->
                    val total = apks.sumOf { it.length() }.coerceAtLeast(1)
                    var done = 0L
                    for ((i, apk) in apks.withIndex()) {
                        s.openWrite("part_$i.apk", 0, apk.length()).use { out ->
                            apk.inputStream().use { input ->
                                val buf = ByteArray(1 shl 16)
                                while (true) {
                                    val n = input.read(buf); if (n < 0) break
                                    out.write(buf, 0, n); done += n
                                }
                            }
                            s.fsync(out)
                        }
                        trySend(InstallState.Writing(done.toFloat() / total))
                    }
                    s.commit(statusSender(sessionId, 0))
                }
            }
        } catch (t: Throwable) {
            runCatching { session.abandon() }
            listener.cancel()
            trySend(InstallState.Failure(-1, "shizuku|${t.javaClass.simpleName}: ${t.message}"))
            close()
        }
        awaitClose { }
    }

    /** Answers a pending confirmation of Mi Cloner's own session as the shell. */
    suspend fun approve(sessionId: Int): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val ipi = ShizukuBridge.packageInstaller()
            ipi.javaClass.getMethod("setPermissionsResult", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                .invoke(ipi, sessionId, true)
            true
        }.getOrDefault(false)
    }

    /** Silent uninstall. @return true when the package is gone. */
    suspend fun uninstall(packageName: String): Boolean = coroutineScope {
        val req = -(1 + (System.nanoTime() and 0x3fffffff).toInt())
        val result = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(60_000) {
                InstallEvents.events.filter { it.first == req }.first {
                    it.second.getIntExtra(PackageInstaller.EXTRA_STATUS, -999) != PackageInstaller.STATUS_PENDING_USER_ACTION
                }
            }
        }
        val ok = runCatching {
            val ipi = ShizukuBridge.packageInstaller()
            val m = ipi.javaClass.methods.first { it.name == "uninstall" && it.parameterTypes.size == 5 && it.parameterTypes[0] == VersionedPackage::class.java }
            val caller = if (ShizukuBridge.isRoot()) context.packageName else "com.android.shell"
            m.invoke(ipi, VersionedPackage(packageName, PackageManager.VERSION_CODE_HIGHEST), caller, 0, statusSender(req, req), ShizukuBridge.userId)
            true
        }.getOrDefault(false)
        if (!ok) { result.cancel(); return@coroutineScope false }
        val st = result.await()?.second?.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        st == PackageInstaller.STATUS_SUCCESS
    }

    /** `am force-stop` equivalent (cancels alarms/jobs too). */
    fun forceStop(packageName: String): Boolean {
        if (!ShizukuBridge.isReady && Privileged.rootReady) return runCatching { ShizukuShell.forceStop(packageName).code == 0 }.getOrDefault(false)
        return forceStopBinder(packageName)
    }

    private fun forceStopBinder(packageName: String): Boolean = runCatching {
        ShizukuBridge.allowHiddenApis()
        val am = ShizukuBridge.asInterface("android.app.IActivityManager", ShizukuBridge.wrapped("activity"))
        am.javaClass.getMethod("forceStopPackage", String::class.java, Int::class.javaPrimitiveType).invoke(am, packageName, ShizukuBridge.userId)
        true
    }.getOrDefault(false)

    private fun statusSender(requestCode: Int, req: Int): IntentSender {
        val intent = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName)
        if (req != 0) intent.putExtra(InstallEvents.EXTRA_REQ, req)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(context, requestCode, intent, flags).intentSender
    }

    private fun newPackageInstaller(ipi: Any, installerPkg: String): PackageInstaller {
        val iface = Class.forName("android.content.pm.IPackageInstaller")
        val c = PackageInstaller::class.java
        return if (Build.VERSION.SDK_INT >= 31) {
            c.getDeclaredConstructor(iface, String::class.java, String::class.java, Int::class.javaPrimitiveType)
                .apply { isAccessible = true }.newInstance(ipi, installerPkg, null, ShizukuBridge.userId)
        } else {
            c.getDeclaredConstructor(iface, String::class.java, Int::class.javaPrimitiveType)
                .apply { isAccessible = true }.newInstance(ipi, installerPkg, ShizukuBridge.userId)
        }
    }
}

/**
 * v1.3: runs ONE whitelisted shell command as the Shizuku identity (shell / root). Callers build the argument list
 * themselves from fixed verbs (`pm grant|revoke`, `cmd appops set`, `cmd deviceidle whitelist`); a free-form shell
 * line is never accepted. Uses Shizuku's (private in API 13) newProcess through reflection.
 */
object ShizukuShell {
    private val PKG = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val TOKEN = Regex("[A-Za-z0-9_.+:-]+")
    private val ALLOWED = listOf(listOf("pm", "grant"), listOf("pm", "revoke"), listOf("cmd", "appops", "set"), listOf("cmd", "deviceidle", "whitelist"),
        // v1.3.1 S12: freeze / unfreeze recorded clones only (callers pass a clone package; never Mi Cloner or an original)
        listOf("pm", "disable-user"), listOf("pm", "enable"),
        // v1.5.0 #42 read-only App Ops history, #49 cache-only clear (never a plain "pm clear")
        listOf("cmd", "appops", "get"), listOf("pm", "clear", "--cache-only"), listOf("pm", "clear", "--user"))

    /** Freeze (disable) or unfreeze a clone for the current user. */
    fun setFrozen(pkg: String, frozen: Boolean): Result =
        run(listOf("pm", if (frozen) "disable-user" else "enable", "--user", ShizukuBridge.userId.toString(), pkg), pkg)

    class Result(val code: Int, val output: String)

    // ---- v1.3.2 S11 test launch: fixed commands only (no free-form shell) -----------------------------------------
    private val COMPONENT = Regex("[A-Za-z][A-Za-z0-9_.]*/[A-Za-z0-9_.$]+")

    private fun exec(args: List<String>): Result {
        if (!ShizukuBridge.isReady && Privileged.rootReady) return RootShell.exec(args)
        val m = rikka.shizuku.Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        val p = m.invoke(null, args.toTypedArray(), null, null) as java.lang.Process
        val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
        return Result(p.waitFor(), out.trim())
    }

    fun forceStop(pkg: String): Result { require(PKG.matches(pkg)); return exec(listOf("am", "force-stop", pkg)) }

    /**
     * v1.7.2 (App Cloner "Enable link handling", research/17 §2): links of the app open in [clone] instead of
     * [original] — the clone's links are user-selected, the original's are switched off (Android 12+). Undo with
     * [restoreLinks]. Fixed commands; both names are checked package names.
     */
    fun openLinksIn(clone: String, original: String): Result {
        require(PKG.matches(clone) && PKG.matches(original) && clone != original)
        val u = ShizukuBridge.userId.toString()
        val a = exec(listOf("pm", "set-app-links-user-selection", "--user", u, "--package", clone, "true", "all"))
        exec(listOf("pm", "set-app-links-allowed", "--user", u, "--package", original, "false"))
        exec(listOf("pm", "set-app-links-allowed", "--user", u, "--package", clone, "true"))
        return a
    }

    fun restoreLinks(clone: String, original: String): Result {
        require(PKG.matches(clone) && PKG.matches(original) && clone != original)
        val u = ShizukuBridge.userId.toString()
        exec(listOf("pm", "set-app-links-user-selection", "--user", u, "--package", clone, "false", "all"))
        return exec(listOf("pm", "set-app-links-allowed", "--user", u, "--package", original, "true"))
    }

    fun startWait(pkg: String, component: String): Result {
        require(PKG.matches(pkg) && COMPONENT.matches(component) && component.startsWith("$pkg/")) { "bad component" }
        return exec(listOf("am", "start", "-W", "-n", component))
    }

    fun pidOf(pkg: String): List<Int> {
        require(PKG.matches(pkg))
        return exec(listOf("pidof", pkg)).output.split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }
    }

    /** Last lines of the crash + main buffers; the caller filters by the clone's pid(s) / package and keeps nothing else. */
    fun recentLog(lines: Int = 3000): String = exec(listOf("logcat", "-d", "-b", "crash", "-b", "main", "-v", "threadtime", "-t", lines.coerceIn(100, 5000).toString())).output

    fun run(args: List<String>, pkg: String): Result {
        require(PKG.matches(pkg)) { "bad package" }
        require(ALLOWED.any { args.size > it.size && args.subList(0, it.size) == it }) { "command not allowed" }
        require(args.all { TOKEN.matches(it) }) { "bad argument" }
        require(args.any { it == pkg || it == "+$pkg" || it == "-$pkg" }) { "command must name the clone" }
        // "pm clear --user N" is only allowed together with --cache-only
        if (args.size > 1 && args[0] == "pm" && args[1] == "clear") require("--cache-only" in args) { "only cache can be cleared" }
        if (!ShizukuBridge.isReady && Privileged.rootReady) return RootShell.exec(args)
        val m = rikka.shizuku.Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        val p = m.invoke(null, args.toTypedArray(), null, null) as java.lang.Process
        val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
        return Result(p.waitFor(), out.trim())
    }
}
