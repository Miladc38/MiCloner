package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

/**
 * v1.7.7 manual probe (research/18 §7): full clone of a real APK set with "Remove ads" + "Allow screenshots", then a
 * static verification of the output. ADS_APK_DIR=<dir with base.apk [+ split_*.apk]> ADS_OUT_DIR=<dir>.
 */
class RealApkProbeAds {
    private val dir = System.getenv("ADS_APK_DIR")?.takeIf { it.isNotEmpty() }?.let(::File)
    private val out = System.getenv("ADS_OUT_DIR")?.takeIf { it.isNotEmpty() }?.let(::File)

    @Test
    fun probe() = runBlocking {
        Assume.assumeTrue(dir != null && dir.isDirectory && out != null)
        out!!.mkdirs()
        val apks = dir!!.listFiles { f -> f.name.endsWith(".apk") }!!.sortedBy { if (it.name.startsWith("base")) 0 else 1 }
        val rt = File(System.getProperty("rtDex")).readBytes()
        val stub = System.getProperty("stubDex")?.let(::File)?.takeIf { it.isFile }
        val orig = ApkReader.read(apks[0])
        val cands = CompatPackageName.candidates(orig.packageName)
        val req = CloneRequest(apks, cands.first(), packageCandidates = cands,
            tweaks = ManifestTweaks(removeAdComponents = true),
            dataStub = stub?.let { DataStubSpec(it.readBytes(), "com.milad.micloner", "00".repeat(32)) },
            stubProps = mapOf("ui.allowShots" to "1"),
            codePatch = CodePatchSpec(removeAds = true, allowShots = true, rtDex = rt))
        val key = FixedKeys.forPackage(cands.first())
        val t0 = System.currentTimeMillis()
        val ev = CloneEngine(key).clone(req, File(out, "work")).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw it.error }
        val r = ev.filterIsInstance<CloneEvent.Finished>().single().result
        println("clone ${r.originalPackage} → ${r.newPackage} in ${System.currentTimeMillis() - t0} ms")
        r.apks.forEachIndexed { i, f -> f.copyTo(File(out, if (i == 0) "base.apk" else "split_$i.apk"), true) }
        println(r.report.summary())
        r.report.log.filter { "code" in it || "ad:" in it || "ad-wait" in it || "screenshot" in it || "WARN" in it || "runtime" in it }.forEach { println("  $it") }

        // ---- static verification on the OUTPUT files ----
        val dexes = r.apks.flatMap { f -> ZipFile(f).use { z -> z.entries().asSequence().filter { Regex("classes\\d*\\.dex").matches(it.name) }
            .map { e -> e.name to z.getInputStream(e).use { it.readBytes() } }.toList() } }
        val app = dexes.filter { !StubInjector.isStubDex(it.second) && !DexPatcher.isRtDex(it.second) }.map { it.second }
        val rtIn = dexes.filter { DexPatcher.isRtDex(it.second) }.map { it.first }
        val v = DexPatcher.verify(app, planOf(apks))
        println("ad-wait: texts ${r.report.adWaitTexts}, call sites ${r.report.adWaitSites}, methods ${v.adWaitMethods}, left ${v.adWaitLeft}; asset " +
            (ZipFile(r.apks[0]).use { z -> z.getEntry(AdGate.ASSET)?.let { e -> String(z.getInputStream(e).readBytes()).trim().replace('\n', ' ') } } ?: "none"))
        println("verify: secure call sites left ${v.secureLeft.size} ${v.secureLeft.take(5)}; LayoutParams writes unmasked ${v.lpLeft}; ad entry points left ${v.adLeft}; CloneRt refs ${v.rtRefs}; rt dex $rtIn")
        // every CloneRt method referenced exists in the rt dex with the same descriptor
        val rtDex = DexBackedDexFile(Opcodes.getDefault(), rt)
        val rtMethods = rtDex.classes.flatMap { c -> c.methods.map { "${c.type}->${it.name}(" + it.parameterTypes.joinToString("") + ")" + it.returnType } }.toSet()
        val missing = HashSet<String>()
        for (b in app) for (c in DexBackedDexFile(Opcodes.forDexVersion(String(b, 4, 3).toInt()), b).classes) for (m in c.methods) {
            val impl = m.implementation ?: continue
            for (i in impl.instructions) if (i is ReferenceInstruction) (i.reference as? MethodReference)?.let { mr ->
                if (mr.definingClass == DexPatcher.RT) { val k = "${mr.definingClass}->${mr.name}(" + mr.parameterTypes.joinToString("") + ")" + mr.returnType; if (k !in rtMethods) missing += k }
            }
        }
        println("CloneRt references not in rt dex: $missing")
        File(out, "verify.txt").writeText(buildString {
            append(r.report.summary()); append("\nadWaitMethods=${v.adWaitMethods}\nadWaitLeft=${v.adWaitLeft}\nsecureLeft=${v.secureLeft}\nlpLeft=${v.lpLeft}\nadLeft=${v.adLeft}\nrtRefs=${v.rtRefs}\nrtDex=$rtIn\nmissing=$missing\n")
            r.report.log.forEach { append(it).append('\n') }
        })
        assertTrue(missing.isEmpty())
        assertEquals(0, v.adLeft.size)
        assertEquals(0, v.adWaitLeft.size)
        assertTrue(rtIn.isNotEmpty())
    }

    private var cached: DexPatcher.Plan? = null
    private fun planOf(apks: List<File>): DexPatcher.Plan = cached ?: DexPatcher.plan(apks.flatMap { f -> ZipFile(f).use { z -> z.entries().asSequence()
        .filter { Regex("classes\\d*\\.dex").matches(it.name) }.map { e -> z.getInputStream(e).use { it.readBytes() } }.toList() } }, true, true,
        AdGate.adWaitIds(apks.mapNotNull { f -> ZipFile(f).use { z -> z.getEntry("resources.arsc")?.let { e -> z.getInputStream(e).use { it.readBytes() } } } }).keys).also { cached = it }
}
