package com.milad.micloner.rt;

import java.util.Locale;

/**
 * v1.7.7 ad-serving hosts blocked inside a clone with "Remove ads" (research/18 §4). The engine reads the same list
 * (single source) for its diagnostics.
 *
 * A host matches when it equals an entry or ends with "." + entry. Only hosts that serve ads (requests, creatives,
 * mediation, ad tracking) are listed: analytics, crash reporting, sign-in, push, maps and CDNs that apps use for their
 * own content (gstatic, googleapis, cloudfront, fbcdn, graph.facebook.com …) are deliberately absent, so a clone's own
 * features keep working.
 *
 * Data merged from: anxkhn/apk-ad-remover (MIT) http_ad_patterns, bidhata/APK-Purifier (MIT) ad_domains.txt,
 * TechnoIndian/ApkPatcher (MIT) ad URL regex, KenDvD/Remove-Android-app-ads- ad_patterns.json smali_urls (data list),
 * plus the Iranian networks' own SDK endpoints (Tapsell, Adivery/Yektanet, Magnet, Adad, Mediaad, Tapligh).
 */
public final class AdHosts {
    private AdHosts() { }

    public static final String[] HOSTS = {
        // Google AdMob / Ad Manager / AdSense for apps
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "googletagservices.com", "admob.com",
        "googleadapis.com", "adservice.google.com", "adsystem.google.com", "admob-gmats.uc.r.appspot.com",
        // Meta Audience Network (ads only; graph.facebook.com / login untouched)
        "an.facebook.com",
        // Unity Ads / ironSource / LevelPlay
        "unityads.unity3d.com", "ads.unity3d.com", "ironsrc.com", "ironsrc.mobi", "ironsource.mobi", "supersonicads.com",
        // AppLovin / MAX
        "applovin.com", "applvn.com", "applovin.net",
        // Liftoff / Vungle, Chartboost, AdColony, Tapjoy, InMobi, Fyber, Smaato, Mintegral, Pangle
        "vungle.com", "chartboost.com", "adcolony.com", "adc3-launch.adcolony.com", "tapjoy.com", "tapjoyads.com",
        "inmobi.com", "inmobicdn.net", "fyber.com", "inner-active.mobi", "smaato.net", "smaato.com",
        "mintegral.com", "mintegral.net", "mbridgeads.com", "rayjump.com", "pangle.io", "pangle.com", "pangleglobal.com",
        "byteoversea.com", "ads-sg.tiktok.com",
        // Others (open RTB, mediation, legacy SDKs)
        "mopub.com", "amazon-adsystem.com", "adnxs.com", "appnexus.com", "openx.net", "pubmatic.com", "rubiconproject.com",
        "criteo.com", "criteo.net", "startappservice.com", "startapp.com", "appnext.com", "appodeal.com", "appodealx.com",
        "admost.com", "pubnative.net", "moatads.com", "adsafeprotected.com", "hyprmx.com", "bidmachine.io", "ogury.io",
        "presage.io", "my.target.com", "target.my.com", "ad.mail.ru", "adsdk.yandex.ru", "an.yandex.ru",
        "yandexadexchange.net", "ads.adfox.ru", "airpush.com", "leadbolt.com", "millennialmedia.com", "mydas.mobi",
        "kwad-union.com", "gdt.qq.com", "e.qq.com", "mobads.baidu.com", "sigmob.cn", "sigmob.com",
        "ads.huawei.com", "hms-ads.huawei.com", "ad.xiaomi.com", "ad.oppo.com", "ad.heytap.com", "adsdk.vivo.com.cn",
        // Iran
        "tapsell.ir", "tapsell.io", "adivery.com", "yektanet.com", "magnetadservices.com", "adad.ir", "mediaad.org",
        "tapligh.com",
    };

    /** host + path prefixes for ad endpoints on shared hosts. */
    public static final String[] URL_PREFIXES = {
        "google.com/dfp", "googleads.g.doubleclick.net/", "www.google.com/pagead/",
    };

    public static boolean matches(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.US);
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        for (String e : HOSTS) if (h.equals(e) || h.endsWith("." + e)) return true;
        return false;
    }

    public static boolean matchesUrl(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.US);
        int s = u.indexOf("://");
        if (s < 0) return false;
        String rest = u.substring(s + 3);
        int end = rest.length();
        for (char c : new char[] { '/', '?', '#', ':' }) { int i = rest.indexOf(c); if (i >= 0 && i < end) end = i; }
        if (matches(rest.substring(0, end))) return true;
        for (String p : URL_PREFIXES) if (rest.startsWith(p)) return true;
        return false;
    }
}
