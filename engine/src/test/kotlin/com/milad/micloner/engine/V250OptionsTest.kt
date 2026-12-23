package com.milad.micloner.engine

import com.milad.micloner.stub.StubConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Properties

/**
 * v2.5.0 App Cloner-inspired clone options: manifest edits (showWhenLocked, pictureInPicture, tvMode, softInputMode,
 * askBatteryUnrestricted, makeDebuggable) and StubConfig parsing (maxBrightness, forceDark, fontScale,
 * clearCacheOnExit, askBatteryUnrestricted, userAgent, proxy).
 */
class V250OptionsTest {
    private val sample = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")

    @Test
    fun manifestOptionsApplyCleanly() {
        SafeApk.load(sample).use { m ->
            m.setLoadDefaultFramework(false)
            val manifest = m.androidManifest!!
            val report = PatchReport()
            val tweaks = ManifestTweaks(
                stripDebuggable = false,
                showWhenLocked = true,
                pictureInPicture = true,
                tvMode = true,
                softInputMode = "resize",
                askBatteryUnrestricted = true,
                makeDebuggable = true,
                forceDark = true,
            )
            CloneOptionsPatcher.apply(manifest, tweaks, isBase = true, report)

            val app = manifest.applicationElement!!
            val launcher = app.recursiveElements().asSequence()
                .first { el ->
                    (el.name == "activity" || el.name == "activity-alias") &&
                        el.listElements("intent-filter").any { f ->
                            f.listElements("category").any {
                                it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString == "android.intent.category.LAUNCHER"
                            }
                        }
                }
            assertTrue(app.searchAttributeByResourceId(CloneOptionsPatcher.ID_FORCE_DARK_ALLOWED)!!.valueAsBoolean)
            assertTrue(launcher.searchAttributeByResourceId(CloneOptionsPatcher.ID_SHOW_WHEN_LOCKED)!!.valueAsBoolean)
            assertTrue(launcher.searchAttributeByResourceId(CloneOptionsPatcher.ID_SUPPORTS_PIP)!!.valueAsBoolean)
            assertTrue(launcher.searchAttributeByResourceId(ManifestPatcher.ID_RESIZEABLE)!!.valueAsBoolean)
            assertTrue(
                launcher.listElements("intent-filter").any { f ->
                    f.listElements("category").any {
                        it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString == CloneOptionsPatcher.LEANBACK_LAUNCHER
                    }
                },
            )
            assertEquals(
                CloneOptionsPatcher.SOFT_INPUT_ADJUST_RESIZE,
                launcher.searchAttributeByResourceId(CloneOptionsPatcher.ID_WINDOW_SOFT_INPUT_MODE)!!.data,
            )
            val root = manifest.manifestElement!!
            assertTrue(
                root.listElements("uses-feature").any {
                    it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString == CloneOptionsPatcher.FEATURE_LEANBACK
                },
            )
            assertNotNull(manifest.getUsesPermission(CloneOptionsPatcher.REQUEST_IGNORE_BATTERY))
            assertTrue(manifest.isDebuggable)
        }
    }

    @Test
    fun activityAliasTargetReceivesWindowAttributes() {
        SafeApk.load(sample).use { m ->
            m.setLoadDefaultFramework(false)
            val manifest = m.androidManifest!!
            val app = manifest.applicationElement!!
            val realAct = app.listElements("activity").first()
            val realName = realAct.searchAttributeByResourceId(ManifestPatcher.ID_NAME)!!.valueAsString
            // Remove launcher from real activity and route it through an activity-alias.
            realAct.listElements("intent-filter").toList().forEach { it.removeSelf() }
            val alias = app.newElement("activity-alias")
            alias.getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString(".LauncherAlias")
            alias.getOrCreateAndroidAttribute("targetActivity", CloneOptionsPatcher.ID_TARGET_ACTIVITY).setValueAsString(realName)
            val f = alias.newElement("intent-filter")
            f.newElement("action").getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString("android.intent.action.MAIN")
            f.newElement("category").getOrCreateAndroidAttribute("name", ManifestPatcher.ID_NAME).setValueAsString("android.intent.category.LAUNCHER")

            CloneOptionsPatcher.apply(manifest, ManifestTweaks(showWhenLocked = true, pictureInPicture = true), isBase = true, PatchReport())

            assertTrue(realAct.searchAttributeByResourceId(CloneOptionsPatcher.ID_SHOW_WHEN_LOCKED)!!.valueAsBoolean)
            assertTrue(realAct.searchAttributeByResourceId(CloneOptionsPatcher.ID_SUPPORTS_PIP)!!.valueAsBoolean)
            assertTrue(realAct.searchAttributeByResourceId(ManifestPatcher.ID_RESIZEABLE)!!.valueAsBoolean)
            assertTrue(alias.searchAttributeByResourceId(CloneOptionsPatcher.ID_SHOW_WHEN_LOCKED) == null)
        }
    }

    @Test
    fun stubUiEarlyDoesNotCallGetDecorView() {
        val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")
        val dex = com.android.tools.smali.dexlib2.DexFileFactory.loadDexFile(stubDex, com.android.tools.smali.dexlib2.Opcodes.forApi(35))
        val cls = dex.classes.first { it.type == "Lcom/milad/micloner/stub/StubUi;" }
        val early = cls.methods.first { it.name == "early" }
        val badCalls = early.implementation?.instructions?.mapNotNull { ins ->
            val ref = (ins as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)?.reference
                as? com.android.tools.smali.dexlib2.iface.reference.MethodReference
            if (ref?.name == "getDecorView" || ref?.name == "getApplicationContext") ref.name else null
        } ?: emptyList()
        assertTrue("StubUi.early() must not call getDecorView()/getApplicationContext(): $badCalls", badCalls.isEmpty())
    }

    @Test
    fun stubConfigParsesNewRuntimeAndNetworkOptions() {
        val props = Properties().apply {
            setProperty("ui.maxBrightness", "1")
            setProperty("ui.forceDark", "1")
            setProperty("ui.fontScale", "1.3")
            setProperty("run.clearCacheOnExit", "1")
            setProperty("run.askBatteryUnrestricted", "1")
            setProperty("net.userAgent", "MiClonerTest/2.5")
            setProperty("net.proxyType", "socks")
            setProperty("net.proxyHost", "127.0.0.1")
            setProperty("net.proxyPort", "1080")
        }
        val bytes = ByteArrayOutputStream().also { props.store(it, "test") }.toByteArray()
        val loader = object : ClassLoader(V250OptionsTest::class.java.classLoader) {
            override fun getResourceAsStream(name: String) =
                if (name == StubConfig.PATH) ByteArrayInputStream(bytes) else super.getResourceAsStream(name)
        }
        // Reset cached StubConfig for an isolated unit test check.
        val cached = StubConfig::class.java.getDeclaredField("cached").apply { isAccessible = true }
        val prev = cached.get(null)
        cached.set(null, null)
        try {
            val cfg = StubConfig.get(loader)
            assertTrue(cfg.uiMaxBrightness)
            assertTrue(cfg.uiForceDark)
            assertEquals(1.3f, cfg.fontScale, 0.001f)
            assertTrue(cfg.clearCacheOnExit)
            assertTrue(cfg.askBatteryUnrestricted)
            assertEquals("MiClonerTest/2.5", cfg.userAgent)
            assertEquals("socks", cfg.proxyType)
            assertEquals("127.0.0.1", cfg.proxyHost)
            assertEquals(1080, cfg.proxyPort)
            assertTrue(cfg.anyUi())
            assertTrue(cfg.anyRuntime())
            assertFalse(cfg.loader)
        } finally {
            cached.set(null, prev)
        }
    }
}
