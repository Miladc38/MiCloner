package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * v1.7.0 (fuzz finding, research/15 §5): ARSCLib's archive reader trusts the end-of-central-directory record. With a
 * damaged EOCD (bad entry count / directory offset) `CentralFileDirectory.loadCentralFileHeaders` keeps reading past the
 * end of the file and never returns. Every APK is therefore opened with the JDK's strict zip reader first (it validates
 * the END and every CEN header and fails fast); only a structurally sound zip reaches ARSCLib.
 */
object SafeApk {
    class BadApkException(message: String, cause: Throwable? = null) : IOException(message, cause)

    private data class Key(val path: String, val length: Long, val modified: Long)
    private val checked = object : LinkedHashMap<Key, Boolean>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Boolean>?) = size > 256
    }

    /** Throws [BadApkException] when [file] is not a readable zip (damaged, truncated, not a zip). */
    fun check(file: File) {
        val key = Key(file.absolutePath, file.length(), file.lastModified())
        synchronized(checked) { if (checked[key] == true) return }
        if (!file.isFile) throw BadApkException("${file.name}: file not found")
        if (file.length() < 22) throw BadApkException("${file.name}: not a zip file (${file.length()} bytes)")
        try {
            ZipFile(file).use { z ->
                if (z.size() == 0) throw BadApkException("${file.name}: empty zip")
            }
        } catch (e: BadApkException) {
            throw e
        } catch (e: Exception) {
            throw BadApkException("${file.name} is damaged or not an APK (${e.javaClass.simpleName}: ${e.message})", e)
        }
        synchronized(checked) { checked[key] = true }
    }

    /** [ApkModule.loadApkFile] behind [check]. */
    fun load(file: File): ApkModule {
        check(file)
        return ApkModule.loadApkFile(file)
    }
}
