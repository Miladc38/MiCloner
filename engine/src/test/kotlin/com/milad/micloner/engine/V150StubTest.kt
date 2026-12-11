package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.milad.micloner.stub.CalcEngine
import com.milad.micloner.stub.PinCheck
import com.reandroid.apk.ApkModule
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.util.zip.ZipFile

/** v1.5.0 phase 1: calculator disguise engine (#39), clone PIN hash (#38), gate injection + runtime props. */
class V150StubTest {
    private val sample = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")

    private fun eval(s: String): String = CalcEngine.plain(CalcEngine.evaluate(s))

    /** Types keys like a user: digits . + - * / % ( ) n(±) p(smart parens) b(backspace) c(clear) = */
    private fun type(keys: String): CalcEngine {
        val c = CalcEngine()
        for (k in keys) when (k) {
            in '0'..'9' -> c.digit(k)
            '.' -> c.point()
            '+', '-', '*', '/' -> c.operator(k)
            '%' -> c.percent()
            '(' -> c.openParen()
            ')' -> c.closeParen()
            'p' -> c.parens()
            'n' -> c.negate()
            'b' -> c.backspace()
            'c' -> c.clear()
            '=' -> c.equalsKey()
        }
        return c
    }

    @Test
    fun calculatorArithmetic() {
        assertEquals("122", eval("3*25+47"))          // Milad's example
        assertEquals("14", eval("2+3*4"))
        assertEquals("20", eval("(2+3)*4"))
        assertEquals("2.5", eval("10/4"))
        assertEquals("0.3", eval("0.1+0.2"))           // exact decimal, no binary float error
        assertEquals("0.3333333333333333", eval("1/3"))
        assertEquals("1", eval("1/3*3"))
        assertEquals("-7", eval("-3-4"))
        assertEquals("12", eval("-3*-4"))
        assertEquals("6", eval("2(3)"))                // implicit multiplication (AOSP)
        assertEquals("220", eval("200+10%"))           // AOSP/Google percent rule
        assertEquals("180", eval("200-10%"))
        assertEquals("5", eval("50*10%"))
        assertEquals("0.5", eval("50%"))
        assertEquals("100.1", eval("100+(10)%"))       // bracketed → plain ÷100 (AOSP comment)
        assertEquals("1e20", eval("10000000000*10000000000"))
        assertEquals("1234", eval("1234"))
        try { CalcEngine.evaluate("5/0"); fail() } catch (e: CalcEngine.CalcException) { assertEquals(CalcEngine.CalcException.DIV_ZERO, e.kind) }
        try { CalcEngine.evaluate("5*"); fail() } catch (e: CalcEngine.CalcException) { assertEquals(CalcEngine.CalcException.SYNTAX, e.kind) }
    }

    @Test
    fun calculatorKeys() {
        assertEquals(BigDecimal("122"), type("3*25+47").equalsKey())
        assertEquals("3*25+47", type("3*25+47").raw())
        assertEquals("3+", type("3*+").raw())          // operator replaces operator
        assertEquals("3*-", type("3*-").raw())         // … except a unary minus
        assertEquals("1.5", type("1..5").raw())        // one point per number
        assertEquals("0.5", type(".5").raw())
        assertEquals("7", type("07").raw())            // leading zero replaced
        assertEquals("12", type("123b").raw())
        assertEquals("", type("12c").raw())
        assertEquals("-5", type("5n").raw())           // ±
        assertEquals("5", type("5nn").raw())
        assertEquals("3+5", type("3-5n").raw())        // ± on a subtracted number flips the operator
        assertEquals("(2+3)*4", type("p2+3p*4").raw()) // smart parens
        assertEquals("2*(3", type("2p3").raw())
        assertEquals("10", CalcEngine.plain(type("2p3+2").equalsKey()))   // open bracket closed on =
        val c = type("3*25+47=")
        assertTrue(c.isResultShown); assertEquals("122", c.raw())
        c.digit('9'); assertEquals("9", c.raw())        // a digit after "=" starts over
        val d = type("3*25+47="); d.operator('+'); d.digit('8'); assertEquals("130", CalcEngine.plain(d.equalsKey()))
        assertEquals("1+2", CalcEngine.completed("1+2*"))
        assertEquals("(1+2)", CalcEngine.completed("(1+2"))
        assertNull(CalcEngine.completed("("))
        assertEquals("1,234,567.891", CalcEngine.display("1234567.891", true, null))
        assertEquals("12×3÷4−1", CalcEngine.display("12*3/4-1", false, null))
        assertTrue(CalcEngine.isCode("1234")); assertTrue(CalcEngine.isCode("0123")); assertFalse(CalcEngine.isCode("123")); assertFalse(CalcEngine.isCode("12+34"))
    }

    @Test
    fun clonePinHash() {
        val salt = ByteArray(16) { it.toByte() }
        val h = PinCheck.pbkdf2("2580".toCharArray(), salt, 20_000)
        val stored = salt.joinToString("") { "%02x".format(it) } + ":20000:" + h.joinToString("") { "%02x".format(it) }
        assertTrue(PinCheck.verify("2580", stored))
        assertFalse(PinCheck.verify("2581", stored))
        assertFalse(PinCheck.verify("2580", "garbage"))
        assertFalse(PinCheck.verify("2580", stored.replace(":20000:", ":10:")))   // iteration floor
    }

    private fun cloneWith(dir: String, props: Map<String, String>, hide: Boolean): File = runBlocking {
        val d = File("build/$dir").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(d, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val spec = DataStubSpec(stubDex.readBytes(), "com.milad.micloner", "ab".repeat(32))
        val ev = CloneEngine(key).clone(CloneRequest(listOf(sample), "com.example.hello.clone5", dataStub = spec, stubProvider = false,
            stubProps = props, tweaks = ManifestTweaks(hideLauncher = hide)), d).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        ev.filterIsInstance<CloneEvent.Finished>().single().result.apks.single()
    }

    @Test
    fun calculatorGateInjected() {
        val apk = cloneWith("v150-gate", mapOf("lock.pin" to "00:20000:00", "lock.mode" to "bio", "gate.calc" to "1", "lock.timeoutSec" to "60",
            "ui.allowShots" to "1", "run.exitOnScreenOff" to "1"), hide = true)
        val m = ApkModule.loadApkFile(apk)
        try {
            m.setLoadDefaultFramework(false)
            val man = m.androidManifest
            val acts = man.applicationElement.listElements("activity")
            val gate = acts.single { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString == StubInjector.GATE }
            assertTrue(gate.searchAttributeByResourceId(ManifestPatcher.ID_EXPORTED).valueAsBoolean)
            assertEquals(StubInjector.THEME_TRANSLUCENT, gate.searchAttributeByResourceId(StubInjector.ID_THEME).data)
            assertEquals("", gate.searchAttributeByResourceId(StubInjector.ID_TASK_AFFINITY).valueAsString)
            val cats = gate.listElements("intent-filter").flatMap { f -> f.listElements("category").map { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString } }
            assertEquals(listOf("android.intent.category.LAUNCHER"), cats)
            // the app's own launcher moved to the LOCKED category (only the gate is in the drawer)
            val others = acts.filter { it !== gate }.flatMap { a -> a.listElements("intent-filter").flatMap { f -> f.listElements("category").map { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString } } }
            assertTrue(ManifestTweaks.LOCKED_CATEGORY in others); assertFalse("android.intent.category.LAUNCHER" in others)
            assertTrue(StubInjector.USE_BIOMETRIC in man.usesPermissions)
        } finally { m.close() }
        val props = java.util.Properties().apply { ZipFile(apk).use { z -> load(z.getInputStream(z.getEntry(StubInjector.CONFIG_PATH))) } }
        assertEquals("1", props.getProperty("gate.calc")); assertEquals("1", props.getProperty("ui.allowShots")); assertEquals("1", props.getProperty("run.exitOnScreenOff"))
        assertTrue(ApkVerifier.Builder(apk).build().verify().isVerified)
    }

    @Test
    fun noGateWithoutPin() {
        val apk = cloneWith("v150-nogate", mapOf("gate.calc" to "1", "ui.noAutofill" to "1"), hide = false)
        val m = ApkModule.loadApkFile(apk)
        try {
            m.setLoadDefaultFramework(false)
            assertTrue(m.androidManifest.applicationElement.listElements("activity").none { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString == StubInjector.GATE })
            assertFalse(StubInjector.USE_BIOMETRIC in m.androidManifest.usesPermissions)
        } finally { m.close() }
        // PIN lock without disguise: a private (not exported) gate, no launcher filter
        val apk2 = cloneWith("v150-pin", mapOf("lock.pin" to "00:20000:00", "lock.mode" to "pin"), hide = false)
        val m2 = ApkModule.loadApkFile(apk2)
        try {
            m2.setLoadDefaultFramework(false)
            val g = m2.androidManifest.applicationElement.listElements("activity").single { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString == StubInjector.GATE }
            assertFalse(g.searchAttributeByResourceId(ManifestPatcher.ID_EXPORTED).valueAsBoolean)
            assertTrue(g.listElements("intent-filter").isEmpty())
            assertFalse(StubInjector.USE_BIOMETRIC in m2.androidManifest.usesPermissions)
        } finally { m2.close() }
    }
}
