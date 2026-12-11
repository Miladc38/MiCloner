package com.milad.micloner.engine

import com.android.apksig.ApkVerifier
import com.reandroid.apk.ApkModule
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** v1.3.2 clone recovery (research/10): marker, clone.json, legacy detection, derived keys, vault, merge, log triage. */
class RecoveryTest {
    private val sample: File = File(System.getProperty("sampleApk") ?: "src/test/resources/sample.apk")
    private val stubDex = File(System.getProperty("stubDex") ?: "../clonestub/build/stub/micloner-stub.dex")
    private val hostCert = "ab".repeat(32)

    private fun record(pkg: String) = """{"clonePackage":"$pkg","sourcePackage":"com.example.hello","label":"کلون ۱ \"q\"","index":1,
        |"removedPermissions":["android.permission.CAMERA"],"optionsJson":"{\"secure\":true}","groupId":"g1","note":"خط\nدوم"}""".trimMargin()

    private fun manifestFor(pkg: String, id: String, updated: Long = 2000, fp: String? = null) = CloneManifest(
        cloneId = id, clonePackage = pkg, sourcePackage = "com.example.hello", label = "کلون ۱", engineVersion = ENGINE_VERSION,
        createdAt = 1000, updatedAt = updated, keySha256 = fp, keyId = FixedKeys.OWN_ID, keyKind = FixedKeys.KIND,
        record = record(pkg), group = """{"id":"g1","name":"کار","color":-16776961}""", writer = "test",
    )

    private fun clone(work: File, key: SigningKey, pkg: String, marker: Boolean, stub: Boolean): File = runBlocking {
        val req = CloneRequest(
            sourceApks = listOf(sample), newPackage = pkg, label = "Recovered",
            dataStub = if (stub) DataStubSpec(stubDex.readBytes(), "com.milad.micloner", hostCert) else null,
            markerId = if (marker) "c0ffee01" else null,
            markerJson = if (marker) { p -> manifestFor(p, "c0ffee01", fp = CloneMarker.normFp(key.sha256)).toJson() } else null,
            markerIcon = if (marker) byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2, 3) else null,
        )
        val ev = CloneEngine(key).clone(req, work).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw AssertionError(it.error.message, it.error) }
        ev.filterIsInstance<CloneEvent.Finished>().single().result.apks.first()
    }

    private fun metas(apk: File): Map<String, String?> = ApkModule.loadApkFile(apk).use { m ->
        m.setLoadDefaultFramework(false)
        m.androidManifest.applicationElement.listElements("meta-data").associate {
            it.searchAttributeByResourceId(ManifestPatcher.ID_NAME).valueAsString to it.searchAttributeByResourceId(StubInjector.ID_VALUE)?.valueAsString
        }
    }

    private fun signals(apk: File, cert: java.security.cert.X509Certificate?): LegacyClones.Signals = ApkModule.loadApkFile(apk).use { m ->
        m.setLoadDefaultFramework(false)
        val app = m.androidManifest.applicationElement
        LegacyClones.Signals(
            packageName = m.androidManifest.packageName,
            metaKeys = app.listElements("meta-data").mapNotNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString }.toSet(),
            appComponentFactory = app.searchAttributeByResourceId(ManifestPatcher.ID_APP_COMPONENT_FACTORY)?.valueAsString,
            authorities = app.listElements("provider").mapNotNull { it.searchAttributeByResourceId(ManifestPatcher.ID_AUTHORITIES)?.valueAsString },
            certSubject = cert?.subjectX500Principal?.name, certIssuer = cert?.issuerX500Principal?.name,
            certSha256 = cert?.let { MessageDigest.getInstance("SHA-256").digest(it.encoded).joinToString("") { b -> "%02x".format(b) } },
            hasStubProperties = CloneMarker.hasEntry(apk, StubInjector.CONFIG_PATH),
            classNames = app.recursiveElements().asSequence().filter { it.name == "activity" || it.name == "application" }
                .mapNotNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString }.toList(),
        )
    }

    @Test
    fun markerIsWrittenAndReadBack() {
        val work = File("build/test-marker").apply { deleteRecursively(); mkdirs() }
        val key = FixedKeys.forPackage("com.example.hello.clone4")
        val out = clone(work, key, "com.example.hello.clone4", marker = true, stub = true)
        val meta = metas(out)
        assertEquals("c0ffee01", meta[CloneMarker.META_ID])
        assertEquals(CloneMarker.VERSION.toString(), meta[CloneMarker.META_VER])
        assertEquals("1", meta[StubInjector.META_STUB_VERSION]) // stub meta-data untouched
        val cm = CloneMarker.read(out)
        assertNotNull(cm); cm!!
        assertEquals("com.example.hello.clone4", cm.clonePackage) // FINAL package handed to the producer
        assertEquals(CloneMarker.normFp(key.sha256), cm.keySha256)
        assertTrue(cm.record.contains("android.permission.CAMERA"))
        assertEquals(7, CloneMarker.readIcon(out)!!.size)
        // no secrets in clone.json
        val raw = ZipFile(out).use { z -> String(z.getInputStream(z.getEntry(CloneMarker.ASSET)).readBytes()) }
        listOf("p12", "password", "lockPin", "privateKey").forEach { assertFalse("secret-ish key '$it' in clone.json", raw.contains(it)) }
        val v = ApkVerifier.Builder(out).build().verify()
        assertTrue("apksig: ${v.errors}", v.isVerified && v.isVerifiedUsingV2Scheme)
        assertEquals(key.certificate, v.signerCertificates.first())
        // clone of a clone: one marker only, new id
        val work2 = File("build/test-marker2").apply { deleteRecursively(); mkdirs() }
        val again = runBlocking {
            val ev = CloneEngine(key).clone(CloneRequest(listOf(out), "com.example.hello.clone5", markerId = "beef0002",
                markerJson = { p -> manifestFor(p, "beef0002").toJson() }), work2).toList()
            ev.filterIsInstance<CloneEvent.Finished>().single().result.apks.first()
        }
        val m2 = ApkModule.loadApkFile(again).use { m -> m.setLoadDefaultFramework(false)
            m.androidManifest.applicationElement.listElements("meta-data").mapNotNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString } }
        assertEquals(1, m2.count { it == CloneMarker.META_ID })
        assertEquals("beef0002", CloneMarker.read(again)!!.cloneId)
    }

    @Test
    fun rollbackRepackKeepsMarkerAndBumpsVersion() {
        val work = File("build/test-repack").apply { deleteRecursively(); mkdirs() }
        val key = FixedKeys.forPackage("com.example.hello.clone7")
        val out = clone(work, key, "com.example.hello.clone7", marker = true, stub = true)
        val before = ApkReader.read(out).versionCode
        val re = Repack.withVersionCode(listOf(out), before + 5, key, File(work, "re")).single()
        assertEquals(before + 5, ApkReader.read(re).versionCode)
        assertEquals("com.example.hello.clone7", ApkReader.read(re).packageName)
        assertEquals("c0ffee01", metas(re)[CloneMarker.META_ID])
        assertNotNull(CloneMarker.read(re))
        val v = ApkVerifier.Builder(re).build().verify()
        assertTrue("apksig: ${v.errors}", v.isVerified)
        assertEquals(key.certificate, v.signerCertificates.first())
        // resources.arsc untouched byte for byte
        fun arsc(f: File) = ZipFile(f).use { z -> z.getInputStream(z.getEntry("resources.arsc")).readBytes() }
        assertTrue(arsc(out).contentEquals(arsc(re)))
    }

    @Test
    fun markerWithoutStub() {
        val work = File("build/test-marker-nostub").apply { deleteRecursively(); mkdirs() }
        val key = FixedKeys.shared()
        val out = clone(work, key, "com.example.hello.clone6", marker = true, stub = false)
        assertEquals("c0ffee01", metas(out)[CloneMarker.META_ID])
        assertNull(metas(out)[StubInjector.META_STUB_VERSION])
        assertNotNull(CloneMarker.read(out))
    }

    @Test
    fun cloneJsonRoundTrip() {
        val m = manifestFor("com.example.hello.clone1", "id-1", fp = "AB:" + "cd".repeat(31))
        val back = CloneManifest.fromJson(m.toJson())!!
        assertEquals("ab" + "cd".repeat(31), back.keySha256)
        assertEquals(m.copy(keySha256 = back.keySha256), back.copy(record = m.record, group = m.group))
        // the record survives as JSON with unicode, quotes and newlines intact
        val rec = com.milad.micloner.stub.Json.obj(com.milad.micloner.stub.Json.parse(back.record))
        assertEquals("کلون ۱ \"q\"", rec["label"])
        assertEquals("خط\nدوم", rec["note"])
        assertEquals("{\"secure\":true}", rec["optionsJson"])
        assertEquals("کار", com.milad.micloner.stub.Json.obj(com.milad.micloner.stub.Json.parse(back.group!!))["name"])
        assertNull(CloneManifest.fromJson("{}"))
        assertNull(CloneManifest.fromJson("not json"))
        // unknown keys from a newer Mi Cloner are ignored
        val newer = m.toJson().dropLast(1) + ",\"future\":{\"x\":1}}"
        assertEquals("id-1", CloneManifest.fromJson(newer)!!.cloneId)
    }

    @Test
    fun legacyDetection() {
        val work = File("build/test-legacy").apply { deleteRecursively(); mkdirs() }
        // 1.0–1.1 style: shared key, no stub, no marker → the certificate alone identifies it
        val shared = SigningKeyStore(File(work, "s.p12"), "pw".toCharArray()).loadOrCreate()
        val plain = clone(File(work, "a").apply { mkdirs() }, shared, "com.example.hello.clone1", marker = false, stub = false)
        val s1 = signals(plain, shared.certificate)
        val v1 = LegacyClones.classify(s1)
        assertEquals(LegacyClones.Strength.STRONG, v1.strength)
        assertEquals(listOf("cert"), v1.reasons)
        // 1.2–1.3.1 style: stub injected
        val stubbed = clone(File(work, "b").apply { mkdirs() }, shared, "com.example.hello.clone2", marker = false, stub = true)
        val v2 = LegacyClones.classify(signals(stubbed, shared.certificate))
        assertTrue(v2.reasons.containsAll(listOf("cert", "factory", "meta", "provider", "stub.properties")))
        // a foreign cert but our stub → still strong; a fingerprint from the vault → strong
        val foreign = signals(stubbed, null).copy(certSubject = "CN=Android Debug,O=Android,C=US", certIssuer = "CN=Android Debug,O=Android,C=US")
        assertEquals(LegacyClones.Strength.STRONG, LegacyClones.classify(foreign).strength)
        val other = LegacyClones.Signals("org.other.app", certSubject = "CN=x", certIssuer = "CN=x", certSha256 = "11".repeat(32))
        assertEquals(LegacyClones.Strength.NONE, LegacyClones.classify(other).strength)
        assertEquals(LegacyClones.Strength.STRONG, LegacyClones.classify(other, setOf("11".repeat(32))).strength)
        // the original app (debug-signed sample) is not a clone; ".cloneN" alone is only weak
        val orig = signals(sample, null).copy(certSubject = "CN=Android Debug,O=Android,C=US", certIssuer = "CN=Android Debug,O=Android,C=US")
        assertEquals(LegacyClones.Strength.NONE, LegacyClones.classify(orig).strength)
        assertEquals(LegacyClones.Strength.WEAK, LegacyClones.classify(LegacyClones.Signals("a.b.clone3")).strength)
        // Mi Cloner itself is never a clone; spoofed O= with another CN is not enough
        assertEquals(LegacyClones.Strength.NONE, LegacyClones.classify(s1.copy(packageName = "com.milad.micloner")).strength)
        assertFalse(LegacyClones.isMiClonerCert("CN=Evil,O=Mi Cloner", "CN=Evil,O=Mi Cloner"))
        assertFalse(LegacyClones.isMiClonerCert("CN=Mi Cloner Clone,O=Mi Cloner", "CN=Some CA"))
        // fixed keys (1.3.2) keep the same subject shape → also recognised
        val d = FixedKeys.forPackage("a.b.c").certificate
        assertTrue(LegacyClones.isMiClonerCert(d.subjectX500Principal.name, d.issuerX500Principal.name))
    }

    @Test
    fun guessOriginalPackage() {
        assertEquals("org.telegram.messenger" to 2, LegacyClones.guessSource("org.telegram.messenger.clone2", emptyList()))
        val installed = listOf("org.telegram.messenger", "org.telegram.plus", "com.whatsapp")
        assertEquals("org.telegram.messenger" to 0, LegacyClones.guessSource("org.telegram.messengeq", installed))
        assertEquals("org.telegram.plus" to 0, LegacyClones.guessSource("org.telegram.pluu", installed, listOf("org.telegram.plus.App")))
        // original uninstalled: manifest class names still carry the original package
        assertEquals("org.telegram.messenger" to 0, LegacyClones.guessSource("org.telegram.messengeq", emptyList(), listOf("org.telegram.messenger.ApplicationLoader")))
        assertEquals(null to 0, LegacyClones.guessSource("x.y.zz", emptyList()))
    }

    @Test
    fun fixedKeysAreDeterministicAndPerPackage() {
        val t0 = System.currentTimeMillis()
        val a = FixedKeys.fromSeed(Hkdf.derive("x".toByteArray(), null, "t")) // uncached path
        val b = FixedKeys.fromSeed(Hkdf.derive("x".toByteArray(), null, "t"))
        println("fixed EC P-256 key + cert in ${System.currentTimeMillis() - t0} ms (2x)")
        assertTrue(a.certificate.encoded.contentEquals(b.certificate.encoded))
        assertEquals(a.privateKey, b.privateKey)
        val k1 = FixedKeys.forPackage("com.example.hello.clone1")
        assertNotEquals(k1.sha256, FixedKeys.forPackage("com.example.hello.clone2").sha256)
        assertNotEquals(k1.sha256, FixedKeys.shared().sha256)
        assertEquals("EC", k1.privateKey.algorithm)
        k1.certificate.verify(k1.certificate.publicKey)
        k1.certificate.checkValidity()
        assertTrue(LegacyClones.isMiClonerCert(k1.certificate.subjectX500Principal.name, k1.certificate.issuerX500Principal.name))
        // JCA agrees the private key matches the certificate: sign with it, verify with the cert
        val sig = java.security.Signature.getInstance("SHA256withECDSA").run { initSign(k1.privateKey); update(byteArrayOf(1, 2)); sign() }
        assertTrue(java.security.Signature.getInstance("SHA256withECDSA").run { initVerify(k1.certificate); update(byteArrayOf(1, 2)); verify(sig) })
        // PKCS#12 round trip (old backups / tools)
        val p12 = java.io.ByteArrayOutputStream().also { SigningKeyStore.save(k1, it, "x".toCharArray()) }.toByteArray()
        assertEquals(k1.sha256, SigningKeyStore.read(p12.inputStream(), "x".toCharArray()).sha256)
        // golden value: the derivation must never change between Mi Cloner versions (else clones can't be updated)
        assertEquals(FixedKeys.GOLDEN_HELLO_CLONE1, FixedKeys.sha256Hex(k1.certificate.encoded).take(16))
        assertTrue(FixedKeys.selfTest())
    }

    /** Two fresh JVMs (nothing shared, nothing stored) derive byte-identical certificates. */
    @Test
    fun fixedKeysMatchAcrossFreshProcesses() {
        fun run(vararg pkgs: String): List<String> {
            val java = File(System.getProperty("java.home"), "bin/java").path
            val p = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), FixedKeyPrinter::class.java.name, *pkgs)
                .redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            assertEquals("child failed: $out", 0, p.waitFor())
            return out.lines().filter { it.matches(Regex("[0-9a-f]{64}")) }
        }
        val first = run("com.example.hello.clone1", "org.telegram.messengeq", "shared")
        val second = run("com.example.hello.clone1", "org.telegram.messengeq", "shared")
        assertEquals(3, first.size)
        assertEquals(first, second)
        assertEquals(3, first.toSet().size) // different package → different key
        assertEquals(FixedKeys.sha256Hex(FixedKeys.forPackage("com.example.hello.clone1").certificate.encoded), first[0])
        assertEquals(FixedKeys.sha256Hex(FixedKeys.shared().certificate.encoded), first[2])
    }

    /** An APK signed with a fixed key verifies, and re-signing a rebuild gives the same signer (= Android accepts the update). */
    @Test
    fun fixedKeyApkSignsAndUpdatesMatch() {
        val work = File("build/test-fixed-sign").apply { deleteRecursively(); mkdirs() }
        val pkg = "com.example.hello.clone8"
        val one = clone(File(work, "1").apply { mkdirs() }, FixedKeys.forPackage(pkg), pkg, marker = true, stub = false)
        val two = clone(File(work, "2").apply { mkdirs() }, FixedKeys.fromSeed(Hkdf.derive("other".toByteArray(), null, "z")), pkg, marker = true, stub = false)
        val v1 = ApkVerifier.Builder(one).build().verify()
        assertTrue("apksig: ${v1.errors}", v1.isVerified && v1.isVerifiedUsingV2Scheme && v1.isVerifiedUsingV3Scheme)
        assertNotEquals(v1.signerCertificates.first(), ApkVerifier.Builder(two).build().verify().signerCertificates.first())
        // signingKeyFor: the engine signs with the key of the FINAL package name
        val three = runBlocking {
            CloneEngine(FixedKeys.shared()).clone(CloneRequest(listOf(sample), pkg, signingKeyFor = { FixedKeys.forPackage(it) }), File(work, "3")).toList()
                .filterIsInstance<CloneEvent.Finished>().single().result.apks.first()
        }
        assertEquals(v1.signerCertificates.first(), ApkVerifier.Builder(three).build().verify().signerCertificates.first())
    }

    @Test
    fun mergePlan() {
        val records = listOf(
            CloneRecovery.Known("a.clone1", "id-a", 100),       // installed, clone.json newer → REFRESH
            CloneRecovery.Known("b.clone1", "id-b", 900),       // installed, record newer → KEEP
            CloneRecovery.Known("c.clone1", null, 500),         // record from ≤1.3.1 → ADOPT
            CloneRecovery.Known("d.clone1", "id-d", 100),       // legacy clone with a record → KEEP
            CloneRecovery.Known("gone.clone1", "id-g", 100),    // not installed → NOT_INSTALLED
            CloneRecovery.Known("x.clone1", "id-old", 100),     // same package rebuilt elsewhere, newer → REFRESH (id changes)
        )
        val strong = LegacyClones.Verdict(LegacyClones.Strength.STRONG, listOf("cert"))
        val found = listOf(
            CloneRecovery.Marked("a.clone1", manifestFor("a.clone1", "id-a", updated = 200)),
            CloneRecovery.Marked("b.clone1", manifestFor("b.clone1", "id-b", updated = 200)),
            CloneRecovery.Marked("c.clone1", manifestFor("c.clone1", "id-c", updated = 200)),
            CloneRecovery.Legacy("d.clone1", strong, "d", 1, "D"),
            CloneRecovery.Marked("new.clone1", manifestFor("new.clone1", "id-n")),      // no record → CREATE
            CloneRecovery.Legacy("old.clone2", strong, "old", 2, "Old"),                // no record → CREATE_LEGACY
            CloneRecovery.Legacy("weak.clone1", LegacyClones.Verdict(LegacyClones.Strength.WEAK, listOf("name")), "weak", 1, "W"), // ignored
            CloneRecovery.Marked("x.clone1", manifestFor("x.clone1", "id-new", updated = 300)),
            CloneRecovery.Legacy("new.clone1", strong, "new", 1, "dup"),               // marked wins over legacy
        )
        val plan = CloneRecovery.plan(records, found, installed = setOf("a.clone1", "b.clone1", "c.clone1", "d.clone1", "new.clone1", "old.clone2", "x.clone1"))
        val byPkg = plan.associate { it.pkg to it.kind }
        assertEquals(CloneRecovery.Kind.REFRESH, byPkg["a.clone1"])
        assertEquals(CloneRecovery.Kind.KEEP, byPkg["b.clone1"])
        assertEquals(CloneRecovery.Kind.ADOPT, byPkg["c.clone1"]) // record (500) newer than clone.json (200), no id yet
        assertEquals(CloneRecovery.Kind.KEEP, byPkg["d.clone1"])
        assertEquals(CloneRecovery.Kind.CREATE, byPkg["new.clone1"])
        assertEquals(CloneRecovery.Kind.CREATE_LEGACY, byPkg["old.clone2"])
        assertNull(byPkg["weak.clone1"])
        assertEquals(CloneRecovery.Kind.NOT_INSTALLED, byPkg["gone.clone1"])
        assertEquals(CloneRecovery.Kind.REFRESH, byPkg["x.clone1"])
        assertTrue(plan.first { it.pkg == "x.clone1" }.note.contains("id-old"))
        assertEquals(plan.size, plan.map { it.pkg }.toSet().size)
    }

    @Test
    fun adoptKeepsOlderRecordWithoutId() {
        val plan = CloneRecovery.plan(listOf(CloneRecovery.Known("c.clone1", null, 500)),
            listOf(CloneRecovery.Marked("c.clone1", manifestFor("c.clone1", "id-c", updated = 200))), setOf("c.clone1"))
        assertEquals(CloneRecovery.Kind.ADOPT, plan.single().kind)
        val plan2 = CloneRecovery.plan(listOf(CloneRecovery.Known("c.clone1", null, 100)),
            listOf(CloneRecovery.Marked("c.clone1", manifestFor("c.clone1", "id-c", updated = 200))), setOf("c.clone1"))
        assertEquals(CloneRecovery.Kind.REFRESH, plan2.single().kind)
        // empty database (clear data): everything installed comes back, nothing is "not installed"
        val plan3 = CloneRecovery.plan(emptyList(), listOf(
            CloneRecovery.Marked("p.clone1", manifestFor("p.clone1", "1")), CloneRecovery.Marked("q.clone1", manifestFor("q.clone1", "2")),
            CloneRecovery.Marked("r.clone1", manifestFor("r.clone1", "3"))), setOf("p.clone1", "q.clone1", "r.clone1"))
        assertEquals(List(3) { CloneRecovery.Kind.CREATE }, plan3.map { it.kind })
    }

    @Test
    fun hyperOsNoiseIsNotCountedAsMiClonerErrors() {
        val log = """
12-06 14:12:18.867  9781  9816 E Process : debug Manslaughter problem ,currentThreadPid:9781 ,currentThreadCmdLineName:com.milad.micloner ,killPid:14025 ,killProcessTgid:-1
12-06 14:12:18.867  9781  9816 E Process : java.lang.Exception
12-06 14:12:18.867  9781  9816 E Process : 	at android.os.ProcessImpl.checkProcessInfo(ProcessImpl.java:34)
12-06 14:12:18.867  9781  9816 E Process : 	at android.os.Process.killProcess(Process.java:1394)
12-06 14:12:18.867  9781  9816 I Process : Caused by: android.system.ErrnoException: open failed: ENOENT (No such file or directory)
12-06 14:12:19.001  9781  9790 E OpenGLRenderer: Unable to match the desired swap behavior.
12-06 14:12:19.002  9781  9790 E LB      : fail to open node: No such file or directory
12-06 14:12:19.003  9781  9781 E BinderMonitor: err open binder_delay errno=2
12-06 14:12:19.004  9781  9781 E FileUtils: err write to mi_exception_log
12-06 14:12:19.005  9781  9781 W Process : Unable to open /proc/14025/cmdline
12-06 14:12:20.000  9781  9800 E MiCloner: real failure: clone build crashed
12-06 14:12:20.000  9781  9800 E MiCloner: 	at com.milad.micloner.X.y(X.kt:1)
""".trimIndent()
        val r = LogTriage.filter(log)
        assertEquals("only Mi Cloner's own error lines count", 2, r.errors)
        assertTrue(r.text.contains("real failure"))
        assertFalse(r.text.contains("Manslaughter"))
        assertFalse(r.text.contains("swap behavior"))
    }

    @Test
    fun realReportHasNoMiClonerErrors() {
        val f = File(System.getProperty("reportTxt") ?: "")
        if (!f.isFile) { println("report not found, skipped"); return }
        val raw = f.readText().lines().map { it.removePrefix("‼ ") }.filter { Regex("""^\d\d-\d\d """).containsMatchIn(it) }.joinToString("\n")
        val r = LogTriage.filter(raw)
        println("real report: errors=${r.errors} noise=${r.noiseHidden}")
        r.text.lines().filter { it.startsWith("‼") }.take(10).forEach(::println)
        assertEquals(0, r.errors)
    }

    companion object {
        const val UNUSED = 0
    }
}

class CrashClassifierTest {
    @Test
    fun hints() {
        fun h(s: String) = CrashClassifier.classify(s).hint
        assertEquals(CrashClassifier.Hint.AUTHORITY, h("java.lang.IllegalArgumentException: Couldn't find meta-data for provider with authority org.telegram.messenger.provider"))
        assertEquals(CrashClassifier.Hint.NATIVE_LIBS, h("java.lang.UnsatisfiedLinkError: dlopen failed: library \"libtmessages.so\" not found"))
        assertEquals(CrashClassifier.Hint.MISSING_SPLIT, h("java.lang.ClassNotFoundException: Didn't find class \"x.Y\""))
        assertEquals(CrashClassifier.Hint.MISSING_SPLIT, h("android.content.res.Resources\$NotFoundException: Resource ID #0x7f0800aa"))
        assertEquals(CrashClassifier.Hint.SIGNATURE, h("java.lang.SecurityException: App signature mismatch, possible tampering"))
        assertEquals(CrashClassifier.Hint.PERMISSION_REMOVED, h("java.lang.SecurityException: Permission Denial: requires android.permission.CAMERA"))
        assertEquals(CrashClassifier.Hint.NONE, h(""))
        assertEquals(CrashClassifier.Hint.NONE, h("java.lang.NullPointerException: boom"))
        val log = "12-06 14:12:18.867  100  100 E AndroidRuntime: FATAL\n12-06 14:12:18.867  200  200 E Other: x\n12-06 14:12:18.867  300  300 I ActivityManager: Start proc a.b.clone1"
        val f = CrashClassifier.filterLog(log, "a.b.clone1", listOf(100))
        assertTrue(f.contains("FATAL") && f.contains("Start proc") && !f.contains("Other"))
    }
}

/** Child-process entry point for [RecoveryTest.fixedKeysMatchAcrossFreshProcesses]. */
object FixedKeyPrinter {
    @JvmStatic fun main(args: Array<String>) {
        for (a in args) println(FixedKeys.sha256Hex((if (a == "shared") FixedKeys.shared() else FixedKeys.forPackage(a)).certificate.encoded))
    }
}
