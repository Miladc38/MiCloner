package com.milad.micloner.rt;

import java.util.HashSet;
import java.util.Locale;

/**
 * v1.7.7+ ad-serving hosts blocked inside a clone with "Remove ads" (research/18 §4, hardened 2026-12). The engine reads
 * the same list (single source) for its diagnostics.
 *
 * A host matches when it equals an entry or ends with "." + entry (O(labels) HashSet suffix walk). Only hosts that serve
 * ads (requests, creatives, mediation, ad tracking) are listed: analytics, crash reporting, sign-in, push, maps,
 * attribution MMPs and CDNs that apps use for their own content (gstatic, googleapis, cloudfront, fbcdn, graph.facebook.com,
 * aparat.com, filimo.com, bigo.sg, bigo.tv, pushe.co, najva.com, metrix.ir, adtrace.io …) are deliberately absent, so a
 * clone's own features keep working.
 *
 * Data merged from: anxkhn/apk-ad-remover (MIT) http_ad_patterns, bidhata/APK-Purifier (MIT) ad_domains.txt,
 * TechnoIndian/ApkPatcher (MIT) ad URL regex, KenDvD/Remove-Android-app-ads- ad_patterns.json smali_urls (data list),
 * StevenBlack/hosts & PersianBlocker/adblock-iran ad-only entries, plus the Iranian networks' own SDK endpoints (Tapsell,
 * Adivery/Yektanet, Magnet, Adad, Mediaad, Tapligh, SabaVision).
 */
public final class AdHosts {
    private AdHosts() { }

    public static final String[] HOSTS = {
        // Google AdMob / Ad Manager / AdSense / IMA for apps
        "doubleclick.net", "doubleclick.com", "googlesyndication.com", "googleadservices.com", "googletagservices.com",
        "admob.com", "googleadapis.com", "adservice.google.com", "adsystem.google.com", "admob-gmats.uc.r.appspot.com",
        "imasdk.googleapis.com", "adtrafficquality.google",
        // Meta Audience Network (ads only; graph.facebook.com / login untouched)
        "an.facebook.com",
        // Unity Ads / ironSource / LevelPlay
        "unityads.unity3d.com", "ads.unity3d.com", "ironsrc.com", "ironsrc.mobi", "ironsource.mobi", "supersonicads.com",
        // AppLovin / MAX / Axon
        "applovin.com", "applvn.com", "applovin.net", "axon.ai",
        // Liftoff / Vungle, Chartboost, AdColony, Tapjoy, InMobi, Fyber, Smaato, Mintegral, Pangle, BIGO, Moloco
        "vungle.com", "chartboost.com", "chartboost.net", "adcolony.com", "adc3-launch.adcolony.com", "tapjoy.com", "tapjoyads.com",
        "inmobi.com", "inmobicdn.net", "inmobi.net", "fyber.com", "fyber.mobi", "inner-active.mobi", "inner-active.tv",
        "smaato.net", "smaato.com",
        "mintegral.com", "mintegral.net", "mbridgeads.com", "rayjump.com", "mobvista.com", "mtgglobals.com",
        "pangle.io", "pangle.com", "pangleglobal.com", "byteoversea.com", "ads-sg.tiktok.com", "ads.tiktok.com",
        "pangolin-sdk-toutiao.com", "pglstatp-toutiao.com", "byteadx.com",
        "bigossp.com", "adsbigo.com", "dsp-api.moloco.com",
        // Mediation: TopOn / ThinkUp, TradPlus
        "anythinktech.com", "toponad.com", "toponad.net", "tradplusad.com", "tradplus.com",
        // Others (open RTB, SSP, mediation, legacy SDKs)
        "mopub.com", "amazon-adsystem.com", "adnxs.com", "appnexus.com", "openx.net", "pubmatic.com", "rubiconproject.com",
        "casalemedia.com", "3lift.com", "indexww.com", "bidswitch.net", "spotxchange.com", "springserve.com",
        "flashtalking.com", "serving-sys.com", "adform.net", "adsrvr.org", "crwdcntrl.net", "liadm.com",
        "taboola.com", "outbrain.com", "teads.tv", "smartadserver.com", "yieldmo.com", "gumgum.com", "kargo.com",
        "criteo.com", "criteo.net", "startappservice.com", "startappexchange.com", "startapp.com", "appnext.com",
        "appodeal.com", "appodealx.com", "admost.com", "pubnative.net", "moatads.com", "adsafeprotected.com",
        "hyprmx.com", "bidmachine.io", "ogury.io", "presage.io",
        "my.target.com", "target.my.com", "ad.mail.ru", "r.mradx.net",
        "adsdk.yandex.ru", "an.yandex.ru", "yandexadexchange.net", "ads.adfox.ru",
        "airpush.com", "leadbolt.com", "millennialmedia.com", "mydas.mobi",
        "kwad-union.com", "gdt.qq.com", "e.qq.com", "mobads.baidu.com", "sigmob.cn", "sigmob.com",
        "ads.huawei.com", "hms-ads.huawei.com", "ad.xiaomi.com", "ad.oppo.com", "ad.heytap.com", "adsdk.vivo.com.cn",
        // Iran (ad-serving only; aparat.com, filimo.com, pushe.co, najva.com, metrix.ir, adtrace.io untouched)
        "tapsell.ir", "tapsell.io", "tapsell.com", "adivery.com", "yektanet.com", "magnetadservices.com",
        "adad.ir", "mediaad.org", "tapligh.com", "sabavision.com",
        "sanjagh.com", "sanjagh.net", "clickyab.com", "kaprila.com", "anetwork.ir", "sorenad.com",
        "sigmaad.com", "vatanclick.ir", "clix.ir",
    };

    private static final HashSet<String> HOST_SET;
    static {
        HOST_SET = new HashSet<String>(HOSTS.length * 2);
        for (String h : HOSTS) HOST_SET.add(h);
    }

    /** host + path prefixes for ad endpoints on shared hosts. */
    public static final String[] URL_PREFIXES = {
        "google.com/dfp", "www.google.com/dfp",
        "google.com/pagead/", "www.google.com/pagead/",
        "google.com/aclk", "www.google.com/aclk",
        "youtube.com/pagead/", "www.youtube.com/pagead/",
        "youtube.com/api/stats/ads", "www.youtube.com/api/stats/ads",
        "youtube.com/ptracking", "www.youtube.com/ptracking",
    };

    public static boolean matches(String host) {
        if (host == null) return false;
        String h = host.trim().toLowerCase(Locale.US);
        while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        if (h.isEmpty()) return false;
        String cur = h;
        while (true) {
            if (HOST_SET.contains(cur)) return true;
            int dot = cur.indexOf('.');
            if (dot < 0) return false;
            cur = cur.substring(dot + 1);
        }
    }

    public static boolean matchesUrl(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase(Locale.US);
        String rest;
        if (u.startsWith("//")) {
            rest = u.substring(2);
        } else {
            int s = u.indexOf("://");
            if (s < 0) return false;
            rest = u.substring(s + 3);
        }
        int end = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '/' || c == '?' || c == '#') { end = i; break; }
        }
        String authority = rest.substring(0, end);
        int at = authority.lastIndexOf('@');
        if (at >= 0) {
            authority = authority.substring(at + 1);
            rest = rest.substring(at + 1);
        }
        int colon = authority.indexOf(':');
        String host = colon >= 0 ? authority.substring(0, colon) : authority;
        if (matches(host)) return true;
        // normalize default port removal not needed for standard shared hosts; match host + path directly
        for (String p : URL_PREFIXES) if (rest.startsWith(p)) return true;
        return false;
    }
}
