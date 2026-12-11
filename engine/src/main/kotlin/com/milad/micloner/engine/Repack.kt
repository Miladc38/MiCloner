package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import com.reandroid.archive.ByteInputSource
import com.reandroid.arsc.chunk.TableBlock
import java.io.File
import java.util.zip.ZipEntry

/**
 * v1.3.2 S14 rollback: re-signs an already-built clone (base + splits) with a new versionCode and the clone's key, so the
 * saved previous version installs as an UPDATE over the newer one (Android refuses downgrades) and the data stays.
 * Nothing else changes: the manifest gets the versionCode only; resources.arsc is copied byte-exact (STORED).
 */
object Repack {
    fun withVersionCode(apks: List<File>, versionCode: Int, key: SigningKey, outDir: File): List<File> {
        require(apks.isNotEmpty())
        outDir.deleteRecursively(); outDir.mkdirs()
        val out = ArrayList<File>()
        var minSdk = 21
        for ((i, src) in apks.withIndex()) {
            val unsigned = File(outDir, "u_$i.apk")
            val signed = File(outDir, if (i == 0) "base.apk" else "split_$i.apk")
            val m = SafeApk.load(src)
            try {
                m.setLoadDefaultFramework(false)
                val man = m.androidManifest ?: throw CloneException(CloneException.Kind.PARSE, "${src.name} has no manifest")
                if (i == 0) minSdk = man.minSdkVersion ?: 21
                man.setVersionCode(versionCode)
                man.refreshFull()
                if (m.zipEntryMap.contains(TableBlock.FILE_NAME)) {
                    val arsc = m.getInputSource(TableBlock.FILE_NAME)!!.openStream().use { it.readBytes() }
                    m.removeInputSource(TableBlock.FILE_NAME)
                    m.add(ByteInputSource(arsc, TableBlock.FILE_NAME).apply { method = ZipEntry.STORED })
                }
                m.setApkSignatureBlock(null)
                m.zipEntryMap.listInputSources().map { it.alias }.filter { n ->
                    val u = n.uppercase()
                    u.startsWith("META-INF/") && (u.endsWith(".SF") || u.endsWith(".RSA") || u.endsWith(".DSA") || u.endsWith(".EC") || u == "META-INF/MANIFEST.MF")
                }.forEach { m.removeInputSource(it) }
                ZipMethods.sync(m)
                m.writeApk(unsigned)
            } finally { runCatching { m.close() } }
            ApkSigning.sign(unsigned, signed, key, minSdk)
            unsigned.delete()
            out += signed
        }
        return out
    }
}

/**
 * v1.6.0: ARSCLib decides STORED/DEFLATED at write time from the paths that were stored when the APK was LOADED
 * (ApkModule.updateUncompressedFiles), not from each entry's own method. A replaced or new entry we mark STORED (the
 * clone icon PNGs, resources.arsc of an app whose table was compressed, the helper dex of an app with uncompressed
 * dex) was therefore written compressed. Android 11+ refuses a compressed resources.arsc for targetSdk 30+, so e.g.
 * raising the target SDK of an older app failed to install. This makes the write follow each entry's method.
 */
object ZipMethods {
    fun sync(module: com.reandroid.apk.ApkModule): Int {
        val u = module.uncompressedFiles
        var stored = 0
        for (src in module.zipEntryMap.listInputSources()) {
            if (src.method == java.util.zip.ZipEntry.STORED) { u.addPath(src.alias); stored++ }
            else { u.removePath(src.alias); u.removePath(src.name) }
        }
        return stored
    }
}
