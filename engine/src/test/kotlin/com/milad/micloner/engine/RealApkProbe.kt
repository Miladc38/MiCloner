package com.milad.micloner.engine

import com.reandroid.apk.ApkModule
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assume
import org.junit.Test
import java.io.File

/** Manual probe on real APKs: REAL_APK_DIR=<dir with base.apk [+ split_*.apk]> OUT_DIR=<dir>. */
class RealApkProbe {
    private val dir = System.getenv("REAL_APK_DIR")?.let(::File)
    private val out = System.getenv("OUT_DIR")?.let(::File)

    @Test
    fun probe() = runBlocking {
        Assume.assumeTrue(dir != null && dir.isDirectory && out != null)
        out!!.mkdirs()
        val apks = dir!!.listFiles { f -> f.name.endsWith(".apk") }!!.sortedBy { if (it.name.startsWith("base")) 0 else 1 }
        val deepOnly = System.getenv("DEEP_ONLY") != null
        // 1) pure ARSCLib round trip, no changes
        if (!deepOnly) for ((i, a) in apks.withIndex()) {
            val m = ApkModule.loadApkFile(a)
            m.setLoadDefaultFramework(false)
            m.writeApk(File(out, "roundtrip_$i.apk"))
            m.close()
            println("roundtrip ${a.name} ok")
        }
        // 2) our engine, as the app calls it (label + icon + data stub)
        val key = SigningKeyStore(File(out, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val icon = IconPngs(ICON_DENSITIES.mapValues { java.io.ByteArrayOutputStream().also { o ->
            val img = java.awt.image.BufferedImage(it.value, it.value, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            javax.imageio.ImageIO.write(img, "png", o) }.toByteArray() })
        val stub = System.getProperty("stubDex")?.let(::File)?.takeIf { it.isFile }
        val orig = ApkReader.read(apks[0])
        val cands = CompatPackageName.candidates(orig.packageName)
        val deep = mapOf(
            // v1.3: compatible name + classified deep rewrite (in place where possible, full rewrite otherwise)
            "deep" to CloneRequest(apks, cands.first(), packageCandidates = cands, deepRewrite = true,
                tweaks = ManifestTweaks(linkMode = ManifestTweaks.LINKS_STRIP_VERIFIED)),
            "deepLegacy" to CloneRequest(apks, PackageNames.cloneName(orig.packageName, 3), deepRewrite = true),
        )
        val variants = if (deepOnly) deep else deep + mapOf(
            "plain" to CloneRequest(apks, PackageNames.cloneName(orig.packageName, 1)),
            "app" to CloneRequest(apks, PackageNames.cloneName(orig.packageName, 2), label = "Clone 2", icon = icon,
                dataStub = stub?.let { DataStubSpec(it.readBytes(), "com.milad.micloner", "00".repeat(32)) }),
        )
        for ((name, req) in variants) {
            val ev = CloneEngine(key).clone(req, File(out, "work_$name")).toList()
            ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw it.error }
            val r = ev.filterIsInstance<CloneEvent.Finished>().single().result
            r.apks.forEachIndexed { i, f -> f.copyTo(File(out, "${name}_$i.apk"), true) }
            println("$name: ${r.newPackage}\n${r.report.summary()}")
            r.report.log.filter { "rewritten" in it || "WARN" in it || "compatible" in it }.forEach { println("  $it") }
        }
    }
}
