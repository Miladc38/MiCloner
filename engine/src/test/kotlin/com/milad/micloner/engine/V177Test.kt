package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.smali.Smali
import com.android.tools.smali.smali.SmaliOptions
import com.milad.micloner.rt.AdHosts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** v1.7.7 "Remove ads" + "Allow screenshots" code patches (research/18). Fixtures are tiny smali copies of real shapes. */
class V177Test {

    private fun dex(vararg classes: String): ByteArray {
        val dir = Files.createTempDirectory("v177").toFile()
        val files = classes.mapIndexed { i, c -> File(dir, "c$i.smali").apply { writeText(c.trimIndent() + "\n") }.path }
        val out = File(dir, "classes.dex")
        val o = SmaliOptions().apply { apiLevel = 26; outputDexFile = out.path }
        assertTrue("smali assemble", Smali.assemble(o, files))
        return out.readBytes().also { dir.deleteRecursively() }
    }

    private fun open(b: ByteArray) = DexBackedDexFile(Opcodes.forApi(26), b)

    /** Instructions of a method as "opcode ref/literal" lines. */
    private fun code(b: ByteArray, cls: String, name: String): List<String> {
        val c = open(b).classes.single { it.type == cls }
        val m = c.methods.first { it.name == name }
        return m.implementation!!.instructions.map { i ->
            val r = (i as? ReferenceInstruction)?.reference
            i.opcode.name + " " + when (r) {
                is MethodReference -> r.definingClass + "->" + r.name
                is StringReference -> "\"" + r.string + "\""
                else -> (i as? NarrowLiteralInstruction)?.narrowLiteral?.let { "0x" + Integer.toHexString(it) } ?: ""
            }
        }
    }

    private fun rtMethods(): Set<String> {
        val f = System.getProperty("rtDex")?.let(::File)
        assertNotNull(f); assertTrue(f!!.isFile)
        return open(f.readBytes()).classes.flatMap { c -> c.methods.map { "${c.type}->${it.name}(" + it.parameterTypes.joinToString("") + ")" + it.returnType } }.toSet()
    }

    private fun rtRefs(b: ByteArray): Set<String> = open(b).classes.flatMap { c -> c.methods.flatMap { m ->
        m.implementation?.instructions?.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }?.filter { it.definingClass == DexPatcher.RT }
            ?.map { "${it.definingClass}->${it.name}(" + it.parameterTypes.joinToString("") + ")" + it.returnType } ?: emptyList() } }.toSet()

    // ---- FLAG_SECURE ----------------------------------------------------------------------------------------------

    private val secureApp = arrayOf(
        """
        .class public Lapp/Sec;
        .super Landroid/app/Activity;
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Landroid/app/Activity;-><init>()V
            return-void
        .end method
        # Java: getWindow().setFlags(FLAG_SECURE, FLAG_SECURE)
        .method public literal()V
            .registers 3
            invoke-virtual {p0}, Landroid/app/Activity;->getWindow()Landroid/view/Window;
            move-result-object v1
            const/16 v0, 0x2000
            invoke-virtual {v1, v0, v0}, Landroid/view/Window;->setFlags(II)V
            return-void
        .end method
        # flags OR-ed together: FLAG_SECURE | FLAG_KEEP_SCREEN_ON
        .method public ored()V
            .registers 3
            invoke-virtual {p0}, Landroid/app/Activity;->getWindow()Landroid/view/Window;
            move-result-object v1
            const/16 v0, 0x2080
            invoke-virtual {v1, v0}, Landroid/view/Window;->addFlags(I)V
            return-void
        .end method
        # setFlags(flags, mask) with separate registers (React Native modules)
        .method public mask()V
            .registers 4
            invoke-virtual {p0}, Landroid/app/Activity;->getWindow()Landroid/view/Window;
            move-result-object v1
            const/16 v0, 0x2000
            const/16 v2, 0x2000
            invoke-virtual {v1, v0, v2}, Landroid/view/Window;->setFlags(II)V
            return-void
        .end method
        # OR-ed at run time: window.addFlags(window.attributes.flags or FLAG_SECURE or FLAG_FULLSCREEN)
        .method public oredLit(I)V
            .registers 4
            invoke-virtual {p0}, Landroid/app/Activity;->getWindow()Landroid/view/Window;
            move-result-object v1
            or-int/lit16 v2, p1, 0x2400
            invoke-virtual {v1, v2}, Landroid/view/Window;->addFlags(I)V
            return-void
        .end method
        # computed at run time (Kotlin: window.addFlags(if (secure) FLAG_SECURE else 0))
        .method public computed(I)V
            .registers 3
            invoke-virtual {p0}, Landroid/app/Activity;->getWindow()Landroid/view/Window;
            move-result-object v0
            invoke-virtual {v0, p1}, Landroid/view/Window;->addFlags(I)V
            return-void
        .end method
        # lp.flags |= FLAG_SECURE; window.setAttributes(lp)
        .method public params()V
            .registers 4
            invoke-virtual {p0}, Landroid/app/Activity;->getWindow()Landroid/view/Window;
            move-result-object v0
            invoke-virtual {v0}, Landroid/view/Window;->getAttributes()Landroid/view/WindowManager${'$'}LayoutParams;
            move-result-object v1
            iget v2, v1, Landroid/view/WindowManager${'$'}LayoutParams;->flags:I
            or-int/lit16 v2, v2, 0x2000
            iput v2, v1, Landroid/view/WindowManager${'$'}LayoutParams;->flags:I
            invoke-virtual {v0, v1}, Landroid/view/Window;->setAttributes(Landroid/view/WindowManager${'$'}LayoutParams;)V
            return-void
        .end method
        # SurfaceView.setSecure(true) (video players, Flutter's FlutterSurfaceView)
        .method public surface(Landroid/view/SurfaceView;)V
            .registers 3
            const/4 v0, 0x1
            invoke-virtual {p1, v0}, Landroid/view/SurfaceView;->setSecure(Z)V
            return-void
        .end method
        # Android 13 Recents + Android 14 screenshot detection + Android 15 sensitive content, through the subclass
        .method public newer(Landroid/view/View;Ljava/util/concurrent/Executor;Landroid/app/Activity${'$'}ScreenCaptureCallback;)V
            .registers 5
            const/4 v0, 0x0
            invoke-virtual {p0, v0}, Lapp/Sec;->setRecentsScreenshotEnabled(Z)V
            invoke-virtual {p0, p2, p3}, Lapp/Sec;->registerScreenCaptureCallback(Ljava/util/concurrent/Executor;Landroid/app/Activity${'$'}ScreenCaptureCallback;)V
            const/4 v0, 0x1
            invoke-virtual {p1, v0}, Landroid/view/View;->setContentSensitivity(I)V
            return-void
        .end method
        # an overlay / popup window added by hand
        .method public overlay(Landroid/view/WindowManager;Landroid/view/View;Landroid/view/WindowManager${'$'}LayoutParams;)V
            .registers 4
            invoke-interface {p1, p2, p3}, Landroid/view/WindowManager;->addView(Landroid/view/View;Landroid/view/ViewGroup${'$'}LayoutParams;)V
            return-void
        .end method
        """,
        // Compose dialog (androidx) and a Flutter plugin calling the same framework methods
        """
        .class public Landroidx/compose/ui/window/DialogWrapper;
        .super Ljava/lang/Object;
        .method public static apply(Landroid/view/Window;Z)V
            .registers 4
            if-eqz p1, :off
            const/16 v0, 0x2000
            goto :set
            :off
            const/4 v0, 0x0
            :set
            const/16 v1, 0x2000
            invoke-virtual {p0, v0, v1}, Landroid/view/Window;->setFlags(II)V
            return-void
        .end method
        """,
        """
        .class public Lio/flutter/plugins/flutter_windowmanager/Plugin;
        .super Ljava/lang/Object;
        .method public static secure(Landroid/app/Activity;)V
            .registers 3
            invoke-virtual {p0}, Landroid/app/Activity;->getWindow()Landroid/view/Window;
            move-result-object v0
            const/16 v1, 0x2000
            invoke-virtual {v0, v1}, Landroid/view/Window;->addFlags(I)V
            return-void
        .end method
        """,
    )

    @Test
    fun flagSecureEveryCallShapeIsRedirectedAndConstantsCleared() {
        val b = dex(*secureApp)
        val plan = DexPatcher.plan(listOf(b), removeAds = false, allowShots = true)
        assertTrue((plan.kinds["Lapp/Sec;"] ?: 0) and DexPatcher.K_ACTIVITY != 0)
        val r = DexPatcher.patch(b, plan)
        val out = r.bytes!!
        // literal: redirected, and its constant (used only by this call) cleared to 0
        assertEquals(listOf("invoke-virtual Landroid/app/Activity;->getWindow", "move-result-object ", "const/4 0x0", "invoke-static Lcom/milad/micloner/rt/CloneRt;->setFlags", "return-void "),
            code(out, "Lapp/Sec;", "literal"))
        // OR-ed flags: the other flag stays (0x80 FLAG_KEEP_SCREEN_ON)
        assertTrue(code(out, "Lapp/Sec;", "ored").any { it.startsWith("const") && it.endsWith("0x80") })
        assertTrue(code(out, "Lapp/Sec;", "ored").any { it.contains("CloneRt;->addFlags") })
        // mask argument: the 0x2000 bit is cleared in the flags and in the mask
        val mask = code(out, "Lapp/Sec;", "mask")
        assertEquals(2, mask.count { it == "const/4 0x0" }); assertFalse(mask.any { it.endsWith("0x2000") }); assertTrue(mask.any { it.contains("CloneRt;->setFlags") })
        // OR-ed literal: 0x2000 cleared, FLAG_FULLSCREEN (0x400) kept
        val ol = code(out, "Lapp/Sec;", "oredLit")
        assertTrue(ol.toString(), ol.contains("or-int/lit16 0x400")); assertTrue(ol.any { it.contains("CloneRt;->addFlags") })
        // SurfaceView.setSecure(true) becomes setSecure(false) in the code, and the call goes through CloneRt
        assertTrue(code(out, "Lapp/Sec;", "surface").contains("const/4 0x0"))
        assertTrue(code(out, "Lapp/Sec;", "computed").any { it.contains("CloneRt;->addFlags") })
        val params = code(out, "Lapp/Sec;", "params")
        assertTrue(params.contains("and-int/lit16 0xffffdfff")); assertTrue(params.any { it.contains("CloneRt;->setAttributes") })
        assertTrue(code(out, "Lapp/Sec;", "surface").any { it.contains("CloneRt;->setSecure") })
        val newer = code(out, "Lapp/Sec;", "newer")
        assertTrue(newer.any { it.contains("CloneRt;->recents") }); assertTrue(newer.any { it.contains("CloneRt;->noCapture") }); assertTrue(newer.any { it.contains("CloneRt;->contentSensitivity") })
        assertTrue(code(out, "Lapp/Sec;", "overlay").any { it.contains("CloneRt;->addView") })
        assertTrue(code(out, "Landroidx/compose/ui/window/DialogWrapper;", "apply").any { it.contains("CloneRt;->setFlags") })
        assertTrue(code(out, "Lio/flutter/plugins/flutter_windowmanager/Plugin;", "secure").let { c -> c.any { it.contains("CloneRt;->addFlags") } && c.contains("const/4 0x0") })
        assertEquals(13, r.stats.windowCalls + r.stats.surfaceSecure + r.stats.recents + r.stats.sensitivity + r.stats.captureCallbacks)
        assertEquals(1, r.stats.layoutParamsWrites)
        assertEquals(7, r.stats.constsCleared)
        val v = DexPatcher.verify(listOf(out), plan)
        assertTrue(v.secureLeft.toString(), v.secureLeft.isEmpty()); assertEquals(0, v.lpLeft)
        // every CloneRt method a patched site calls exists in micloner-rt.dex with that exact descriptor
        val missing = rtRefs(out) - rtMethods()
        assertTrue(missing.toString(), missing.isEmpty())
    }

    @Test
    fun superCallsInsideAnOverrideAreNotRedirected() {
        val b = dex("""
            .class public Lapp/MyWindow;
            .super Landroid/view/Window;
            .method public setFlags(II)V
                .registers 3
                invoke-super {p0, p1, p2}, Landroid/view/Window;->setFlags(II)V
                return-void
            .end method
            """)
        val r = DexPatcher.patch(b, DexPatcher.plan(listOf(b), false, true))
        assertEquals(null, r.bytes)
    }

    // ---- ads ------------------------------------------------------------------------------------------------------

    /** MaxRay's shape: R8-renamed AdMob (class names a/b/c…), found by structure. */
    private val obfuscatedAdmob = arrayOf(
        """
        .class public final Lz/e77;
        .super Ljava/lang/Object;
        .method public static a(Landroid/content/Context;Ljava/lang/String;Lz/x7;Lz/np;)V
            .registers 6
            const-string v0, "Context cannot be null."
            const-string v0, "adUnitId cannot be null."
            const-string v0, "#008 Must be called on the main UI thread."
            return-void
        .end method
        """,
        """
        .class public abstract Lz/kd;
        .super Ljava/lang/Object;
        .method public abstract o(Lz/c13;)V
        .end method
        .method public abstract p(Ljava/lang/Object;)V
        .end method
        .method public abstract q(Ljava/lang/Throwable;)V
        .end method
        """,
        """
        .class public abstract Lz/np;
        .super Lz/kd;
        """,
        """
        .class public Lz/vba;
        .super Ljava/lang/Object;
        .method public constructor <init>(ILjava/lang/String;Ljava/lang/String;Lz/vba;)V
            .registers 5
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
        """,
        """
        .class public final Lz/c13;
        .super Lz/vba;
        .method public constructor <init>(ILjava/lang/String;Ljava/lang/String;Lz/vba;Lz/cj4;)V
            .registers 6
            invoke-direct {p0, p1, p2, p3, p4}, Lz/vba;-><init>(ILjava/lang/String;Ljava/lang/String;Lz/vba;)V
            return-void
        .end method
        """,
        """
        .class public Lz/x7;
        .super Ljava/lang/Object;
        """,
        """
        .class public Lz/h20;
        .super Landroid/view/ViewGroup;
        .method public final a(Lz/x7;)V
            .registers 2
            const-string v0, "#008 Must be called on the main UI thread."
            return-void
        .end method
        .method public getAdUnitId()Ljava/lang/String;
            .registers 2
            const/4 v0, 0x0
            return-object v0
        .end method
        """,
        """
        .class public Lz/AppCode;
        .super Ljava/lang/Object;
        .method public static load(Landroid/content/Context;Lz/np;)V
            .registers 4
            const-string v0, "ca-app-pub-1/2"
            const/4 v1, 0x0
            invoke-static {p0, v0, v1, p1}, Lz/e77;->a(Landroid/content/Context;Ljava/lang/String;Lz/x7;Lz/np;)V
            return-void
        .end method
        """,
    )

    @Test
    fun obfuscatedAdmobLoadEndsThroughItsOwnFailureCallback() {
        val b = dex(*obfuscatedAdmob)
        val plan = DexPatcher.plan(listOf(b), removeAds = true, allowShots = false)
        val load = plan.admobLoads.values.single()
        assertEquals("o", load.fail); assertEquals("z.c13", load.err)
        assertEquals(setOf("Lz/h20;->a(Lz/x7;)V"), plan.admobViews)
        val r = DexPatcher.patch(b, plan)
        val body = code(r.bytes!!, "Lz/e77;", "a")
        assertEquals(listOf("move-object/from16 ", "const-string \"o\"", "const-string \"z.c13\"", "invoke-static Lcom/milad/micloner/rt/CloneRt;->failLoad", "return-void "), body)
        assertTrue(code(r.bytes!!, "Lz/h20;", "a").any { it.contains("CloneRt;->collapse") })
        // the app's own call site is untouched: it still calls load and gets the failure in its callback
        assertTrue(code(r.bytes!!, "Lz/AppCode;", "load").any { it.contains("Lz/e77;->a") })
        assertTrue(DexPatcher.verify(listOf(r.bytes!!), plan).adLeft.isEmpty())
        assertEquals(2, r.stats.adPatched["admob"])
        val missing = rtRefs(r.bytes!!) - rtMethods()
        assertTrue(missing.toString(), missing.isEmpty())
        // plan survives the trip to the :dexrw process
        val back = DexPatcher.Plan.fromJson(plan.toJson())
        assertEquals(plan.admobLoads.keys, back.admobLoads.keys); assertEquals(plan.admobViews, back.admobViews)
        assertEquals(r.stats.toJson(), DexPatcher.Stats.fromJson(r.stats.toJson()).toJson())
    }

    /** One small class per network with the real public entry point; the patch must end it through a callback. */
    private fun sdk(cls: String, method: String, sig: String, static: Boolean, ret: String = "V"): String {
        val regs = 1 + sig.count { it == ';' } + sig.count { it == 'I' || it == 'Z' } + 2
        return """
            .class public L$cls;
            .super Ljava/lang/Object;
            .method public ${if (static) "static " else ""}$method($sig)$ret
                .registers $regs
                ${if (ret == "V") "return-void" else "const/4 v0, 0x1\n    return v0"}
            .end method
            """
    }

    @Test
    fun everyNamedNetworkEntryPointEndsThroughItsCallback() {
        val cases = listOf(
            Triple("unity", sdk("com/unity3d/ads/UnityAds", "load", "Ljava/lang/String;Lcom/unity3d/ads/IUnityAdsLoadListener;", true), "onUnityAdsFailedToLoad"),
            Triple("levelplay", sdk("com/unity3d/mediation/interstitial/LevelPlayInterstitialAd", "loadAd", "", false), "onAdLoadFailed"),
            Triple("applovin", sdk("com/applovin/mediation/ads/MaxInterstitialAd", "loadAd", "", false), "onAdLoadFailed"),
            Triple("applovin", sdk("com/applovin/mediation/ads/MaxRewardedAd", "loadAd", "", false), "onAdLoadFailed"),
            Triple("meta", sdk("com/facebook/ads/InterstitialAd", "loadAd", "", false), "onError"),
            Triple("yandex", sdk("com/yandex/mobile/ads/rewarded/RewardedAdLoader", "loadAd", "Lcom/yandex/mobile/ads/common/AdRequestConfiguration;", false), "onAdFailedToLoad"),
            Triple("pangle", sdk("com/bytedance/sdk/openadsdk/api/reward/PAGRewardedAd", "loadAd", "Ljava/lang/String;Lcom/bytedance/sdk/openadsdk/api/reward/PAGRewardedRequest;Lcom/bytedance/sdk/openadsdk/api/reward/PAGRewardedAdLoadListener;", true), "onError"),
            Triple("tapsell", sdk("ir/tapsell/sdk/Tapsell", "requestAd", "Landroid/content/Context;Ljava/lang/String;Lir/tapsell/sdk/TapsellAdRequestOptions;Lir/tapsell/sdk/TapsellAdRequestListener;", true), "onError|onNoAdAvailable"),
            Triple("tapsell", sdk("ir/tapsell/plus/TapsellPlus", "requestRewardedVideoAd", "Landroid/app/Activity;Ljava/lang/String;Lir/tapsell/plus/AdRequestCallback;", true), "error"),
            Triple("tapsell", sdk("ir/tapsell/mediation/Tapsell", "requestInterstitialAd", "Ljava/lang/String;Landroid/app/Activity;Lir/tapsell/mediation/ad/request/RequestResultListener;", true), "onFailure"),
            Triple("adivery", sdk("com/adivery/sdk/Adivery", "requestInterstitialAd", "Landroid/content/Context;Ljava/lang/String;", true), "onError"),
            Triple("startapp", sdk("com/startapp/sdk/adsbase/StartAppAd", "loadAd", "Lcom/startapp/sdk/adsbase/adlisteners/AdEventListener;", false), "onFailedToReceiveAd"),
            Triple("huawei", sdk("com/huawei/hms/ads/reward/RewardAd", "loadAd", "Lcom/huawei/hms/ads/AdParam;Lcom/huawei/hms/ads/reward/RewardAdLoadListener;", false), "onRewardAdFailedToLoad"),
            Triple("mintegral", sdk("com/mbridge/msdk/out/MBRewardVideoHandler", "load", "", false), "onLoadCampaignFail|onVideoLoadFail"),
            Triple("mytarget", sdk("com/my/target/ads/InterstitialAd", "load", "", false), "onNoAd"),
            Triple("inmobi", sdk("com/inmobi/ads/InMobiInterstitial", "load", "", false), "onAdLoadFailed"),
            Triple("vungle", sdk("com/vungle/ads/RewardedAd", "load", "Ljava/lang/String;", false), "onAdFailedToLoad"),
            Triple("chartboost", sdk("com/chartboost/sdk/ads/Interstitial", "isCached", "", false, "Z"), null),
            Triple("magnet", sdk("com/magnetadservices/sdk/MagnetInterstitialAd", "loadAd", "Ljava/lang/String;", false), AdRules.LOAD_FAIL),
            Triple("adad", sdk("ir/adad/client/InterstitialAd", "requestInterstitialAd", "", false), AdRules.LOAD_FAIL),
            Triple("tapligh", sdk("com/tapligh/sdk/display/Tapligh", "showAd", "Ljava/lang/String;", false), AdRules.SHOW_FAIL),
        )
        for ((net, smali, fail) in cases) {
            val b = dex(smali)
            val cls = open(b).classes.single()
            val plan = DexPatcher.plan(listOf(b), removeAds = true, allowShots = false)
            assertTrue("$net found in ${cls.type}", (plan.found[net] ?: 0) > 0)
            val r = DexPatcher.patch(b, plan)
            assertNotNull("$net ${cls.type} patched", r.bytes)
            assertEquals(net, 1, r.stats.adPatched[net])
            val body = code(r.bytes!!, cls.type, cls.methods.single().name)
            if (fail == null) assertEquals(listOf("const/4 0x0", "return "), body)
            else {
                assertTrue("$net: $body", body.any { it == "const-string \"$fail\"" })
                assertTrue("$net: $body", body.any { it.contains("CloneRt;->fail") })
            }
            val missing = rtRefs(r.bytes!!) - rtMethods()
            assertTrue("$net $missing", missing.isEmpty())
        }
    }

    @Test
    fun adiveryGlobalListenerIsKeptForTheFailure() {
        val b = dex(sdk("com/adivery/sdk/Adivery", "addGlobalListener", "Lcom/adivery/sdk/AdiveryListener;", true))
        val r = DexPatcher.patch(b, DexPatcher.plan(listOf(b), true, false))
        assertTrue(code(r.bytes!!, "Lcom/adivery/sdk/Adivery;", "addGlobalListener").any { it.contains("CloneRt;->remember") })
    }

    @Test
    fun aBareAdHostStringIsNotANetwork() {
        // NewPipe / LibreTube carry YouTube's ad host names but no ad SDK: no "AdMob" chip, nothing patched
        val b = dex("""
        .class public Lorg/example/Extractor;
        .super Ljava/lang/Object;
        .method public static hosts()Ljava/lang/String;
            .registers 1
            const-string v0, "googleads.g.doubleclick.net"
            return-object v0
        .end method
        """)
        assertTrue(AdRules.scan(listOf(b)).isEmpty())
        assertTrue(DexPatcher.plan(listOf(b), true, false).found.isEmpty())
        // the SDK's own string still counts
        val sdk = dex("""
        .class public Lorg/example/Obf;
        .super Ljava/lang/Object;
        .method public static m()Ljava/lang/String;
            .registers 1
            const-string v0, "#008 Must be called on the main UI thread."
            return-object v0
        .end method
        """)
        assertEquals(setOf("admob"), AdRules.scan(listOf(sdk)).keys)
    }

    @Test
    fun appCodeAndPushAndSignInAreLeftAlone() {
        val b = dex(
            sdk("com/example/app/AdsHelper", "loadAd", "", false),            // the app's own wrapper: its call into the SDK is patched instead
            sdk("com/google/firebase/messaging/FirebaseMessaging", "showAd", "", false),
            sdk("com/google/android/gms/ads/identifier/AdvertisingIdClient", "loadAd", "", false),
        )
        val r = DexPatcher.patch(b, DexPatcher.plan(listOf(b), true, false))
        assertEquals(null, r.bytes)
    }

    @Test
    fun adHostsAreBlockedAndOwnHostsAreNot() {
        val b = dex("""
            .class public Lapp/Net;
            .super Ljava/lang/Object;
            .method public static f(Ljava/lang/String;Ljava/net/URL;)V
                .registers 3
                invoke-static {p0}, Ljava/net/InetAddress;->getAllByName(Ljava/lang/String;)[Ljava/net/InetAddress;
                invoke-virtual {p1}, Ljava/net/URL;->openConnection()Ljava/net/URLConnection;
                return-void
            .end method
            """)
        val r = DexPatcher.patch(b, DexPatcher.plan(listOf(b), true, false))
        assertEquals(2, r.stats.netCalls)
        for (h in listOf("googleads.g.doubleclick.net", "pagead2.googlesyndication.com", "api.tapsell.ir", "sdk.adivery.com", "d.applovin.com",
                "config.unityads.unity3d.com", "an.facebook.com", "adsdk.yandex.ru", "Yektanet.com.")) assertTrue(h, AdHosts.matches(h))
        for (h in listOf("graph.facebook.com", "www.google.com", "firebaseinstallations.googleapis.com", "api.telegram.org", "fonts.gstatic.com",
                "mytapsell.ir.example.com", "notdoubleclick.net")) assertFalse(h, AdHosts.matches(h))
        assertTrue(AdHosts.matchesUrl("https://www.google.com/pagead/conversion"))
        assertFalse(AdHosts.matchesUrl("https://www.google.com/search?q=ads"))
    }

    @Test
    fun manifestAdComponentsOffButProvidersAndPushKept() {
        assertTrue(AdRules.isAdComponent("com.google.android.gms.ads.AdActivity"))
        assertTrue(AdRules.isAdComponent("ir.tapsell.sdk.TapsellAdActivity"))
        assertTrue(AdRules.isAdComponent("com.adivery.sdk.AdiveryActivity"))
        assertFalse(AdRules.isAdComponent("com.google.android.gms.ads.MobileAdsInitProvider"))
        assertFalse(AdRules.isAdComponent("com.google.firebase.messaging.FirebaseMessagingService"))
        assertFalse(AdRules.isAdComponent("com.pardis.maxray.ui.MainActivity"))
        assertTrue(AdRules.NETWORKS.count { it.iran } >= 6)
        assertTrue(AdRules.NETWORKS.size >= 40)
    }

    @Test
    fun corpusAppsWithoutAdsKeepEveryByte() {
        val dir = System.getProperty("corpusDir")?.let { File(it, "apk") }
        org.junit.Assume.assumeTrue(dir != null && dir.isDirectory)
        val apks = dir!!.listFiles { f -> f.name.endsWith(".apk") }!!.sortedBy { it.length() }.take(6)
        for (a in apks) java.util.zip.ZipFile(a).use { z ->
            val dexes = z.entries().asSequence().filter { Regex("classes\\d*\\.dex").matches(it.name) }.map { e -> z.getInputStream(e).use { it.readBytes() } }.toList()
            val plan = DexPatcher.plan(dexes, removeAds = true, allowShots = false)
            if (plan.found.isEmpty()) for (d in dexes) {
                val r = DexPatcher.patch(d, plan)
                // no ad SDK: only ad-host checks may be added (network calls), never anything else
                assertEquals(a.name, 0, r.stats.adTotal)
            }
        }
    }
}
