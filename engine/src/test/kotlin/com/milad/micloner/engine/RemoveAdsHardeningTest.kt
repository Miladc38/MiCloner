package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.smali.Smali
import com.android.tools.smali.smali.SmaliOptions
import com.milad.micloner.rt.AdHosts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Hardened Remove Ads verification: AdHosts, AdRules integrity, GMA Next-Gen, modern/Iranian SDKs, WebView base URL, AdGate. */
class RemoveAdsHardeningTest {

    private fun dex(vararg classes: String): ByteArray {
        val dir = Files.createTempDirectory("ads-hardening").toFile()
        val files = classes.mapIndexed { i, c -> File(dir, "c$i.smali").apply { writeText(c.trimIndent() + "\n") }.path }
        val out = File(dir, "classes.dex")
        val o = SmaliOptions().apply { apiLevel = 26; outputDexFile = out.path }
        assertTrue("smali assemble", Smali.assemble(o, files))
        return out.readBytes().also { dir.deleteRecursively() }
    }

    private fun open(b: ByteArray) = DexBackedDexFile(Opcodes.forApi(26), b)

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

    private fun rtRefs(b: ByteArray): Set<String> = open(b).classes.flatMap { c ->
        c.methods.flatMap { m ->
            m.implementation?.instructions?.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
                ?.filter { it.definingClass == DexPatcher.RT }
                ?.map { "${it.definingClass}->${it.name}(" + it.parameterTypes.joinToString("") + ")" + it.returnType }
                ?: emptyList()
        }
    }.toSet()

    private fun rtMethods(): Set<String> {
        val f = System.getProperty("rtDex")?.let(::File)
        Assume.assumeTrue(f != null && f.isFile)
        return open(f!!.readBytes()).classes.flatMap { c ->
            c.methods.map { "${c.type}->${it.name}(" + it.parameterTypes.joinToString("") + ")" + it.returnType }
        }.toSet()
    }

    @Test
    fun noDuplicateNamedEntriesOrNetworkIds() {
        val dupIds = AdRules.NETWORKS.groupBy { it.id }.filterValues { it.size > 1 }.keys
        assertTrue("duplicate network ids: $dupIds", dupIds.isEmpty())

        val dupNamed = AdRules.NAMED.groupBy { it.cls to it.method }.filterValues { it.size > 1 }.keys
        assertTrue("duplicate NAMED entries: $dupNamed", dupNamed.isEmpty())

        assertTrue("expected >= 50 networks, got ${AdRules.NETWORKS.size}", AdRules.NETWORKS.size >= 50)
        assertTrue("expected >= 7 Iran networks", AdRules.NETWORKS.count { it.iran } >= 7)
    }

    @Test
    fun adHostsAreUniqueValidAndCoverModernAndIranianNetworks() {
        val list = AdHosts.HOSTS.toList()
        val dups = list.groupBy { it }.filterValues { it.size > 1 }.keys
        assertTrue("duplicate AdHosts entries: $dups", dups.isEmpty())
        for (h in list) {
            assertEquals("must be lowercase trimmed: '$h'", h.trim().lowercase(), h)
            assertTrue("must contain dot: '$h'", '.' in h)
            assertFalse("must not start/end with dot: '$h'", h.startsWith(".") || h.endsWith("."))
            assertTrue("self-match failed for $h", AdHosts.matches(h))
            assertTrue("subdomain match failed for $h", AdHosts.matches("sub.$h"))
        }

        val mustBlock = listOf(
            "imasdk.googleapis.com",
            "ep1.adtrafficquality.google",
            "sdkapi.dsp-api.moloco.com",
            "sdkopmetrics-eu.dsp-api.moloco.com",
            "api.bigossp.com",
            "static-web.adsbigo.com",
            "api.anythinktech.com",
            "api.tradplusad.com",
            "axon.ai",
            "api.sabavision.com",
            "san.sabavision.com",
            "api.tapsell.ir",
            "api.tapsell.com",
            "api.sanjagh.com",
            "cdn.clickyab.com",
            "api.kaprila.com",
            "pangolin-sdk-toutiao.com",
        )
        for (h in mustBlock) assertTrue("should block $h", AdHosts.matches(h))

        val mustAllow = listOf(
            "googleapis.com",
            "firebaseinstallations.googleapis.com",
            "maps.googleapis.com",
            "gstatic.com",
            "fonts.gstatic.com",
            "cloudfront.net",
            "fbcdn.net",
            "graph.facebook.com",
            "aparat.com",
            "www.aparat.com",
            "filimo.com",
            "bigo.sg",
            "bigo.tv",
            "pushe.co",
            "najva.com",
            "metrix.ir",
            "adtrace.io",
            "cafebazaar.ir",
            "myket.ir",
            "notdoubleclick.net",
            "notsabavision.com",
            "",
            "   ",
            ".",
        )
        for (h in mustAllow) assertFalse("must NOT block '$h'", AdHosts.matches(h))
    }

    @Test
    fun adHostsMatchesUrlsIncludingProtocolRelativeUserInfoAndSharedPaths() {
        val blocked = listOf(
            "https://googleads.g.doubleclick.net/mads/gma",
            "//googleads.g.doubleclick.net/mads/gma",
            "  HTTPS://API.TAPSELL.IR/v2/ads  ",
            "https://user:pass@imasdk.googleapis.com/js/sdkloader/ima3.js",
            "https://sdkapi.dsp-api.moloco.com:443/v1/bid",
            "https://www.google.com/pagead/conversion/123/",
            "https://google.com/aclk?sa=l",
            "https://www.youtube.com/api/stats/ads?ns=yt",
            "https://www.youtube.com/pagead/viewthroughconversion/",
            "//www.youtube.com/ptracking?ei=123",
        )
        for (u in blocked) assertTrue("should block URL: $u", AdHosts.matchesUrl(u))

        val allowed = listOf(
            "https://www.google.com/search?q=ads",
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://www.aparat.com/v/abc",
            "https://fake.example/https://googleads.g.doubleclick.net/",
            "javascript:void(0)",
            "about:blank",
            "",
        )
        for (u in allowed) assertFalse("must NOT block URL: $u", AdHosts.matchesUrl(u))
    }

    @Test
    fun modernAndNextGenSdksAreDetectedAndPatched() {
        val cases = listOf(
            Triple("admob", sdk("com/google/android/libraries/ads/mobile/sdk/interstitial/InterstitialAd", "load", "Lcom/google/android/libraries/ads/mobile/sdk/common/AdRequest;Lcom/google/android/libraries/ads/mobile/sdk/common/AdLoadCallback;", true), false),
            Triple("admob", sdk("com/google/android/libraries/ads/mobile/sdk/rewarded/RewardedAd", "show", "Landroid/app/Activity;Lcom/google/android/libraries/ads/mobile/sdk/rewarded/OnUserEarnedRewardListener;", false), false),
            Triple("admob", sdk("com/google/android/libraries/ads/mobile/sdk/appopen/AppOpenAd", "load", "Lcom/google/android/libraries/ads/mobile/sdk/common/AdRequest;Lcom/google/android/libraries/ads/mobile/sdk/common/AdLoadCallback;", true), false),
            Triple("admob", sdk("com/google/android/libraries/ads/mobile/sdk/nativead/NativeAdLoader", "load", "Lcom/google/android/libraries/ads/mobile/sdk/nativead/NativeAdRequest;Lcom/google/android/libraries/ads/mobile/sdk/nativead/NativeAdLoaderCallback;", true), false),
            Triple("admob", sdk("com/google/android/libraries/ads/mobile/sdk/banner/AdView", "loadAd", "Lcom/google/android/libraries/ads/mobile/sdk/common/AdRequest;Lcom/google/android/libraries/ads/mobile/sdk/common/AdLoadCallback;", false), false),
            Triple("bigo", sdk("sg/bigo/ads/api/InterstitialAdLoader", "loadAd", "Lsg/bigo/ads/api/InterstitialAdRequest;", false), false),
            Triple("bigo", sdk("sg/bigo/ads/api/RewardVideoAdLoader", "loadAd", "Lsg/bigo/ads/api/RewardVideoAdRequest;", false), false),
            Triple("topon", sdk("com/anythink/interstitial/api/ATInterstitial", "load", "", false), false),
            Triple("topon", sdk("com/anythink/interstitial/api/ATInterstitial", "isAdReady", "", false, "Z"), true),
            Triple("topon", sdk("com/anythink/rewardvideo/api/ATRewardVideoAd", "show", "Landroid/app/Activity;", false), false),
            Triple("levelplay", sdk("com/unity3d/mediation/interstitial/LevelPlayInterstitialAd", "showAd", "Landroid/app/Activity;", false), false),
            Triple("levelplay", sdk("com/unity3d/mediation/rewarded/LevelPlayRewardedAd", "isAdReady", "", false, "Z"), true),
            Triple("applovin", sdk("com/applovin/mediation/ads/MaxInterstitialAd", "showAd", "", false), false),
            Triple("applovin", sdk("com/applovin/mediation/ads/MaxRewardedAd", "isReady", "", false, "Z"), true),
            Triple("meta", sdk("com/facebook/ads/InterstitialAd", "show", "", false, "Z"), true),
            Triple("meta", sdk("com/facebook/ads/RewardedVideoAd", "isAdLoaded", "", false, "Z"), true),
            Triple("vungle", sdk("com/vungle/ads/InterstitialAd", "play", "Landroid/content/Context;", false), false),
            Triple("vungle", sdk("com/vungle/ads/RewardedAd", "canPlayAd", "", false, "Z"), true),
            Triple("mintegral", sdk("com/mbridge/msdk/newinterstitial/out/MBNewInterstitialHandler", "isReady", "", false, "Z"), true),
            Triple("pangle", sdk("com/bytedance/sdk/openadsdk/api/interstitial/PAGInterstitialAd", "show", "Landroid/app/Activity;", false), false),
            Triple("inmobi", sdk("com/inmobi/ads/InMobiInterstitial", "isReady", "", false, "Z"), true),
            Triple("chartboost", sdk("com/chartboost/sdk/ads/Interstitial", "show", "", false), false),
            Triple("yandex", sdk("com/yandex/mobile/ads/rewarded/RewardedAd", "show", "Landroid/app/Activity;", false), false),
            Triple("sabavision", sdk("ir/sabavision/sdk/SabaAd", "requestAd", "Landroid/content/Context;", true), false),
        )
        val availableRt = runCatching { rtMethods() }.getOrNull()
        for ((net, smali, isBool) in cases) {
            val b = dex(smali)
            val cls = open(b).classes.single()
            val plan = DexPatcher.plan(listOf(b), removeAds = true, allowShots = false)
            assertTrue("$net must be detected in ${cls.type}", (plan.found[net] ?: 0) > 0)
            val r = DexPatcher.patch(b, plan)
            assertNotNull("$net ${cls.type} must be patched", r.bytes)
            assertEquals("$net patched count in ${cls.type}", 1, r.stats.adPatched[net])
            if (isBool) {
                val m = open(r.bytes!!).classes.single().methods.single()
                assertEquals("Z", m.returnType)
            }
            if (availableRt != null) {
                val missing = rtRefs(r.bytes!!) - availableRt
                assertTrue("$net missing rt refs: $missing", missing.isEmpty())
            }
        }
    }

    @Test
    fun nextGenCommonAndInitClassesStayExcluded() {
        val b = dex(
            sdk("com/google/android/libraries/ads/mobile/sdk/MobileAds", "loadAd", "", true),
            sdk("com/google/android/libraries/ads/mobile/sdk/initialization/InitializationConfig", "loadAd", "", false),
            sdk("com/google/android/libraries/ads/mobile/sdk/common/AdRequest", "loadAd", "", false),
        )
        assertEquals(null, DexPatcher.patch(b, DexPatcher.plan(listOf(b), true, false)).bytes)
    }

    @Test
    fun webViewLoadDataWithBaseUrlIsRedirectedAndExistsInRtDex() {
        val b = dex("""
            .class public Lapp/AdWeb;
            .super Ljava/lang/Object;
            .method public static render(Landroid/webkit/WebView;)V
                .registers 7
                move-object v0, p0
                const-string v1, "https://googleads.g.doubleclick.net/"
                const-string v2, "<html></html>"
                const-string v3, "text/html"
                const-string v4, "utf-8"
                const/4 v5, 0x0
                invoke-virtual/range {v0 .. v5}, Landroid/webkit/WebView;->loadDataWithBaseURL(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V
                return-void
            .end method
        """)
        val r = DexPatcher.patch(b, DexPatcher.plan(listOf(b), removeAds = true, allowShots = false))
        assertNotNull(r.bytes)
        assertEquals(1, r.stats.netCalls)
        val refs = rtRefs(r.bytes!!)
        assertTrue(refs.toString(), refs.any { it.contains("->loadDataWithBaseURL(") })
        val missing = refs - rtMethods()
        assertTrue("missing rt refs: $missing", missing.isEmpty())
    }

    @Test
    fun adGateRecognizesNewerPersianAndEnglishWaitPhrasesWithoutFalsePositives() {
        val yes = listOf(
            "Preparing ad, please wait…",
            "Fetching video ad…",
            "Ad will play in 5 seconds",
            "در حال آماده‌سازی تبلیغ...",
            "در حال دریافت تبلیغ، لطفاً صبر کنید",
            "تا پایان تبلیغ صفحه را نبندید",
        )
        val no = listOf(
            "Watch an ad to unlock premium features",
            "Remove ads forever",
            "خرید اشتراک بدون تبلیغ",
            "Blocks ads and trackers while loading pages",
            "Preparing download…",
        )
        for (s in yes) assertTrue("should match wait text: $s", AdGate.isAdWaitText(s))
        for (s in no) assertFalse("should NOT match wait text: $s", AdGate.isAdWaitText(s))
    }
}
