package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.ResXmlAttribute
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

/**
 * v1.3 (research/07 A.4–A.6) on `fixture.apk` (work/fixture/build.sh): one string per A.5 row in classes.dex
 * (+ a dotted class-name string that forces the full rewrite there) and a classes2.dex that can be patched in
 * place; manifest with P-prefixed action/category, P:push process, App-Link + custom-scheme filters, <queries>;
 * res/xml with accountType, sync-adapter, preference intent, searchable authority, contacts MIME; a .so with the
 * package as C string / data path / process name.
 */
class DeepRewriteTest {
    private val fixture = File(javaClass.classLoader.getResource("fixture.apk")!!.toURI())
    private val P = "com.example.fixture"
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")

    private fun entry(f: File, name: String): ByteArray? = ZipFile(f).use { z -> z.getEntry(name)?.let { e -> z.getInputStream(e).use { it.readBytes() } } }
    private fun strings(f: File, dex: String) = DexStrings.strings(entry(f, dex)!!).map { it.value }

    private fun build(work: String, req: (List<File>) -> CloneRequest): CloneResult = runBlocking {
        val dir = File("build/$work").apply { deleteRecursively(); mkdirs() }
        val key = SigningKeyStore(File(dir, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val ev = CloneEngine(key).clone(req(listOf(fixture)), dir).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        ev.filterIsInstance<CloneEvent.Finished>().single().result
    }

    private fun xmlAttrs(apk: File, path: String): Map<String, String> {
        val doc = ResXmlDocument(); doc.readBytes(entry(apk, path)!!.inputStream())
        val out = LinkedHashMap<String, String>()
        val it = doc.recursiveAttributes()
        while (it.hasNext()) { val a = it.next() as ResXmlAttribute; out[(a.name ?: "").substringAfter(':')] = a.valueAsString ?: "" }
        return out
    }

    private fun manifestDump(apk: File): String {
        val m = ApkModule.loadApkFile(apk)
        try {
            m.setLoadDefaultFramework(false)
            val sb = StringBuilder()
            val it = m.androidManifest.recursiveAttributes()
            while (it.hasNext()) { val a = it.next() as ResXmlAttribute; sb.append(a.name).append("=\"").append(a.valueAsString ?: a.data.toString()).append("\"\n") }
            return sb.toString()
        } finally { m.close() }
    }

    @Test
    fun classifierFollowsTheRulesTable() {
        val n = DerivedStrings(P, "com.example.fixturf", setOf("$P.MainActivity", "$P.ui.Helper", "$P.MainActivity\$1"), setOf("$P.w4b"))
        val C = DerivedStrings.Category.values().associateBy { it.name }
        val expect = mapOf(
            P to "BARE", "$P." to "PREFIX_DOT", "$P.provider" to "DERIVED_NAME", "$P.ACTION_PING" to "DERIVED_NAME",
            "content://$P.provider/files" to "CONTENT_URI", "$P:push" to "PROCESS", "${P}_preferences" to "UNDERSCORE",
            "package:$P" to "PATH", "/data/data/$P/files" to "PATH", "/data/user/0/$P/cache" to "PATH",
            "vnd.android.cursor.item/vnd.$P.profile" to "MIME",
            "https://play.google.com/store/apps/details?id=$P" to "PLAY_LINK", "market://details?id=$P" to "PLAY_LINK",
            "$P.MainActivity" to "CLASS_NAME", "$P.MainActivity\$1" to "CLASS_NAME", "$P.ui" to "CLASS_NAME",
            "$P.w4b" to "SIBLING", "$P.w4b.provider" to "SIBLING", "Welcome to $P!" to "OTHER",
        )
        for ((s, cat) in expect) assertEquals(s, C.getValue(cat), n.classify(s))
        assertNull(n.rewrite("${P}x.other"))
        assertNull(n.rewrite("Lcom/example/fixture/MainActivity;"))
        assertEquals("com.example.fixturf.provider", n.rewrite("$P.provider"))
        assertEquals("content://com.example.fixturf.provider/files", n.rewrite("content://$P.provider/files"))
        assertEquals("/data/data/com.example.fixturf/files", n.rewrite("/data/data/$P/files"))
        assertEquals("vnd.android.cursor.item/vnd.com.example.fixturf.profile", n.rewrite("vnd.android.cursor.item/vnd.$P.profile"))
        assertNull(n.rewrite("$P.MainActivity")); assertNull(n.rewrite("market://details?id=$P"))
        // a longer package that merely starts with P is not P
        assertNull(n.rewrite("com.example.fixtures"))
    }

    @Test
    fun compatibleNamesAreSameLengthValidAndDistinct() {
        for (orig in listOf("org.telegram.plus", "com.whatsapp", "com.example.fixture", "ab.cd", "ir.mci.ecareapp")) {
            val c = CompatPackageName.candidates(orig)
            assertTrue(orig, c.size > 30)
            assertEquals(c.size, c.toSet().size)
            assertTrue(c.all { it.length == orig.length && it != orig && PackageNames.isValid(it) && it.substringBeforeLast('.') == orig.substringBeforeLast('.') })
        }
        assertEquals("org.telegram.plut", CompatPackageName.candidates("org.telegram.plus").first())
        assertTrue(CompatPackageName.candidates("a.b").isEmpty())
        assertFalse(CompatPackageName.eligible("com.x"))
    }

    @Test
    fun compatibleDeepCloneRewritesEverythingConsistently() {
        val cands = CompatPackageName.candidates(P)
        val r = build("deep-compat") { apks ->
            CloneRequest(apks, cands.first(), packageCandidates = cands, deepRewrite = true, patchNativeLibs = true,
                tweaks = ManifestTweaks(linkMode = ManifestTweaks.LINKS_STRIP_VERIFIED),
                packageExists = { it == "$P.w4b" })
        }
        val N = r.newPackage
        assertEquals(P.length, N.length); assertNotEquals(P, N)
        val rep = r.report
        assertEquals("compatible", rep.packageMode)
        assertTrue(rep.deepRewrite, rep.deepRewrite == "full")
        assertEquals(1, rep.dexInPlace); assertEquals(1, rep.dexFull)
        val apk = r.apks.single()

        // classes.dex (full rewrite): every rewritable row renamed, kept rows untouched, string table valid
        val s1 = strings(apk, "classes.dex").toSet()
        for (v in listOf(N, "$N.", "$N.provider", "content://$N.provider/files", "$N.ACTION_PING", "$N:push", "${N}_preferences",
            "package:$N", "/data/data/$N/files", "vnd.android.cursor.item/vnd.$N.profile")) assertTrue(v, v in s1)
        for (v in listOf("https://play.google.com/store/apps/details?id=$P", "market://details?id=$P", "$P.MainActivity", "$P.w4b", "$P.ui",
            "Welcome to $P!", "Lcom/example/fixture/MainActivity;")) assertTrue(v, v in s1)
        assertFalse(P in s1); assertFalse("$P.provider" in s1)
        // classes2.dex (in place): same size, renamed strings
        val s2 = strings(apk, "classes2.dex")
        assertEquals(entry(fixture, "classes2.dex")!!.size, entry(apk, "classes2.dex")!!.size)
        assertTrue(N in s2 && "$N:push" in s2 && "$N.provider" in s2 && "content://$N.provider/x" in s2)
        for (d in listOf("classes.dex", "classes2.dex")) { val v = strings(apk, d); for (i in 1 until v.size) assertTrue(v[i - 1] < v[i]) }

        // manifest: coupled renames, authority, links
        val man = manifestDump(apk)
        assertTrue(man, man.contains("\"$N.ACTION_PING\"") && man.contains("\"$N.CAT\"") && man.contains("\"$N:push\""))
        assertTrue(man.contains("\"$N.provider\""))
        assertFalse("verified https filter removed", man.contains("fixture.example.com"))
        assertTrue("custom scheme kept", man.contains("\"fixture\""))
        assertTrue(man.contains("\"$P.w4b\"")) // <queries> untouched
        assertTrue(rep.manifestNamesRenamed >= 2 && rep.processesRenamed == 1 && rep.linkFiltersRemoved == 1)

        // res/xml
        assertEquals(N, xmlAttrs(apk, "res/xml/auth.xml")["accountType"])
        assertEquals(N, xmlAttrs(apk, "res/xml/sync.xml")["accountType"])
        assertEquals("com.android.contacts", xmlAttrs(apk, "res/xml/sync.xml")["contentAuthority"])
        val prefs = xmlAttrs(apk, "res/xml/prefs.xml")
        assertEquals(N, prefs["targetPackage"]); assertEquals("$N.OPEN_ACCOUNT", prefs["action"]); assertEquals("$P.MainActivity", prefs["targetClass"])
        assertEquals("$N.provider", xmlAttrs(apk, "res/xml/searchable.xml")["searchSuggestAuthority"])
        assertEquals("vnd.android.cursor.item/vnd.$N.profile", xmlAttrs(apk, "res/xml/contacts.xml")["mimeType"])

        // .so: patched same-length; JNI path untouched
        val so = String(entry(apk, "lib/arm64-v8a/libfix.so")!!, Charsets.ISO_8859_1)
        assertTrue(so.contains("\u0000$N\u0000") && so.contains("/data/data/$N/files") && so.contains("\u0000$N:push") && so.contains("com/example/fixture/Native"))
        assertEquals(3, rep.nativePatched)
        assertTrue(rep.summary(), rep.summary().contains("deep rewrite: full"))
        val v = ApkVerifier.Builder(apk).build().verify()
        assertTrue(v.errors.toString(), v.isVerified)
        d8Check(apk)
    }

    @Test
    fun failedFullRewriteFallsBackToV121Behaviour() {
        val cands = CompatPackageName.candidates(P)
        val r = build("deep-abort") { apks ->
            CloneRequest(apks, cands.first(), packageCandidates = cands, deepRewrite = true,
                fullDexRewriter = { _, _, _ -> throw IllegalStateException("simulated helper crash") })
        }
        val N = r.newPackage
        assertTrue(r.report.deepRewrite, r.report.deepRewrite.startsWith("aborted"))
        val apk = r.apks.single()
        // coupled renames NOT applied: account type, actions, process stay; bare constant stays
        assertEquals(P, xmlAttrs(apk, "res/xml/auth.xml")["accountType"])
        val man = manifestDump(apk)
        assertTrue(man.contains("\"$P.ACTION_PING\"") && man.contains("\"$P:push\""))
        assertTrue(P in strings(apk, "classes.dex").toSet())
        // v1.2.1 authority handling still keeps manifest + dex consistent
        val auth = r.report.dexAuthorities["$P.provider"]!!
        assertTrue(auth in strings(apk, "classes.dex").toSet() && man.contains("\"$auth\""))
        assertEquals(N, xmlAttrs(apk, "res/xml/prefs.xml")["targetPackage"]) // not coupled: always safe
        assertTrue(ApkVerifier.Builder(apk).build().verify().isVerified)
    }

    @Test
    fun legacyCloneNameUsesFullRewrite() {
        val r = build("deep-legacy") { apks -> CloneRequest(apks, "$P.clone4", deepRewrite = true) }
        assertEquals("cloneN", r.report.packageMode)
        assertEquals(2, r.report.dexFull)
        val s = strings(r.apks.single(), "classes2.dex").toSet()
        assertTrue("$P.clone4" in s && "$P.clone4:push" in s && "content://$P.clone4.provider/x" in s)
        d8Check(r.apks.single())
    }

    @Test
    fun deepRewriteOffKeepsV121Output() {
        val r = build("deep-off") { apks -> CloneRequest(apks, "$P.clone5") }
        assertEquals("off", r.report.deepRewrite)
        val apk = r.apks.single()
        assertTrue(P in strings(apk, "classes.dex").toSet())
        assertEquals(P, xmlAttrs(apk, "res/xml/auth.xml")["accountType"])
        assertTrue(manifestDump(apk).contains("fixture.example.com")) // links kept by default in the engine
        assertTrue(r.report.nativeHits.isNotEmpty() && r.report.nativePatched == 0)
    }

    @Test
    fun stripAllLinksAndIdentityStubWithoutProvider() {
        val catalog = DeviceCatalog.parse(File(System.getProperty("devicesJson") ?: "../app/src/main/assets/devices/devices.json").inputStream())
        val id = IdentityGenerator.generateUnique(catalog, "Samsung", "Galaxy S26", "16", "X", emptyList())
        val spec = DataStubSpec(stubDex.readBytes(), "com.milad.micloner", "ab".repeat(32))
        val r = build("links-id") { apks ->
            CloneRequest(apks, "$P.clone6", tweaks = ManifestTweaks(linkMode = ManifestTweaks.LINKS_STRIP_ALL), dataStub = spec,
                stubProvider = false, identityJson = id.toJson())
        }
        val apk = r.apks.single()
        val man = manifestDump(apk)
        assertFalse(man.contains("BROWSABLE")); assertTrue(man.contains("android.intent.category.LAUNCHER"))
        assertTrue(man.contains(StubInjector.FACTORY)); assertFalse(man.contains(StubInjector.PROVIDER))
        assertTrue(man.contains(StubInjector.META_PROFILE))
        assertEquals(id, DeviceIdentity.fromJson(String(entry(apk, DeviceIdentity.ASSET_PATH)!!)))
        assertEquals(2, r.report.linkFiltersRemoved)
    }

    @Test
    fun idProbeClonesWithCompatibleNameAndProfile() {
        val probe = File(System.getProperty("probeApk") ?: "../app/src/main/assets/probe/idprobe.apk")
        val catalog = DeviceCatalog.parse(File(System.getProperty("devicesJson") ?: "../app/src/main/assets/devices/devices.json").inputStream())
        val id = IdentityGenerator.generateUnique(catalog, "Samsung", "Galaxy S26", "16", "BP2A", emptyList())
        val spec = DataStubSpec(stubDex.readBytes(), "com.milad.micloner", "ab".repeat(32))
        val cands = CompatPackageName.candidates("com.milad.idprobe")
        val r = runBlocking {
            val dir = File("build/probe-clone").apply { deleteRecursively(); mkdirs() }
            val key = SigningKeyStore(File(dir, "key.p12"), "pw".toCharArray()).loadOrCreate()
            val ev = CloneEngine(key).clone(CloneRequest(listOf(probe), cands.first(), label = "Probe S26", packageCandidates = cands, deepRewrite = true,
                dataStub = spec, identityJson = id.toJson()), dir).toList()
            ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
            ev.filterIsInstance<CloneEvent.Finished>().single().result
        }
        assertEquals("com.milad.idprobe".length, r.newPackage.length)
        val apk = r.apks.single()
        assertEquals(id, DeviceIdentity.fromJson(String(entry(apk, DeviceIdentity.ASSET_PATH)!!)))
        assertTrue(ApkVerifier.Builder(apk).build().verify().isVerified)
        d8Check(apk)
    }

    /** v1.3 clone options (research/08 §2.1): each switch changes only what it should. */
    @Test
    fun cloneOptionsManifestAndZip() {
        val spec = DataStubSpec(stubDex.readBytes(), "com.milad.micloner", "ab".repeat(32))
        val off = build("opts-off") { apks -> CloneRequest(apks, "$P.clone7") }
        val r = build("opts-on") { apks ->
            CloneRequest(apks, "$P.clone8", dataStub = spec, stubProvider = false,
                stubProps = mapOf("ui.secure" to "1", "locale" to "fa"), dropAbis = setOf("x86", "x86_64"),
                tweaks = ManifestTweaks(shareTargets = false, processText = false, staticShortcuts = false, widgets = false, qsTiles = false,
                    autoRemoveFromRecents = true, privateComponents = true, blockCleartext = true, analyticsOff = true,
                    keepDataOnUninstall = true, noLegacyStorage = true))
        }
        val a = r.apks.single()
        val before = manifestDump(off.apks.single())
        val man = manifestDump(a)
        assertTrue(before.contains("android.intent.action.SEND") && before.contains("android.intent.action.PROCESS_TEXT") && before.contains("android.app.shortcuts"))
        assertFalse(man.contains("android.intent.action.SEND\"")); assertFalse(man.contains("PROCESS_TEXT")); assertFalse(man.contains("chooser_target_service"))
        assertFalse(man.contains("android.app.shortcuts"))
        // widgets / tiles disabled, not removed
        assertTrue(man.contains("WidgetReceiver") && man.contains(".Tile"))
        val o = r.report.options
        assertEquals(1, o["widgetsDisabled"]); assertEquals(1, o["tilesDisabled"]); assertEquals(1, o["shareFiltersRemoved"])
        assertEquals(1, o["processTextRemoved"]); assertEquals(1, o["shortcutsMetaRemoved"]); assertEquals(1, o["autoRemoveFromRecents"])
        // private components: ShareActivity + OpenReceiver; launcher, permission-guarded Tile, widget receiver stay exported
        assertEquals(2, o["componentsPrivatized"])
        assertEquals(CloneOptionsPatcher.ANALYTICS_META.size, o["analyticsMetaSet"])
        assertEquals(1, o["cleartextBlocked"]); assertEquals(1, o["keepDataOnUninstall"]); assertEquals(1, o["noLegacyStorage"])
        // typed boolean meta-data, the old string value replaced
        val m = ApkModule.loadApkFile(a)
        try {
            m.setLoadDefaultFramework(false)
            val app = m.androidManifest.applicationElement
            val metas = app.listElements("meta-data").associate { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString to it.searchAttributeByResourceId(ManifestPatcher.ID_VALUE) }
            val crash = metas["firebase_crashlytics_collection_enabled"]!!
            assertEquals(com.reandroid.arsc.value.ValueType.BOOLEAN, crash.valueType); assertFalse(crash.valueAsBoolean)
            assertEquals(1, app.listElements("meta-data").count { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString == "firebase_crashlytics_collection_enabled" })
            fun attr(id: Int) = app.searchAttributeByResourceId(id)
            assertFalse(attr(CloneOptionsPatcher.ID_USES_CLEARTEXT).valueAsBoolean)
            assertTrue(attr(CloneOptionsPatcher.ID_HAS_FRAGILE_USER_DATA).valueAsBoolean)
            for (c in app.listElements("activity") + app.listElements("receiver") + app.listElements("service")) {
                val n = c.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString
                val ex = c.searchAttributeByResourceId(CloneOptionsPatcher.ID_EXPORTED)?.valueAsBoolean
                when {
                    n.endsWith("MainActivity") || n.endsWith("WidgetReceiver") || n.endsWith(".Tile") -> assertTrue(n, ex == true)
                    n.endsWith("ShareActivity") || n.endsWith("OpenReceiver") -> assertEquals(n, false, ex)
                }
                if (n.endsWith("WidgetReceiver") || n.endsWith(".Tile")) assertFalse(c.searchAttributeByResourceId(CloneOptionsPatcher.ID_ENABLED).valueAsBoolean)
            }
        } finally { m.close() }
        // stub options + ABI drop
        val props = java.util.Properties().apply { load(entry(a, StubInjector.CONFIG_PATH)!!.inputStream()) }
        assertEquals("1", props.getProperty("ui.secure")); assertEquals("fa", props.getProperty("locale"))
        assertNull(entry(a, "lib/x86/libfix.so")); assertTrue(entry(a, "lib/arm64-v8a/libfix.so") != null)
        assertEquals(setOf("x86"), r.report.abisDropped)
        assertTrue(r.report.summary().contains("options: "))
        assertTrue(ApkVerifier.Builder(a).build().verify().isVerified)
        // locales of the sample table
        assertTrue(ArscPatcher.locales(entry(sample(), "resources.arsc")!!).all { Regex("[a-z]{2}(-[A-Z]{2})?").matches(it) })
    }

    private fun sample() = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")

    /** Optional: d8 re-dexes every output dex (catches structural dex errors). Skipped when the SDK is absent. */
    private fun d8Check(apk: File) {
        val sdk = System.getenv("ANDROID_HOME") ?: return
        val d8 = File(sdk, "build-tools/35.0.0/d8").takeIf { it.canExecute() } ?: return
        val dir = File("build/d8check").apply { deleteRecursively(); mkdirs() }
        ZipFile(apk).use { z -> z.entries().asSequence().filter { it.name.endsWith(".dex") }.forEach { e ->
            val f = File(dir, e.name); z.getInputStream(e).use { i -> f.outputStream().use { i.copyTo(it) } }
            val out = File(dir, e.name + ".out").apply { mkdirs() }
            val p = ProcessBuilder(d8.path, "--min-api", "26", "--output", out.path, f.path).redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().readText()
            assertEquals("d8 ${e.name}: $text", 0, p.waitFor())
        } }
    }

    /** v1.7.2 App Cloner "Local activities": a manifest-only clone still points its res/xml intents at itself. */
    @Test
    fun localActivitiesRewriteOnlyTargetPackageInManifestOnlyClones() {
        val on = build("local-activities-on") { apks ->
            CloneRequest(apks, "$P.c1", manifestOnly = true, tweaks = ManifestTweaks(localActivities = true))
        }
        val prefsOn = xmlAttrs(on.apks.single(), "res/xml/prefs.xml")
        assertEquals("$P.c1", prefsOn["targetPackage"])
        assertEquals("$P.OPEN_ACCOUNT", prefsOn["action"])
        assertEquals("$P.MainActivity", prefsOn["targetClass"])
        assertEquals(P, xmlAttrs(on.apks.single(), "res/xml/auth.xml")["accountType"])
        val off = build("local-activities-off") { apks -> CloneRequest(apks, "$P.c1", manifestOnly = true) }
        assertEquals(P, xmlAttrs(off.apks.single(), "res/xml/prefs.xml")["targetPackage"])
    }
}
