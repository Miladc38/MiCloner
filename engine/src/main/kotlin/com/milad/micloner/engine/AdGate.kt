package com.milad.micloner.engine

/**
 * v1.7.8 ad-wait texts (research/19-ad-gate-dialogs.md).
 *
 * Many apps (VPNs above all) show their own "please wait / do not leave the screen while the ad loads" box or dialog
 * around an ad. It is the app's own UI, not the ad SDK's, so ending the SDK call (v1.7.7) does not remove it: MaxRay
 * Free VPN shows `string/dontLeave` ("Connecting to the server…, Please do not leave the screen while connecting to the
 * server or watching the ad.") in a box whenever its pacing says an ad is due, and with no ad ever shown it is always due.
 *
 * Engine side: string resources whose text (in any language the app ships) describes waiting for / watching an ad are
 * found here. [DexPatcher] then redirects, only inside methods that load one of those resource ids, the calls that put
 * text on screen (TextView.setText) or show a dialog (Dialog.show, AlertDialog.Builder.show) to CloneRt, which hides
 * the text and its now-empty box, or does not show the dialog, when the text is one of those strings. Everything else
 * passes through unchanged.
 */
object AdGate {

    /** Asset the runtime reads the resource ids from (hex, one per line). */
    const val ASSET = "assets/micloner/rt-adwait.txt"

    // an ad word, per language (word-bounded where the script has spaces)
    private val AD = listOf(
        Regex("""(?iu)\b(ad|ads|advert|adverts|advertisement|advertisements|commercial|rewarded|interstitial)\b"""),
        // fa / ar ("اعلان" without hamza is Persian for "notification", so only the Arabic spelling counts)
        Regex("""تبلیغ|تبليغ|آگهی|إعلان|الإعلان"""),
        Regex("""(?iu)реклам"""),                                  // ru / uk
        Regex("""(?iu)\breklam"""),                                // tr / pl
        Regex("""(?iu)\b(anuncio|anúncio|publicidad|publicidade|werbung|publicité|pubblicità|iklan|quảng cáo|विज्ञापन)"""),
        Regex("""广告|廣告|広告|광고"""),
    )

    // waiting / watching / loading / "do not leave" — the gate part
    private val WAIT = listOf(
        Regex("""(?iu)\b(watching|watch the|loading|being loaded|is loading|wait|waiting|please wait|do not leave|don't leave|dont leave|do not close|don't close|stay on|showing|is shown|will be shown|will show|will play|is preparing|preparing|fetching|getting ready|starting|playing|after the ad|until the ad)\b"""),
        Regex("""مشاهده|نمایش|بارگذاری|بارگزاری|(?<![\u0600-\u06FF])لود|صبر|منتظر|ترک نکنید|خارج نشوید|نبندید|آماده‌سازی|آماده سازی|دریافت تبلیغ|دریافت آگهی|تا پایان تبلیغ|تا لحظاتی دیگر|مشاهدة|تحميل|انتظ|لا تغادر|لا تغلق"""),
        Regex("""(?iu)загруз|просмотр|подожд|ожидан|не покидайте|не закрывайте|показ"""),
        Regex("""(?iu)yükleniyor|izlerken|izleyin|izlenirken|bekleyin|ayrılmayın|kapatmayın|ładowanie|czekaj"""),
        Regex("""(?iu)\b(cargando|carregando|assistindo|aguarde|espere|no salga|lädt|bitte warten|chargement|patientez|caricamento|attendere|memuat|menonton|tunggu)"""),
        Regex("""(?iu)[Đđ]ang tải|xem quảng cáo|\bchờ|प्रतीक्षा"""),
        Regex("""加载|載入|加載|观看|觀看|等待|请勿离开|請勿離開|読み込み|視聴|お待ち|로딩|시청|기다려"""),
    )

    // an offer/upgrade or reward prompt is not a wait: "Remove ads", "Go ad-free", "Watch an ad to unlock …"
    private val NOT_WAIT = listOf(
        Regex("""(?iu)\b(remove|removes|removing|no|without|free of|block|blocker|disable|hide)\s+(the\s+)?ads?\b"""),
        Regex("""(?iu)\bad[- ]?free\b|\bpremium\b|\bsubscribe|\bupgrade|\bpurchase|\bbuy\b"""),
        Regex("""(?iu)\b(to|and)\s+(unlock|get|earn|receive|claim|extend|add)\b"""),
        Regex("""(?iu)\bad\s*(blocker|block)|\badblock|ब्लॉकर|блокировщик"""),
        Regex("""حذف تبلیغ|بدون تبلیغ|حذف کامل تبلیغ|اشتراک|خرید|پرمیوم|ویژه"""),
        // privacy / tracker-blocking descriptions (browsers, blockers): "Stops outside ads … from loading that contains tracking code"
        Regex("""(?iu)\b(track|tracks|tracker|trackers|tracking|cookie|cookies|blocks|stops|targeted)\b|отслеж|трекер|куки|блокир|целев|śledz|blokuj|без\s+(\S+\s+)?реклам"""),
    )

    /** True when [s] reads as "wait / do not leave while the ad loads or plays". */
    fun isAdWaitText(s: String?): Boolean {
        if (s == null) return false
        val t = s.trim()
        if (t.length < 6 || t.length > 220) return false   // wait messages are short; long help texts are not
        if (AD.none { it.containsMatchIn(t) }) return false
        if (WAIT.none { it.containsMatchIn(t) }) return false
        if (NOT_WAIT.any { it.containsMatchIn(t) }) return false
        return true
    }

    /** True when [s] names ads but reads as an offer, an ad blocker or a privacy description ("Remove ads", "Blocks trackers … ads"). */
    fun isAdOfferText(s: String?): Boolean {
        if (s == null) return false
        val t = s.trim()
        return AD.any { it.containsMatchIn(t) } && NOT_WAIT.any { it.containsMatchIn(t) }
    }

    /**
     * String resource ids (package 0x7f) whose value, in any configuration of any of [arscs] (base + language splits),
     * is an ad-wait text, and that no configuration words as an offer / blocker / privacy text ([isAdOfferText]; one
     * translation of a tracker-blocking description can read like a wait text on its own). Value = the first matching text, for logs and tests.
     */
    fun adWaitIds(arscs: List<ByteArray>): Map<Int, String> {
        val out = java.util.TreeMap<Int, String>()
        val offer = HashSet<Int>()   // ids that read as an offer / blocker / privacy text in some language: never a wait text
        for (b in arscs) {
            val entries = runCatching { ArscPatcher.stringEntries(b) }.getOrNull() ?: continue
            for ((id, v) in entries) {
                if (isAdOfferText(v)) offer += id
                else if (id !in out && isAdWaitText(v)) out[id] = v
            }
        }
        out.keys.removeAll(offer)
        return out
    }

    /** Asset bytes for the runtime. */
    fun assetBytes(ids: Collection<Int>): ByteArray = ids.sorted().joinToString("\n", postfix = "\n") { "0x" + Integer.toHexString(it) }.toByteArray()

    fun parseAsset(b: ByteArray): Set<Int> = String(b).lines().mapNotNull { l ->
        val t = l.trim(); if (t.startsWith("0x")) t.substring(2).toLongOrNull(16)?.toInt() else null }.toSet()
}
