package com.milad.micloner.engine

import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.smali.Smali
import com.android.tools.smali.smali.SmaliOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile

/** v1.7.8 the app's own "wait for the ad" box / dialog (research/19). */
class V178Test {

    private fun dex(vararg classes: String): ByteArray {
        val dir = Files.createTempDirectory("v178").toFile()
        val files = classes.mapIndexed { i, c -> File(dir, "c$i.smali").apply { writeText(c.trimIndent() + "\n") }.path }
        val out = File(dir, "classes.dex")
        val o = SmaliOptions().apply { apiLevel = 26; outputDexFile = out.path }
        assertTrue("smali assemble", Smali.assemble(o, files))
        return out.readBytes().also { dir.deleteRecursively() }
    }

    private fun open(b: ByteArray) = DexBackedDexFile(Opcodes.forApi(26), b)

    /** Method references called by [cls].[name], as "Lowner;->name". */
    private fun calls(b: ByteArray, cls: String, name: String): List<String> =
        open(b).classes.single { it.type == cls }.methods.first { it.name == name }.implementation!!.instructions
            .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }.map { it.definingClass + "->" + it.name }

    private val WAIT_ID = 0x7f1300a5

    // MaxRay's shape (rv0.f): the box is made visible, then the ad-wait string goes into its TextView.
    private val app = arrayOf(
        """
        .class public Lapp/Ui;
        .super Ljava/lang/Object;
        .method public connecting(Landroid/content/Context;Landroid/view/View;Landroid/widget/TextView;Z)V
            .registers 8
            const v0, 0x7f1300a5
            const v1, 0x7f13030c
            const/4 v2, 0x0
            invoke-virtual {p2, v2}, Landroid/view/View;->setVisibility(I)V
            if-eqz p4, :other
            invoke-virtual {p1, v0}, Landroid/content/Context;->getString(I)Ljava/lang/String;
            move-result-object v2
            invoke-virtual {p3, v2}, Landroid/widget/TextView;->setText(Ljava/lang/CharSequence;)V
            return-void
            :other
            invoke-virtual {p3, v1}, Landroid/widget/TextView;->setText(I)V
            return-void
        .end method
        .method public title(Landroid/widget/TextView;)V
            .registers 3
            const v0, 0x7f13004a
            invoke-virtual {p1, v0}, Landroid/widget/TextView;->setText(I)V
            return-void
        .end method
        .method public dialogs(Landroid/content/Context;Lapp/WaitDialog;Landroid/app/AlertDialog${'$'}Builder;Lapp/MyText;)V
            .registers 6
            const v0, 0x7f1300a5
            invoke-virtual {p2, v0}, Lapp/WaitDialog;->setMessageRes(I)V
            invoke-virtual {p2}, Lapp/WaitDialog;->show()V
            invoke-virtual {p3, v0}, Landroid/app/AlertDialog${'$'}Builder;->setMessage(I)Landroid/app/AlertDialog${'$'}Builder;
            invoke-virtual {p3}, Landroid/app/AlertDialog${'$'}Builder;->show()Landroid/app/AlertDialog;
            invoke-virtual {p4, v0}, Lapp/MyText;->setText(I)V
            return-void
        .end method
        """,
        """
        .class public Lapp/WaitDialog;
        .super Landroid/app/ProgressDialog;
        .method public setMessageRes(I)V
            .registers 2
            return-void
        .end method
        """,
        """
        .class public Lapp/MyText;
        .super Landroid/widget/TextView;
        """,
    )

    private fun plan(b: ByteArray, removeAds: Boolean = true) = DexPatcher.plan(listOf(b), removeAds, false, setOf(WAIT_ID))

    @Test
    fun adWaitTextsAreRecognisedInManyLanguagesAndOffersAreNot() {
        val yes = listOf(
            "Connecting to the server...,Please do not leave the screen while connecting to the server or watching the ad.",
            "درحال اتصال به سرور... هنگام اتصال به سرور یا مشاهده تبلیغ صفحه را ترک نکنید",
            "Loading ad, please wait…", "Please wait while the ad is loading", "The ad will be shown in 3 seconds",
            "Загрузка рекламы…", "Reklam yükleniyor, lütfen bekleyin", "Cargando anuncio…", "正在加载广告，请稍候", "در حال بارگذاری تبلیغ...",
            "جاري تحميل الإعلان", "Đang tải quảng cáo",
        )
        val no = listOf(
            "Remove ads", "Go ad-free with Premium", "Watch an ad to unlock 1 hour of VIP servers", "Connecting...", "Loading...",
            "Please wait", "Ad blocker detected", "Download", "Address", "Upload speed", "حذف کامل تبلیغات", "Restart service",
            "No ads, no limits", "Watch the video to earn coins", "Subscribe to remove ads while you wait", "Advanced",
            // found in the corpus (v1.7.8 first run): Persian "اعلان" = notification, Turkish "izleme" = tracking, Hindi "डाउनलोड"
            "نمایش اعلان سرعت", "نمایش اعلان در صفحه‌ی قفل", "زمانی که نسخه جدید برنامه دردسرس است، اعلانی برای به‌روزرسانی نمایش بده",
            "Anuncios de espera", "Reklamlar, izleme veya özel hizmetlere bağımlılık",
            "आपके डिवाइस पर किसी दूसरे ऐप (जैसे किसी VPN या विज्ञापन ब्लॉकर) ने डाउनलोड ब्लॉक कर दिया।",
            "Nếu dài hoặc về một cái gì đó cụ thể, nó nên được xem là dạng tự quảng cáo",
            // corpus, second run: tracker-blocking descriptions in browsers (DuckDuckGo, Fennec)
            "Stops outside ads, videos, and other content from loading that contains tracking code. May affect some website functionality.",
            "Blokuje inwazyjne mechanizmy śledzące przed ich załadowaniem, skutecznie eliminując reklamy, które opierają się na śledzeniu.",
            "Проигрыватель Duck Player позволяет смотреть видео из YouTube в браузере DuckDuckGo без целевой рекламы. Просмотренные",
            "Блокирует куки, которые рекламные сети и анализирующие компании используют, чтобы объединять ваши данные",
        )
        for (s in yes) assertTrue("should match: $s", AdGate.isAdWaitText(s))
        for (s in no) assertFalse("should not match: $s", AdGate.isAdWaitText(s))
        // an id whose text is an offer / blocker / privacy description in one language is dropped in every language
        for (s in listOf("Remove ads", "Stops outside ads, videos, and other content from loading that contains tracking code."))
            assertTrue("offer: $s", AdGate.isAdOfferText(s))
        for (s in yes) assertFalse("not an offer: $s", AdGate.isAdOfferText(s))
    }

    @Test
    fun onlyMethodsLoadingTheAdWaitTextAreRedirected() {
        val b = dex(*app)
        val p = plan(b)
        val r = DexPatcher.patch(b, p)
        assertNotNull(r.bytes)
        val out = r.bytes!!
        // MaxRay shape: both setText calls of the method go through the runtime (it decides per text)
        val c = calls(out, "Lapp/Ui;", "connecting")
        assertTrue(c.toString(), "${DexPatcher.RT}->adText" in c && "${DexPatcher.RT}->adTextRes" in c)
        assertFalse(c.any { it.startsWith("Landroid/widget/TextView;->setText") })
        assertTrue("box visibility untouched", "Landroid/view/View;->setVisibility" in c)
        // a method without an ad-wait id keeps its own setText
        assertEquals(listOf("Landroid/widget/TextView;->setText"), calls(out, "Lapp/Ui;", "title"))
        // dialogs (app subclass of ProgressDialog, framework AlertDialog.Builder) and a TextView subclass
        val d = calls(out, "Lapp/Ui;", "dialogs")
        assertTrue(d.toString(), "${DexPatcher.RT}->adDialogShow" in d && "${DexPatcher.RT}->adBuilderShow" in d && "${DexPatcher.RT}->adTextRes" in d)
        assertTrue("other calls stay", "Lapp/WaitDialog;->setMessageRes" in d && "Landroid/app/AlertDialog\$Builder;->setMessage" in d)
        assertEquals(5, r.stats.adWaitSites)
        val v = DexPatcher.verify(listOf(out), p)
        assertEquals(emptyList<String>(), v.adWaitLeft)
        assertEquals(2, v.adWaitMethods)
        assertEquals(5, DexPatcher.verify(listOf(b), p).adWaitLeft.size)
    }

    @Test
    fun nothingChangesWithoutRemoveAdsOrWithoutAdWaitTexts() {
        val b = dex(*app)
        assertEquals(null, DexPatcher.patch(b, plan(b, removeAds = false)).bytes)
        assertEquals(null, DexPatcher.patch(b, DexPatcher.plan(listOf(b), true, false)).bytes)
    }

    @Test
    fun planJsonCarriesTheIdsAndOldPlansStillRead() {
        val b = dex(*app)
        val p = plan(b)
        val back = DexPatcher.Plan.fromJson(p.toJson())
        assertEquals(setOf(WAIT_ID), back.adWaitIds)
        // a v1.7.7 plan (no "adWait" key) reads with none
        val old = p.toJson().replace(Regex(""","adWait":\[[^\]]*\]"""), "")
        assertFalse(old.contains("adWait"))
        assertEquals(emptySet<Int>(), DexPatcher.Plan.fromJson(old).adWaitIds)
        // stats round trip
        val st = DexPatcher.patch(b, p).stats
        assertEquals(st.adWaitSites, DexPatcher.Stats.fromJson(st.toJson()).adWaitSites)
    }

    @Test
    fun runtimeHasEveryRedirectTarget() {
        val f = System.getProperty("rtDex")?.let(::File)
        Assume.assumeTrue(f != null && f.isFile)
        val have = open(f!!.readBytes()).classes.flatMap { c -> c.methods.map { "${c.type}->${it.name}(" + it.parameterTypes.joinToString("") + ")" + it.returnType } }.toSet()
        val b = dex(*app)
        val out = DexPatcher.patch(b, plan(b)).bytes!!
        val used = open(out).classes.flatMap { c -> c.methods.flatMap { m -> m.implementation?.instructions?.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            ?.filter { it.definingClass == DexPatcher.RT }?.map { "${it.definingClass}->${it.name}(" + it.parameterTypes.joinToString("") + ")" + it.returnType } ?: emptyList() } }.toSet()
        assertEquals(4, used.size)
        assertTrue((used - have).toString(), have.containsAll(used))
    }

    @Test
    fun assetRoundTrip() {
        val ids = setOf(0x7f1300a5, 0x7f130001)
        assertEquals(ids, AdGate.parseAsset(AdGate.assetBytes(ids)))
        assertEquals("0x7f130001\n0x7f1300a5\n", String(AdGate.assetBytes(ids)))
    }

    @Test
    fun stringEntriesAgreeWithTheDefaultValueReader() {
        val f = System.getProperty("sampleApk")?.let(::File)
        Assume.assumeTrue(f != null && f.isFile)
        val arsc = ZipFile(f!!).use { z -> z.getEntry("resources.arsc")?.let { e -> z.getInputStream(e).readBytes() } }
        Assume.assumeTrue(arsc != null)
        val entries = ArscPatcher.stringEntries(arsc!!)
        assertTrue(entries.isNotEmpty())
        val byId = entries.groupBy({ it.first }, { it.second })
        var checked = 0
        for (id in byId.keys.take(300)) {
            val v = ArscPatcher.stringValue(arsc, id) ?: continue
            assertTrue("0x${Integer.toHexString(id)}", v in byId[id]!!); checked++
        }
        assertTrue(checked > 0)
    }

    /** MaxRay Free VPN 2.3.21 (work/v177/apps/maxray.xapk unpacked): its own box text is found in base + fa. */
    @Test
    fun maxRayDontLeaveIsTheOnlyAdWaitText() {
        val dir = System.getProperty("corpusDir")?.let { File(it).parentFile }?.let { File(it, "v177/apps/mxset") }
        Assume.assumeTrue(dir != null && File(dir, "base.apk").isFile)
        val arscs = dir!!.listFiles { x -> x.name.endsWith(".apk") }!!.mapNotNull { a -> ZipFile(a).use { z -> z.getEntry("resources.arsc")?.let { e -> z.getInputStream(e).readBytes() } } }
        val ids = AdGate.adWaitIds(arscs)
        assertEquals(ids.toString(), setOf(0x7f1300a5), ids.keys)
    }
}
