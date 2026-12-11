package com.milad.micloner.engine

import com.milad.micloner.stub.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** v1.4.1: #24 clone from .mcdata, #31 OBB plan, tags. */
class V141Test {

    private val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10, 1, 2, 3)

    private fun manifest(extras: Map<String, Any?> = emptyMap(), original: String = "org.telegram.plus", clonePkg: String = "org.telegram.plut"): String {
        val m = Json.map()
        m["format"] = "micloner-appdata"; m["formatVersion"] = 1L; m["createdAt"] = "2026-12-07T00:00:00Z"
        m["creator"] = Json.map().also { it["pkg"] = "com.milad.micloner"; it["versionName"] = "1.4.1" }
        m["source"] = Json.map().also {
            it["packageName"] = clonePkg; it["originalPackage"] = original; it["cloneIndex"] = 2L; it["label"] = "Plus work"
            it["versionCode"] = 5000L; it["versionName"] = "13.4.3.0"; it["targetSdk"] = 35L
        }
        m.putAll(extras)
        return Json.write(m)
    }

    private val record = """{"clonePackage":"org.telegram.plut","sourcePackage":"org.telegram.plus","label":"Plus work","index":2,"optionsJson":"{}","identityJson":null}"""

    // ------------------------------------------------------------------ #24

    @Test fun parsesOldManifestWithoutRecord() {
        val s = CloneFromData.parse(manifest())
        assertEquals("org.telegram.plut", s.clonePackage)
        assertEquals("org.telegram.plus", s.originalPackage)
        assertEquals("Plus work", s.label)
        assertEquals(2, s.cloneIndex)
        assertEquals(5000L, s.versionCode)
        assertFalse(s.hasRecord)
        assertNull(s.iconPng)
        assertEquals("1.4.1", s.creatorVersion)
    }

    @Test fun parsesNewManifestWithRecordIconAndGroup() {
        val extras = CloneFromData.manifestExtras(record, png, """{"id":"g1","name":"Work","color":-16711936}""")
        val s = CloneFromData.parse(manifest(extras))
        assertTrue(s.hasRecord)
        assertEquals("Plus work", Json.str(Json.obj(Json.parse(s.record!!)), "label"))
        assertArrayEquals(png, s.iconPng)
        assertEquals("Work", Json.str(Json.obj(Json.parse(s.group!!)), "name"))
    }

    @Test fun ignoresRecordOfAnotherApp() {
        val other = record.replace("\"sourcePackage\":\"org.telegram.plus\"", "\"sourcePackage\":\"com.evil.app\"")
        val s = CloneFromData.parse(manifest(CloneFromData.manifestExtras(other, null, null)))
        assertFalse(s.hasRecord)
    }

    @Test fun ignoresIconThatIsNotPng() {
        val s = CloneFromData.parse(manifest(CloneFromData.manifestExtras(null, byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9), null)))
        assertNull(s.iconPng)
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsForeignJson() { CloneFromData.parse("""{"format":"something"}""") }
    @Test(expected = IllegalArgumentException::class) fun rejectsBadPackage() { CloneFromData.parse(manifest(clonePkg = "../../etc")) }
    @Test(expected = IllegalArgumentException::class) fun rejectsGarbage() { CloneFromData.parse("not json") }

    @Test fun planReusesFreeOriginalClonePackage() {
        val s = CloneFromData.parse(manifest(CloneFromData.manifestExtras(record, null, null)))
        val p = CloneFromData.plan(s, installedOriginalVc = 5000, taken = { false }, fallbacks = listOf("org.telegram.plur"))
        assertEquals("org.telegram.plut", p.targetPackage)
        assertTrue(p.samePackage)
        assertTrue(p.blocks.isEmpty())
        assertTrue(p.warnings.isEmpty())
    }

    @Test fun planPicksFirstFreeFallbackWhenTaken() {
        val s = CloneFromData.parse(manifest())
        val taken = setOf("org.telegram.plut", "org.telegram.plur")
        val p = CloneFromData.plan(s, 6000, { it in taken }, listOf("org.telegram.plur", "org.telegram.plus", "org.telegram.pluv"))
        assertEquals("org.telegram.pluv", p.targetPackage) // never the original itself
        assertFalse(p.samePackage)
        assertEquals(listOf("no_options", "new_package"), p.warnings)
    }

    @Test fun planBlocksMissingOriginalOlderAppAndNoName() {
        val s = CloneFromData.parse(manifest())
        assertEquals(listOf("original_missing"), CloneFromData.plan(s, null, { false }, emptyList()).blocks)
        assertEquals(listOf("older_version"), CloneFromData.plan(s, 4999, { false }, emptyList()).blocks)
        assertEquals(listOf("no_name"), CloneFromData.plan(s, 5000, { true }, listOf("a.b")).blocks)
    }

    @Test fun mcdataRoundTripCarriesTheCloneRecord() {
        val key = KeySource.Password("correct horse".toCharArray(), iterations = 20_000)
        val bytes = ByteArrayOutputStream().also { out ->
            val w = McDataWriter(out, listOf(key))
            w.putManifest(manifest(CloneFromData.manifestExtras(record, png, null)))
            val data = "hello".toByteArray()
            w.putFile("ce/shared_prefs/a.xml", data.size.toLong(), 384, 0, ByteArrayInputStream(data))
            w.finish()
        }.toByteArray()
        val (json, ix) = McDataReader.verify(ByteArrayInputStream(bytes), key)
        val s = CloneFromData.parse(json)
        assertTrue(s.hasRecord); assertArrayEquals(png, s.iconPng)
        assertEquals(1, ix.fileCount())
    }

    // ------------------------------------------------------------------ #31

    @Test fun obbNamesFollowTheClonePackage() {
        assertEquals("main.12.com.game.clonf.obb", ObbPlan.targetName("main.12.com.game.clone.obb", "com.game.clone", "com.game.clonf"))
        assertEquals("patch.3.x.y.obb", ObbPlan.targetName("patch.3.a.b.obb", "a.b", "x.y"))
        // another app's name or a free-form file keeps its name
        assertEquals("main.1.other.pkg.obb", ObbPlan.targetName("main.1.other.pkg.obb", "a.b", "x.y"))
        assertEquals("data.bin", ObbPlan.targetName("data.bin", "a.b", "x.y"))
    }

    @Test fun obbPlanSkipsUnsafeNamesAndPutsMainFirst() {
        val p = ObbPlan.plan(listOf("patch.2.a.b.obb" to 10L, "main.2.a.b.obb" to 1000L, "../x" to 1L, "we ird" to 1L, "extra.dat" to 5L), "a.b", "a.c")
        assertEquals(listOf("main.2.a.c.obb", "extra.dat", "patch.2.a.c.obb"), p.map { it.targetName })
        assertTrue(p.first().renamed)
    }

    @Test fun obbPathsAreValidated() {
        assertEquals("/storage/emulated/0/Android/obb/a.b/main.1.a.b.obb", ObbPlan.file(0, "a.b", "main.1.a.b.obb"))
        assertTrue(ObbPlan.isObbFile("/storage/emulated/10/Android/obb/a.b/main.1.a.b.obb"))
        assertFalse(ObbPlan.isObbFile("/storage/emulated/0/Android/obb/a.b/../../data"))
        assertFalse(ObbPlan.isObbFile("/data/data/a.b/x"))
        assertTrue(ObbPlan.isObbDir("/storage/emulated/0/Android/obb/a.b"))
        assertFalse(ObbPlan.isObbDir("/storage/emulated/0/Android/obb/.."))
        runCatching { ObbPlan.file(0, "a.b", "../x") }.let { assertTrue(it.isFailure) }
        runCatching { ObbPlan.dir(0, "a;rm") }.let { assertTrue(it.isFailure) }
    }

    @Test fun xapkObbEntries() {
        val names = listOf("base.apk", "Android/obb/com.game/main.7.com.game.obb", "Android/obb/com.other/main.1.com.other.obb", "Android/obb/com.game/sub/x.obb", "icon.png")
        assertEquals(listOf("Android/obb/com.game/main.7.com.game.obb" to "main.7.com.game.obb"), ObbPlan.xapkEntries(names, "com.game"))
        assertEquals(2, ObbPlan.xapkEntries(names, null).size)
    }

    @Test fun shellOutputParsing() {
        assertEquals(listOf("main.1.a.b.obb", "patch.1.a.b.obb"), ObbPlan.parseNames("main.1.a.b.obb\npatch.1.a.b.obb\n\n"))
        assertEquals(123456789L, ObbPlan.parseSize("123456789\n"))
        assertNull(ObbPlan.parseSize("stat: No such file"))
        assertEquals("a".repeat(64), ObbPlan.parseSha("${"A".repeat(64)}  /storage/emulated/0/x"))
        assertNull(ObbPlan.parseSha("sha256sum: x: No such file"))
    }

    // ------------------------------------------------------------------ tags

    @Test fun tagsAreCleanedAndDeduplicated() {
        assertEquals(listOf("Work", "games", "2fa"), CloneTags.parse(" Work , games،#2fa, work,  "))
        assertEquals(CloneTags.MAX_LEN, CloneTags.normalize("x".repeat(100))!!.length)
        assertEquals(CloneTags.MAX_TAGS, CloneTags.clean((1..20).map { "t$it" }).size)
        assertNull(CloneTags.normalize("  #  "))
    }

    @Test fun tagFilterIsAndCaseInsensitive() {
        assertTrue(CloneTags.matches(listOf("Work", "Games"), listOf("work")))
        assertTrue(CloneTags.matches(listOf("Work", "Games"), emptyList()))
        assertFalse(CloneTags.matches(listOf("Work"), listOf("work", "games")))
        assertEquals(listOf("a", "B", "c"), CloneTags.all(listOf(listOf("c", "B"), listOf("a", "b"))))
    }
}
