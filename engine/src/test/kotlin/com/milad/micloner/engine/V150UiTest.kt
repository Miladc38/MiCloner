package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.flow.toList

/** v1.5.0 #65 name templates, #69 theme kit. */
class V150UiTest {
    private val v = NameTemplate.Vars(app = "Telegram", n = 3, tag = "Work", group = null, version = "11.2", date = "2026-12-08")

    @Test fun nameTemplates() {
        assertEquals("Telegram", NameTemplate.render("{app}", v))
        assertEquals("Telegram 3", NameTemplate.render("{app} {n}", v))
        assertEquals("Telegram 03", NameTemplate.render("{app} {nn}", v))
        assertEquals("۳ Telegram", NameTemplate.render("{n:fa} {app}", v))
        assertEquals("Telegram – Work", NameTemplate.render("{app} – {tag}", v))
        // empty values take their separator with them
        assertEquals("Telegram", NameTemplate.render("{app} · {group}", v))
        assertEquals("Telegram", NameTemplate.render("{app} ({group})", v))
        assertEquals("Telegram 11.2", NameTemplate.render("{App} {VERSION}", v))
        // unknown placeholders stay, blank template = {app}
        assertEquals("Telegram {foo}", NameTemplate.render("{app} {foo}", v))
        assertEquals("Telegram", NameTemplate.render("  ", v))
        assertEquals("Telegram", NameTemplate.render("{group}", v))
        assertTrue(NameTemplate.hasNumber("{app} {nn}")); assertFalse(NameTemplate.hasNumber("{app} – {tag}"))
        for (p in NameTemplate.PRESETS) assertTrue(p, NameTemplate.render(p, v).isNotBlank())
    }

    @Test fun mcuHctRoundTripsSrgb() {
        // Material Color Utilities port: HCT → ARGB → HCT is stable and solves to the requested tone
        for (argb in intArrayOf(0xFF2E4AA8.toInt(), 0xFFB3123A.toInt(), 0xFF0E9F95.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt())) {
            val h = com.milad.micloner.engine.color.Hct.fromInt(argb)
            assertEquals(argb, h.toInt())
        }
        val t = com.milad.micloner.engine.color.TonalPalette.fromHueAndChroma(282.0, 40.0)
        assertEquals(100.0, com.milad.micloner.engine.color.ColorUtils.lstarFromArgb(t.tone(100)), 0.5)
        assertEquals(40.0, com.milad.micloner.engine.color.ColorUtils.lstarFromArgb(t.tone(40)), 0.5)
    }

    @Test fun everyPresetIsReadableInLightAndDark() {
        val pairs = listOf("primary" to "onPrimary", "primaryContainer" to "onPrimaryContainer", "secondaryContainer" to "onSecondaryContainer",
            "tertiary" to "onTertiary", "surface" to "onSurface", "surfaceContainerHigh" to "onSurface", "surfaceVariant" to "onSurfaceVariant",
            "error" to "onError", "background" to "onBackground")
        val custom = ThemeKit.Spec("my:x", "Mine", 0xFFFF00FF.toInt(), 0xFF00FF00.toInt(), null, ThemeKit.Style.VIBRANT, 1.5f, 1f, true, 1f)
        for (spec in ThemeKit.PRESETS + custom) for (dark in listOf(false, true)) {
            val s = ThemeKit.scheme(spec, dark)
            assertEquals(39, s.size)
            for ((bg, fg) in pairs) {
                val r = ThemeKit.contrast(s.getValue(bg), s.getValue(fg))
                assertTrue("${spec.id} dark=$dark $fg on $bg = $r", r >= 4.5)
            }
            // surfaces step in the right direction
            val low = com.milad.micloner.engine.color.ColorUtils.lstarFromArgb(s.getValue("surfaceContainerLow"))
            val high = com.milad.micloner.engine.color.ColorUtils.lstarFromArgb(s.getValue("surfaceContainerHighest"))
            assertTrue(spec.id, if (dark) high > low else high < low)
        }
        assertEquals(10, ThemeKit.PRESETS.map { it.id }.toSet().size)
        assertEquals("ayineh", ThemeKit.PRESETS.first().id)
    }

    /** #78 patch once, sign many: the 2nd clone of the same source reuses the analysis and still gets its own rename + signature. #80 timings. */
    @Test fun batchReusesSourceAnalysisAndRecordsTimings() = kotlinx.coroutines.runBlocking {
        val fixture = java.io.File(javaClass.classLoader.getResource("fixture.apk")!!.toURI())
        val work = java.nio.file.Files.createTempDirectory("batch").toFile()
        val key = SigningKeyStore(java.io.File(work, "key.p12"), "pw".toCharArray()).loadOrCreate()
        SourceAnalysis.clear()
        suspend fun build(pkg: String): CloneResult {
            val ev = CloneEngine(key).clone(CloneRequest(listOf(fixture), pkg, deepRewrite = true), java.io.File(work, pkg)).toList()
            ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw it.error }
            return ev.filterIsInstance<CloneEvent.Finished>().single().result
        }
        val a = build("com.example.fixture.clone1")
        val b = build("com.example.fixture.clone2")
        assertFalse(a.report.analysisCached); assertTrue(b.report.analysisCached)
        assertEquals("com.example.fixture.clone2", ApkReader.read(b.apks.first()).packageName)
        assertEquals(a.report.deepRewrite, b.report.deepRewrite)
        assertEquals(a.report.dexStringsPatched, b.report.dexStringsPatched)
        for (k in listOf("prepare", "analyse manifests", "dex scan", "read APK", "manifest", "write", "sign", "total")) assertTrue(k, k in a.report.timings)
        assertTrue("analysis (cached)" in b.report.timings)
        // a changed source file is never served from the cache
        val copy = java.io.File(work, "copy.apk").also { fixture.copyTo(it) }
        val ev = CloneEngine(key).clone(CloneRequest(listOf(copy), "com.example.fixture.clone3", deepRewrite = true), java.io.File(work, "c3")).toList()
        assertFalse(ev.filterIsInstance<CloneEvent.Finished>().single().result.report.analysisCached)
        SourceAnalysis.clear()
    }
}
