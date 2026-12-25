package com.milad.micloner.engine

/**
 * v1.7.7 "Remove ads" knowledge base (research/18 §3): every ad network Mi Cloner knows, how to recognise it in an app
 * (also when the app is obfuscated) and how its load / show entry points end through the SDK's own callbacks.
 *
 * Merged and de-duplicated from (data lists only, see NOTICE):
 *  - KenDvD/Remove-Android-app-ads- ad_patterns.json (46 SDKs: smali_classes, manifest_patterns),
 *  - anxkhn/apk-ad-remover reference/ad-patterns.json (MIT): ad_sdk_signatures, void/bool stub method names,
 *  - bidhata/APK-Purifier src/data/ad_classes.txt (MIT),
 *  - TechnoIndian/ApkPatcher Ads_Patch.py (MIT) network alternation and load/show method-name lists,
 *  - App Manager-style component prefixes already in [TrackerComponents],
 *  - the Iranian networks' public SDK docs (Tapsell, Tapsell Plus, Tapsell Mediation, Adivery / Yektanet, Magnet,
 *    Adad, Mediaad, Tapligh).
 */
object AdRules {
    /**
     * @param prefixes class-descriptor prefixes ("Lcom/unity3d/ads/") — evidence in an unobfuscated app and the scope of
     *   the generic load/show rules.
     * @param markers strings that survive obfuscation (binder interface names, SDK error texts, endpoints).
     * @param components manifest component class-name prefixes (activities / services / receivers switched off).
     */
    class Network(
        val id: String,
        val name: String,
        val prefixes: List<String>,
        val markers: List<String> = emptyList(),
        val components: List<String> = prefixes.map { it.removePrefix("L").replace('/', '.') },
        val iran: Boolean = false,
    )

    val NETWORKS: List<Network> = listOf(
        Network("admob", "Google AdMob / Ad Manager", listOf("Lcom/google/android/gms/ads/", "Lcom/google/ads/", "Lcom/google/android/libraries/ads/mobile/sdk/"),
            listOf("com.google.android.gms.ads.internal.client.IAdManager", "#008 Must be called on the main UI thread.",
                "com.google.android.gms.ads.internal.client.IAdLoader", "googleads.g.doubleclick.net",
                "com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback"),
            listOf("com.google.android.gms.ads.AdActivity", "com.google.android.gms.ads.AdService",
                "com.google.android.gms.ads.OutOfContextTestingActivity", "com.google.android.gms.ads.NotificationHandlerActivity",
                "com.google.android.libraries.ads.mobile.sdk.AdActivity")),
        Network("ima", "Google IMA (video ads)", listOf("Lcom/google/ads/interactivemedia/"), listOf("imasdk.googleapis.com")),
        Network("unity", "Unity Ads", listOf("Lcom/unity3d/ads/", "Lcom/unity3d/services/ads/", "Lcom/unity3d/services/banners/"),
            listOf("unityads.unity3d.com"), listOf("com.unity3d.ads.", "com.unity3d.services.ads.")),
        Network("levelplay", "ironSource / LevelPlay", listOf("Lcom/ironsource/", "Lcom/unity3d/mediation/", "Lcom/supersonicads/"),
            listOf("ironsrc.mobi", "supersonicads.com"), listOf("com.ironsource.", "com.unity3d.mediation.")),
        Network("applovin", "AppLovin / MAX", listOf("Lcom/applovin/"), listOf("applovin.com", "applvn.com", "axon.ai")),
        Network("meta", "Meta Audience Network", listOf("Lcom/facebook/ads/", "Lcom/facebook/audiencenetwork/"),
            listOf("an.facebook.com"), listOf("com.facebook.ads.")),
        Network("vungle", "Liftoff / Vungle", listOf("Lcom/vungle/"), listOf("vungle.com")),
        Network("chartboost", "Chartboost", listOf("Lcom/chartboost/"), listOf("live.chartboost.com")),
        Network("inmobi", "InMobi", listOf("Lcom/inmobi/"), listOf("inmobi.com")),
        Network("pangle", "Pangle (ByteDance)", listOf("Lcom/bytedance/sdk/openadsdk/", "Lcom/pangle/", "Lcom/bykv/vk/openvk/"),
            listOf("pangleglobal.com", "pangle.io", "pangolin-sdk-toutiao.com")),
        Network("mintegral", "Mintegral", listOf("Lcom/mbridge/msdk/", "Lcom/mintegral/"), listOf("mbridgeads.com", "rayjump.com")),
        Network("bigo", "BIGO Ads", listOf("Lsg/bigo/ads/"), listOf("sg.bigo.ads.api", "bigossp.com", "adsbigo.com")),
        Network("moloco", "Moloco Ads", listOf("Lcom/moloco/sdk/"), listOf("com.moloco.sdk.publisher", "dsp-api.moloco.com")),
        Network("topon", "TopOn / ThinkUp", listOf("Lcom/anythink/"), listOf("anythinktech.com", "toponad.com")),
        Network("tradplus", "TradPlus", listOf("Lcom/tradplus/ads/"), listOf("tradplusad.com")),
        Network("cas", "CAS.AI (CleverAdsSolutions)", listOf("Lcom/cleversolutions/ads/", "Lcom/cleveradssolutions/sdk/")),
        Network("wortise", "Wortise", listOf("Lcom/wortise/ads/")),
        Network("yodo1", "Yodo1 MAS", listOf("Lcom/yodo1/mas/"), listOf("com.yodo1.mas.Yodo1Mas")),
        Network("yandex", "Yandex Ads", listOf("Lcom/yandex/mobile/ads/"), listOf("adsdk.yandex.ru", "an.yandex.ru"),
            listOf("com.yandex.mobile.ads.")),
        Network("mytarget", "myTarget / VK Ads", listOf("Lcom/my/target/", "Lcom/vk/ads/"), listOf("target.my.com", "ad.mail.ru")),
        Network("startapp", "Start.io (StartApp)", listOf("Lcom/startapp/"), listOf("startappservice.com")),
        Network("appodeal", "Appodeal", listOf("Lcom/appodeal/ads/", "Lcom/explorestack/"), listOf("appodeal.com")),
        Network("adcolony", "AdColony", listOf("Lcom/adcolony/", "Lcom/jirbo/adcolony/"), listOf("adcolony.com")),
        Network("tapjoy", "Tapjoy", listOf("Lcom/tapjoy/"), listOf("tapjoyads.com")),
        Network("fyber", "Digital Turbine / Fyber", listOf("Lcom/fyber/", "Lcom/inneractive/", "Lcom/digitalturbine/"), listOf("inner-active.mobi")),
        Network("smaato", "Smaato", listOf("Lcom/smaato/"), listOf("smaato.net")),
        Network("hyprmx", "HyprMX", listOf("Lcom/hyprmx/"), listOf("hyprmx.com")),
        Network("bidmachine", "BidMachine", listOf("Lio/bidmachine/"), listOf("bidmachine.io")),
        Network("ogury", "Ogury", listOf("Lcom/ogury/", "Lio/presage/"), listOf("presage.io")),
        Network("amazon", "Amazon Publisher Services", listOf("Lcom/amazon/device/ads/", "Lcom/amazon/aps/"), listOf("amazon-adsystem.com")),
        Network("mopub", "MoPub (legacy)", listOf("Lcom/mopub/"), listOf("ads.mopub.com")),
        Network("huawei", "Huawei Ads", listOf("Lcom/huawei/hms/ads/", "Lcom/huawei/openalliance/ad/"), listOf("ads.huawei.com")),
        Network("xiaomi", "Xiaomi Ads", listOf("Lcom/xiaomi/ad/", "Lcom/miui/zeus/", "Lcom/mimo/sdk/")),
        Network("gdt", "Tencent GDT / YLH", listOf("Lcom/qq/e/", "Lcom/tencent/gdt/"), listOf("gdt.qq.com")),
        Network("kuaishou", "Kuaishou Ads", listOf("Lcom/kwad/"), listOf("kwad-union.com")),
        Network("baidu", "Baidu Mobads", listOf("Lcom/baidu/mobads/"), listOf("mobads.baidu.com")),
        Network("sigmob", "Sigmob", listOf("Lcom/sigmob/"), listOf("sigmob.cn")),
        Network("criteo", "Criteo", listOf("Lcom/criteo/"), listOf("criteo.com")),
        Network("pubmatic", "PubMatic", listOf("Lcom/pubmatic/"), listOf("pubmatic.com")),
        Network("verve", "Verve / PubNative", listOf("Lnet/pubnative/", "Lcom/verve/"), listOf("pubnative.net")),
        Network("appnext", "Appnext", listOf("Lcom/appnext/"), listOf("appnext.com")),
        Network("admost", "AdMost", listOf("Ladmost/sdk/"), listOf("admost.com")),
        Network("taboola", "Taboola", listOf("Lcom/taboola/"), listOf("taboola.com")),
        Network("outbrain", "Outbrain", listOf("Lcom/outbrain/"), listOf("outbrain.com")),
        Network("teads", "Teads", listOf("Ltv/teads/"), listOf("teads.tv")),
        Network("adx", "AdX / Appbrain", listOf("Lcom/appbrain/"), listOf("appbrain.com")),
        // ---- Iran ----
        Network("tapsell", "Tapsell", listOf("Lir/tapsell/sdk/", "Lir/tapsell/plus/", "Lir/tapsell/mediation/", "Lir/tapsell/"),
            listOf("api.tapsell.ir", "tapsell.ir", "tapsell.com"), iran = true),
        Network("adivery", "Adivery / Yektanet", listOf("Lcom/adivery/sdk/", "Lco/yektanet/"), listOf("adivery.com", "yektanet.com"),
            iran = true),
        Network("sabavision", "SabaVision", listOf("Lir/sabavision/", "Lcom/sabavision/"), listOf("sabavision.com"), iran = true),
        Network("magnet", "Magnet", listOf("Lcom/magnetadservices/", "Lir/magnet/"), listOf("magnetadservices.com"), iran = true),
        Network("adad", "Adad", listOf("Lir/adad/"), listOf("adad.ir"), iran = true),
        Network("mediaad", "Mediaad", listOf("Lir/mediaad/", "Lcom/mediaad/"), listOf("mediaad.org"), iran = true),
        Network("tapligh", "Tapligh", listOf("Lcom/tapligh/"), listOf("tapligh.com"), iran = true),
    )

    val BY_ID: Map<String, Network> = NETWORKS.associateBy { it.id }

    /** Never touched by the generic rules even though they sit under an ad prefix. */
    val EXCLUDED_PREFIXES = listOf(
        "Lcom/google/android/gms/ads/identifier/", "Lcom/google/android/gms/ads/MobileAds", "Lcom/google/android/gms/ads/internal/",
        "Lcom/google/android/gms/ads/initialization/", "Lcom/google/android/gms/ads/RequestConfiguration",
        "Lcom/google/android/gms/ads/AdRequest", "Lcom/google/android/gms/ads/admanager/AdManagerAdRequest",
        "Lcom/google/android/libraries/ads/mobile/sdk/initialization/", "Lcom/google/android/libraries/ads/mobile/sdk/common/",
        "Lcom/google/android/libraries/ads/mobile/sdk/MobileAds",
        "Lcom/google/ads/mediation/", "Lcom/google/android/gms/ads/mediation/", "Lcom/unity3d/player/", "Lcom/unity3d/services/core/",
        "Lir/tapsell/sdk/utils/", "Lcom/facebook/ads/internal/", "Lcom/ironsource/environment/",
    )

    fun networkOfClass(desc: String): Network? {
        if (EXCLUDED_PREFIXES.any { desc.startsWith(it) }) return null
        for (n in NETWORKS) if (n.prefixes.any { desc.startsWith(it) }) return n
        return null
    }

    // ---- generic method rules (unobfuscated SDK classes) -------------------------------------------------------

    /** Load / request entry points: end with the failure callback (TechnoIndian/anxkhn name lists, merged). */
    val LOAD_NAMES = setOf(
        "loadAd", "loadAds", "loadInterstitial", "loadInterstitialAd", "loadRewardedAd", "loadRewardedVideo", "loadRewardedVideoAd",
        "loadRewardedInterstitialAd", "loadBanner", "loadBannerAd", "loadNativeAd", "loadNativeAds", "loadNextAd", "loadAdViewAd",
        "loadAppOpenAd", "loadSplashAd", "loadFromAdResponse", "requestAd", "requestInterstitialAd", "requestRewardedAd",
        "requestRewardedVideoAd", "requestBannerAd", "requestNativeAd", "requestStandardBannerAd", "requestAppOpenAd",
        "requestNewInterstitial", "fetchAd", "fetchAds", "preloadAd", "cacheAd", "cacheInterstitial", "cacheRewardedVideo",
        "loadFromBid",
    )

    /** Display entry points: show failure first, then "closed/dismissed", so waiting flows move on. */
    val SHOW_NAMES = setOf(
        "showAd", "showInterstitial", "showInterstitialAd", "showRewardedVideo", "showRewardedAd", "showRewardedVideoAd",
        "showRewardedInterstitialAd", "showAppOpenAd", "showSplashAd", "showVideo", "showBanner", "showBannerAd",
        "showStandardBannerAd", "showNativeAd", "displayAd", "showOfferwall",
    )

    /** "Is an ad ready?" checks answer false (anxkhn bool_stub_methods + pdev-labs readiness names, reimplemented). */
    val READY_NAMES = setOf(
        "isLoaded", "isReady", "isAdLoaded", "isAdReady", "isAdAvailable", "isInterstitialReady", "isRewardedVideoAvailable",
        "isRewardedVideoReady", "isCached", "isAdCached", "hasAd", "canShowAd", "canPlayAd", "isReadyToShow", "isInterstitialAvailable",
    )

    /** Failure / dismiss callback names tried in order on the listener the SDK was given. */
    const val LOAD_FAIL = "onAdFailedToLoad|onAdLoadFailed|onError|onFailedToLoad|onAdFailed|onFailure|onNoAd|onNoAdAvailable|" +
        "onFailedToReceiveAd|onInterstitialAdLoadFailed|onRewardedVideoAdLoadFailed|onUnityAdsFailedToLoad|onLoadCampaignFail|" +
        "onVideoLoadFail|onResourceLoadFail|onNativeAdLoadFailed|onBannerFailedToLoad|onRewardAdFailedToLoad|" +
        "onAdFailedToReceiveAd|onAdFailedToRefresh|error|onAdError|onAdLoadError"
    const val SHOW_FAIL = "onAdFailedToShowFullScreenContent|onAdDisplayFailed|onAdShowFailed|onUnityAdsShowFailure|" +
        "onInterstitialAdShowFailed|onRewardedVideoAdShowFailed|adNotDisplayed|onShowFail|onError|onAdError|onAdFailed|" +
        "onAdDismissedFullScreenContent|onAdHidden|onAdClosed|onAdDismissed|onClosed|adHidden|onInterstitialAdClosed|" +
        "onRewardedVideoAdClosed|onUnityAdsShowComplete"
    const val VIEW_FAIL = "onAdFailedToLoad|onAdLoadFailed|onError|onBannerAdLoadFailed|onBannerFailedToLoad|onAdFailed|onFailedToReceiveAd|onNoAd"

    /**
     * Named entry points with a known callback shape (class, method, kind). Covers SDKs whose public API keeps its names
     * (consumer ProGuard rules) — AdMob (legacy + GMA Next-Gen), Unity, MAX, LevelPlay, Meta AN, Yandex, Pangle, BIGO,
     * TopOn, Tapsell (3 SDKs), Adivery, Start.io, Huawei, Mintegral, myTarget, InMobi, Vungle/Liftoff, Appodeal, Chartboost.
     * Obfuscated legacy AdMob is matched by structure in [DexPatcher] instead.
     */
    enum class Kind { LOAD, SHOW, VIEW, READY, REMEMBER, REMEMBERED_LOAD, NOOP }

    class Named(val network: String, val cls: String, val method: String, val kind: Kind, val fail: String? = null)

    val NAMED: List<Named> = listOf(
        // Google AdMob / Ad Manager (legacy + GMA Next-Gen SDK)
        Named("admob", "Lcom/google/android/gms/ads/BaseAdView;", "loadAd", Kind.VIEW),
        Named("admob", "Lcom/google/android/gms/ads/AdLoader;", "loadAd", Kind.NOOP),
        Named("admob", "Lcom/google/android/gms/ads/AdLoader;", "loadAds", Kind.NOOP),
        Named("admob", "Lcom/google/android/libraries/ads/mobile/sdk/interstitial/InterstitialAd;", "load", Kind.LOAD, "onAdFailedToLoad"),
        Named("admob", "Lcom/google/android/libraries/ads/mobile/sdk/interstitial/InterstitialAd;", "loadFromAdResponse", Kind.LOAD, "onAdFailedToLoad"),
        Named("admob", "Lcom/google/android/libraries/ads/mobile/sdk/interstitial/InterstitialAd;", "show", Kind.SHOW, "onAdFailedToShowFullScreenContent|onAdDismissedFullScreenContent"),
        Named("admob", "Lcom/google/android/libraries/ads/mobile/sdk/rewarded/RewardedAd;", "load", Kind.LOAD, "onAdFailedToLoad"),
        Named("admob", "Lcom/google/android/libraries/ads/mobile/sdk/rewarded/RewardedAd;", "show", Kind.SHOW, "onAdFailedToShowFullScreenContent|onAdDismissedFullScreenContent"),
        Named("admob", "Lcom/google/android/libraries/ads/mobile/sdk/rewardedinterstitial/RewardedInterstitialAd;", "load", Kind.LOAD, "onAdFailedToLoad"),
        Named("admob", "Lcom/google/android/libraries/ads/mobile/sdk/rewardedinterstitial/RewardedInterstitialAd;", "show", Kind.SHOW, "onAdFailedToShowFullScreenContent|onAdDismissedFullScreenContent"),
        Named("admob", "Lcom/google/android/libraries/ads/mobile/sdk/appopen/AppOpenAd;", "load", Kind.LOAD, "onAdFailedToLoad"),
        Named("admob", "Lcom/google/android/libraries/ads/mobile/sdk/appopen/AppOpenAd;", "show", Kind.SHOW, "onAdFailedToShowFullScreenContent|onAdDismissedFullScreenContent"),
        Named("admob", "Lcom/google/android/libraries/ads/mobile/sdk/nativead/NativeAdLoader;", "load", Kind.LOAD, "onAdFailedToLoad"),
        Named("admob", "Lcom/google/android/libraries/ads/mobile/sdk/banner/AdView;", "loadAd", Kind.VIEW, "onAdFailedToLoad"),
        // Unity Ads
        Named("unity", "Lcom/unity3d/ads/UnityAds;", "load", Kind.LOAD, "onUnityAdsFailedToLoad"),
        Named("unity", "Lcom/unity3d/ads/UnityAds;", "show", Kind.SHOW, "onUnityAdsShowFailure|onUnityAdsShowComplete"),
        Named("unity", "Lcom/unity3d/ads/UnityAds;", "isReady", Kind.READY),
        Named("unity", "Lcom/unity3d/services/banners/BannerView;", "load", Kind.VIEW, "onBannerFailedToLoad"),
        // ironSource / LevelPlay
        Named("levelplay", "Lcom/ironsource/mediationsdk/IronSource;", "loadInterstitial", Kind.NOOP),
        Named("levelplay", "Lcom/ironsource/mediationsdk/IronSource;", "loadRewardedVideo", Kind.NOOP),
        Named("levelplay", "Lcom/ironsource/mediationsdk/IronSource;", "showInterstitial", Kind.NOOP),
        Named("levelplay", "Lcom/ironsource/mediationsdk/IronSource;", "showRewardedVideo", Kind.NOOP),
        Named("levelplay", "Lcom/ironsource/mediationsdk/IronSource;", "isInterstitialReady", Kind.READY),
        Named("levelplay", "Lcom/ironsource/mediationsdk/IronSource;", "isRewardedVideoAvailable", Kind.READY),
        Named("levelplay", "Lcom/unity3d/mediation/interstitial/LevelPlayInterstitialAd;", "loadAd", Kind.LOAD, "onAdLoadFailed"),
        Named("levelplay", "Lcom/unity3d/mediation/interstitial/LevelPlayInterstitialAd;", "showAd", Kind.SHOW, "onAdDisplayFailed|onAdClosed"),
        Named("levelplay", "Lcom/unity3d/mediation/interstitial/LevelPlayInterstitialAd;", "isAdReady", Kind.READY),
        Named("levelplay", "Lcom/unity3d/mediation/rewarded/LevelPlayRewardedAd;", "loadAd", Kind.LOAD, "onAdLoadFailed"),
        Named("levelplay", "Lcom/unity3d/mediation/rewarded/LevelPlayRewardedAd;", "showAd", Kind.SHOW, "onAdDisplayFailed|onAdClosed"),
        Named("levelplay", "Lcom/unity3d/mediation/rewarded/LevelPlayRewardedAd;", "isAdReady", Kind.READY),
        Named("levelplay", "Lcom/unity3d/mediation/banner/LevelPlayBannerAdView;", "loadAd", Kind.VIEW, "onAdLoadFailed"),
        // AppLovin / MAX
        Named("applovin", "Lcom/applovin/mediation/ads/MaxInterstitialAd;", "loadAd", Kind.LOAD, "onAdLoadFailed"),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxInterstitialAd;", "showAd", Kind.SHOW, "onAdDisplayFailed|onAdHidden"),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxInterstitialAd;", "isReady", Kind.READY),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxRewardedAd;", "loadAd", Kind.LOAD, "onAdLoadFailed"),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxRewardedAd;", "showAd", Kind.SHOW, "onAdDisplayFailed|onAdHidden"),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxRewardedAd;", "isReady", Kind.READY),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxRewardedInterstitialAd;", "loadAd", Kind.LOAD, "onAdLoadFailed"),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxRewardedInterstitialAd;", "showAd", Kind.SHOW, "onAdDisplayFailed|onAdHidden"),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxRewardedInterstitialAd;", "isReady", Kind.READY),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxAppOpenAd;", "loadAd", Kind.LOAD, "onAdLoadFailed"),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxAppOpenAd;", "showAd", Kind.SHOW, "onAdDisplayFailed|onAdHidden"),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxAppOpenAd;", "isReady", Kind.READY),
        Named("applovin", "Lcom/applovin/mediation/ads/MaxAdView;", "loadAd", Kind.VIEW, "onAdLoadFailed"),
        Named("applovin", "Lcom/applovin/mediation/nativeAds/MaxNativeAdLoader;", "loadAd", Kind.LOAD, "onNativeAdLoadFailed"),
        Named("applovin", "Lcom/applovin/adview/AppLovinAdView;", "loadNextAd", Kind.VIEW),
        // Meta Audience Network
        Named("meta", "Lcom/facebook/ads/InterstitialAd;", "loadAd", Kind.LOAD, "onError"),
        Named("meta", "Lcom/facebook/ads/InterstitialAd;", "show", Kind.SHOW, "onError|onInterstitialDismissed"),
        Named("meta", "Lcom/facebook/ads/InterstitialAd;", "isAdLoaded", Kind.READY),
        Named("meta", "Lcom/facebook/ads/RewardedVideoAd;", "loadAd", Kind.LOAD, "onError"),
        Named("meta", "Lcom/facebook/ads/RewardedVideoAd;", "show", Kind.SHOW, "onError|onRewardedVideoClosed"),
        Named("meta", "Lcom/facebook/ads/RewardedVideoAd;", "isAdLoaded", Kind.READY),
        Named("meta", "Lcom/facebook/ads/RewardedInterstitialAd;", "loadAd", Kind.LOAD, "onError"),
        Named("meta", "Lcom/facebook/ads/RewardedInterstitialAd;", "show", Kind.SHOW, "onError|onRewardedInterstitialClosed"),
        Named("meta", "Lcom/facebook/ads/RewardedInterstitialAd;", "isAdLoaded", Kind.READY),
        Named("meta", "Lcom/facebook/ads/NativeAd;", "loadAd", Kind.LOAD, "onError"),
        Named("meta", "Lcom/facebook/ads/NativeBannerAd;", "loadAd", Kind.LOAD, "onError"),
        Named("meta", "Lcom/facebook/ads/AdView;", "loadAd", Kind.VIEW, "onError"),
        // Yandex Ads
        Named("yandex", "Lcom/yandex/mobile/ads/interstitial/InterstitialAdLoader;", "loadAd", Kind.LOAD, "onAdFailedToLoad"),
        Named("yandex", "Lcom/yandex/mobile/ads/interstitial/InterstitialAd;", "show", Kind.SHOW, "onAdFailedToShow|onAdDismissed"),
        Named("yandex", "Lcom/yandex/mobile/ads/rewarded/RewardedAdLoader;", "loadAd", Kind.LOAD, "onAdFailedToLoad"),
        Named("yandex", "Lcom/yandex/mobile/ads/rewarded/RewardedAd;", "show", Kind.SHOW, "onAdFailedToShow|onAdDismissed"),
        Named("yandex", "Lcom/yandex/mobile/ads/appopenad/AppOpenAdLoader;", "loadAd", Kind.LOAD, "onAdFailedToLoad"),
        Named("yandex", "Lcom/yandex/mobile/ads/appopenad/AppOpenAd;", "show", Kind.SHOW, "onAdFailedToShow|onAdDismissed"),
        Named("yandex", "Lcom/yandex/mobile/ads/nativeads/NativeAdLoader;", "loadAd", Kind.LOAD, "onAdFailedToLoad"),
        Named("yandex", "Lcom/yandex/mobile/ads/banner/BannerAdView;", "loadAd", Kind.VIEW, "onAdFailedToLoad"),
        // Pangle (ByteDance)
        Named("pangle", "Lcom/bytedance/sdk/openadsdk/api/interstitial/PAGInterstitialAd;", "loadAd", Kind.LOAD, "onError"),
        Named("pangle", "Lcom/bytedance/sdk/openadsdk/api/interstitial/PAGInterstitialAd;", "show", Kind.SHOW, "onAdDismissed"),
        Named("pangle", "Lcom/bytedance/sdk/openadsdk/api/reward/PAGRewardedAd;", "loadAd", Kind.LOAD, "onError"),
        Named("pangle", "Lcom/bytedance/sdk/openadsdk/api/reward/PAGRewardedAd;", "show", Kind.SHOW, "onAdDismissed"),
        Named("pangle", "Lcom/bytedance/sdk/openadsdk/api/open/PAGAppOpenAd;", "loadAd", Kind.LOAD, "onError"),
        Named("pangle", "Lcom/bytedance/sdk/openadsdk/api/open/PAGAppOpenAd;", "show", Kind.SHOW, "onAdDismissed"),
        Named("pangle", "Lcom/bytedance/sdk/openadsdk/api/banner/PAGBannerAd;", "loadAd", Kind.LOAD, "onError"),
        Named("pangle", "Lcom/bytedance/sdk/openadsdk/api/nativeAd/PAGNativeAd;", "loadAd", Kind.LOAD, "onError"),
        // BIGO Ads
        Named("bigo", "Lsg/bigo/ads/api/InterstitialAdLoader;", "loadAd", Kind.LOAD, "onError"),
        Named("bigo", "Lsg/bigo/ads/api/RewardVideoAdLoader;", "loadAd", Kind.LOAD, "onError"),
        Named("bigo", "Lsg/bigo/ads/api/BannerAdLoader;", "loadAd", Kind.LOAD, "onError"),
        Named("bigo", "Lsg/bigo/ads/api/SplashAdLoader;", "loadAd", Kind.LOAD, "onError"),
        Named("bigo", "Lsg/bigo/ads/api/NativeAdLoader;", "loadAd", Kind.LOAD, "onError"),
        // TopOn / ThinkUp (AnyThink)
        Named("topon", "Lcom/anythink/interstitial/api/ATInterstitial;", "load", Kind.LOAD, "onInterstitialAdLoadFail"),
        Named("topon", "Lcom/anythink/interstitial/api/ATInterstitial;", "show", Kind.SHOW, "onInterstitialAdClose"),
        Named("topon", "Lcom/anythink/interstitial/api/ATInterstitial;", "isAdReady", Kind.READY),
        Named("topon", "Lcom/anythink/rewardvideo/api/ATRewardVideoAd;", "load", Kind.LOAD, "onRewardedVideoAdFailed"),
        Named("topon", "Lcom/anythink/rewardvideo/api/ATRewardVideoAd;", "show", Kind.SHOW, "onRewardedVideoAdPlayFailed|onRewardedVideoAdClosed"),
        Named("topon", "Lcom/anythink/rewardvideo/api/ATRewardVideoAd;", "isAdReady", Kind.READY),
        Named("topon", "Lcom/anythink/banner/api/ATBannerView;", "loadAd", Kind.VIEW, "onBannerFailed"),
        // Tapsell (Legacy, Plus, Mediation)
        Named("tapsell", "Lir/tapsell/sdk/Tapsell;", "requestAd", Kind.LOAD, "onError|onNoAdAvailable"),
        Named("tapsell", "Lir/tapsell/sdk/Tapsell;", "requestNativeAd", Kind.LOAD, "onError|onNoAdAvailable|onFailed"),
        Named("tapsell", "Lir/tapsell/sdk/Tapsell;", "showAd", Kind.SHOW, "onError|onClosed"),
        Named("tapsell", "Lir/tapsell/sdk/bannerads/TapsellBannerView;", "loadAd", Kind.VIEW, "onNoAdAvailable|onError"),
        Named("tapsell", "Lir/tapsell/plus/TapsellPlus;", "requestInterstitialAd", Kind.LOAD, "error"),
        Named("tapsell", "Lir/tapsell/plus/TapsellPlus;", "requestRewardedVideoAd", Kind.LOAD, "error"),
        Named("tapsell", "Lir/tapsell/plus/TapsellPlus;", "requestStandardBannerAd", Kind.LOAD, "error"),
        Named("tapsell", "Lir/tapsell/plus/TapsellPlus;", "requestNativeAd", Kind.LOAD, "error"),
        Named("tapsell", "Lir/tapsell/plus/TapsellPlus;", "requestNativeBanner", Kind.LOAD, "error"),
        Named("tapsell", "Lir/tapsell/plus/TapsellPlus;", "requestVastAd", Kind.LOAD, "error"),
        Named("tapsell", "Lir/tapsell/plus/TapsellPlus;", "showInterstitialAd", Kind.SHOW, "onError|onClosed"),
        Named("tapsell", "Lir/tapsell/plus/TapsellPlus;", "showRewardedVideoAd", Kind.SHOW, "onError|onClosed"),
        Named("tapsell", "Lir/tapsell/plus/TapsellPlus;", "showStandardBannerAd", Kind.SHOW, "onError"),
        Named("tapsell", "Lir/tapsell/plus/TapsellPlus;", "showNativeAd", Kind.SHOW, "onError"),
        Named("tapsell", "Lir/tapsell/mediation/Tapsell;", "requestInterstitialAd", Kind.LOAD, "onFailure"),
        Named("tapsell", "Lir/tapsell/mediation/Tapsell;", "requestRewardedAd", Kind.LOAD, "onFailure"),
        Named("tapsell", "Lir/tapsell/mediation/Tapsell;", "requestBannerAd", Kind.LOAD, "onFailure"),
        Named("tapsell", "Lir/tapsell/mediation/Tapsell;", "requestNativeAd", Kind.LOAD, "onFailure"),
        Named("tapsell", "Lir/tapsell/mediation/Tapsell;", "requestAppOpenAd", Kind.LOAD, "onFailure"),
        Named("tapsell", "Lir/tapsell/mediation/Tapsell;", "requestPreRollAd", Kind.LOAD, "onFailure"),
        Named("tapsell", "Lir/tapsell/mediation/Tapsell;", "showInterstitialAd", Kind.SHOW, "onAdFailed|onAdClosed"),
        Named("tapsell", "Lir/tapsell/mediation/Tapsell;", "showRewardedAd", Kind.SHOW, "onAdFailed|onAdClosed"),
        Named("tapsell", "Lir/tapsell/mediation/Tapsell;", "showAppOpenAd", Kind.SHOW, "onAdFailed|onAdClosed"),
        Named("tapsell", "Lir/tapsell/mediation/Tapsell;", "showBannerAd", Kind.SHOW, "onAdFailed"),
        Named("tapsell", "Lir/tapsell/mediation/Tapsell;", "showNativeAd", Kind.SHOW, "onAdFailed"),
        // Adivery
        Named("adivery", "Lcom/adivery/sdk/Adivery;", "addGlobalListener", Kind.REMEMBER),
        Named("adivery", "Lcom/adivery/sdk/Adivery;", "requestInterstitialAd", Kind.REMEMBERED_LOAD, "onError"),
        Named("adivery", "Lcom/adivery/sdk/Adivery;", "requestRewardedAd", Kind.REMEMBERED_LOAD, "onError"),
        Named("adivery", "Lcom/adivery/sdk/Adivery;", "requestAppOpenAd", Kind.REMEMBERED_LOAD, "onError"),
        Named("adivery", "Lcom/adivery/sdk/Adivery;", "prepareInterstitialAd", Kind.REMEMBERED_LOAD, "onError"),
        Named("adivery", "Lcom/adivery/sdk/Adivery;", "prepareRewardedAd", Kind.REMEMBERED_LOAD, "onError"),
        Named("adivery", "Lcom/adivery/sdk/Adivery;", "prepareAppOpenAd", Kind.REMEMBERED_LOAD, "onError"),
        Named("adivery", "Lcom/adivery/sdk/Adivery;", "showAd", Kind.REMEMBERED_LOAD, "onError"),
        Named("adivery", "Lcom/adivery/sdk/Adivery;", "showAppOpenAd", Kind.REMEMBERED_LOAD, "onError"),
        Named("adivery", "Lcom/adivery/sdk/Adivery;", "isLoaded", Kind.READY),
        Named("adivery", "Lcom/adivery/sdk/AdiveryBannerAdView;", "loadAd", Kind.VIEW, "onError|onAdLoadFailed"),
        Named("adivery", "Lcom/adivery/sdk/AdiveryNativeAdView;", "loadAd", Kind.VIEW, "onError|onAdLoadFailed"),
        // Start.io (StartApp)
        Named("startapp", "Lcom/startapp/sdk/adsbase/StartAppAd;", "loadAd", Kind.LOAD, "onFailedToReceiveAd"),
        Named("startapp", "Lcom/startapp/sdk/adsbase/StartAppAd;", "showAd", Kind.SHOW, "adNotDisplayed|adHidden"),
        Named("startapp", "Lcom/startapp/sdk/adsbase/StartAppAd;", "showSplash", Kind.NOOP),
        Named("startapp", "Lcom/startapp/sdk/ads/banner/Banner;", "loadAd", Kind.VIEW, "onFailedToReceiveAd"),
        // Huawei Ads
        Named("huawei", "Lcom/huawei/hms/ads/InterstitialAd;", "loadAd", Kind.LOAD, "onAdFailed"),
        Named("huawei", "Lcom/huawei/hms/ads/reward/RewardAd;", "loadAd", Kind.LOAD, "onRewardAdFailedToLoad"),
        Named("huawei", "Lcom/huawei/hms/ads/banner/BannerView;", "loadAd", Kind.VIEW, "onAdFailed"),
        // Mintegral
        Named("mintegral", "Lcom/mbridge/msdk/out/MBInterstitialVideoHandler;", "load", Kind.LOAD, "onLoadCampaignFail|onVideoLoadFail"),
        Named("mintegral", "Lcom/mbridge/msdk/out/MBInterstitialVideoHandler;", "show", Kind.SHOW, "onShowFail|onAdClose"),
        Named("mintegral", "Lcom/mbridge/msdk/out/MBInterstitialVideoHandler;", "isReady", Kind.READY),
        Named("mintegral", "Lcom/mbridge/msdk/out/MBRewardVideoHandler;", "load", Kind.LOAD, "onLoadCampaignFail|onVideoLoadFail"),
        Named("mintegral", "Lcom/mbridge/msdk/out/MBRewardVideoHandler;", "show", Kind.SHOW, "onShowFail|onAdClose"),
        Named("mintegral", "Lcom/mbridge/msdk/out/MBRewardVideoHandler;", "isReady", Kind.READY),
        Named("mintegral", "Lcom/mbridge/msdk/newinterstitial/out/MBNewInterstitialHandler;", "load", Kind.LOAD, "onResourceLoadFail|onLoadCampaignFail"),
        Named("mintegral", "Lcom/mbridge/msdk/newinterstitial/out/MBNewInterstitialHandler;", "show", Kind.SHOW, "onShowFail|onAdClose"),
        Named("mintegral", "Lcom/mbridge/msdk/newinterstitial/out/MBNewInterstitialHandler;", "isReady", Kind.READY),
        // myTarget / VK Ads
        Named("mytarget", "Lcom/my/target/ads/InterstitialAd;", "load", Kind.LOAD, "onNoAd"),
        Named("mytarget", "Lcom/my/target/ads/RewardedAd;", "load", Kind.LOAD, "onNoAd"),
        Named("mytarget", "Lcom/my/target/ads/MyTargetView;", "load", Kind.VIEW, "onNoAd"),
        // InMobi
        Named("inmobi", "Lcom/inmobi/ads/InMobiInterstitial;", "load", Kind.LOAD, "onAdLoadFailed"),
        Named("inmobi", "Lcom/inmobi/ads/InMobiInterstitial;", "show", Kind.SHOW, "onAdDisplayFailed|onAdDismissed"),
        Named("inmobi", "Lcom/inmobi/ads/InMobiInterstitial;", "isReady", Kind.READY),
        Named("inmobi", "Lcom/inmobi/ads/InMobiBanner;", "load", Kind.VIEW, "onAdLoadFailed"),
        Named("inmobi", "Lcom/inmobi/ads/InMobiNative;", "load", Kind.LOAD, "onAdLoadFailed"),
        // Liftoff / Vungle v7
        Named("vungle", "Lcom/vungle/ads/InterstitialAd;", "load", Kind.LOAD, "onAdFailedToLoad"),
        Named("vungle", "Lcom/vungle/ads/InterstitialAd;", "play", Kind.SHOW, "onAdFailedToPlay|onAdEnd"),
        Named("vungle", "Lcom/vungle/ads/InterstitialAd;", "canPlayAd", Kind.READY),
        Named("vungle", "Lcom/vungle/ads/RewardedAd;", "load", Kind.LOAD, "onAdFailedToLoad"),
        Named("vungle", "Lcom/vungle/ads/RewardedAd;", "play", Kind.SHOW, "onAdFailedToPlay|onAdEnd"),
        Named("vungle", "Lcom/vungle/ads/RewardedAd;", "canPlayAd", Kind.READY),
        Named("vungle", "Lcom/vungle/ads/BannerAd;", "load", Kind.LOAD, "onAdFailedToLoad"),
        Named("vungle", "Lcom/vungle/ads/NativeAd;", "load", Kind.LOAD, "onAdFailedToLoad"),
        // Appodeal
        Named("appodeal", "Lcom/appodeal/ads/Appodeal;", "show", Kind.READY),
        Named("appodeal", "Lcom/appodeal/ads/Appodeal;", "isLoaded", Kind.READY),
        Named("appodeal", "Lcom/appodeal/ads/Appodeal;", "cache", Kind.NOOP),
        // Chartboost
        Named("chartboost", "Lcom/chartboost/sdk/ads/Interstitial;", "cache", Kind.NOOP),
        Named("chartboost", "Lcom/chartboost/sdk/ads/Interstitial;", "show", Kind.SHOW, "onAdShown|onAdDismiss"),
        Named("chartboost", "Lcom/chartboost/sdk/ads/Interstitial;", "isCached", Kind.READY),
        Named("chartboost", "Lcom/chartboost/sdk/ads/Rewarded;", "cache", Kind.NOOP),
        Named("chartboost", "Lcom/chartboost/sdk/ads/Rewarded;", "show", Kind.SHOW, "onAdShown|onAdDismiss"),
        Named("chartboost", "Lcom/chartboost/sdk/ads/Rewarded;", "isCached", Kind.READY),
    )

    /**
     * Ad networks in an app's code (network id → evidence count), from dex string tables only (fast, low memory: the
     * editor runs it before a build). Type descriptors catch named SDKs; marker strings catch obfuscated ones.
     */
    fun scan(dexes: List<ByteArray>): Map<String, Int> {
        val found = sortedMapOf<String, Int>()
        val strong = HashSet<String>()
        val markers = NETWORKS.flatMap { n -> n.markers.map { it to n.id } }.toMap()
        for (b in dexes) {
            if (!DexStrings.isDex(b)) continue
            for (s in runCatching { DexStrings.strings(b) }.getOrDefault(emptyList())) {
                val v = s.value
                if (v.startsWith("L") && v.endsWith(";")) networkOfClass(v)?.let { found.merge(it.id, 1, Int::plus); strong += it.id }
                else markers[v]?.let { found.merge(it, 1, Int::plus); if (!isHostMarker(v)) strong += it }
            }
        }
        // a bare ad host name (e.g. a video app's own host list) is not an SDK: a network needs its classes or SDK strings
        found.keys.retainAll(strong)
        return found
    }

    fun isHostMarker(v: String) = ' ' !in v && '.' in v && Regex("[a-z0-9.-]+\\.[a-z]{2,}").matches(v)

    /** Manifest component prefixes of every network (activities, services and receivers are switched off). */
    fun componentPrefixes(): List<String> = NETWORKS.flatMap { it.components }

    /** Init / content providers are kept: several SDKs throw at start without them (MobileAdsInitProvider …). */
    fun isAdComponent(className: String): Boolean {
        if (TrackerComponents.isNeverDisabled(className)) return false
        val c = className.removePrefix(".")
        return componentPrefixes().any { c.startsWith(it) }
    }
}
