package com.milad.micloner.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/** v2.2.1: install-cancel classification, bidi isolates for mixed Persian/Latin text, saving a built clone. */
class V221Test {

    // ---- InstallOutcome ----------------------------------------------------------------------------------------

    @Test
    fun userCancelIsNotAFailure() {
        // exactly what the HyperOS device reported when Cancel was pressed on the install dialog
        assertTrue(InstallOutcome.isUserCancel(3, "aborted|INSTALL_FAILED_ABORTED: User rejected permissions"))
        assertTrue(InstallOutcome.isUserCancel(3, "aborted|"))
        assertTrue(InstallOutcome.isUserCancel(1, "failure|INSTALL_FAILED_ABORTED: User rejected permissions"))
        assertTrue(InstallOutcome.isUserCancel(InstallOutcome.STATUS_ABORTED, null))
        assertEquals("install_aborted", InstallOutcome.errorCode("aborted|INSTALL_FAILED_ABORTED: x"))
    }

    @Test
    fun realInstallProblemsStayFailures() {
        assertFalse(InstallOutcome.isUserCancel(1, "failure|INSTALL_FAILED_INTERNAL_ERROR"))
        assertFalse(InstallOutcome.isUserCancel(6, "storage|INSTALL_FAILED_INSUFFICIENT_STORAGE"))
        assertFalse(InstallOutcome.isUserCancel(3, "storage|INSUFFICIENT_STORAGE while aborted"))
        assertFalse(InstallOutcome.isUserCancel(5, "conflict|INSTALL_FAILED_UPDATE_INCOMPATIBLE"))
        assertFalse(InstallOutcome.isUserCancel(4, "invalid|INSTALL_PARSE_FAILED_NO_CERTIFICATES"))
        assertFalse(InstallOutcome.isUserCancel(2, "blocked|"))
        assertFalse(InstallOutcome.isUserCancel(-1, "createSession failed"))
    }

    // ---- TextBidi ------------------------------------------------------------------------------------------------

    @Test
    fun isolatesKeepPersianSentencesRightToLeft() {
        val size = "۷۱ MB"
        // unwrapped, the Latin unit decides the direction of the whole line (the v2.2.0 bug)
        assertEquals(false, TextBidi.firstStrongIsRtl("$size/ثانیه"))
        assertEquals(true, TextBidi.firstStrongIsRtl(TextBidi.isolate(size) + "/ثانیه"))
        // "APK ۲ از ۳" with the Latin word isolated reads right-to-left
        assertEquals(true, TextBidi.firstStrongIsRtl("${TextBidi.LRI}APK${TextBidi.PDI} ۲ از ۳"))
        assertNull(TextBidi.firstStrongIsRtl("۶۸٪"))
    }

    @Test
    fun isolateAndJoin() {
        assertEquals("", TextBidi.isolate(""))
        val once = TextBidi.isolate("Wepod")
        assertEquals("\u2068Wepod\u2069", once)
        assertEquals(once, TextBidi.isolate(once))
        val line = TextBidi.join(listOf("Simple Sandbox", "", "امضا و هم‌ترازی"), rtl = true)
        assertEquals('\u200F', line.first())
        assertEquals(true, TextBidi.firstStrongIsRtl(line))
        assertEquals(2, line.count { it == TextBidi.PDI })
        assertEquals(false, TextBidi.firstStrongIsRtl(TextBidi.join(listOf("ساخت", "x"), rtl = false)))
        assertEquals("", TextBidi.join(listOf("", ""), rtl = true))
    }

    // ---- BuiltCloneExport ---------------------------------------------------------------------------------------

    @Test
    fun fileNamesAndExtensions() {
        val one = listOf(File("base.apk"))
        val set = listOf(File("base.apk"), File("split_1.apk"), File("split_2.apk"))
        assertEquals("Simple Sandbox 2-clone.apk", BuiltCloneExport.fileName("Simple Sandbox 2", one))
        assertEquals("Simple Sandbox 2-clone.apks", BuiltCloneExport.fileName("Simple Sandbox 2", set))
        assertEquals("a_b-clone.apk", BuiltCloneExport.fileName("a/b", one))
        assertEquals("clone-clone.apks", BuiltCloneExport.fileName("  ", set))
        assertEquals("ویپاد-clone.apk", BuiltCloneExport.fileName("ویپاد", one))
        assertEquals(listOf("base.apk", "split_1.apk", "part_2_base.apk"),
            BuiltCloneExport.entryNames(listOf(File("a/base.apk"), File("split_1.apk"), File("b/base.apk"))))
    }

    @Test
    fun splitSetIsSavedAsAnApksZipTheImportReads() {
        val dir = Files.createTempDirectory("v221").toFile()
        try {
            val parts = listOf("base.apk", "split_1.apk", "split_2.apk").mapIndexed { i, n ->
                File(dir, n).apply { writeBytes(ByteArray(70_000 + i * 13) { (it * (i + 3)).toByte() }) }
            }
            val out = ByteArrayOutputStream()
            var last = 0L
            BuiltCloneExport.write(parts, out) { d, t -> assertTrue(d <= t); last = d }
            assertEquals(parts.sumOf { it.length() }, last)
            val read = LinkedHashMap<String, ByteArray>()
            ZipInputStream(out.toByteArray().inputStream()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    assertEquals(ZipEntry.STORED, e.method)
                    read[e.name] = z.readBytes()
                }
            }
            assertEquals(parts.map { it.name }, read.keys.toList())
            parts.forEach { assertArrayEquals(it.readBytes(), read[it.name]) }
            // Mi Cloner's own bundle import picks every APK entry of such a zip
            assertEquals(parts.map { it.name }.sorted(), BundleReader.pickEntries(read.keys.toList()).sorted())

            val single = ByteArrayOutputStream()
            BuiltCloneExport.write(parts.take(1), single)
            assertArrayEquals(parts[0].readBytes(), single.toByteArray())
        } finally { dir.deleteRecursively() }
    }

    // ---- LogTriage -------------------------------------------------------------------------------------------------

    @Test
    fun reportKeepsErrorLinesAndHidesAssetNoise() {
        val noise = (1..500).joinToString("\n") {
            "12-13 13:20:25.513 21136 21147 W .milad.micloner: ApkAssets: Deleting an ApkAssets object '<empty> and /data/app/x$it/base.apk' with 1 weak references"
        }
        val err = "12-13 13:20:30.000 21136 21136 E AndroidRuntime: boom"
        val icon = "12-13 13:21:58.154 21136 21201 W Bitmap  : Called getDensity() on a recycle()'d bitmap! This is undefined behavior!"
        val r = LogTriage.filter("$err\n$noise\n$icon")
        assertEquals(1, r.errors)
        assertEquals(listOf(err), r.errorLines)
        assertEquals(501, r.noiseHidden)
        assertFalse(r.text.contains("ApkAssets"))
    }
}
