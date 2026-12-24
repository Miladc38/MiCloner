package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.value.IntEncodedValue
import com.milad.micloner.stub.PrefsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V260DataEditorTest {
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")

    @Test
    fun roundTripsAllSixSharedPreferencesTypesAndEscaping() {
        val initial = listOf(
            PrefsXml.Entry("api_url", PrefsXml.TYPE_STRING, "https://example.com/?a=1&b=<tag>&c=\"q\"&d='s'", null),
            PrefsXml.Entry("empty_str", PrefsXml.TYPE_STRING, "", null),
            PrefsXml.Entry("dark_mode", PrefsXml.TYPE_BOOLEAN, "true", null),
            PrefsXml.Entry("max_retries", PrefsXml.TYPE_INT, "42", null),
            PrefsXml.Entry("last_sync", PrefsXml.TYPE_LONG, "1766563200000", null),
            PrefsXml.Entry("zoom", PrefsXml.TYPE_FLOAT, "1.25", null),
            PrefsXml.Entry("tags", PrefsXml.TYPE_STRING_SET, "", listOf("alpha", "beta & <gamma>", "")),
        )
        val xml = PrefsXml.serialize(initial)
        val parsed = PrefsXml.parse(xml)
        assertEquals(initial.size, parsed.size)

        val byKey = parsed.associateBy { it.key }
        assertEquals("https://example.com/?a=1&b=<tag>&c=\"q\"&d='s'", byKey["api_url"]!!.value)
        assertEquals("", byKey["empty_str"]!!.value)
        assertEquals("true", byKey["dark_mode"]!!.value)
        assertEquals(PrefsXml.TYPE_BOOLEAN, byKey["dark_mode"]!!.type)
        assertEquals("42", byKey["max_retries"]!!.value)
        assertEquals("1766563200000", byKey["last_sync"]!!.value)
        assertEquals("1.25", byKey["zoom"]!!.value)
        assertEquals(listOf("alpha", "beta & <gamma>", ""), byKey["tags"]!!.setValues)
    }

    @Test
    fun putRenameAndRemoveEntriesWorkCorrectly() {
        val base = PrefsXml.parse(
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <boolean name="flag" value="false" />
                <int name="count" value="3" />
            </map>
            """.trimIndent(),
        )
        val updated = PrefsXml.put(base, "count", PrefsXml.Entry("retry_count", PrefsXml.TYPE_INT, "9", null))
        assertEquals(2, updated.size)
        assertTrue(updated.none { it.key == "count" })
        assertEquals("9", updated.first { it.key == "retry_count" }.value)

        val added = PrefsXml.put(updated, null, PrefsXml.Entry("flag", PrefsXml.TYPE_BOOLEAN, "1", null))
        assertEquals("true", added.first { it.key == "flag" }.value)

        val mutable = added.toMutableList()
        assertTrue(PrefsXml.remove(mutable, "retry_count"))
        assertFalse(PrefsXml.remove(mutable, "does_not_exist"))
        assertEquals(1, mutable.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMalformedXml() {
        PrefsXml.parse("<map><string name=\"a\">unclosed</map>")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonMapRoot() {
        PrefsXml.parse("<settings><string name=\"a\">1</string></settings>")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDoctypeXxeAttempt() {
        PrefsXml.parse("<!DOCTYPE map [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><map><string name=\"a\">&x;</string></map>")
    }

    @Test
    fun validatesTypesAndRejectsBadNumbers() {
        assertEquals("true", PrefsXml.normalizeValue(PrefsXml.TYPE_BOOLEAN, "TRUE"))
        assertEquals("false", PrefsXml.normalizeValue(PrefsXml.TYPE_BOOLEAN, "0"))
        assertEquals("-7", PrefsXml.normalizeValue(PrefsXml.TYPE_INT, " -7 "))
        assertEquals("999999999999", PrefsXml.normalizeValue(PrefsXml.TYPE_LONG, "999999999999"))
        assertEquals("2.5", PrefsXml.normalizeValue(PrefsXml.TYPE_FLOAT, "2.5"))

        listOf(
            PrefsXml.TYPE_INT to "12.5",
            PrefsXml.TYPE_LONG to "abc",
            PrefsXml.TYPE_FLOAT to "NaN",
            PrefsXml.TYPE_FLOAT to "Infinity",
            PrefsXml.TYPE_BOOLEAN to "maybe",
        ).forEach { (type, value) ->
            val failed = runCatching { PrefsXml.normalizeValue(type, value) }.isFailure
            assertTrue("Expected failure for $type='$value'", failed)
        }
    }

    @Test
    fun rejectsPathTraversalAndUnsafeNames() {
        assertTrue(PrefsXml.isSafeRoot("ce"))
        assertTrue(PrefsXml.isSafeRoot("de"))
        assertFalse(PrefsXml.isSafeRoot("ext"))
        assertFalse(PrefsXml.isSafeRoot("../ce"))

        assertTrue(PrefsXml.isSafePrefsFileName("app_prefs.xml"))
        assertFalse(PrefsXml.isSafePrefsFileName("../secret.xml"))
        assertFalse(PrefsXml.isSafePrefsFileName("a/b.xml"))
        assertFalse(PrefsXml.isSafePrefsFileName("a\\b.xml"))
        assertFalse(PrefsXml.isSafePrefsFileName("prefs.txt"))
        assertFalse(PrefsXml.isSafePrefsFileName(".xml"))
        assertFalse(PrefsXml.isSafePrefsFileName("bad\u0000.xml"))

        assertTrue(PrefsXml.isSafeDbFileName("notes.db"))
        assertTrue(PrefsXml.isSafeDbFileName("room_cache"))
        assertFalse(PrefsXml.isSafeDbFileName("notes.db-wal"))
        assertFalse(PrefsXml.isSafeDbFileName("notes.db-shm"))
        assertFalse(PrefsXml.isSafeDbFileName("notes.db-journal"))
        assertFalse(PrefsXml.isSafeDbFileName("../notes.db"))
        assertFalse(PrefsXml.isSafeDbFileName("sub/notes.db"))
    }

    @Test
    fun detectsEncryptedSharedPreferences() {
        assertTrue(PrefsXml.looksEncrypted("<map><string name=\"__androidx_security_crypto_encrypted_prefs_key_keyset__\">x</string></map>"))
        assertTrue(PrefsXml.looksEncrypted("<map><string name=\"k\">android-keystore://master</string></map>"))
        assertFalse(PrefsXml.looksEncrypted("<map><boolean name=\"ok\" value=\"true\" /></map>"))
    }

    @Test
    fun stubDexExposesVersion7AndGuardsDataEditorCalls() {
        val dex = DexFileFactory.loadDexFile(stubDex, Opcodes.forApi(35))
        assertTrue("PrefsXml must be in stub dex", dex.classes.any { it.type == "Lcom/milad/micloner/stub/PrefsXml;" })
        assertTrue("DbHelper must be in stub dex", dex.classes.any { it.type == "Lcom/milad/micloner/stub/DbHelper;" })
        assertFalse("Breadcrumbs must remain absent", dex.classes.any { it.type == "Lcom/milad/micloner/stub/Breadcrumbs;" })

        val dp = dex.classes.first { it.type == "Lcom/milad/micloner/stub/DataProvider;" }
        val stubVerField = dp.staticFields.firstOrNull { it.name == "STUB_VERSION" }
        assertNotNull("DataProvider.STUB_VERSION must exist", stubVerField)
        assertEquals(7, (stubVerField!!.initialValue as IntEncodedValue).value)

        val callMethod = dp.methods.first { it.name == "call" }
        val guardRef = callMethod.implementation!!.instructions.firstOrNull { ins ->
            val ref = (ins as? ReferenceInstruction)?.reference as? MethodReference
            ref?.definingClass == "Lcom/milad/micloner/stub/Guard;" && ref.name == "check"
        }
        assertNotNull("DataProvider.call must invoke Guard.check", guardRef)
    }
}
