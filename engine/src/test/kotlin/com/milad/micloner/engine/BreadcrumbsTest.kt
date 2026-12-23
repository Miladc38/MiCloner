package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Ensures the removed v2.3.4 Breadcrumbs clone diagnostics collector stays completely out of
 * micloner-stub.dex (no class, no hooks from StubFactory or CrashRecorder).
 */
class BreadcrumbsTest {
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")

    @Test
    fun breadcrumbsIsCompletelyRemovedFromStubDex() {
        val dex = DexFileFactory.loadDexFile(stubDex, Opcodes.forApi(35))
        assertFalse(
            "Breadcrumbs class must not be bundled in micloner-stub.dex",
            dex.classes.any { it.type == "Lcom/milad/micloner/stub/Breadcrumbs;" },
        )

        val refs = dex.classes.flatMap { cls ->
            cls.methods.flatMap { m ->
                m.implementation?.instructions?.mapNotNull { ins ->
                    val ref = (ins as? ReferenceInstruction)?.reference as? MethodReference
                    if (ref?.definingClass == "Lcom/milad/micloner/stub/Breadcrumbs;") "${cls.type}->${m.name}" else null
                } ?: emptyList()
            }
        }
        assertTrue("No stub class may reference Breadcrumbs: $refs", refs.isEmpty())
    }
}
