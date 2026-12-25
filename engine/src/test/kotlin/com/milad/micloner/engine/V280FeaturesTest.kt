package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verifies all v2.8.0 features:
 * - #1 installer spoof, #2 accessibility hide, #3 fake battery, #4 fake operator, #5 Wi-Fi hide,
 * - #6 install time (SigKill), #7 fake/freeze time, #8 disable logcat, #9 hide proxy props,
 * - #10 disable Sentry, #11 PlayIntegrityNeuter, #21 NetworkSecurityConfigXml, #24 disable WebView JS,
 * - #25 block Play Store redirects, #26 rt_overlay.properties.
 */
class V280FeaturesTest {
    private val rtDex = File(System.getProperty("rtDex") ?: "../clonestub/build/stub/micloner-rt.dex")
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")

    private fun makeDexCalling(calls: List<Triple<Opcode, String, Triple<String, List<String>, String>>>): ByteArray {
        val op = Opcodes.forDexVersion(35)
        val impl = MutableMethodImplementation(6)
        for ((opcode, owner, sig) in calls) {
            val (name, params, ret) = sig
            val regCount = params.sumOf { if (it == "J" || it == "D") 2 else 1 } +
                if (opcode == Opcode.INVOKE_STATIC) 0 else 1
            val r0 = 0
            val r1 = if (regCount >= 2) 1 else 0
            val r2 = if (regCount >= 3) 2 else 0
            val r3 = if (regCount >= 4) 3 else 0
            impl.addInstruction(
                BuilderInstruction35c(
                    opcode, regCount, r0, r1, r2, r3, 0,
                    ImmutableMethodReference(owner, name, params, ret),
                )
            )
        }
        impl.addInstruction(BuilderInstruction10x(Opcode.RETURN_VOID))
        val m = ImmutableMethod(
            "Lcom/example/V280Probe;", "run", emptyList(), "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            null, null, impl,
        )
        val cls = ImmutableClassDef(
            "Lcom/example/V280Probe;", AccessFlags.PUBLIC.value, "Ljava/lang/Object;",
            null, null, null, null, null, listOf(m), emptyList(),
        )
        val pool = DexPool(op)
        pool.internClass(cls)
        val store = MemoryDataStore(8192)
        pool.writeTo(store)
        return store.data.copyOf(store.size)
    }

    private fun rtMethodsFromDex(): Set<String> {
        val dex = DexFileFactory.loadDexFile(rtDex, Opcodes.forApi(35))
        val rt = dex.classes.first { it.type == DexPatcher.RT }
        return rt.methods.map { m ->
            m.name + "(" + m.parameterTypes.joinToString("") + ")" + m.returnType
        }.toSet()
    }

    @Test
    fun planJsonRoundTripAllV280Flags() {
        val plan = DexPatcher.Plan(
            removeAds = false, allowShots = false, admobLoads = emptyMap(), admobViews = emptySet(),
            kinds = emptyMap(), found = emptyMap(),
            spoofInstaller = true, hideAccessibility = true, fakeBattery = true, fakeOperator = true,
            hideWifiInfo = true, fakeTime = true, disableLogcat = true, hideProxyProps = true,
            disableSentry = true, disableAudioFocus = true, disableWebJs = true, blockPlayStore = true,
        )
        assertTrue(plan.any)
        val back = DexPatcher.Plan.fromJson(plan.toJson())
        assertTrue(back.spoofInstaller)
        assertTrue(back.hideAccessibility)
        assertTrue(back.fakeBattery)
        assertTrue(back.fakeOperator)
        assertTrue(back.hideWifiInfo)
        assertTrue(back.fakeTime)
        assertTrue(back.disableLogcat)
        assertTrue(back.hideProxyProps)
        assertTrue(back.disableSentry)
        assertTrue(back.disableAudioFocus)
        assertTrue(back.disableWebJs)
        assertTrue(back.blockPlayStore)
    }

    @Test
    fun allV280RedirectsExistVerbatimInRtDex() {
        val calls = listOf(
            // #1 installer
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/content/pm/PackageManager;", Triple("getInstallerPackageName", listOf("Ljava/lang/String;"), "Ljava/lang/String;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/content/pm/PackageManager;", Triple("getInstallSourceInfo", listOf("Ljava/lang/String;"), "Landroid/content/pm/InstallSourceInfo;")),
            // #2 accessibility
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/view/accessibility/AccessibilityManager;", Triple("isEnabled", emptyList(), "Z")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/view/accessibility/AccessibilityManager;", Triple("isTouchExplorationEnabled", emptyList(), "Z")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/view/accessibility/AccessibilityManager;", Triple("getEnabledAccessibilityServiceList", listOf("I"), "Ljava/util/List;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/view/accessibility/AccessibilityManager;", Triple("getInstalledAccessibilityServiceList", emptyList(), "Ljava/util/List;")),
            // #3 battery
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/os/BatteryManager;", Triple("getIntProperty", listOf("I"), "I")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/os/BatteryManager;", Triple("isCharging", emptyList(), "Z")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/content/Intent;", Triple("getIntExtra", listOf("Ljava/lang/String;", "I"), "I")),
            // #4 operator
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/telephony/TelephonyManager;", Triple("getSimOperator", emptyList(), "Ljava/lang/String;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/telephony/TelephonyManager;", Triple("getNetworkOperator", emptyList(), "Ljava/lang/String;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/telephony/TelephonyManager;", Triple("getSimOperatorName", emptyList(), "Ljava/lang/String;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/telephony/TelephonyManager;", Triple("getNetworkOperatorName", emptyList(), "Ljava/lang/String;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/telephony/TelephonyManager;", Triple("getSimCountryIso", emptyList(), "Ljava/lang/String;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/telephony/TelephonyManager;", Triple("getNetworkCountryIso", emptyList(), "Ljava/lang/String;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/telephony/TelephonyManager;", Triple("getSimState", emptyList(), "I")),
            // #5 wifi
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/net/wifi/WifiInfo;", Triple("getSSID", emptyList(), "Ljava/lang/String;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/net/wifi/WifiInfo;", Triple("getBSSID", emptyList(), "Ljava/lang/String;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/net/wifi/WifiInfo;", Triple("getMacAddress", emptyList(), "Ljava/lang/String;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/net/wifi/WifiInfo;", Triple("getNetworkId", emptyList(), "I")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/net/wifi/WifiManager;", Triple("getScanResults", emptyList(), "Ljava/util/List;")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/net/wifi/WifiManager;", Triple("getConfiguredNetworks", emptyList(), "Ljava/util/List;")),
            // #7 fake time
            Triple(Opcode.INVOKE_STATIC, "Ljava/lang/System;", Triple("currentTimeMillis", emptyList(), "J")),
            Triple(Opcode.INVOKE_STATIC, "Ljava/util/Calendar;", Triple("getInstance", emptyList(), "Ljava/util/Calendar;")),
            Triple(Opcode.INVOKE_STATIC, "Ljava/util/Calendar;", Triple("getInstance", listOf("Ljava/util/TimeZone;"), "Ljava/util/Calendar;")),
            Triple(Opcode.INVOKE_STATIC, "Ljava/util/Calendar;", Triple("getInstance", listOf("Ljava/util/Locale;"), "Ljava/util/Calendar;")),
            Triple(Opcode.INVOKE_STATIC, "Ljava/util/Calendar;", Triple("getInstance", listOf("Ljava/util/TimeZone;", "Ljava/util/Locale;"), "Ljava/util/Calendar;")),
            // #8 logcat
            Triple(Opcode.INVOKE_STATIC, "Landroid/util/Log;", Triple("d", listOf("Ljava/lang/String;", "Ljava/lang/String;"), "I")),
            Triple(Opcode.INVOKE_STATIC, "Landroid/util/Log;", Triple("e", listOf("Ljava/lang/String;", "Ljava/lang/String;", "Ljava/lang/Throwable;"), "I")),
            Triple(Opcode.INVOKE_STATIC, "Landroid/util/Log;", Triple("w", listOf("Ljava/lang/String;", "Ljava/lang/Throwable;"), "I")),
            Triple(Opcode.INVOKE_STATIC, "Landroid/util/Log;", Triple("println", listOf("I", "Ljava/lang/String;", "Ljava/lang/String;"), "I")),
            Triple(Opcode.INVOKE_STATIC, "Landroid/util/Log;", Triple("isLoggable", listOf("Ljava/lang/String;", "I"), "Z")),
            // #9 proxy props
            Triple(Opcode.INVOKE_STATIC, "Ljava/lang/System;", Triple("getProperty", listOf("Ljava/lang/String;"), "Ljava/lang/String;")),
            Triple(Opcode.INVOKE_STATIC, "Ljava/lang/System;", Triple("getProperty", listOf("Ljava/lang/String;", "Ljava/lang/String;"), "Ljava/lang/String;")),
            // #10 sentry
            Triple(Opcode.INVOKE_STATIC, "Lio/sentry/Sentry;", Triple("init", emptyList(), "V")),
            Triple(Opcode.INVOKE_STATIC, "Lio/sentry/Sentry;", Triple("init", listOf("Ljava/lang/String;"), "V")),
            Triple(Opcode.INVOKE_STATIC, "Lio/sentry/Sentry;", Triple("init", listOf("Lio/sentry/Sentry\$OptionsConfiguration;", "Z"), "V")),
            Triple(Opcode.INVOKE_STATIC, "Lio/sentry/Sentry;", Triple("isEnabled", emptyList(), "Z")),
            Triple(Opcode.INVOKE_STATIC, "Lio/sentry/android/core/SentryAndroid;", Triple("init", listOf("Landroid/content/Context;"), "V")),
            Triple(Opcode.INVOKE_STATIC, "Lio/sentry/android/core/SentryAndroid;", Triple("init", listOf("Landroid/content/Context;", "Lio/sentry/ILogger;", "Lio/sentry/Sentry\$OptionsConfiguration;"), "V")),
            // #15 audio focus
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/media/AudioManager;", Triple("requestAudioFocus", listOf("Landroid/media/AudioManager\$OnAudioFocusChangeListener;", "I", "I"), "I")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/media/AudioManager;", Triple("requestAudioFocus", listOf("Landroid/media/AudioFocusRequest;"), "I")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/media/AudioManager;", Triple("abandonAudioFocus", listOf("Landroid/media/AudioManager\$OnAudioFocusChangeListener;"), "I")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/media/AudioManager;", Triple("abandonAudioFocusRequest", listOf("Landroid/media/AudioFocusRequest;"), "I")),
            // #24 WebView JS
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/webkit/WebSettings;", Triple("setJavaScriptEnabled", listOf("Z"), "V")),
            // #25 Play Store redirect
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/content/Context;", Triple("startActivity", listOf("Landroid/content/Intent;"), "V")),
            Triple(Opcode.INVOKE_VIRTUAL, "Landroid/content/Context;", Triple("startActivity", listOf("Landroid/content/Intent;", "Landroid/os/Bundle;"), "V")),
        )
        val dex = makeDexCalling(calls)
        val plan = DexPatcher.plan(
            listOf(dex), removeAds = false, allowShots = false,
            spoofInstaller = true, hideAccessibility = true, fakeBattery = true, fakeOperator = true,
            hideWifiInfo = true, fakeTime = true, disableLogcat = true, hideProxyProps = true,
            disableSentry = true, disableAudioFocus = true, disableWebJs = true, blockPlayStore = true,
        )
        val res = DexPatcher.patch(dex, plan)
        assertNotNull("Expected patched dex", res.bytes)
        val patchedBytes = res.bytes!!
        assertEquals(calls.size, res.stats.runtimeCalls)

        val rtMethods = rtMethodsFromDex()
        val outDex = DexBackedDexFile(Opcodes.forDexVersion(35), patchedBytes)
        val refs = outDex.classes.flatMap { c -> c.methods }.flatMap { m ->
            (m.implementation?.instructions ?: emptyList()).mapNotNull { ins ->
                val ref = (ins as? ReferenceInstruction)?.reference as? MethodReference
                if (ref?.definingClass == DexPatcher.RT) {
                    ref.name + "(" + ref.parameterTypes.joinToString("") + ")" + ref.returnType
                } else null
            }
        }
        assertEquals(calls.size, refs.size)
        val missing = refs.filter { it !in rtMethods }
        assertTrue("Missing CloneRt methods in micloner-rt.dex: $missing", missing.isEmpty())
    }

    @Test
    fun playIntegrityNeuterRewritesTaskMethodCleanly() {
        val op = Opcodes.forDexVersion(35)
        val stubImpl = MutableMethodImplementation(2).apply {
            addInstruction(BuilderInstruction11n(Opcode.CONST_4, 0, 0))
            addInstruction(BuilderInstruction11x(Opcode.RETURN_OBJECT, 0))
        }
        val tasksCls = ImmutableClassDef(
            "Lcom/google/android/gms/tasks/Tasks;", AccessFlags.PUBLIC.value, "Ljava/lang/Object;",
            null, null, null, null, null,
            listOf(
                ImmutableMethod(
                    "Lcom/google/android/gms/tasks/Tasks;", "forException",
                    listOf(com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter("Ljava/lang/Exception;", null, null)),
                    "Lcom/google/android/gms/tasks/Task;",
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, stubImpl,
                )
            ),
            emptyList(),
        )
        val mgrCls = ImmutableClassDef(
            "Lcom/google/android/play/core/integrity/FakeIntegrityManager;", AccessFlags.PUBLIC.value, "Ljava/lang/Object;",
            null, null, null, null, null,
            emptyList(),
            listOf(
                ImmutableMethod(
                    "Lcom/google/android/play/core/integrity/FakeIntegrityManager;", "requestIntegrityToken",
                    listOf(com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter("Lcom/google/android/play/core/integrity/IntegrityTokenRequest;", null, null)),
                    "Lcom/google/android/gms/tasks/Task;",
                    AccessFlags.PUBLIC.value, null, null, stubImpl,
                )
            ),
        )
        val pool = DexPool(op)
        pool.internClass(tasksCls)
        pool.internClass(mgrCls)
        val store = MemoryDataStore(8192)
        pool.writeTo(store)
        val raw = store.data.copyOf(store.size)

        assertTrue(PlayIntegrityNeuter.hasTasks(listOf(raw)))
        assertTrue(PlayIntegrityNeuter.contains(raw))
        val res = PlayIntegrityNeuter.neuter(raw)
        assertNotNull(res.bytes)
        assertEquals(1, res.classes)
        assertEquals(1, res.methods)
    }

    @Test
    fun networkSecurityConfigXmlParsesCleanly() {
        val bytes = NetworkSecurityConfigXml.build(cleartextPermitted = false)
        assertTrue(bytes.isNotEmpty())
        val doc = ResXmlDocument()
        doc.readBytes(bytes.inputStream())
        val root = doc.documentElement
        assertEquals("network-security-config", root.name)
        val base = root.getElement("base-config")
        assertNotNull(base)
        assertFalse(base.searchAttributeByName("cleartextTrafficPermitted").valueAsBoolean)
        val certs = base.getElement("trust-anchors").listElements("certificates").map {
            it.searchAttributeByName("src").valueAsString
        }
        assertEquals(listOf("system", "user"), certs)
    }

    @Test
    fun stubAndRtDexExposeOverlayAndInstallInfo() {
        val stub = DexFileFactory.loadDexFile(stubDex, Opcodes.forApi(35))
        val sigKill = stub.classes.first { it.type == "Lcom/milad/micloner/stub/SigKill;" }
        assertTrue(sigKill.methods.any { it.name == "installInfo" })
        val dp = stub.classes.first { it.type == "Lcom/milad/micloner/stub/DataProvider;" }
        assertTrue(dp.methods.any { it.name == "call" })

        val rt = DexFileFactory.loadDexFile(rtDex, Opcodes.forApi(35))
        val rtCls = rt.classes.first { it.type == DexPatcher.RT }
        assertTrue(rtCls.fields.any { it.name == "dataDir" })
        assertTrue(rtCls.fields.any { it.name == "apkPath" })
        assertTrue(rtCls.methods.any { it.name == "reloadProps" })
    }
}
