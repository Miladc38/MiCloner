package com.milad.micloner.engine

/**
 * v1.5.0 #40 one-tap "Disable trackers": which of an app's components belong to analytics / ads / attribution SDKs.
 *
 * Approach follows App Manager's `ComponentUtils.getTrackerComponentsForPackage` (a component is a tracker when its
 * class name starts with a tracker code signature) — reimplemented here with Mi Cloner's own signature list (App
 * Manager's list is GPL data, so it is not copied). Improvements over a plain prefix match:
 *  - SDKs whose components live outside their dex package (Firebase Analytics → `com.google.android.gms.measurement.*`,
 *    AdMob → `com.google.android.gms.ads.*`) have explicit component signatures;
 *  - a never-disable list keeps push, sign-in, app start-up and file sharing working (FCM, Firebase init, WorkManager,
 *    androidx.startup, FileProvider, Facebook login), plus the component editor's own protected list.
 */
object TrackerComponents {
    class Hit(val component: String, val tracker: String)

    /** tracker name → component class-name prefixes. */
    val SIGNATURES: Map<String, List<String>> = linkedMapOf(
        "Firebase Analytics" to listOf("com.google.android.gms.measurement.", "com.google.firebase.analytics."),
        "Firebase Crashlytics" to listOf("com.google.firebase.crashlytics."),
        "Firebase Performance" to listOf("com.google.firebase.perf."),
        "Google AdMob" to listOf("com.google.android.gms.ads."),
        "Google Analytics" to listOf("com.google.android.gms.analytics."),
        "Facebook Analytics / Ads" to listOf("com.facebook.appevents.", "com.facebook.ads.", "com.facebook.audiencenetwork."),
        "AppsFlyer" to listOf("com.appsflyer."),
        "Adjust" to listOf("com.adjust.sdk."),
        "Branch" to listOf("io.branch."),
        "OneSignal" to listOf("com.onesignal."),
        "Sentry" to listOf("io.sentry."),
        "Bugsnag" to listOf("com.bugsnag."),
        "Amplitude" to listOf("com.amplitude."),
        "Mixpanel" to listOf("com.mixpanel."),
        "AppMetrica (Yandex)" to listOf("io.appmetrica.", "com.yandex.metrica."),
        "Huawei Analytics" to listOf("com.huawei.hms.analytics."),
        "Unity Ads" to listOf("com.unity3d.ads.", "com.unity3d.services."),
        "AppLovin" to listOf("com.applovin."),
        "ironSource" to listOf("com.ironsource."),
        "Vungle / Liftoff" to listOf("com.vungle."),
        "Chartboost" to listOf("com.chartboost."),
        "InMobi" to listOf("com.inmobi."),
        "Pangle" to listOf("com.bytedance.sdk.openadsdk."),
        "Mintegral" to listOf("com.mbridge.msdk."),
        "Flurry" to listOf("com.flurry."),
        "App Center" to listOf("com.microsoft.appcenter."),
        "Segment" to listOf("com.segment.analytics."),
        "CleverTap" to listOf("com.clevertap."),
        "MoEngage" to listOf("com.moengage."),
        "Braze" to listOf("com.braze.", "com.appboy."),
        "Kochava" to listOf("com.kochava."),
        "Singular" to listOf("com.singular.sdk."),
        "Instabug" to listOf("com.instabug."),
        "New Relic" to listOf("com.newrelic.agent."),
        "Datadog" to listOf("com.datadog.android."),
        "AdColony" to listOf("com.adcolony.", "com.jirbo.adcolony."),
        "Tapjoy" to listOf("com.tapjoy."),
        "Smaato" to listOf("com.smaato."),
        "Yandex Ads" to listOf("com.yandex.mobile.ads."),
        "Startapp" to listOf("com.startapp."),
        "Fyber / Digital Turbine" to listOf("com.fyber.", "com.inneractive."),
        "HyprMX" to listOf("com.hyprmx."),
        "Google IMA" to listOf("com.google.ads.interactivemedia."),
        "Microsoft Clarity" to listOf("com.microsoft.clarity."),
        "Batch" to listOf("com.batch.android."),
        "Leanplum" to listOf("com.leanplum."),
        "Localytics" to listOf("com.localytics."),
        "Heap" to listOf("com.heapanalytics."),
        "Smartlook" to listOf("com.smartlook."),
        "UXCam" to listOf("com.uxcam."),
        "Apptimize" to listOf("com.apptimize."),
        "Taboola" to listOf("com.taboola."),
        "Outbrain" to listOf("com.outbrain."),
    )

    /** Never disabled, whatever the prefix says: push, sign-in, start-up, file sharing, licence/integrity. */
    private val NEVER = listOf(
        "com.google.firebase.messaging.", "com.google.firebase.iid.", "com.google.firebase.provider.FirebaseInitProvider",
        "com.google.firebase.components.", "com.google.android.gms.common.", "com.google.android.gms.auth.",
        "androidx.work.", "androidx.startup.", "androidx.core.content.FileProvider", "androidx.profileinstaller.",
        "com.facebook.FacebookActivity", "com.facebook.CustomTabActivity", "com.facebook.login.", "com.facebook.internal.FacebookInitProvider",
        "com.google.android.gms.ads.MobileAdsInitProvider", // removing its provider makes the AdMob SDK throw at start
    )

    fun isNeverDisabled(component: String): Boolean =
        NEVER.any { component == it || component.startsWith(it) } || CloneOptionsPatcher.isProtectedComponent(component)

    fun trackerOf(component: String): String? {
        if (isNeverDisabled(component)) return null
        for ((name, prefixes) in SIGNATURES) if (prefixes.any { component.startsWith(it) }) return name
        return null
    }

    /** Tracker components among [components] (fully-qualified class names), in input order. */
    fun find(components: Collection<String>): List<Hit> = components.mapNotNull { c -> trackerOf(c)?.let { Hit(c, it) } }
}
