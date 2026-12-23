package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21s
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.9.3 license-tier dex fix: only com.pairip.licensecheck* types are targeted, and non-dex input is a no-op.
 */
class PairipLicenseNeuterTest {
    @Test
    fun targetsOnlyLicenseCheckPackages() {
        assertTrue(PairipLicenseNeuter.isTarget("Lcom/pairip/licensecheck/LicenseClient;"))
        assertTrue(PairipLicenseNeuter.isTarget("Lcom/pairip/licensecheck3/LicenseClientV3;"))
        assertTrue(PairipLicenseNeuter.isTarget("Lcom/pairip/licensecheck/LicenseClient\$\$ExternalSyntheticLambda4;"))
        assertFalse("the app bootstrap class is kept", PairipLicenseNeuter.isTarget("Lcom/pairip/application/Application;"))
        assertFalse(PairipLicenseNeuter.isTarget("Lcom/example/App;"))
    }

    @Test
    fun nonDexBytesAreIgnored() {
        assertFalse(PairipLicenseNeuter.contains(ByteArray(16)))
        assertNull(PairipLicenseNeuter.neuter(ByteArray(16)).bytes)
    }

    @Test
    fun wideReturnMethodsAllocateTwoFreeRegisters() {
        val op = Opcodes.forDexVersion(35)
        fun wideMethod(name: String, ret: String): ImmutableMethod {
            val impl = MutableMethodImplementation(2).apply {
                addInstruction(BuilderInstruction21s(Opcode.CONST_WIDE_16, 0, 7))
                addInstruction(BuilderInstruction11x(Opcode.RETURN_WIDE, 0))
            }
            return ImmutableMethod(
                "Lcom/pairip/licensecheck/LicenseClient;", name, emptyList(), ret,
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, impl,
            )
        }
        val cls = ImmutableClassDef(
            "Lcom/pairip/licensecheck/LicenseClient;", AccessFlags.PUBLIC.value, "Ljava/lang/Object;",
            null, null, null, null, null,
            listOf(wideMethod("getCode", "J"), wideMethod("getScore", "D")), emptyList(),
        )
        val pool = DexPool(op).also { it.internClass(cls) }
        val store = MemoryDataStore(1024)
        pool.writeTo(store)
        val dexBytes = store.data.copyOf(store.size)

        val res = PairipLicenseNeuter.neuter(dexBytes)
        assertNotNull(res.bytes)
        assertEquals(2, res.methods)
        val out = DexBackedDexFile(op, res.bytes!!)
        for (m in out.classes.single().methods) {
            assertTrue("expected registerCount >= 2 for ${m.name}:${m.returnType}, got ${m.implementation!!.registerCount}", m.implementation!!.registerCount >= 2)
        }
    }
}
