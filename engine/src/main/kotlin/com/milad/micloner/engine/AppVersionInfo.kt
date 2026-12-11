package com.milad.micloner.engine

import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.ValueType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.zip.ZipFile

/**
 * v1.4.3: data for the editor's "Version & SDK" card.
 *
 * Until 1.4.2 the card waited for [CompatScanner.scan], which loads every APK with ARSCLib and reads every
 * classes*.dex into memory to search for API markers. On big or multi-dex apps that took many seconds, and when
 * it threw (out of memory, an unusual manifest) the editor swallowed the error and the card kept "Reading the
 * app…" forever. The card now needs only the manifest: PackageManager values first (instant), then the binary
 * AndroidManifest.xml of the base APK (a few KB, no resource table, no dex) for the exact attribute values.
 */
data class AppVersionInfo(
    val versionName: String?,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    /** null = unknown (older APKs do not record it). */
    val compileSdk: Int? = null,
    /** null = attribute not set. */
    val installLocation: Int? = null,
    val largeHeap: Boolean? = null,
    val supportsRtl: Boolean? = null,
    val extractNativeLibs: Boolean? = null,
    val hasNativeLibs: Boolean = false,
    /** true when read from the manifest itself (exact "not set" vs false), false for PackageManager values. */
    val exact: Boolean = false,
) {
    companion object {
        const val ID_COMPILE_SDK = 0x01010572

        /** Reads only AndroidManifest.xml of the base APK plus the zip directories (for lib/). Throws on failure. */
        fun readManifest(apks: List<File>): AppVersionInfo {
            require(apks.isNotEmpty()) { "no APK" }
            var base: AndroidManifestBlock? = null
            var hasLibs = false
            for (f in apks) {
                ZipFile(f).use { z ->
                    if (!hasLibs) hasLibs = z.entries().asSequence().any { !it.isDirectory && it.name.startsWith("lib/") && it.name.endsWith(".so") }
                    if (base == null) {
                        val e = z.getEntry("AndroidManifest.xml") ?: return@use
                        val m = z.getInputStream(e).use { AndroidManifestBlock.load(it) }
                        if (!m.isSplit) base = m
                    }
                }
            }
            val m = base ?: throw IllegalStateException("no base APK manifest in ${apks.size} file(s)")
            return fromManifest(m, hasLibs)
        }

        fun fromManifest(m: AndroidManifestBlock, hasNativeLibs: Boolean): AppVersionInfo {
            val app = m.applicationElement
            val min = m.minSdkVersion ?: 1
            return AppVersionInfo(
                versionName = m.versionName,
                versionCode = (m.versionCode ?: 0).toLong() and 0xffffffffL,
                minSdk = min,
                targetSdk = m.targetSdkVersion ?: min,
                compileSdk = (m.compileSdkVersion ?: m.platformBuildVersionCode)?.takeIf { it > 0 },
                installLocation = m.manifestElement?.searchAttributeByResourceId(VersionEdits.ID_INSTALL_LOCATION)?.data,
                largeHeap = bool(app, VersionEdits.ID_LARGE_HEAP),
                supportsRtl = bool(app, VersionEdits.ID_SUPPORTS_RTL),
                extractNativeLibs = bool(app, VersionEdits.ID_EXTRACT_NATIVE_LIBS),
                hasNativeLibs = hasNativeLibs,
                exact = true,
            )
        }

        private fun bool(el: ResXmlElement?, id: Int): Boolean? =
            el?.searchAttributeByResourceId(id)?.takeIf { it.valueType == ValueType.BOOLEAN }?.valueAsBoolean

        /**
         * PackageManager values win for what it resolves better (a versionName that is a string resource, the
         * real version code); the manifest wins for attributes where "not set" matters.
         */
        fun merge(fast: AppVersionInfo?, exact: AppVersionInfo?): AppVersionInfo? = when {
            fast == null -> exact
            exact == null -> fast
            else -> exact.copy(
                versionName = fast.versionName ?: exact.versionName,
                versionCode = if (fast.versionCode != 0L) fast.versionCode else exact.versionCode,
                minSdk = if (fast.minSdk > 1) fast.minSdk else exact.minSdk,
                targetSdk = if (fast.targetSdk > 1) fast.targetSdk else exact.targetSdk,
                compileSdk = fast.compileSdk ?: exact.compileSdk,
                hasNativeLibs = fast.hasNativeLibs || exact.hasNativeLibs,
            )
        }
    }
}

/** What the card shows. Always ends in [Ready] or [Failed]. */
sealed interface VersionState {
    data object Loading : VersionState
    /** [refining] = PackageManager values shown, the exact manifest read is still running. */
    data class Ready(val info: AppVersionInfo, val refining: Boolean = false) : VersionState
    data class Failed(val reason: String) : VersionState
}

object VersionInfoLoader {
    const val DEFAULT_TIMEOUT_MS = 8_000L

    /**
     * [fast] (PackageManager) first, then [reader] in the background with a hard [timeoutMs]: a reader that hangs
     * or ignores interruption is abandoned, so the flow always completes.
     */
    fun load(
        apks: List<File>,
        fast: () -> AppVersionInfo?,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        reader: (List<File>) -> AppVersionInfo = AppVersionInfo::readManifest,
    ): Flow<VersionState> = flow {
        emit(VersionState.Loading)
        val quick = runCatching { fast() }.getOrNull()
        if (quick != null) emit(VersionState.Ready(quick, refining = true))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val job = scope.async { runCatching { reader(apks) } }
        val exact: Result<AppVersionInfo>? = try { withTimeoutOrNull(timeoutMs) { job.await() } } finally { scope.cancel() }
        val ok = exact?.getOrNull()
        when {
            ok != null -> emit(VersionState.Ready(AppVersionInfo.merge(quick, ok)!!, refining = false))
            quick != null -> emit(VersionState.Ready(quick, refining = false))
            exact == null -> emit(VersionState.Failed("timeout after ${timeoutMs / 1000} s"))
            else -> emit(VersionState.Failed(exact.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "unknown error"))
        }
    }.flowOn(Dispatchers.IO)
}
