package com.milad.micloner.core

import android.content.Context
import java.io.File

/**
 * v1.9.4 working-file hygiene.
 *
 * A clone build writes scratch into cacheDir: the engine out dir and plan dir, the AntiSplit merge dir (which holds a
 * full copy of every split APK plus the merged APK — roughly the size of the app), export/share scratch, picked-APK
 * imports and the self-update download. Each build cleans its own out dir, but the merge dir and any orphans left by a
 * killed build were never swept, so a few de-licensed split clones could grow Mi Cloner to gigabytes.
 *
 * This purges every transient cache directory. It never touches rollback copies (filesDir/rollback — a feature), keys,
 * clone icons or the pending queue. Safe to call on launch when idle and from the "free up space" button in Settings.
 */
object StorageCleanup {
    /** Transient build/share scratch under cacheDir. */
    private val TRANSIENT = listOf("clone-work", "export", "picked", "update")

    private fun size(f: File): Long =
        if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else if (f.isFile) f.length() else 0L

    /** Bytes currently sitting in the transient build/share caches. */
    fun reclaimableBytes(c: Context): Long = TRANSIENT.sumOf { size(File(c.cacheDir, it)) }

    /** Delete the transient caches. Call only when no build is running. @return bytes freed. */
    fun freeUp(c: Context): Long {
        var freed = 0L
        for (name in TRANSIENT) {
            val d = File(c.cacheDir, name)
            if (!d.exists()) continue
            val n = size(d)
            if (d.deleteRecursively()) freed += n
        }
        runCatching { DiagnosticsLog.event(c, "cleanup", "freed $freed B of working files") }
        return freed
    }
}
