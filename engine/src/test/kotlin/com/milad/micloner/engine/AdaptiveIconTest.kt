package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import javax.imageio.ImageIO

/** v1.3.1 S9: adaptive + monochrome icon output, append-only table edit. */
class AdaptiveIconTest {
    private val sample: File = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")
    private fun png(size: Int) = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB), "png", it) }.toByteArray()
    private fun entry(f: File, name: String): ByteArray? = ZipFile(f).use { z -> z.getEntry(name)?.let { e -> z.getInputStream(e).use { it.readBytes() } } }

    private fun aapt2(): File? = File(System.getenv("ANDROID_HOME") ?: "/workspace/tools/android-sdk", "build-tools").listFiles()
        ?.sortedByDescending { it.name }?.map { File(it, "aapt2") }?.firstOrNull { it.canExecute() }

    private fun run(vararg cmd: String): String {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText(); p.waitFor(); return out
    }

    @Test
    fun writesAdaptiveIconWithMonochrome() = runBlocking {
        val dir = File("build/adaptive").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(dir, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val ad = AdaptiveIconPngs(
            foreground = ADAPTIVE_LAYER_PX.mapValues { png(it.value) },
            background = ADAPTIVE_LAYER_PX.mapValues { png(it.value) },
            monochrome = ADAPTIVE_LAYER_PX.mapValues { png(it.value) },
        )
        val icon = IconPngs(ICON_DENSITIES.mapValues { png(it.value) }, ad)
        val ev = CloneEngine(key).clone(CloneRequest(listOf(sample), "com.example.hello.clone8", icon = icon), dir).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        val res = ev.filterIsInstance<CloneEvent.Finished>().single().result
        val out = res.apks.single()
        assertTrue(ApkVerifier.Builder(out).build().verify().isVerified)

        // table: original bytes untouched except package name + appended entries (spec grows by exactly 4)
        val before = ArscPatcher.describe(entry(sample, "resources.arsc")!!).associate { it.first to it.second }
        val after = ArscPatcher.describe(entry(out, "resources.arsc")!!).associate { it.first to it.second }
        val iconType = listOf("drawable", "mipmap").first { it in before }
        assertEquals(before[iconType]!! + 4, after[iconType])

        // compiled adaptive-icon XML references fg / bg / mono ids right after the icon id
        val xml = ResXmlDocument().apply { readBytes(entry(out, CloneEngine.ADAPTIVE_XML_PATH)!!.inputStream()) }
        val root = xml.documentElement
        assertEquals("adaptive-icon", root.name)
        val refs = listOf("background", "foreground", "monochrome").map { tag ->
            root.listElements(tag).single().searchAttributeByResourceId(AdaptiveIconXml.ID_DRAWABLE).data
        }
        assertEquals(listOf(res.report.iconResId + 2, res.report.iconResId + 1, res.report.iconResId + 3), refs)

        // the platform tool agrees (when available in this environment)
        aapt2()?.let { a ->
            val tree = run(a.path, "dump", "xmltree", "--file", CloneEngine.ADAPTIVE_XML_PATH, out.path)
            assertTrue(tree, tree.contains("adaptive-icon") && tree.contains("monochrome") && tree.contains("android:drawable"))
            val table = run(a.path, "dump", "resources", out.path)
            assertTrue(table.lines().filter { it.contains("mi_cloner_clone_icon") }.joinToString("\n"), table.contains("anydpi-v26"))
            val badging = run(a.path, "dump", "badging", out.path)
            assertTrue(badging, badging.contains("package: name='com.example.hello.clone8'"))
        }
        ApkModule.loadApkFile(out).use { m ->
            m.setLoadDefaultFramework(false)
            assertEquals(res.report.iconResId, m.androidManifest.applicationElement.searchAttributeByResourceId(ManifestPatcher.ID_ICON).data)
        }
    }

    @Test
    fun flatIconStillWorksWithoutLayers() = runBlocking {
        val dir = File("build/adaptive-flat").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(dir, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val ev = CloneEngine(key).clone(CloneRequest(listOf(sample), "com.example.hello.clone9", icon = IconPngs(ICON_DENSITIES.mapValues { png(it.value) })), dir).toList()
        val out = ev.filterIsInstance<CloneEvent.Finished>().single().result.apks.single()
        assertEquals(null, entry(out, CloneEngine.ADAPTIVE_XML_PATH))
    }
}
