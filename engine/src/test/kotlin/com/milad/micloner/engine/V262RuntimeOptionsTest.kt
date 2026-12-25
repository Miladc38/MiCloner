package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verifies v2.6.2 dex-level runtime options (from engine_features_report):
 * #1 private clipboard, #2 unique Android ID, #10 hide dev options/ADB, #12 hide VPN,
 * #13 hide mock location, #17 disable vibration (no Shizuku), #25 block wakelocks,
 * and #32 WebView User-Agent override.
 */
class V262RuntimeOptionsTest {
    private val rtDex = File(System.getProperty("rtDex") ?: "../clonestub/build/stub/micloner-rt.dex")
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")

    private fun makeDexCalling(calls: List<Triple<Opcode, String, Triple<String, List<String>, String>>>): ByteArray {
        val op = Opcodes.forDexVersion(35)
        val impl = MutableMethodImplementation(4)
        for ((opcode, owner, sig) in calls) {
            val (name, params, ret) = sig
            val regCount = params.sumOf { if (it == "J" || it == "D") 2 else 1 } +
                if (opcode == Opcode.INVOKE_STATIC) 0 else 1
            val r0 = if (regCount >= 1) 0 else 0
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
            "Lcom/example/Probe;", "run", emptyList(), "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            null, null, impl,
        )
        val cls = ImmutableClassDef(
            "Lcom/example/Probe;", AccessFlags.PUBLIC.value, "Ljava/lang/Object;",
            null, null, null, null, null, listOf(m), emptyList(),
        )
        val pool = DexPool(op)
        pool.internClass(cls)
        val store = MemoryDataStore(4096)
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
    fun planAndStatsJsonRoundTripAllNewFlags() {
        val plan = DexPatcher.Plan(
            removeAds = false,
            allowShots = false,
            admobLoads = emptyMap(),
            admobViews = emptySet(),
            kinds = emptyMap(),
            found = emptyMap(),
            privateClipboard = true,
            spoofAndroidId = true,
            hideDevOptions = true,
            hideVpn = true,
            hideMockLocation = true,
            disableVibration = true,
            blockWakeLocks = true,
            webViewUserAgent = true,
            fakeLocation = true,
        )
        assertTrue(plan.any)
        val back = DexPatcher.Plan.fromJson(plan.toJson())
        assertTrue(back.privateClipboard)
        assertTrue(back.spoofAndroidId)
        assertTrue(back.hideDevOptions)
        assertTrue(back.hideVpn)
        assertTrue(back.hideMockLocation)
        assertTrue(back.disableVibration)
        assertTrue(back.blockWakeLocks)
        assertTrue(back.webViewUserAgent)
        assertTrue(back.fakeLocation)
        assertFalse(back.removeAds)
        assertFalse(back.allowShots)

        val stats = DexPatcher.Stats().apply { runtimeCalls = 11 }
        val statsBack = DexPatcher.Stats.fromJson(stats.toJson())
        assertEquals(11, statsBack.runtimeCalls)
    }

    @Test
    fun allRedirectsResolveToActualMethodsInRtDex() {
        val dex = makeDexCalling(
            listOf(
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/content/ClipboardManager;", Triple("setPrimaryClip", listOf("Landroid/content/ClipData;"), "V")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/content/ClipboardManager;", Triple("getPrimaryClip", emptyList(), "Landroid/content/ClipData;")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/content/ClipboardManager;", Triple("getPrimaryClipDescription", emptyList(), "Landroid/content/ClipDescription;")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/content/ClipboardManager;", Triple("hasPrimaryClip", emptyList(), "Z")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/content/ClipboardManager;", Triple("getText", emptyList(), "Ljava/lang/CharSequence;")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/content/ClipboardManager;", Triple("clearPrimaryClip", emptyList(), "V")),
                Triple(Opcode.INVOKE_STATIC, "Landroid/provider/Settings\$Secure;", Triple("getString", listOf("Landroid/content/ContentResolver;", "Ljava/lang/String;"), "Ljava/lang/String;")),
                Triple(Opcode.INVOKE_STATIC, "Landroid/provider/Settings\$Secure;", Triple("getInt", listOf("Landroid/content/ContentResolver;", "Ljava/lang/String;", "I"), "I")),
                Triple(Opcode.INVOKE_STATIC, "Landroid/provider/Settings\$Global;", Triple("getInt", listOf("Landroid/content/ContentResolver;", "Ljava/lang/String;"), "I")),
                Triple(Opcode.INVOKE_STATIC, "Landroid/provider/Settings\$Global;", Triple("getLong", listOf("Landroid/content/ContentResolver;", "Ljava/lang/String;", "J"), "J")),
                Triple(Opcode.INVOKE_STATIC, "Landroid/provider/Settings\$Global;", Triple("getFloat", listOf("Landroid/content/ContentResolver;", "Ljava/lang/String;", "F"), "F")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/net/NetworkCapabilities;", Triple("hasTransport", listOf("I"), "Z")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/net/NetworkCapabilities;", Triple("hasCapability", listOf("I"), "Z")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/net/ConnectivityManager;", Triple("getNetworkInfo", listOf("I"), "Landroid/net/NetworkInfo;")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/location/Location;", Triple("isFromMockProvider", emptyList(), "Z")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/location/Location;", Triple("isMock", emptyList(), "Z")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/location/Location;", Triple("getLatitude", emptyList(), "D")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/location/Location;", Triple("getLongitude", emptyList(), "D")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/location/LocationManager;", Triple("getLastKnownLocation", listOf("Ljava/lang/String;"), "Landroid/location/Location;")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/os/Vibrator;", Triple("hasVibrator", emptyList(), "Z")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/os/Vibrator;", Triple("vibrate", listOf("J"), "V")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/os/Vibrator;", Triple("vibrate", listOf("Landroid/os/VibrationEffect;"), "V")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/os/PowerManager\$WakeLock;", Triple("acquire", emptyList(), "V")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/os/PowerManager\$WakeLock;", Triple("acquire", listOf("J"), "V")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/os/PowerManager\$WakeLock;", Triple("release", emptyList(), "V")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/os/PowerManager\$WakeLock;", Triple("isHeld", emptyList(), "Z")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/webkit/WebSettings;", Triple("setUserAgentString", listOf("Ljava/lang/String;"), "V")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/webkit/WebSettings;", Triple("getUserAgentString", emptyList(), "Ljava/lang/String;")),
                Triple(Opcode.INVOKE_STATIC, "Landroid/webkit/WebSettings;", Triple("getDefaultUserAgent", listOf("Landroid/content/Context;"), "Ljava/lang/String;")),
            )
        )
        val plan = DexPatcher.plan(
            listOf(dex), removeAds = false, allowShots = false,
            privateClipboard = true, spoofAndroidId = true, hideDevOptions = true,
            hideVpn = true, hideMockLocation = true, disableVibration = true,
            blockWakeLocks = true, webViewUserAgent = true, fakeLocation = true,
        )
        val res = DexPatcher.patch(dex, plan)
        assertNotNull("Expected patched dex", res.bytes)
        val patchedBytes = res.bytes!!
        assertEquals(29, res.stats.runtimeCalls)

        val rtMethods = rtMethodsFromDex()
        val patched = DexPatcher.verify(listOf(patchedBytes), plan)
        assertEquals(29, patched.rtRefs)

        // Ensure every single generated CloneRt reference actually exists verbatim in micloner-rt.dex
        val outDex = com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile(Opcodes.forDexVersion(35), patchedBytes)
        val refs = outDex.classes.flatMap { c -> c.methods }.flatMap { m ->
            (m.implementation?.instructions ?: emptyList()).mapNotNull { ins ->
                val ref = (ins as? ReferenceInstruction)?.reference as? MethodReference
                if (ref?.definingClass == DexPatcher.RT) {
                    ref.name + "(" + ref.parameterTypes.joinToString("") + ")" + ref.returnType
                } else null
            }
        }
        assertEquals(29, refs.size)
        val missing = refs.filter { it !in rtMethods }
        assertTrue("Missing CloneRt methods in micloner-rt.dex: $missing", missing.isEmpty())
    }

    @Test
    fun identityApplierSetsSerialField() {
        val dex = DexFileFactory.loadDexFile(stubDex, Opcodes.forApi(35))
        val cls = dex.classes.first { it.type == "Lcom/milad/micloner/stub/IdentityApplier;" }
        val apply = cls.methods.first { it.name == "apply" }
        val hasSerial = apply.implementation?.instructions?.any { ins ->
            ((ins as? ReferenceInstruction)?.reference as? com.android.tools.smali.dexlib2.iface.reference.StringReference)?.string == "SERIAL"
        } == true
        assertTrue("IdentityApplier.apply() should set Build.SERIAL", hasSerial)
    }

    @Test
    fun disabledFlagsLeaveDexUntouched() {
        val dex = makeDexCalling(
            listOf(
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/net/NetworkCapabilities;", Triple("hasTransport", listOf("I"), "Z")),
                Triple(Opcode.INVOKE_VIRTUAL, "Landroid/os/Vibrator;", Triple("vibrate", listOf("J"), "V")),
            )
        )
        val plan = DexPatcher.plan(listOf(dex), removeAds = false, allowShots = false, privateClipboard = true)
        val res = DexPatcher.patch(dex, plan)
        assertEquals(null, res.bytes)
        assertEquals(0, res.stats.runtimeCalls)
    }
}
