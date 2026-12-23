package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.milad.micloner.stub.StubConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Properties

/**
 * Tests for v2.5.2 options: #18 allow screen to sleep (ui.allowScreenSleep) and #22 per-clone Java timezone (ui.timeZone).
 */
class V252OptionsTest {
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")

    private fun loadConfig(props: Properties): StubConfig {
        val bytes = ByteArrayOutputStream().also { props.store(it, "test") }.toByteArray()
        val loader = object : ClassLoader(V252OptionsTest::class.java.classLoader) {
            override fun getResourceAsStream(name: String) =
                if (name == StubConfig.PATH) ByteArrayInputStream(bytes) else super.getResourceAsStream(name)
        }
        val cached = StubConfig::class.java.getDeclaredField("cached").apply { isAccessible = true }
        val prev = cached.get(null)
        cached.set(null, null)
        return try {
            StubConfig.get(loader)
        } finally {
            cached.set(null, prev)
        }
    }

    @Test
    fun stubConfigParsesAllowScreenSleepAndValidTimeZone() {
        val cfg = loadConfig(Properties().apply {
            setProperty("ui.allowScreenSleep", "1")
            setProperty("ui.timeZone", "Asia/Tehran")
        })
        assertTrue(cfg.uiAllowScreenSleep)
        assertTrue(cfg.anyRuntime())
        assertEquals("Asia/Tehran", cfg.timeZone)
    }

    @Test
    fun stubConfigRejectsInvalidTimeZoneWithoutFallingBackToGmt() {
        val cfg = loadConfig(Properties().apply {
            setProperty("ui.timeZone", "Not/ARealZone")
        })
        assertEquals("", cfg.timeZone)
    }

    @Test
    fun keepScreenOnOverridesAllowScreenSleepInStubConfig() {
        val cfg = loadConfig(Properties().apply {
            setProperty("ui.keepScreenOn", "1")
            setProperty("ui.allowScreenSleep", "1")
        })
        assertTrue(cfg.uiKeepScreenOn)
        assertFalse(cfg.uiAllowScreenSleep)
    }

    @Test
    fun timeZoneValidationAcceptsValidAndRejectsGarbage() {
        assertTrue(StubConfig.isValidTimeZoneId("UTC"))
        assertTrue(StubConfig.isValidTimeZoneId("GMT"))
        assertTrue(StubConfig.isValidTimeZoneId("Asia/Tehran"))
        assertTrue(StubConfig.isValidTimeZoneId("America/New_York"))
        assertTrue(StubConfig.isValidTimeZoneId("GMT+03:30"))
        assertTrue(StubConfig.isValidTimeZoneId("GMT-05:00"))
        assertTrue(StubConfig.isValidTimeZoneId("GMT+14:00"))
        assertFalse(StubConfig.isValidTimeZoneId(""))
        assertFalse(StubConfig.isValidTimeZoneId("   "))
        assertFalse(StubConfig.isValidTimeZoneId("Invalid/Zone"))
        assertFalse(StubConfig.isValidTimeZoneId("GMT+15:00"))
        assertFalse(StubConfig.isValidTimeZoneId("GMT+14:30"))
    }

    @Test
    fun stubFactoryInvokesApplyTimeZoneAndStubRuntimeCreatedIsSafe() {
        val dex = DexFileFactory.loadDexFile(stubDex, Opcodes.forApi(35))
        val factory = dex.classes.first { it.type == "Lcom/milad/micloner/stub/StubFactory;" }
        val callsApplyTz = factory.methods.any { m ->
            m.name == "instantiateClassLoader" && m.implementation?.instructions?.any { ins ->
                ((ins as? ReferenceInstruction)?.reference as? MethodReference)?.name == "applyTimeZone"
            } == true
        }
        assertTrue("StubFactory.instantiateClassLoader() must invoke StubUi.applyTimeZone()", callsApplyTz)

        val runtime = dex.classes.first { it.type == "Lcom/milad/micloner/stub/StubRuntime;" }
        val created = runtime.methods.first { it.name == "created" }
        val badCalls = created.implementation?.instructions?.mapNotNull { ins ->
            val ref = (ins as? ReferenceInstruction)?.reference as? MethodReference
            if (ref?.name == "getDecorView") ref.name else null
        } ?: emptyList()
        assertTrue("StubRuntime.created() must not call getDecorView(): $badCalls", badCalls.isEmpty())
    }
}
