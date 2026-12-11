package com.milad.micloner.engine

/**
 * v1.4.0 #8 tracker / library scan: read-only, for information and to pre-select components in the component editor.
 * Signatures are our own short list of class-name prefixes (not Exodus Privacy's database). Matching = the dex contains a
 * type descriptor with that prefix (same byte search as [CompatScanner.dexMarkers]).
 */
object LibraryScan {
    data class Sig(val name: String, val tracker: Boolean, val prefixes: List<String>)
    data class Found(val name: String, val tracker: Boolean, val components: List<String>)

    val SIGS: List<Sig> = listOf(
        // analytics / attribution / ads (trackers)
        Sig("Firebase Analytics", true, listOf("com/google/firebase/analytics/")),
        Sig("Firebase Crashlytics", true, listOf("com/google/firebase/crashlytics/")),
        Sig("Google AdMob", true, listOf("com/google/android/gms/ads/")),
        Sig("Google Analytics", true, listOf("com/google/android/gms/analytics/")),
        Sig("Facebook SDK", true, listOf("com/facebook/appevents/", "com/facebook/ads/")),
        Sig("AppsFlyer", true, listOf("com/appsflyer/")),
        Sig("Adjust", true, listOf("com/adjust/sdk/")),
        Sig("Branch", true, listOf("io/branch/")),
        Sig("OneSignal", true, listOf("com/onesignal/")),
        Sig("Sentry", true, listOf("io/sentry/")),
        Sig("Bugsnag", true, listOf("com/bugsnag/")),
        Sig("Amplitude", true, listOf("com/amplitude/")),
        Sig("Mixpanel", true, listOf("com/mixpanel/")),
        Sig("AppMetrica (Yandex)", true, listOf("io/appmetrica/", "com/yandex/metrica/")),
        Sig("Huawei Analytics", true, listOf("com/huawei/hms/analytics/")),
        Sig("Unity Ads", true, listOf("com/unity3d/ads/", "com/unity3d/services/")),
        Sig("AppLovin", true, listOf("com/applovin/")),
        Sig("ironSource", true, listOf("com/ironsource/")),
        Sig("Vungle / Liftoff", true, listOf("com/vungle/")),
        Sig("Chartboost", true, listOf("com/chartboost/")),
        Sig("InMobi", true, listOf("com/inmobi/")),
        Sig("Pangle", true, listOf("com/bytedance/sdk/openadsdk/")),
        Sig("Mintegral", true, listOf("com/mbridge/msdk/")),
        Sig("Flurry", true, listOf("com/flurry/")),
        Sig("App Center", true, listOf("com/microsoft/appcenter/")),
        Sig("Segment", true, listOf("com/segment/analytics/")),
        Sig("CleverTap", true, listOf("com/clevertap/")),
        Sig("MoEngage", true, listOf("com/moengage/")),
        Sig("Braze", true, listOf("com/braze/", "com/appboy/")),
        Sig("Kochava", true, listOf("com/kochava/")),
        Sig("Singular", true, listOf("com/singular/sdk/")),
        Sig("Instabug", true, listOf("com/instabug/")),
        Sig("New Relic", true, listOf("com/newrelic/agent/")),
        Sig("Datadog", true, listOf("com/datadog/android/")),
        // libraries / frameworks (not trackers)
        Sig("Firebase Cloud Messaging", false, listOf("com/google/firebase/messaging/")),
        Sig("OkHttp", false, listOf("okhttp3/")),
        Sig("Retrofit", false, listOf("retrofit2/")),
        Sig("Glide", false, listOf("com/bumptech/glide/")),
        Sig("Coil", false, listOf("coil/", "coil3/")),
        Sig("ExoPlayer / Media3", false, listOf("com/google/android/exoplayer2/", "androidx/media3/")),
        Sig("Room", false, listOf("androidx/room/")),
        Sig("Realm", false, listOf("io/realm/")),
        Sig("SQLCipher", false, listOf("net/sqlcipher/", "net/zetetic/")),
        Sig("Jetpack Compose", false, listOf("androidx/compose/runtime/")),
        Sig("Kotlin coroutines", false, listOf("kotlinx/coroutines/")),
        Sig("React Native", false, listOf("com/facebook/react/")),
        Sig("Flutter", false, listOf("io/flutter/")),
        Sig("Unity engine", false, listOf("com/unity3d/player/")),
        Sig("Xamarin / .NET", false, listOf("mono/android/", "crc64")),
        Sig("Cordova", false, listOf("org/apache/cordova/")),
        Sig("TDLib (Telegram)", false, listOf("org/drinkless/td/")),
        Sig("WebRTC", false, listOf("org/webrtc/")),
        Sig("Lottie", false, listOf("com/airbnb/lottie/")),
        Sig("Google Play services", false, listOf("com/google/android/gms/common/")),
    )

    fun scan(dexes: List<ByteArray>, componentNames: List<String>): List<Found> {
        val out = ArrayList<Found>()
        for (s in SIGS) {
            val markers = s.prefixes.map { "L$it" }
            val hit = dexes.any { d -> CompatScanner.dexMarkers(d, markers).isNotEmpty() }
            if (!hit) continue
            val dotted = s.prefixes.map { it.replace('/', '.') }
            out += Found(s.name, s.tracker, componentNames.filter { n -> dotted.any { n.startsWith(it) } })
        }
        return out.sortedWith(compareByDescending<Found> { it.tracker }.thenBy { it.name })
    }
}
