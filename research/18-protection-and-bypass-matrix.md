# 18 — Android app-protection methods and how each is defeated

A complete reference for the clone engine: every client-side hardening an app can carry, how to spot it, how to
remove or bypass it (static patch + runtime), the tools, and the honest limits. Feeds the engine's
`bypassSignature` / `bypassRoot` / `removePairip` passes (SigKill, RootDetectionNeuter, NativeSignatureBypass,
PairipLicenseNeuter, PairipRemoval, SplitMerger) and marks what is out of reach for a repackaging cloner
(integrity-keyed code decryption, VMP/code-virtualization, server-side attestation).

# Android Signature Verification & Anti-Tamper / Integrity Protections — and How to Defeat Each

> **Scope & authorization.** This is a reverse-engineering reference for *authorized* work only: apps you build, apps you are contracted to assess, or deliberately vulnerable lab targets. Defeating an integrity check on software you have no permission to test is unauthorized access in most jurisdictions, however trivial the check. Everything below is documented openly in OWASP MASTG, the Android Open Source Project, and public RE write-ups.

---

## 0. The one mental model that governs everything here

A tamper/signature check is **a tamper-evident seal that the sealed object inspects itself**, on hardware the adversary owns. It can make modification *noticeable*; it cannot make it *impossible*. The inspector runs inside the thing being inspected.

That gives the attacker **five universal attack points** on *any* client-side check (OWASP MASTG; android-security-handbook ch.38):

1. **Don't trigger it** — instrument at runtime (Frida/LSPosed) instead of repackaging; the file on disk stays byte-identical and signed correctly.
2. **Lie about the input** — hook the API that reads the cert / file (`getPackageInfo`, `openat`, `MessageDigest`).
3. **Lie about the comparison** — hook/patch the compare (`Arrays.equals`, `MessageDigest.isEqual`, `String.equals`).
4. **Invert the verdict** — patch the branch that consumes the boolean.
5. **Neuter the consequence** — patch the `System.exit`/`finish()`/dialog that runs on failure.

The only class of check that escapes all five is **server-side attestation with a server-chosen nonce** (§7), because the decision is not made on the attacker's device. Everything else is a question of *cost*, not possibility.

The two threat models to keep separate throughout:

| | **T-A Repackaging** | **T-B Runtime instrumentation** |
|---|---|---|
| Attacker does | decompile → edit smali/resources → rebuild → **re-sign with own key** | leave APK alone; inject Frida / LSPosed / debugger into the running process |
| On disk | different bytes, **different certificate** | **nothing changes** — byte-identical, correctly signed |
| At runtime | cert no longer matches developer baseline | foreign libs mapped, hooks installed, tracer attached |
| Beaten by | static patch of checks, or runtime cert spoof | can't be caught by any signature/file-hash check; needs anti-hook/anti-debug |

A signature check detects T-A and is **blind to T-B**. A file hash of the APK is also blind to T-B. This is why "self-signature check" and "anti-Frida" are completely different problems.

---

## 1. APK Signing Schemes (v1 / v2 / v3 / v3.1 / v3.2 / v4)

### 1.1 How each works

| Scheme | Since | API | Lives in | What it covers / adds |
|---|---|---|---|---|
| **v1** (JAR signing) | Android 1.0 | 1 | `META-INF/MANIFEST.MF`, `*.SF`, `*.RSA`/`*.DSA`/`*.EC` | Per-file hashes. **Does NOT cover ZIP metadata or unlisted entries.** |
| **v2** | Android 7.0 | 24 | APK Signing Block, ID `0x7109871a` | Signs the **whole file** as a blob — any byte change invalidates it. Faster verify. |
| **v3** | Android 9 | 28 | APK Signing Block, ID `0xf05368c0` | v2 + **proof-of-rotation lineage** (key rotation) + min/max SDK targeting. |
| **v3.1** | Android 13 | 33 | APK Signing Block, ID `0x1b93ad61` | Rotation that **targets later SDKs only**; pre-13 devices ignore the v3.1 block and use the v3 signer. |
| **v3.2** | Android 17 | 37 | APK Signing Block | Hybrid classical + post-quantum (ML-DSA) signature. |
| **v4** | Android 11 | 30 | separate `<apk>.apk.idsig` file | fs-verity Merkle hash tree for **incremental installs**. **Requires a complementary v2 or v3 signature**; alone it provides no security. |

**APK Signing Block format** (AOSP, between ZIP contents and Central Directory): `uint64 size | sequence of (uint64 len, uint32 ID, value) | uint64 size | magic "APK Sig Block 42"`. Parser finds EOCD → Central Directory start → the magic. **ID-value pairs with unknown IDs are ignored** — this is the hook for payload-smuggling (see Janus / §1.3).

**v2/v3 signed-data structure** (per signer): length-prefixed `signed data` {sequence of (sigAlgID, digest); X.509 cert chain; additional attributes} + signatures + public key. Content digest algorithms: `CHUNKED_SHA256` (ID 1), `CHUNKED_SHA512` (2), `VERITY_CHUNKED_SHA256` (3, Merkle tree). Verification: pick strongest algo, verify signature over signed-data, verify digest list matches (anti-stripping), recompute APK digest, compare.

### 1.2 Key rotation (v3) — the thing that breaks naive checks

v3 proof-of-rotation = a lineage where each old key signs an endorsement of the next. `getSigningCertificateHistory()` returns it **oldest-first, current-last**. This is real in the wild: on a stock device, `com.android.vending` (Play Store), `com.google.android.gms`, `com.google.android.gsf` have all rotated. An app that pins **one** cert fingerprint breaks when the key rotates. Correct pattern: accept **any** cert in the lineage, or use the platform's lineage-aware `hasSigningCertificate()`.

### 1.3 Weaknesses to exploit per scheme

- **v1-only (or v1+v2 where device honors v1): Janus — CVE-2017-13156.** v1 doesn't cover ZIP structure; you can prepend a malicious DEX to the APK (DEX+ZIP polyglot) and the v1 signature still validates on pre-Android-7 verification paths. MASTG-TEST-0224 flags v1 as insecure for exactly this.
- **Unknown-ID smuggling.** Arbitrary ID-value pairs in the signing block are not digested; a payload hidden under an arbitrary ID verifies fine (confirmed by "Exploiting the Failures of Android App Integrity Verification", 2025).
- **v2+ is robust against byte edits** — it forces re-sign (T-A), which is exactly what runtime self-checks then detect. So against v2/v3 you move to **patch the checks** or **runtime spoof**, not "edit and keep the signature".

### 1.4 Identify in an APK
```
apksigner verify --verbose example.apk        # which schemes verified
apksigner verify --print-certs --verbose a.apk # signer DN + SHA-256 digest
unzip -l app.apk | grep META-INF              # *.RSA/*.SF ⇒ v1 present
androguard sign app.apk                       # cert fingerprints without apksigner
```
Build-tools `apksig/ApkSigningBlockUtils.java` has the block IDs if you parse manually.

---

## 2. How apps read their OWN certificate (Java/Kotlin layer)

### 2.1 The APIs

```java
// Modern, API 28+:
PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES); // 0x08000000
SigningInfo si = pi.signingInfo;
Signature[] sigs = si.hasMultipleSigners()
        ? si.getApkContentsSigners()          // signed by N keys at once
        : si.getSigningCertificateHistory();  // one signer, maybe rotated (oldest..current)

// Legacy, API <28 (deprecated at 28):
PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES); // 0x40
Signature[] sigs = pi.signatures;  // on rotated apps returns ONLY the original signer
```

Key facts:
- `android.content.pm.Signature` is **NOT a signature** — it wraps the **DER of the X.509 cert**. `Signature.toByteArray()` = those DER bytes.
- `sha256Hex(sig.toByteArray())` == `apksigner ... --print-certs` SHA-256 digest == `keytool -list` SHA256. Three tools, one number — lets devs compute the baseline at build time.
- `Signature.hashCode()` is only a **32-bit** hash (printed by `dumpsys package` as `signatures:[b448b773]`); some apps compare against it. Nobody attacks it by collision — they patch the branch.
- **Common dev bug:** hardcoding `sigs[0]`. On a rotated single-signer app, index 0 is the **oldest** cert, not the current one.
- `hasSigningCertificate(pkg, certBytes, CERT_INPUT_SHA256 | CERT_INPUT_RAW_X509)` — platform does a lineage-aware compare directly (best for checking a **peer** package, e.g. "was I installed by the real Play Store").
- `getInstallerPackageName()` / API 30+ `getInstallSourceInfo()` — installer check (§5).

Then typically: `MessageDigest.getInstance("SHA-256"|"SHA-1"|"MD5")` → `.digest(der)` → `Arrays.equals(digest, BASELINE)`.

### 2.2 Identify it in an APK
The single best search term: **`134217728`** (= `0x08000000` = `GET_SIGNING_CERTIFICATES`; jadx prints it decimal). Also `64`/`0x40`, and the platform names that **survive R8 obfuscation**: `SigningInfo`, `getApkContentsSigners`, `getSigningCertificateHistory`, `toByteArray`, `MessageDigest.getInstance`, `Arrays.equals(...)` against a `static final byte[]` (= the baseline — click through to get the expected value).
```
jadx -d out target.apk
grep -rn "134217728\|GET_SIGNING_CERTIFICATES\|getApkContentsSigners\|hasSigningCertificate" out/sources/
```
In smali the check is unmistakable: `const v2, 0x8000000` → `getPackageInfo` → `signingInfo` → `getApkContentsSigners` → `toByteArray` → `MessageDigest->digest` → `sget-object ...->a:[B` (baseline) → `Arrays->equals`.

### 2.3 Remove / bypass STATICALLY (smali/dex patch)
Replace the whole check method body:
```smali
.method public static a(Landroid/content/Context;)Z
    .locals 1
    const/4 v0, 0x1
    return v0
.end method
```
Three lines. **But:** patching smali forces re-sign → new cert → which is exactly what the check detects. So you must patch **every** signature check (the "patch both or neither" rule) *and* handle any file-hash/DEX checks your edit tripped. Alternatively patch the consumer branch (`if-eqz`→`if-nez` / `goto`) or the consequence (`System.exit`, `finish`).

### 2.4 Bypass at RUNTIME (Frida — no re-sign, defeats the re-sign trap entirely)
Three approaches, usually stacked:

**A. Return original DER at the source** — hook `Signature.toByteArray()` to always return the original bytes (also covers `hashCode`/`toCharsString`/reflected `mSignature` since the object itself is consistent):
```js
Java.perform(function () {
  var Sig = Java.use('android.content.pm.Signature');
  var orig = /* original DER as byte[] or build via Sig.$new(hexString) */;
  Sig.toByteArray.implementation = function () { return orig; };
});
```

**B. Replace the whole `Signature` object in `getPackageInfo`** — hook `ApplicationPackageManager.getPackageInfo(String,int)`; rebuild `pi.signatures` / `pi.signingInfo` with a `Signature` `$new`'d from the **original** cert hex. **Must cover `signingInfo`** (the `GET_SIGNING_CERTIFICATES` path), not only the legacy `signatures` array, or "hook installed but no effect" on Android 9+. In Frida assign via `.value`: `pi.signatures.value = arr`.

**C. Patch the return value of the app's own check** — hook the decompiled check method to `return true` / return the expected hash string. Simplest when you've located it (e.g. force `Intrinsics.areEqual(...)` result).

**Reflection/Proxy spoof (what PGSharp ships, works rooted or not):** `proxifySignatureCheck` replaces `ActivityThread.sPackageManager` and `ApplicationPackageManager.mPM` with a `java.lang.reflect.Proxy` whose `InvocationHandler` intercepts `getPackageInfo`, calls through, then overwrites `fakePkgInfo.signatures[0] = new Signature(ORIGINAL)` / patches `signingInfo` for both `GET_SIGNATURES` and `GET_SIGNING_CERTIFICATES`. This is a pure-Java, in-app hook requiring no framework.

**Tooling anchors to confirm which check fired:** hook `ApplicationPackageManager.getPackageInfo` (log flags), `MessageDigest.digest` (filter cert-sized 300–4096-byte inputs), and `System.exit` (print stack to find the check without static analysis).

### 2.5 Bypass with Xposed / LSPosed / LSPatch (persistent, no manual Frida)
- **CorePatch** (`github.com/LSPosed/CorePatch`) — LSPosed module (Android 9–15). Patches the *package manager service* itself: hooks `SigningDetails.checkCapability()`→true, `StrictJarVerifier.verifyMessageDigest()/verify()`, `MessageDigest.isEqual()`, `InstallPackageHelper.doesSignatureMatchForPermissions()`, `ScanPackageUtils.assertMinSignatureSchemeIsValid()`. Lets you install/run APKs with a **different signature** than the original. v4.8+ cracks V3 signature auth on A13+. (Preserves capability checks PERMISSION/AUTH to avoid privilege escalation.) This disables install-time checks, not necessarily an app's own in-process check.
- **LSPatch SigBypass** (`github.com/LSPosed/LSPatch`, class `loader/SigBypass.java`) — rootless: injects dex+so into the target APK; stores the **original** signature in the patch config and feeds it back at runtime. Levels:
  - `0` DISABLE
  - `1` PM — hooks `PackageManager`/`PackageInfo` creation
  - `2` PM+OPENAT — adds a native `libc` `openat` redirect (catches native/`getPackageArchiveInfo` reads of the APK)
  - `3` (JingMatrix fork v1.2) — also redirects inline `svc`/`getPackageArchiveInfo` to the original signer; rewrites 4 bytes of the app's own code, so a self-checksumming packer can notice it ⇒ opt-in, arm64-only.
- **MT Manager "remove signature verification"** — replaces `PackageInfo.CREATOR` so the Parcel-deserialized `PackageInfo` already carries the spoofed signature; defeats naive `getPackageInfo` system-API checks.

### 2.6 Tools
`frida` / `frida-server`, `objection` (`android hooking watch class_method ...ApplicationPackageManager.getPackageInfo --dump-args`), `jadx`, `apktool`, `apksigner`, `androguard`, LSPosed/CorePatch/LSPatch.

### 2.7 Limits
All §2 methods lose to: (a) checks whose **result feeds decryption** (§6), (b) checks done **natively without calling PackageManager** (§3), (c) **server-side attestation** (§7). Also: an app that reads `toByteArray()` **once at early startup and caches** the bytes will not fire your later-attached hook — spawn with `frida -U -f pkg` instead of attaching.

---

## 3. Native signature reads (JNI)

Done to raise cost: the attacker must patch native code, not write six lines of Frida.

**Path 1 — Native calls Java API via JNI reflection.** `libcheck.so` does `FindClass`/`GetMethodID` → `getPackageManager` → `getPackageInfo` → `signatures[0]` → `toByteArray`, then hashes/compares in C. **Still goes through Java `PackageManager`**, so the §2.4 Java hooks on `getPackageInfo`/`toByteArray` **still work** — only the *comparison* moved native.

**Path 2 — Native parses the APK directly (the strong form).** No call into `PackageManager` at all:
- Get APK path from `/proc/self/cmdline`→packagename, or `/proc/self/maps` (the `base.apk` mapping), or JNI `getApplicationInfo().sourceDir`.
- `open`/`pread` the file, parse ZIP (EOCD → Central Directory → APK Signing Block), read the cert chunk, hash it, compare to a baseline embedded/encrypted in the `.so`.
- **v1 variant:** `zip_open` the APK, extract `META-INF/CERT.RSA` (a PKCS#7 blob), hash it (or parse PKCS#7 → X.509 → public key) and compare to a hardcoded `APK_SIGNER_HASH`. Reference implementations: `github.com/darvincisec/DetectTamper` (`native-lib.c`, libzip + mbedtls), `github.com/DimaKoz/stunning-signature`. **Caveat:** parsing `META-INF/*.RSA` only corresponds to **v1**; on a v2/v3-only APK `signatures[0].toByteArray()` is not the full `CERT.RSA`.

**Identify:** in Ghidra/IDA on `lib*.so` — imported `ptrace`; `JNI_OnLoad` calling several statics; functions in `.init_array` (run inside `dlopen`, *before* `JNI_OnLoad`); `zip_open`/`zip_fopen` with `"META-INF/CERT.RSA"`; `open("/proc/self/maps")` + `strstr`; a loop over page-aligned ranges accumulating a hash; `dladdr(&local_fn,...)` (library locating its own file). JNI symbols survive obfuscation (`Java_com_...` resolved by name) ⇒ **best hook anchor in an obfuscated app**.

**Bypass:**
- *Path 1:* Java hooks from §2.4 (hook `getPackageInfo`/`toByteArray`).
- *Path 2 static:* patch the `.so` — NOP the compare, force the function to `return 1`/original hash, or patch the embedded baseline. Re-sign + repack, then handle the signature check too.
- *Path 2 runtime:* `Interceptor.replace`/`attach` the JNI export (anchor by `Java_...` name) to return success; or hook `libc` `openat`/`pread`/`fopen` to **redirect** reads of the live APK to a pristine copy (LSPatch level-2 openat trick; MASTG "return a handle to the original file"); or hook the native hash/compare (`memcmp`, `mbedtls_*`).

**Limits:** `return 1` patch can be defeated by the defender **inlining** the check (the patched copy is called by nobody — see 18-ARM note). Hashing **mapped pages** (not the file) also catches your inline hooks. And a native check whose output is an AES key (§6) can't be `return true`'d.

---

## 4. Anti-tamper: file/DEX/resource integrity checks

### 4.1 APK/DEX self-hashing
```java
String apk = ctx.getApplicationInfo().sourceDir;   // or getPackageCodePath()
ZipEntry e = new ZipFile(apk).getEntry("classes.dex");
long crc = e.getCrc(); long size = e.getSize();     // CRC from ZIP central directory
```
Variants: CRC32 of `classes.dex`, SHA of `classes.dex`/an asset/the whole file, `resources.arsc` hash, `AndroidManifest.xml` hash, DEX string-pool / offset / method-count self-checks.

**What it proves — measured fact:** on a **v2+** APK against a repackager, **nothing the signature check didn't already say.** A re-sign that changes no classes leaves `classes.dex` CRC **identical** (measured `5e504f9e` in both clean and repacked). It *is* additive when:
- **v1-only APK** — v1 doesn't cover ZIP metadata/unlisted entries, so a content hash catches zip-level edits the v1 sig misses.
- **Dynamically loaded code** — secondary DEX / downloaded plugin / JAR from storage is **never covered by the APK signature**. Hashing *that* is the highest-value version and almost nobody does it.
- **Assets carrying policy** (pinning set, rules file) — distinct loggable alarm.
- You want a second differently-shaped alarm (defence in depth).

**The bootstrap problem:** you can't compile a file's own digest into that file. Baseline must live where the digest doesn't cover it — (a) a native `.so`, (b) an asset written **after** dexing (`assets/integrity.bin`), or (c) the server. All three except the server are on the attacker's device.

### 4.2 Installer-package-name check
```java
String inst = pm.getInstallerPackageName(pkg);                 // deprecated at 30
InstallSourceInfo isi = pm.getInstallSourceInfo(pkg);          // API 30+
isi.getInstallingPackageName(); // who wrote it  (e.g. "com.android.vending")
```
Proves only "a string in `packages.xml` says X". Defeated in seconds: `pm install -i com.android.vending app.apk`. Sideload returns **null** — which must be treated as UNKNOWN, not tampered (a debug build is not an attack). Anti-fraud telemetry, not a security control.

### 4.3 Identify
`ZipFile`/`getCrc`/`getEntry("classes.dex")`, `getPackageCodePath`, `sourceDir`, `CRC32`, `MessageDigest` over a file stream, `getInstallerPackageName`/`getInstallSourceInfo`, string `"classes.dex"`, `"META-INF/"`. Static sample: androidcracking.blogspot "Anti-tampering with CRC check" (cited by MASTG-KNOW-0029).

### 4.4 Bypass
- **Static:** patch the check to return the expected CRC/hash, or NOP the branch. If you keep the original classes and only edit resources on a v1 app, recompute and rewrite the baseline.
- **Preserve the value:** the arxiv "You shall not repackage!" attack — add `cla.dex` with the **original** `classes.dex` content, then patch the hardcoded path (in smali or the `.so`) to point the real logic at your modified dex while the **check still hashes the original**. Check passes despite modification.
- **Runtime (MASTG-TEST-0047 bypass menu):**
  1. NOP the check bytecode/native code.
  2. Frida/Xposed hook file-system APIs (Java + native) to return a handle to the **original** file instead of the modified one (hook `openat`/`ZipFile`/`FileInputStream`).
  3. Kernel module to intercept file syscalls and hand back the unmodified file descriptor.
- **Installer check:** hook `getInstallerPackageName`/`getInstallSourceInfo` to return `"com.android.vending"`, or just install with `-i`.

**Limits:** doesn't touch T-B runtime hooking (file unmodified); a check that hashes **mapped memory** instead of the file catches inline hooks; and see §6.

---

## 5. Anti-debug / anti-instrumentation (adjacent, often bundled with signature checks)

| Check | Mechanism | Catches | Bypass / cost |
|---|---|---|---|
| `FLAG_DEBUGGABLE` on self | `ApplicationInfo.flags & 0x2` | manifest set debuggable (a repackaging tell) | patch one boolean (seconds) |
| `Debug.isDebuggerConnected()` | asks ART | **JDWP** debuggers | hook → false |
| `TracerPid` in `/proc/self/status` | parse line | ptrace attach **right now** (gdb/lldb/strace/frida ptrace-inject). **Measured: does NOT catch JDWP** | hook `libc openat`/`read`; patch parse; one `libc.so!openat` hook covers Java+native |
| `ptrace(PTRACE_TRACEME)` | takes the single tracer slot | *denies* later attach; detects only on 2nd call | spawn under Frida (`-f`) so you hold the slot first ⇒ cost zero; or watchdog-fork variant moves it to another process |
| Frida default port 27042/27043 | loopback `connect` | default `frida-server` | `frida-server -l 127.0.0.1:1337` (one flag) |
| `/proc/self/maps` scan | strings `frida-agent`,`gum-js-loop`,`gadget`,`linjector` | mapped instrumentation lib | hook the read; rename agent; memory-load |
| thread names `/proc/self/task/*/comm` | `gmain`,`gum-js-loop`,`pool-frida` | frida runtime threads | rename |
| inline-hook / breakpoint scan | check export prologue for `B`/`BR`/`BRK`/`SVC` trampoline | a function was hooked | hours — most expensive local check |
| timing (`clock_gettime`/`nanoTime` bracketing) | hooked fn is far slower | something intercepts | hook the clock; huge false-positive rate |

**Tier/order matters** (decides what a spawn-time script sees): `.init_array` (inside `dlopen`) → `JNI_OnLoad` → class static init → **`ContentProvider.onCreate` (runs BEFORE `Application.onCreate`)** → `Application.onCreate` → `Activity.onCreate` → server. Checks in `.init_array`/`JNI_OnLoad` run before you can attach ⇒ always **spawn** (`frida -U -f`), and hook `android_dlopen_ext` in `onEnter` for T3.

**Ground-truth tools:** `strace -f -e trace=openat,ptrace,connect` (kernel sees inline syscalls Frida misses); `adb logcat | grep -iE "integrity|tamper|signature|frida"`; `run-as pkg id` (succeeds only if debuggable); hook `System.exit`/`abort`/`_exit` to find the consequence and backtrace to the check.

---

## 6. "Integrity-as-decryption-key" (RASP / the genuinely hard local design)

Instead of `if (!verified) exit();`, the integrity value **feeds a computation**: the measured signature/DEX hash **is** (or derives) the AES key that decrypts strings, classes, assets, or a native payload; or it seeds a correct-only control-flow value.

- **Why it beats §2–§5:** there is **no boolean to invert and no branch to NOP.** Hook/patch the check to "pass" and you've only forced the *wrong* key — decryption yields garbage and the app crashes or misbehaves *later*, far from the check. You can't fake the output because the output must be the *exact original value* for the key to be right.
- **Seen in the wild:** Promon SHIELD loads the developer cert from an **encrypted** config entry at startup and also hashes `AndroidManifest.xml`, `classes.dex`, and its own `libshield.so`; commercial packers mix the tamper value into string/class decryption (DexGuard-class, NoMorp/DIMVA-2018 survey). Devs are advised explicitly: "don't return a boolean — let the result participate in later computation" (multiple hardening write-ups).
- **How to attack it anyway:** you must recover the **genuine** value, not fake one. Options:
  1. Let the real check run **unmodified** on a pristine/clean install and **capture** the derived key/decrypted blob at runtime (Frida: dump the AES key at the `Cipher.init`/native crypto call, or dump decrypted memory after decryption).
  2. Make your modification **invisible to the measurement** rather than disabling it — i.e. keep the hashed region original (the `cla.dex`/path-redirect trick, §4.4), or do all your work via **runtime hooks (T-B)** so the on-disk/measured bytes stay original and the key stays correct.
  3. Dump-and-rebuild: run once, let it self-decrypt, dump the now-plaintext DEX/strings from memory, rebuild an unprotected APK.
- **Limits:** if the derived key also gates **server** data (server returns ciphertext only decryptable with the real-device-correct key, or the key never exists client-side), local recovery fails — this converges on §7.

---

## 7. Server-side attestation — when it is NOT locally beatable

- **Play Integrity API / (legacy SafetyNet) / hardware Key Attestation.** App requests a verdict; Google (or the TEE/StrongBox) returns a **signed statement** about device/app integrity (incl. the app's signing cert digest), which the **backend** verifies.
- **Beatable (seconds–minutes) when the verdict is evaluated on the client** — hook/patch the code that reads the verdict (the three classic broken integrations: client-side verdict eval; no nonce / replayable; verdict not actually enforced server-side).
- **Hours-to-impossible when done right:** backend verifies the Google/TEE signature **with a fresh server-chosen nonce**, binds it to the request, and enforces it. The attacker can't forge Google's signature, can't replay (nonce), and the security decision never runs on their device. This is the one control in the whole catalogue the five universal attack points don't reach. PGSharp survived by being on an *unrooted* device and attacking the *client* SafetyNet path — against proper server enforcement that route closes.
- **Residual attacks** target the integration, not the crypto: relay/roxy the attestation from a genuine clean device, exploit a missing nonce, or find that the server "logs but doesn't block." If those are closed, the only path left is a fully genuine environment — i.e. not a bypass.

---

## 8. Cheat-sheet: method → identify → static bypass → runtime bypass → limit

| Method | Identify | Static | Runtime | Hard limit |
|---|---|---|---|---|
| v1 JAR sig | `META-INF/*.RSA` | Janus / zip-meta edit keeps sig | — | v2+ present on modern device |
| v2/v3 whole-file sig | `apksigner verify` | can't edit & keep; must re-sign | — (forces T-B) | re-sign ⇒ caught by self-check |
| Java self-cert check | `0x08000000`,`getApkContentsSigners` | method→`return true` smali | hook `getPackageInfo`/`toByteArray`; CorePatch/LSPatch/MT; Proxy `IPackageManager` | cached-at-startup read; native; server |
| Native JNI (calls PM) | `Java_...` export, `ptrace` import | patch `.so` compare | Java hooks still work | path-2 native |
| Native direct APK parse | `zip_open`+`CERT.RSA`, maps read | patch/NOP `.so`, patch baseline | replace JNI export; redirect `openat` to clean APK | inlined check; mapped-page hash; key-derived |
| DEX/APK CRC/hash | `ZipFile.getCrc`,`classes.dex` | patch expected value; `cla.dex`+path redirect | hook file APIs → original file; kernel fd swap | only additive for v1 / dynamic code |
| resources.arsc/manifest hash | `MessageDigest` over asset | rewrite baseline | hook read | key-derived variant |
| Installer check | `getInstallerPackageName` | force string | hook return | it's telemetry, rate low |
| debuggable/TracerPid/ptrace/Frida-port/maps | flags,`/proc`,27042 | patch branch | hook `openat`/clock; spawn-first | mapped-page/inline-hook scan |
| integrity-as-key (RASP) | no bool; crypto after check | — (no branch) | capture real key; keep region original; dump-rebuild | server-bound key |
| Play Integrity / attestation | `IntegrityManager`,`attest` | — | hook client verdict (if client-eval) | **server nonce + server enforce = not locally beatable** |

**Bottom line:** 14 of 15 common client-side checks cost minutes. The only one that doesn't is server-verified attestation with a server nonce. Against v2/v3-signed apps the winning general move is **runtime instrumentation (T-B) via Frida/LSPosed/LSPatch**, which never re-signs and so never triggers the signature check — *unless* the app moves the decision off-device or binds integrity into decryption keys.

---

## Sources

- OWASP MASTG — App Signing (MASTG-KNOW-0003): https://mas.owasp.org/MASTG/knowledge/android/MASVS-RESILIENCE/MASTG-KNOW-0003/
- OWASP MASTG — File Integrity Checks (MASTG-KNOW-0029): https://mas.owasp.org/MASTG/knowledge/android/MASVS-RESILIENCE/MASTG-KNOW-0029/
- OWASP MASTG — Anti-Reversing Defenses (MASTG-KNOW-0030): https://github.com/OWASP/mastg/blob/master/knowledge/android/MASVS-RESILIENCE/MASTG-KNOW-0030.md
- OWASP MASTG — Testing File Integrity Checks (bypass menu, MASTG-TEST-0047): https://mas.owasp.org/MASTG/tests/android/MASVS-RESILIENCE/MASTG-TEST-0047/
- OWASP MASTG — Insecure APK Signature Version / Janus (MASTG-TEST-0224): https://mas.owasp.org/MASTG-TEST-0224
- OWASP MASTG — Obtaining Info about the APK Signature (MASTG-TECH-0116): https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0116
- OWASP MASTG — Patching & Repackaging/Re-Signing (TECH-0038/0039): https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0038/
- OWASP MASWE-0056 — App Attestation Not Implemented: https://mas.owasp.org/MASWE/MASVS-RESILIENCE/MASWE-0056
- AOSP — App signing overview: https://source.android.com/docs/security/features/apksigning
- AOSP — APK Signature Scheme v2: https://source.android.com/docs/security/features/apksigning/v2
- AOSP — v3 (rotation): https://source.android.com/docs/security/features/apksigning/v3
- AOSP — v3.1: https://source.android.com/docs/security/features/apksigning/v3-1
- AOSP — v4 (idsig/Merkle): https://source.android.com/docs/security/features/apksigning/v4
- Android Developers — SigningInfo API: https://developer.android.com/reference/android/content/pm/SigningInfo
- Android Developers — PackageManager (GET_SIGNING_CERTIFICATES = 0x08000000): https://developer.android.com/reference/android/content/pm/PackageManager
- android-security-handbook ch.38 Tamper Detection (measured catalogue, tiers, consequences, bypass anchors): https://github.com/harshdhamaniya/android-security-handbook/blob/main/38-TamperDetection/README.md
- android-security-handbook ch.10 APK Internals §6.5 (native/JNI self-check): https://github.com/harshdhamaniya/android-security-handbook/blob/main/10-APK-Internals/README.md
- LSPosed/CorePatch (install-time signature bypass): https://github.com/LSPosed/CorePatch — mechanism: https://deepwiki.com/LSPosed/CorePatch/5.1-signature-verification-bypass
- LSPosed/LSPatch SigBypass (levels 0–2; source): https://github.com/LSPosed/LSPatch/blob/master/patch-loader/src/main/java/org/lsposed/lspatch/loader/SigBypass.java
- JingMatrix/LSPatch v1.2 (level-3 bypass notes): https://github.com/JingMatrix/LSPatch/releases/tag/v1.2
- Romain Thomas — PGSharp analysis (Proxy/IPackageManager signature bypass, `proxifySignatureCheck`): https://www.romainthomas.fr/post/21-11-pgsharp-analysis/
- Lightricks — How NOT to protect your Android apps (reflection on Signature): https://medium.com/lightricks-tech-blog/how-not-to-protect-your-android-applications-bfe9bcaf9177
- Otukan — How to detect repackaging (runtime signer check): https://otukan.co/how-to-detect-repackaging-in-android-apps
- darvincisec/DetectTamper — native CERT.RSA hash (libzip+mbedtls): https://github.com/darvincisec/DetectTamper/blob/master/app/src/main/c/core/native-lib.c
- darvincitech — Yet Another Tamper Detection: https://darvincitech.wordpress.com/2020/03/01/yet-another-tamper-detection-in-android/
- DimaKoz/stunning-signature — native CERT.RSA via JNI: https://github.com/DimaKoz/stunning-signature/
- "You Shall not Repackage!" (arxiv, cla.dex/path-redirect attack): https://arxiv.org/html/2009.04718v3
- "Honey, I Shrunk Your App Security" DIMVA 2018 (Promon SHIELD, encrypted-cert, libshield.so): https://obfuscator.re/nomorp-paper-dimva2018.pdf
- CN-SEC — Frida signature-check bypass (three approaches; native read paths 1&2): https://cn-sec.com/archives/5331988.html
- Mufanc — MT Manager "remove signature verification" (PackageInfo.CREATOR): https://neo.mufanc.xyz/posts/11627/
- ECDSA.com — APK signature schemes v1–v4/rotation (v3.2/ML-DSA, block IDs): https://ecdsa.com/learn/apk-signature-schemes
- ReverseEngineering.wiki — APK Signing Block IDs (v2 0x7109871a, v3 0xf05368c0, v3.1 0x1b93ad61): https://reverseengineering.wiki/index.php/Format:APK_Signing_Block

---

# Android Code Obfuscation & Code/String Encryption — Protections and How to Defeat Each

> Deep technical reference for reverse-engineering Android app protections. Organized by protection vendor and by technique. For each item: **(1) how it works, (2) how to identify it, (3) static deobfuscation/unpacking, (4) runtime (Frida) approaches, (5) concrete tools + repos, (6) limits.**
> Scope note: covers the Java/Kotlin (DEX) layer and the native (`.so`) layer. Primary sources: OWASP MASTG, official vendor docs (Guardsquare, PreEmptive, Allatori, Android), Quarkslab/Lexfo/RPISEC RE blogs, and tool GitHub repos. Full URL list at the end.

---

## 0. Orientation: the two layers and the master taxonomy

Android code lives in two places, each obfuscated differently (OWASP MASTG-KNOW-0033):

- **Java/Kotlin layer** — compiled to **DEX bytecode** (`classes*.dex`), decompiled by jadx/dex2jar. Obfuscation here: identifier renaming, string encryption, dynamic code loading/packing, reflection/indirect invocation, control-flow obfuscation, dead-code injection, resource/asset encryption.
- **Native layer** — C/C++ via the NDK, compiled to **ELF `.so`** (ARM/ARM64), analyzed in Ghidra/IDA/radare2. Obfuscation here: symbol stripping, control-flow flattening, junk code, arithmetic/MBA obfuscation, string encoding, opaque constants, obfuscated (indirect) calls. Reference implementation: **O-MVLL** and **OLLVM**.

**First move on any target — fingerprint the protection** before choosing tooling:

```bash
apkid -r YourApp.apk        # MASTG-TECH-0165: identifies compilers, obfuscators, packers per-DEX and per-.so
jadx -d out YourApp.apk     # quick triage of what is readable
apktool d YourApp.apk -o out_apktool   # smali + decoded manifest
```

APKiD signature classes to watch: `compiler : r8`, `obfuscator : DexGuard`, `anti_vm`, `anti_disassembly`, `packer : …`. **Absence of a signature does not prove absence of packing** — custom loaders leave no signature.

The universal truth that drives every runtime technique: **ART cannot execute bytecode it cannot read.** However strings/classes/DEX are encrypted at rest, they must be plaintext in process memory at the moment of use. That is the window every Frida approach exploits.

---

# PART A — JAVA / KOTLIN (DEX) LAYER

## A1. Identifier Renaming (name obfuscation) — ProGuard, R8

**(1) How it works.** Packages, classes, methods, fields, and locals are renamed to short meaningless tokens (`a`, `b`, `aa`, `a.b.c`). This is "layout obfuscation": it changes names only, not control flow, strings, or structure, so it has zero runtime cost. R8 (the default in modern Android Gradle builds, replacing ProGuard) does this during release builds alongside **shrinking** (tree-shaking unused classes/members via a reachability analysis seeded by `-keep` rules) and **optimization** (inlining, class merging, dead-branch removal). Enabled with `minifyEnabled true` / `isMinifyEnabled = true` and `proguard-rules.pro`. Guardsquare's own docs stress R8/ProGuard renaming is primarily a size optimization, **not** a reverse-engineering defense.

**(2) How to identify it.**
- jadx output full of single/double-letter classes and methods, but **structure and strings are fully intact and readable**.
- Package trees like `a.a`, `b.c`; synthetic `access$000` helpers.
- APKiD: `compiler : r8` / `r8 without marker` / `compiler : dx` (legacy) / `obfuscator : proguard`.
- Kotlin metadata (`@Metadata` annotations, `*Kt` classes) often survives and leaks original names.
- Tell: a release build that crashes with a stack trace of `a.c.b(r8-map-id-…:3)` was processed by R8.

**(3) Static deobfuscation.**
- If you have the build's **`mapping.txt`** (from `app/build/outputs/mapping/release/`; also bundled in the AAB and uploadable to Play/Crashlytics): use **ReTrace** (Guardsquare) or **`retrace`** (Android SDK `cmdline-tools/latest/bin/retrace mapping.txt trace.txt`) to restore stack traces, and load it into **APK Analyzer** or **jadx** (File ▸ Open mappings; Tiny/Enigma formats) to rename everything back to originals. Mapping lines also expand inlined frames.
- Without a mapping (the attacker's normal case): **jadx `--deobf`** heuristically assigns *unique, valid, greppable* names (`C0000a` in `p000b`, methods `m0a`/`m1a`), which does not recover meaning but removes name collisions and makes cross-referencing possible. Tune with `--deobf-min`/`--deobf-max`.
- Manual re-annotation in jadx-gui (rename + persist to a mappings file) is the bread-and-butter workflow; recover semantics from surviving strings, API calls, `R.*` resource IDs, and Kotlin metadata.

**(4) Runtime approaches.** Rarely needed — renaming alone leaves everything else inspectable. Frida still works directly on renamed classes (hook `a.b.c` by its obfuscated name). `objection`/jadx cross-refs usually suffice.

**(5) Tools + repos.** jadx (`skylot/jadx`), dex2jar, apktool, ReTrace / R8 `retrace`, APK Analyzer, APKiD (`rednaga/APKiD`), bytecodeviewer, Ghidra (DEX via plugins).

**(6) Limits.** Original names are **unrecoverable** without the mapping file (ProGuard/DexGuard docs: "the original names can never be recovered"). But this protection does **not** stop decompilation, taint analysis, string extraction, or runtime hooking — Oversecured notes rename-only obfuscation leaves hardcoded secrets/API keys fully intact. It is a speed bump, not a wall.

---

## A2. String Encryption (runtime-decrypted literals) — DexGuard, DashO, Allatori, dProtect

**(1) How it works.** Plaintext string literals (URLs, API keys, root/Frida detection paths, error messages, reflection target names) are replaced at build time with ciphertext stored in the constant pool / a `byte[]` / a `String[]`, plus an injected **decrypt routine** called before use. Algorithms range from trivial XOR/Base64 (Allatori "fast") to AES/custom (Allatori "strong", DexGuard). Keys are necessarily shipped in the app (hardcoded, or derived from class/method names). DashO additionally uses "Use Removal" because the Java compiler inlines `static final` string constants into every call site.

**(2) How to identify it.** The signature pattern in decompiled code: **a method call returns a string instead of a literal**:
```java
String url = ooo.o(new byte[]{...});            // DexGuard-style
String s = C0000a.m0a("Zx\u0012..");            // Allatori/DashO-style: decrypt(garbage, int)
```
- jadx shows `<clinit>` static initializers that fill a `String[]` decrypted on class load (DexGuard: decrypted via `Method.invoke` reflection, not a direct call).
- Decrypt classes with names like `o`, `oo`, `ooo` (regex `^[o]+$`), or a single class with many `String`-returning static methods taking `(String,int)` / `(byte[])`.
- APKiD: `anti_disassembly : DexGuard (string encryption)`.
- DashO tell (Virus Bulletin): sensitive string → call to a static decrypt fn with two constant args (a string and a number) initialized adjacent to the call.

**(3) Static deobfuscation / string-decryption dumping.**
- **Simplify** (`CalebFenton/simplify`) — the key generic tool. Its **smalivm** virtually executes each Dalvik method across *all paths* (branches on unknown values take both arms), building an execution graph of every possible register/class value; **simplify** then applies constant propagation, dead-code removal, unreflection, and peephole passes. This **turns decrypt-call-returning-garbage back into the plaintext literal** regardless of which obfuscator produced it. Works on a smali dir or DEX; does not rename. v2 (Kotlin rewrite) only rewrites a method when analysis completes (skips on timeout).
- **dex2jar `d2j-decrypt-string`** — invokes a named decrypt method across the jar to inline plaintext; selectors `--decrypt-method` / `--decrypt-classes` when auto-detect misses.
- **java-deobfuscator** (JVM-bytecode) — knows commercial Java protectors (Zelix, Allatori, Stringer, DashO, Skidfuscator); convert DEX→JAR with dex2jar first.
- Manual: reimplement the (usually small XOR/AES) decrypt routine in Python/Frida and batch-decrypt the constant pool.

**(4) Runtime (Frida).** Often the fastest route — hook the decrypt method and log every return value as the app runs:
```js
Java.perform(function () {
  Java.enumerateLoadedClasses({
    onMatch: function (name) {
      if (name.match(/^[o]+$/)) {                 // DexGuard decrypt-class heuristic
        var cls = Java.use(name);
        cls.class.getDeclaredMethods().forEach(function (m) {
          if (m.getReturnType().getName() === "java.lang.String") {
            var mn = m.getName();
            cls[mn].overload('[B').implementation = function (arr) {
              var r = this[mn](arr);
              console.log(name + "." + mn + " -> " + r);
              return r;
            };
          }
        });
      }
    }, onComplete: function () {}
  });
});
```
Then use **Frida RPC** to call the decrypt routine on demand for any remaining ciphertext (feed it hex bytes, get plaintext back) — effectively an oracle. Hooking the decrypt method also reveals **reflection targets** when the obfuscator routes `Class.forName`/`getDeclaredMethod` names through the same string pipeline.

**(5) Tools + repos.** `CalebFenton/simplify`, dex2jar (`d2j-decrypt-string`), `java-deobfuscator/deobfuscator`, Frida + frida-tools, jadx (for locating the routine).

**(6) Limits.** Strings are recoverable because they are *always* decrypted at runtime — but at scale, **polymorphic builds** (DexGuard) change the decrypt class name, signature, and key per build, so a static matcher or hardcoded Frida script must be re-derived for each build. Simplify fails ("skips") on methods that exceed its analysis limits (heavy native calls, huge path explosion). Reflection-wrapped decryption and native-side decryption (string built in a `.so`) defeat pure-DEX tools and push you to native hooking.

---

## A3. Reflection & Indirect Invocation (API/call hiding)

**(1) How it works.** Direct calls are replaced with `Class.forName(name)` + `getDeclaredMethod(m, types)` + `Method.invoke(...)`, where `name`/`m` are themselves encrypted strings. This removes explicit call edges from the decompiled call graph and hides which sensitive APIs are used. Distinct from dynamic *loading* — it operates on code already present. DexGuard "Reflection API Obfuscation" wires reflection target names through the string-encryption pipeline.

**(2) How to identify it.** Dense `Class.forName(...)` / `getMethod` / `invoke` with decrypted-string arguments; an unusually thin static call graph for an app that clearly does a lot; `java.lang.reflect.*` imports everywhere.

**(3) Static deobfuscation.** **Simplify's "unreflection"** resolves reflective calls to concrete calls/constants when the targets are statically determinable (its canonical demo turns `m.invoke(...)` of a magic computation into a literal). jadx partially resolves obvious cases.

**(4) Runtime.** Hook `java.lang.reflect.Method.invoke` and `Class.forName`/`getDeclaredMethod` to log every resolved `class.method` and its args — this flattens all indirection in one trace:
```js
var M = Java.use('java.lang.reflect.Method');
M.invoke.implementation = function (obj, args) {
  console.log('invoke -> ' + this.getDeclaringClass().getName() + '.' + this.getName());
  return this.invoke(obj, args);
};
```

**(5) Tools + repos.** Simplify, Frida, objection, jadx.

**(6) Limits.** When the reflected name is produced only at runtime (native-built or env-dependent), static resolution is impossible — you must observe it live.

---

## A4. Control-Flow Obfuscation (DEX layer) — DexGuard, DashO, Allatori, dProtect

**(1) How it works.** The bytecode is rewritten so the decompiled control-flow graph is more complex while behavior is unchanged: inserted opaque predicates, `goto`-webs around branches, loop/conditional restructuring that has no clean Java source equivalent. Allatori ("flow obfuscation") deliberately forces decompilers to emit illegal `goto`/label soup and sometimes to error out entirely; DashO destroys the code patterns decompilers rely on to reconstruct source.

**(2) How to identify it.** jadx output with illegal/labelled `goto`, `while(true)` + big `switch` dispatchers, decompiler errors/"bad code", spaghetti that does not match the method's obvious purpose. Allatori/DashO/dProtect presence (see A7 fingerprints).

**(3) Static deobfuscation.** Use **smali/disassembly** (apktool, baksmali) when Java decompilation breaks. **Simplify** collapses dead branches and opaque predicates via its path analysis + dead-code removal. For switch-dispatcher flattening at the DEX level, the native-layer unflatteners (Part B) share the methodology; `Deoptfuscator` (below) specifically targets DexGuard-style control-flow obfuscation on Android.
- **Deoptfuscator** (IEEE 2022, Piao/academic) — detects DexGuard control-flow obfuscation and restores the original control flow; deobfuscated apps run normally. Earlier Piao et al. work could also rename via DexGuard's renaming dictionary and break string/class encryption.

**(4) Runtime.** Control flow is less about runtime extraction; use dynamic tracing (`frida-trace`, stalker) to record the actual executed block order and prune dead arms, then map back to the static CFG.

**(5) Tools + repos.** apktool/baksmali, Simplify, Deoptfuscator, jadx (smali mode), frida-trace.

**(6) Limits.** Semantics-preserving transforms can be undone in principle, but tooling is fragile against commercial variants; manual smali reading is often required for the hottest methods.

---

## A5. Dead-Code / Junk Insertion (DEX)

**(1) How it works.** Extra methods, branches, classes, or opaque-always-true/false paths that never affect output are added to inflate and noise-up static analysis. Distinct from control-flow obfuscation (which restructures real logic). Also seen as "junk byte injection."

**(2) Identify.** Unreachable branches guarded by opaque predicates; methods never called; constant-folded-away computations; abnormally large classes with trivial behavior.

**(3) Static.** Simplify's **dead-code removal** + constant propagation prunes most of it; jadx's own simplification helps. Opaque-predicate detection (SMT/symbolic, see Part B) removes always-taken/never-taken branches.

**(4) Runtime.** Coverage tracing identifies never-executed code to ignore.

**(5) Tools.** Simplify, angr/Miasm (for predicate solving when ported to DEX IR), jadx.

**(6) Limits.** Junk that is *reachable but inert* (side-effect-free but executed) is harder to prove removable automatically.

---

## A6. Dynamic Code Loading, Packing & Class Encryption — DexGuard, DexProtector, Chinese packers (Bangcle/SecNeo, Qihoo Jiagu, Tencent Legu, Ali, Baidu), appComponentFactory

This is the strongest DEX-layer category: **the real code is not in the shipped `classes.dex` at all.**

### A6.1 Generic runtime DEX loading / packers

**(1) How it works.** The APK ships a small **stub loader** as `classes.dex`; the real DEX is encrypted/compressed and stored in `assets/`, `res/raw/`, inside a `.so`, or appended to a file. At process start the stub (or a native `.so`) decrypts the payload into memory and loads it via `DexClassLoader` / `PathClassLoader` / **`InMemoryDexClassLoader`** (the last loads from a `ByteBuffer` without ever writing a file). MASTG-KNOW-0033 shows the canonical `payload.dex.enc` → `decrypt()` → `InMemoryDexClassLoader` pattern. Chinese packers add anti-debug (ptrace self-attach), APK integrity checks, and on-the-fly (re)encryption so only the in-use portion is ever plaintext.

**(2) How to identify it.**
- jadx shows **almost nothing**: an odd `Application` subclass, a couple of class loaders, no business logic.
- `AndroidManifest.xml` `android:name` points at a packer `Application` (e.g. `com.secshell.shellwrapper…`, `com.stub.StubApp`, `com.qihoo…`, `s.h.e.l.l.S` for Ijiami).
- High-entropy blobs in `assets/`/`res/raw/` with odd extensions; native `libDexHelper.so`, `libjiagu.so`, `libshell*.so`, `libdexguard.so`.
- APKiD `packer : …` lines. Quick static grep:
```bash
apktool d app.apk -o out
grep -rhoE 'Ldalvik/system/(Dex|InMemoryDex|Path)ClassLoader;' out/smali* | sort -u
grep -rE 'getDir|filesDir|code_cache|openFileOutput|writeTo' out/smali* | head
```
These show the loader class and where the runtime writes — but **not** the loaded code.

**(3) Static unpack.** Sometimes you can find and decrypt the payload offline by reimplementing the stub's crypto (feasible for simple XOR/AES packers; Lexfo did this for DexGuard end-to-end). Generally impractical for commercial/native packers.

**(4) Runtime — dump the DEX that is actually running (the primary method).**
- **frida-dexdump** (`hluwa/frida-dexdump`) — scans process memory for the DEX magic `64 65 78 0a 30 ?? ?? 00` ("dex\n0??"), validates headers, and dumps every loaded DEX; **deep-search mode** also matches the `0x70` header-size to recover broken/partially-corrupted headers. Run **after** full init so all classes are loaded:
```bash
pip install frida-dexdump
frida-dexdump -FU            # -F foreground app, -U USB device
jadx com.example.app_*.dex   # open the dumps as a normal app
```
- **fridroid-unpacker** (`enovella/fridroid-unpacker`) / **clsdumper** (`TheQmaks/clsdumper`) — hook `art::DexFile::OpenMemory` / `OpenCommon` in `libart.so`/`libdexfile.so` (post-Android-N) to get the in-memory DEX address, compute size, and dump; clsdumper works against anti-Frida and packed/encrypted DEX.
- Hook the class-loading chain directly: `DexFile.openDexFile*`, `BaseDexClassLoader.<init>`, `InMemoryDexClassLoader.<init>`, `ClassLoader.loadClass`, `DexFile.loadDex` — logs classes as they decrypt and the temp paths where DEX is written. Spawn paused for early coverage: `frida -U -f com.victim --no-pause`.
- **BlackDex** (no root/Frida), **DexHunter**/**PackerGrind**/**AppSpear**/**DexX** (academic ART-instrumentation unpackers) as alternatives.

**(5) Tools + repos.** `hluwa/frida-dexdump`, `enovella/fridroid-unpacker`, `TheQmaks/clsdumper`, BlackDex, DexHunter, PackerGrind, AppSpear, objection, Frida.

**(6) Limits.** See the **critical limits** in A8 — anti-Frida/anti-debug detection terminates the app before dumping (arXiv "To Unpack or Not to Unpack": frida-dexdump is easily detected; BlackDex crashes on modern release methods; KissKiss defeated by anti-ptrace). On-the-fly re-encryption means only currently-executing code is in memory. And **extraction-shell / lazy-method protections** leave method *bodies* absent until each method is invoked (A8).

### A6.2 Class Encryption (DexGuard, DexProtector) — selected classes restored at runtime

**(1) How it works.** Rather than packing the whole DEX, a chosen *set* of classes is removed from the shipped DEX, encrypted into a resource/asset, and restored by a custom `ClassLoader` / "Class Manager" at runtime. Lexfo's deep dive on DexGuard: two encrypted resources (non-printable names ending `-`), one the **Class Loader (CL)** and one the **Protected Classes (PC)**; a big `<clinit>` "Class Manager" (`$$c(int,short,short)`) decrypts CL (custom AES with modified shift-row matrix) to get the key/params, then decrypts PC via a `FilterInputStream` chain → `ZipInputStream` → DEX → `loadDex`.

**(2) Identify.** SReverse's "class encryption" signature: **a gap in the file** — classes the app clearly needs are simply *absent* (not merely renamed), with a loader/initializer where the bodies should be; references to types with no definition. Contrast: renamed classes still decompile; removed classes return empty searches. DexGuard tells: reflection-heavy `attachBaseContext`, `FilterInputStream` subclasses with AES lookup-table `<clinit>`, encrypted assets.

**(3) Static.** Reimplement the CL/PC crypto to decrypt the resources offline (Lexfo did exactly this, recovering the full project). Labor-intensive and per-build due to polymorphism.

**(4) Runtime.** Hook `ClassLoader.loadClass` and `DexFile.loadDex` to catch classes as they decrypt; then frida-dexdump the restored DEX:
```js
Java.perform(function () {
  var CL = Java.use("java.lang.ClassLoader");
  CL.loadClass.overload('java.lang.String','boolean').implementation = function (n, r) {
    console.log("loadClass: " + n); return this.loadClass(n, r);
  };
});
```
- **FlyPhantomFly/jadx-emu-dexguard-unpacker** — runs the app's *own* loader inside jadx-emu (emulated, correctly-signed, non-debuggable device so anti-tamper passes) and captures the plaintext DEX the loader receives, then chases nested loads and repairs headers for baksmali/dex2jar/jadx. It does **not** break the crypto; it lets the app do the decryption.

**(5) Tools + repos.** `FlyPhantomFly/jadx-emu-dexguard-unpacker`, frida-dexdump, clsdumper, Lexfo methodology, Deoptfuscator.

**(6) Limits.** jadx-emu-dexguard-unpacker: many DexGuard apps only encrypt *strings* and never load hidden DEX — then nothing is recovered. Polymorphism forces per-build re-analysis.

### A6.3 `appComponentFactory` / `attachBaseContext` early-init hooks

**(1) How it works.** Packers need their decrypt-and-load code to run **before any app component**. Two hook points:
- **`Application.attachBaseContext(Context)`** — runs before `Application.onCreate()`; the packer's `Application` subclass (named in manifest `android:name`) patches resources, decrypts+injects the real DEX, swaps the classloader, then hands off. Universal since API 1.
- **`android:appComponentFactory`** (API 28/Android P+) — an `AppComponentFactory` subclass whose `instantiateClassLoader()` / `instantiateApplication()` / `instantiateActivity/Service/Receiver/Provider()` are invoked by the framework (`LoadedApk.createAppFactory()` → `cl.loadClass(appComponentFactory).newInstance()`) **before** the Application context is initialized. Packers (SecShell/Bangcle `AP`, Ijiami `s.h.e.l.l.A`, dpt-shell `ProxyComponentFactory`) use it to route every component through the unpacked classloader so dynamically loaded classes resolve even when the framework creates components before app code runs. Cold-start order (handleBindApplication): AppComponentFactory → instantiateClassLoader → instantiateApplication → providers → `Application.onCreate`.

**(2) Identify.** Manifest `android:appComponentFactory="…"` pointing at an odd/obfuscated class (e.g. `s.h.e.l.l.A`, `CoreComponentFactory`), plus an odd `android:name` Application; `compiled from: StubApp.java/DexLoader.java/DexCrypto.java/CoreComponentFactory.java` debug comments left in jadx; packer anti-tamper activities/services in the manifest.

**(3) Static.** Read the factory/`attachBaseContext` to locate the decrypt routine and payload path; then move to runtime.

**(4) Runtime.** Spawn **paused** (`frida -f … --no-pause` / `-f` spawn mode) so your hooks land before `attachBaseContext` runs; hook the factory methods and the classloader to capture the handoff and dump.

**(5) Tools.** Frida (spawn mode), frida-dexdump, LSPatch/dpt-shell (as references for how factories are proxied).

**(6) Limits.** You must inject *earlier* than the packer; late attach misses the unpack. Anti-Frida checks often fire from exactly this early code (A8).

---

## A7. Resource & Asset Encryption — DexGuard, DashO

**(1) How it works.** Files in `assets/`, `res/raw/`, layout XML, and `resources.arsc` strings are encrypted and decrypted transparently at use (e.g. via a patched `AssetManager`/resource hook, or `Cipher.doFinal` before parsing). MASTG example: `rules.json.enc`/`model.bin.enc` decrypted before use. DashO "Resource Encryption" protects embedded/satellite resources from extraction.

**(2) Identify.** High-entropy asset files with `.enc`/odd extensions; `assets.open(...).readBytes()` feeding a `Cipher`; apktool failing to decode certain resources.

**(3) Static.** Reimplement the (often AES/XOR) decrypt with the key recovered from code.

**(4) Runtime.** Hook `javax.crypto.Cipher.doFinal`, `AssetManager.open`, or the resource loader to capture cleartext; or hook `InputStream.read` chains.

**(5) Tools.** Frida, apktool, jadx.

**(6) Limits.** Protects against static extraction only; cleartext and key are recoverable at runtime (MASTG explicitly notes this).

---

## A8. DEX-layer LIMITS — integrity-keyed decryption, anti-repackaging, lazy/extraction-shell, polymorphism

These are the hard walls, and the most important part of this report.

**Anti-repackaging / anti-tamper checks.** Injected integrity checks verify the APK signing certificate (`PackageManager.getPackageInfo` → `signingInfo`/`getPublicKey`), DEX CRC/checksums (MASTG-KNOW-0029 code-integrity), or native-lib integrity; on mismatch the app crashes, corrupts data silently, or exits (sometimes delayed). Classic *detection-only* checks are **defeatable**: they are an `if (tampered) exit;` branch you can NOP out, invert, or bypass with Frida by hooking `System.exit`/`Runtime.exit` and the signature APIs. Academic consensus (arXiv "You Shall not Repackage!"): attackers generally win against detection-only schemes, and the Active Warden attack injects a payload that neutralizes distributed checks.

**Integrity-KEYED / key-entanglement code decryption — why repackage crashes and static patching fails.** The strong design (ETH Zurich "Protecting Android Apps from Repackaging Using Native Code"; Appsolid; cryptographic logic bombs / BOMBDROID / SSN) does **not** branch on the tamper result. Instead the **decryption key is *derived from* the integrity measurement** (the signing cert's public key, APK hash, and/or the clean values of debugger/Frida/hook detectors):

- Clean, original, correctly-signed environment → correct key derived → protected DEX/bytecode section decrypts → app runs.
- Repackaged / resigned / hooked / debugged → the measured input differs → a **different (wrong) key** is derived → decryption produces garbage → **the original code never materializes in memory at all**.

Consequences that make these the limit:
1. **No branch to patch.** There is no `if` to NOP or invert — "if detected, the code does not exist." Removing the check removes the key.
2. **Any repackage crashes.** Re-signing with the attacker's cert (unavoidable — you don't have the dev's private key; APK Signature Scheme v2/v3 binds the signature to contents) changes the derived key, so the entangled section decrypts to junk and the app dies. This is exactly why "any repackaged version crashes at runtime" (ARMAND, Repack-Me-If-You-Can, Play "Automatic protection"/anti-tamper for select partners).
3. **Static patching is futile.** The plaintext is simply not in the file; you cannot statically edit code you cannot decrypt, and you cannot produce a valid key without the original cert + clean environment.
4. **Logic bombs / conditional code obfuscation** hide the checks themselves: the detection code is encrypted under a key = hash(some runtime value), decryptable only when the value matches, so you cannot even *find* all checks statically (cryptographically-obfuscated logic bombs, ARMANDroid native multi-pattern).

**How attackers still proceed (and where it stops):** run the *unmodified, signed* app on a real/clean device and attack **dynamically** — because the legitimate environment derives the correct key, the code does decrypt in memory, and you can frida-dexdump it (A6.1). The defense's counter is to **entangle the key with anti-Frida/anti-debug state** so instrumentation itself corrupts the key (Appsolid: frida-gadget-injected build self-terminates; a clean build boots). That pushes the attacker to defeat every environmental check *first and perfectly* (A9), on hardware, without detection — the genuine wall.

**Lazy-method / "extraction-shell" protection (DexHunter-era and beyond).** Method *bodies* are stripped from the shipped DEX and restored only when each method is first invoked (on-the-fly, often re-encrypted after). frida-dexdump of such an app yields only the **class skeleton** — the bodies exist nowhere in memory until invoked. No amount of re-dumping recovers them; only driving execution through every method (an "invocation loop") recovers the code. Modern packers (arXiv 2025) specifically defeat memory-scanning and ART-instrumentation unpackers this way.

**Polymorphic builds (DexGuard).** Every build is structurally unique — decrypt class names, method signatures, keys, and CFG transforms all vary. A Frida/static script for build A fails on build B; each build/campaign needs separate analysis. This is DexGuard's "most significant defensive property" and why no single script transfers (unlike many Chinese packers / DexProtector where one unpacker generalizes).

**Code virtualization (DexGuard, Virbox).** Critical methods are converted to a proprietary bytecode run by an embedded interpreter — neither DEX dumping nor decompilation yields normal code; requires reversing the custom VM. The hardest DEX-layer protection.

---

# PART B — NATIVE (.so) LAYER — OLLVM / O-MVLL and defeating it

Commercial protectors (DexGuard, Arxan/Digital.ai, DexProtector) and malware push sensitive logic (crypto, attestation, root/Frida checks, SSL pinning, string/DEX decryption keys) into native `.so` compiled with **OLLVM (Obfuscator-LLVM)** or **O-MVLL**. Analysis is in Ghidra/IDA/radare2/Binary Ninja.

## B1. Symbol Stripping & dynamic JNI registration
**(1)** `strip` removes names; name-based JNI (`Java_pkg_Class_method`) still exposes exports, so protectors register natives dynamically via `JNI_OnLoad`+`RegisterNatives`, letting those symbols be stripped. **(2)** Identify: `.so` with few/no exports; a fat `JNI_OnLoad`; `Java_*` absent though JNI is used. **(3/4)** Hook `RegisterNatives` in `libart.so` with Frida to recover the native-function↔Java-method mapping and addresses:
```js
// frida script: dump RegisterNatives(name, signature, fnPtr) tuples
```
(`frida_hook_libart` / `jnitrace` do this.) **(5)** jnitrace, `lasting-yang/frida_hook_libart`, Ghidra. **(6)** Only recovers the mapping, not obfuscated bodies.

## B2. Control-Flow Flattening (CFF) — the signature OLLVM protection
**(1) How it works.** OLLVM `-mllvm -fla`: the function's basic blocks are lifted out of their natural edges and laid flat as cases of a `switch` inside an infinite loop; a **state variable** selects the next block, updated at the end of each **original/relevant block** by the **dispatcher** (Blazytko: "an endless loop that dispatches a state variable in a switch"). Original conditionals become `CMOV`/conditional state assignments. ("Chenxification," Wang 2001.)
**(2) Identify.** In IDA/Ghidra: a single dominant dispatcher block that is predecessor+successor of all others; a `while(true){switch(state){...}}` shape; a state var set to magic constants; near-total loss of natural branch structure.
**(3) Static deobfuscation (unflattening).** Recover state→block mapping and rebuild real edges:
- **D810** (IDA Hex-Rays microcode plugin, eShard) — microcode-level unflattening.
- **MODeflattener** (Miasm, mrt4ntr4) — static OLLVM deflattener.
- **ollvm-unflattener** (`cdong1012/ollvm-unflattener`, Miasm) — recovers original CFG.
- **Quarkslab** methodology (walk dispatcher parents from prologue → mark relevant blocks → resolve successors).
- **Symbolic/concolic execution** — angr / Miasm / Triton compute the state value per block and prune the dispatcher (OALABS angr notes; CaDeCFF reports 39.77%→99.62% success). eShard caveat: state may be computed via constant obfuscation (needs dynamic eval) and dispatcher blocks can have side effects (can't be fully deleted).
**(4) Runtime.** Trace executed block order (Frida Stalker / QBDI / Unicorn) to resolve states empirically, then rewrite statically.
**(5) Tools + repos.** `cdong1012/ollvm-unflattener`, MODeflattener, D810, angr, Miasm, Triton, OALABS notes, Quarkslab blog.
**(6) Limits.** Opaque/constant-obfuscated state variables, nested flattening, and side-effecting dispatchers defeat naive static passes; per-architecture (ARM/ARM64) effort.

## B3. Bogus Control Flow & Opaque Predicates
**(1)** OLLVM `-bcf`: inserts always-true/false predicates (e.g. `(x*(x-1))%2==0`, `y<10`) guarding dead branches the compiler can't fold. **(2)** Identify: branches on algebraic identities; dead arms; unreachable-but-present code. **(3)** Remove via **SMT/symbolic proof**: if the solver finds no input making a path feasible, it's opaque → prune (Advanced Binary Deobfuscation; arXiv 1907.06828 uses taint + global opaque-predicate matching for Android native). **(4)** Dynamic: observe branch never taken. **(5)** angr/Z3, Triton, Miasm, D810. **(6)** MBA-hardened predicates need MBA simplification (below).

## B4. Instruction Substitution / Arithmetic (MBA) & Opaque Constants
**(1)** OLLVM `-sub` / O-MVLL arithmetic: simple ops replaced by equivalent Mixed-Boolean-Arithmetic expressions; constants replaced by runtime computations (opaque constants). **(2)** Identify: bizarre chains of `xor/and/or/add` computing a simple value; magic constants built by arithmetic. **(3)** Simplify with **SMT + MBA solvers**: **msynth**, **Arybo**, **SSPAM**, Triton's simplification, Quarkslab deobf methodology. **(4)** Emulate (Unicorn) to fold constants. **(5)** msynth, Arybo, SSPAM, Triton, angr. **(6)** Deep MBA remains hard; synthesis may be slow.

## B5. Junk Code, String Encoding, Obfuscated (Indirect) Calls (native)
**(1)** O-MVLL: duplicated basic blocks/junk; strings XOR/stack-built and decoded at use; direct `call`s converted to indirect (computed-target) calls to break the call graph. **(2)** Identify: duplicate blocks with runtime chooser; no plaintext strings (`strings` yields little); indirect `blr`/`call reg` with computed targets. **(3)** Dead-block pruning; recover strings by emulating the decode (Unicorn/Triton) or **FLOSS**; resolve indirect targets via symbolic exec/emulation. **(4)** Frida: hook the decode routine or read decoded strings from memory/registers at the call site; `frida-trace` the `.so`. **(5)** FLOSS, Unicorn, Triton, angr, Ghidra/IDA, frida-trace, O-MVLL docs (reference for the transforms). **(6)** Per-function manual work; indirect-call resolution is incomplete in general.

## B6. Native LIMITS
Native obfuscation is semantics-preserving and thus reducible *in principle*, but: tooling is architecture- and compiler-version specific and brittle; combined passes (flatten+bogus+sub+MBA) compound cost; anti-debug/anti-Frida often lives in the same `.so` and must be bypassed to run dynamic recovery; VM-based native protection (custom interpreters) and packed native libs (e.g. DJI `libDexHelper.so` is itself packed — Quarkslab) require unpacking the protector before analyzing the payload; and native-derived keys feeding DEX decryption mean you must reverse the `.so` to break the Java layer.

---

## C. Cross-cutting: environmental checks that block dynamic analysis (and bypass)

Every runtime technique above assumes you can instrument the running app. Protectors block that with root/emulator/debugger/Frida/Xposed detection (DexGuard table: `su`/Magisk files, build props/sensors/telephony, `TracerPid`/JDWP/ptrace, Frida port 27042 + `/proc/maps` + named pipes, `XposedBridge`). **Bypass (Frida, spawn/early):** block `System.exit`/`Runtime.exit`; hook `libc` `fopen`/`__system_property_get`/`connect` to hide `su`/Magisk paths, spoof `ro.debuggable`/`ro.product.model`, and drop connections to port 27042; use `objection`, **reFrida**, `frida-server` renamed, magisk-hide/Shamiko, or non-Frida DBI (QBDI/Unicorn) when anti-Frida is strong. **Key caveat (ties back to A8):** when detection results are *entangled into a decryption key*, bypassing the check does not help — you need a genuinely clean environment, because a wrong environment yields a wrong key and the code never decrypts.

---

## D. Practical end-to-end workflow (synthesis)

1. **Fingerprint:** `apkid -r`, open in jadx, `apktool d`; read the manifest `android:name` + `android:appComponentFactory`; scan `assets/`/`lib/` entropy.
2. **If rename-only (R8/ProGuard):** jadx `--deobf`, apply `mapping.txt`/ReTrace if available, annotate manually. Extract strings/secrets directly.
3. **If string-encrypted:** run **Simplify** / `d2j-decrypt-string`; or Frida-hook the decrypt class and use RPC as an oracle.
4. **If control-flow/dead-code:** Simplify + smali reading; Deoptfuscator for DexGuard CFF.
5. **If packed / class-encrypted / dynamically loaded:** bypass env checks (Part C), spawn-mode Frida, then **frida-dexdump** / fridroid-unpacker / clsdumper to dump restored DEX; `jadx-emu-dexguard-unpacker` for DexGuard class encryption; re-open dumps in jadx and cross-reference the Frida string log.
6. **If native logic:** dump/unpack the `.so`, recover `RegisterNatives` map (jnitrace), then unflatten (ollvm-unflattener/MODeflattener/D810), prune opaque predicates (angr/Triton), simplify MBA (msynth/Arybo), decode strings (FLOSS/emulation).
7. **If integrity-keyed / anti-repackaging / lazy-method / VM-ized:** do **not** attempt static patching or repackaging. Work on the *unmodified signed app* dynamically on a clean device; drive execution through every method to force lazy bodies into memory; accept that VM-protected methods require reversing the custom interpreter. These are the practical limits.

---

## Source list (URLs)

**OWASP MASTG / MASVS**
- https://mas.owasp.org/MASTG/knowledge/android/MASVS-RESILIENCE/MASTG-KNOW-0033 (Obfuscation — master taxonomy, both layers)
- https://mas.owasp.org/MASTG/knowledge/generic/MASVS-RESILIENCE/MASTG-KNOW-0111/ (generic obfuscation)
- https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0017 (Decompiling Java)
- https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0013 (Reverse engineering Android apps)
- https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0018 (Disassembling native code)
- https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0045 (Runtime reverse engineering)
- https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0165 (Identifying compilers/obfuscators/packers — APKiD)
- https://mas.owasp.org/MASTG/tests/android/MASVS-RESILIENCE/MASTG-TEST-0368 (Java/Kotlin obfuscation test)
- https://mas.owasp.org/MASTG/tests/android/MASVS-RESILIENCE/MASTG-TEST-0369 (Native obfuscation test)
- https://mas.owasp.org/MASTG/knowledge/android/MASVS-RESILIENCE/MASTG-KNOW-0029/ (File integrity checks)
- https://mas.owasp.org/MASTG/tools/android/MASTG-TOOL-0022/ (ProGuard)

**Vendor / official docs**
- https://developer.android.com/topic/performance/app-optimization/enable-app-optimization (R8 shrink/obfuscate)
- https://developer.android.com/topic/performance/app-optimization/troubleshoot-the-optimization (R8 retrace note)
- https://developer.android.com/tools/retrace (R8 retrace)
- https://developer.android.com/studio/debug/apk-analyzer (load ProGuard mappings)
- https://developer.android.com/blog/posts/configure-and-troubleshoot-r8-keep-rules (keep rules)
- https://r8.googlesource.com/r8/+/refs/heads/main/doc/retrace.md ; https://r8-docs.preemptive.com/ (R8 renaming vs obfuscation)
- https://www.guardsquare.com/manual/tools/retrace ; https://www.guardsquare.com/manual/configuration/usage ; https://www.guardsquare.com/manual/faq (ProGuard/DexGuard)
- https://www.entrust.com/sites/default/files/documentation/datasheets/iam-dexguard-ds.pdf (DexGuard datasheet)
- https://stackoverflow.com/questions/13245623/how-does-dexguard-encrypt-classes (DexGuard author on string/class encryption)
- https://allatori.com/features.html ; https://allatori.com/doc.html ; https://allatori.com/features/string-encryption.html ; https://allatori.com/features/flow-obfuscation.html ; https://allatori.com/features/android-obfuscation.html ; https://allatori.com/faq.html (Allatori)
- https://support.preemptive.com/hc/en-us/articles/32019567664401-Understanding-Protection ; https://support.preemptive.com/hc/en-us/articles/32020004710033-String-Encryption ; https://www.preemptive.com/products/dasho/ ; https://account.preemptive.com/products/dasho/features ; https://www.preemptive.com/android-obfuscation/ (DashO)
- https://developer.android.com/reference/android/app/AppComponentFactory ; https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/core/java/android/app/LoadedApk.java ; https://utzcoz.github.io/2023/03/04/Analyze-AppComponentFactory.html ; https://dev.to/pyricau/android-vitals-diving-into-cold-start-waters-5hi6 (appComponentFactory / cold start order)
- https://source.android.com/docs/security/features/apksigning/v2 (APK signature scheme v2)
- https://support.google.com/googleplay/android-developer/answer/10183279 (Play automatic/anti-tamper protection)

**RE blogs / research**
- http://blog.lexfo.fr/dexguard.html (DexGuard class/string encryption, CL/PC decryption, end-to-end)
- https://sreverse.simpalabs.com/research/dexguard-class-encryption-analysis-stalls ; https://sreverse.simpalabs.com/research/protection (class encryption signature; runtime-loaded DEX dumping)
- https://oversecured.com/blog/does-obfuscation-protect-android-apps (ProGuard/R8 vs DexGuard categories)
- https://virusbulletin.com/virusbulletin/2014/07/obfuscation-android-malware-and-how-fight-back ; https://virusbulletin.com/virusbulletin/2019/03/vb2018-paper-android-app-deobfuscation-using-static-dynamic-cooperation (DashO string decryption) ; https://virusbulletin.com/virusbulletin/2016/01/paper-android-packers-facing-challenges-building-solutions
- https://blog.quarkslab.com/deobfuscation-recovering-an-ollvm-protected-program.html (OLLVM unflattening) ; https://blog.quarkslab.com/dji-the-art-of-obfuscation.html (SecNeo/libDexHelper packed native)
- https://rpis.ec/blog/dissection-llvm-obfuscator-p1 (OLLVM CFF) ; https://crypto.junod.info/spro15.pdf (OLLVM paper)
- https://mrt4ntr4.github.io/MODeflattener ; https://www.eshard.com/blog/d810-a-journey-into-control-flow-unflattening ; https://research.openanalysis.net/angr/symbolic%20execution/deobfuscation/research/2022/03/26/angr_notes.html ; https://research.openanalysis.net/angr/symbolic%20execution/deobfuscation/research/2022/04/13/symbolic_execution_basics.html
- https://blog.crawlex.net/blog/control-flow-flattening-string-encryption ; https://th0mas.nl/downloads/thesis/thesis.pdf (opaque predicates) ; https://raw.githubusercontent.com/malrev/ABD/master/Advanced-Binary-Deobfuscation.pdf
- https://arxiv.org/html/1907.06828v2 (automated deobf of Android native) ; https://dl.acm.org/doi/fullHtml/10.1145/3545258.3545269 (CaDeCFF) ; https://ieeexplore.ieee.org/document/9791370 (Deoptfuscator, DexGuard CFF)
- https://gods.dev/blog/unpacking-packed-apks/ ; https://haind03.github.io/posts/re-6-8-obfuscation-packers-android ; https://www.fortinet.com/blog/threat-research/defeating-an-android-packer-with-frida
- https://arxiv.org/html/2509.16340 (To Unpack or Not to Unpack — unpacker limits) ; https://ieeexplore.ieee.org/document/8490853 (DexX) ; https://link.springer.com/chapter/10.1007/978-3-319-24177-7_15 (DexHunter) ; https://par.nsf.gov/servlets/purl/10319602 (PackerGrind) ; https://lijuanru.com/publications/jss18.pdf (AppSpear)
- https://dispatchersdotplayground.hashnode.dev/unpacking-an-android-banking-trojan-the-app-that-loads-code-it-never-shipped ; https://any.run/cybersecurity-blog/ducex-packer-analysis/
- Anti-repackaging / integrity-keyed: https://tik-db.ee.ethz.ch/file/e2ba6bcc3019e242a35218be8c3297e4 (ETH encrypted bytecode, runtime-derived key) ; https://arxiv.org/html/2009.04718v3 (You Shall not Repackage!) ; https://daoyuan14.github.io/papers/TDSC21_WardenAttack.pdf ; https://dl.acm.org/doi/fullHtml/10.1145/3485832.3488021 (Repack Me If You Can) ; https://arxiv.org/html/2012.09292v1 (ARMAND) ; https://people.cs.gmu.edu/~qzeng2/papers/2019-tdsc-bomb.pdf (crypto logic bombs) ; https://faculty.ist.psu.edu/wu/papers/ssn-dsn2016.pdf (SSN) ; https://appsolid.net/docs/how-it-works ; https://appsolid.net/solutions/anti-tampering (key entanglement)

**Tools / GitHub repos**
- https://github.com/skylot/jadx (decompiler + `--deobf`)
- https://github.com/CalebFenton/simplify (smalivm generic DEX deobfuscator; https://github.com/CalebFenton/simplify/releases v2)
- https://github.com/hluwa/frida-dexdump ; https://deepwiki.com/hluwa/frida-dexdump/3-dex-extraction-process
- https://github.com/enovella/fridroid-unpacker/ ; https://github.com/TheQmaks/clsdumper
- https://github.com/FlyPhantomFly/jadx-emu-dexguard-unpacker
- https://github.com/cdong1012/ollvm-unflattener
- https://github.com/rednaga/APKiD (via MASTG-TOOL-0009)
- https://github.com/Stanislav-Povolotsky/jddlab/blob/main/skills/java-deobfuscation/SKILL.md (simplify + d2j-decrypt-string + java-deobfuscator workflow)
- https://awakewiki.org/packers/dexguard/ ; https://awakewiki.org/packers/r8-proguard/ ; https://awakewiki.org/packers/secshell/ (packer fingerprints, Frida scripts, limits)
- https://github.com/moag1000/anker-solix-api-exploration/blob/main/platform/android_manifest.md (Ijiami manifest markers)
- O-MVLL native obfuscation reference: https://obfuscator.re/omvll/ (passes: control-flow-flattening, strings-encoding, opaque-constants, indirect-call, arithmetic)

---

# Android Packers & Hardeners (加固 / Jiagu) and How to Unpack Each

*Deep-dive reference for malware analysis and reverse engineering. Covers how each packer/protector works, how to identify it, how to unpack or bypass it, runtime/root requirements, tooling, and the hard limits imposed by code-virtualization (VMP) tiers.*

---

## 0. Background: how Android packers work

A **packer** (Chinese: 加固 *jiāgù*, "hardening/reinforcement"; the shell is called a 壳 *ké*) wraps an app's real code so static tools (jadx, apktool, dex2jar) see only a loader stub. The real code is decrypted and executed at runtime. Packing is a legitimate IP-protection technique, but it is also the single most important failure mode in malware analysis, because the real bytecode never sits on disk in clear form.

### The ART self-decryption gap
Static analysis fails because static analysis never runs the code. But ART (and old Dalvik) **cannot execute DEX bytecode it cannot read** — so at some moment between "app launched" and "app usable," the honest classes must exist decrypted in process memory. That window is the analyst's lever: let the app self-unpack, then dump from memory. (Evil0ctal / gods.dev; DexHunter, NDSS'18 DroidUnpack.)

### Core mechanisms packers combine
1. **DEX encryption + runtime ClassLoader loading.** The APK ships a small `classes.dex` loader plus the real code encrypted in `assets/` or inside a `.so`. At runtime the loader decrypts it and calls `DexClassLoader` / `BaseDexClassLoader` / `InMemoryDexClassLoader`, or patches ART's class linker directly. (Quarkslab; AppSpear RAID'15.)
2. **Native unpacking stub (.so).** Decryption lives in an ELF `.so` (often ARM, loaded via `System.loadLibrary` → `JNI_OnLoad` / `.init_array`). The native layer is the weak point historically — one `.so` decrypts every app that vendor protects, so breaking it once breaks the family. (AppSpear/JSS18.)
3. **Application-class replacement.** The manifest's `android:name` is swapped for a vendor stub Application (`com.stub.StubApp`, `com.tencent.StubShell.TxAppEntry`, etc.) whose `attachBaseContext()` bootstraps decryption before any app component runs.
4. **Assets blobs.** Encrypted DEX stored as `assets/*.jar`, `*.dat`, `.so`, sometimes with non-Latin/CJK filenames to confuse tooling.
5. **Anti-dump / anti-debug / anti-hook baked in.** `mprotect` games, `ptrace` self-attach, `/proc/self/maps` and port-27042 Frida scans, TracerPid checks, emulator and root detection, signature/CRC integrity checks — all native, so Java-layer bypasses are insufficient.
6. **VMP / code virtualization (the hard tier).** Instead of merely encrypting, the packer translates Dalvik bytecode into a proprietary instruction set run by an embedded interpreter. The original bytecode is *destroyed*, not hidden; there is no dump window.

### The three generations of shells (壳的分代)
This generational model (overkazaf cookbook; echoed by many CN sources) is the single most useful mental map:

| Gen | Era | Technique | Dumped DEX looks like | Attack | Difficulty |
|-----|-----|-----------|----------------------|--------|-----------|
| **1st — whole-DEX encryption** | ~2013–2015 | Entire `classes.dex` encrypted, decrypted whole into memory, loaded via `DexClassLoader` | Complete & usable | Memory dump (frida-dexdump) | ★★☆☆☆ |
| **2nd — function/method extraction (抽取)** | ~2015–2018 | DEX shipped but method bodies (CodeItem) nulled/`nop`'d, re-filled per-method at call time | Structure intact, **method bodies empty** | Active-call unpackers (FART / Youpk) to force every method to decrypt, then re-fill CodeItems | ★★★☆☆ |
| **3rd — instruction-level VMP** | ~2018–now | Bytecode → custom VM opcodes run by a native interpreter | No standard DEX exists at any time | Reverse the VM interpreter, or abandon dumping for behavioral/API hooking | ★★★★★ |

Telltales: 1st gen opens normally in jadx; 2nd gen shows empty key functions; 3rd gen won't decompile at all. Shell `.so` size roughly tracks generation (<500KB → 0.5–2MB → >2MB). Note **multi-layer unpacking**: Bangcle, ijiami, Qihoo, and Tencent decrypt layer-by-layer during execution (Tencent the most complex), so a single memory dump often captures mostly still-packed code (SMU whole-system-emulation study).

---

## 1. First-line identification (do this before anything else)

**Critical meta-lesson:** detect the packer *before* committing to any repack workflow. `apktool b` re-assembles DEX from smali, which destroys the shell's self-integrity/layout assumptions → the runtime never decrypts → `MissingPluginException` / black screen on real devices (process alive, no crash). A repacked-and-broken APK can still *appear* to work on an emulator because integrity checks are relaxed there — never validate a repack on an emulator when a packer is involved. (inliver233/reverse-skills.)

### Mechanical checks
```bash
# DEX size: a tiny classes.dex (<~500KB-1MB) in a large APK = probably packed (it's just the stub)
unzip -l target.apk | grep classes.dex

# List .so libraries - the most obvious vendor fingerprint
unzip -l target.apk | grep '\.so$'

# DEX header: normal is "dex\n035". "legu" = Tencent; all-zeros = Bangcle/ijiami variants
unzip -p target.apk classes.dex | xxd | head -1

# Application class name (vendor stub)
aapt dump xmltree target.apk AndroidManifest.xml | grep android:name

# Automated identification (best single tool)
apkid -j target.apk     # pip install apkid ; rednaga/APKiD YARA signatures
```
Other identifier DBs/scripts: **APKiD** (rednaga, the de-facto standard), **ApkCheckPack** (moyuwa), **ApkShellMark** (Richard-Tang), and various `shellDetector.py` scripts. AWAKE wiki (awakewiki.org/packers) is an excellent structured per-packer reference.

### Master fingerprint table (Chinese packers)

| Vendor (加固) | Core `.so` | Manifest Application class | assets / markers |
|---|---|---|---|
| **Bangcle / SecNeo (梆梆)** | `libsecexe.so`, `libsecmain.so`, `libSecShell.so`; enterprise: `libDexHelper.so`, `libDexHelper-x86.so`, `libdexjni.so` | `com.secshell.secData.ShellApplication`, `com.bangcle.*` | `assets/bangcle_classes.jar`, `secData0.jar`, `assets/bangcleplugin/container.dex` |
| **Qihoo 360 Jiagu** | `libjiagu.so`, `libjiagu_art.so`, `libjiagu_x86/_x64/_a64.so`, `libprotectClass.so`, `libjgdtc*.so`, `libzeus_direct_dex.so` | `com.stub.StubApp`; loaders in `com.qihoo.util`, `com.qihoo360.replugin` | `assets/.appkey`, `classes.dat`/`classes0.dex`, `.jiagu/` dir, DEX magic `qh\x00\x01` (VIP), CJK/Thai/Odia asset filenames |
| **Tencent Legu (腾讯乐固)** | `libshella-<ver>.so`, `libshellx-<ver>.so`, `liblegu.so`, older `libshell-super.2019.so`, `libtxoprot.so` | `com.tencent.StubShell.TxAppEntry` (+`<meta-data TxAppEntry>` = real Application) | `mix.dex`/`mixz.dex` (`com.mixClass`), runtime `tx_shell/` dir, DEX header rewritten to `legu`, `com.tencent.bugly.legu.*` (appID 900015015) |
| **Tencent "御安全" / Mobile Tencent Protect** | `libtosprotection.*.so`, `libshell-superv*.so` | — | `000000011111.dex`, `o0ooo000oo0o.dat` |
| **iJiami (爱加密)** | `libexec.so`, `libexecmain.so`, `libexecoat.so`, `libijiami.so`, `libijmDataEncryption.so` | `com.shell.NativeApplication`, `com.ijiami.*` | `assets/ijiami.dat`, `IJMDal.Data`, `ijm_lib/`, `data_max_info_encrypted_*.png` |
| **Alibaba / AliProtect (阿里聚安全)** | `libmobisec.so`, `libsgmain.so`, `libsgsecuritybody.so` | — | — |
| **Baidu (百度加固)** | `libbaiduprotect.so`, `libbaidu.so`, `libbdt.so` | `com.baidu.protect.*` | `baiduprotect.jar`, `baiduprotect1.jar` |
| **NetEase Yidun (网易易盾)** | `libnesec.so`, `libnetease.so` | `com.netease.nis.wrapper.MyApplication` | `nesec.dat`, `classes.dex.ys` |
| **Naga / NagaPT (娜迦)** | `libchaosvmp.so`, `libnagavm.so`, `libddog.so`, `libnsaer.so`/`libnq.so` | `com.nagain.NagainApplication`, `com.nagapt.*` | `nagain.dat`, `classes.dex.dat` |
| **Kiwisec / 几维安全 (= SecShell lineage)** | `libkwscmm.so`, `libkwscr.so`, `libkwslinker.so` | contains `kiwi` | `kiwi.dat` |
| **ApkProtect** | `libAPKProtect.so` | — | — |
| **Dingxiang (顶象)** | `libx3g.so`, `libdxbase.so` | contains `dingxiang` | `dx_res/` |
| **Tongfudun (通付盾)** | `libegis.so`, `libNSaferOnly.so` | contains `egis` | `egis.dat` |

> Note: APKiD sometimes mislabels — SecNeo ≈ Bangcle; "UPX modified" often = ijiami; `腾讯御安全` = Mobile Tencent Protect. Cross-check with NP-Manager / ApkCheckPack.

---

## 2. Chinese packers — per-vendor

### 2.1 Bangcle / SecNeo (梆梆安全)
- **How it works / tier:** one of the earliest CN packers. Free/older tiers are **1st-gen whole-DEX encryption**: encrypted DEX lives in `assets/` (`bangcle_classes.jar`), native lib (`libsecexe.so`/`libSecShell.so`) decrypts and writes a temporary `classes.jar`→`classes.dex`, loads via `DexClassLoader`. Anti-debug via ptrace, basic root/emulator detection. The enterprise `libDexHelper` lineage adds extraction/VMP. The vendor evolved into SecNeo → SecShell (Kiwisec), far more sophisticated (DxShield-class, with VMP).
- **Identify:** `libsecexe.so`+`libsecmain.so`+`libSecShell.so`; `assets/secData0.jar`, `bangcle_classes.jar`.
- **Unpack:** Easy for classic Bangcle. The historic weakness: capture the moment the (packed) `classes.jar` is restored to the (unpacked) `classes.jar` in the temp dir and copy it (Springer structural-analysis paper). Modern approach: hook libc file ops or dump `/proc/<pid>/maps`; **frida-dexdump handles it with no special config**. Classic dedicated tool: **DexExtractor** (lambdalang/PeterDing, "anti-bangbang") — replaces `libdvm.so`/monitors the dalvik Application tag to catch the dropped DEX.
- **Root/runtime:** rooted device or emulator; frida-dexdump needs frida-server (root) or a repackaged gadget.

### 2.2 Qihoo 360 Jiagu (360加固保)
- **How it works / tier:** free, extremely common in both legit CN apps and malware (banking trojans, trojanized clones via AppCloner+Jiagu). Multi-layer DEX encryption; native decryption in `libjiagu.so`. Qihoo **re-implements class-definition in native code** (`libjiagu.so` defines classes instead of calling `dvmDefineClass`), so it doesn't rely on standard runtime functions. Advanced mode is **2nd-gen function-level encryption**: each method body is encrypted and decrypted only on first call. The shell is **transient** — libjiagu loads, decrypts, then unloads itself and may not even appear in `/proc/self/maps` at check time → memory dumps taken too early/late miss the DEX.
  - Runtime loading: `com.stub.StubApp` replaces Application → `attachBaseContext()` extracts `libjiagu.so` from assets to `.jiagu/` → `System.load()` → `interface5()` decrypts/loads real DEX → `interface7()` swaps the Application class in the framework. 60+ obfuscated native methods (`n0000`, `n0001`…). XOR string obfuscation in stubs (1-byte key, often `0x10`). Hidden-API bypass on Android 9+ via reflection (`mHiddenApiWarningShown=true`). Anti-memory-dump via `mprotect` manipulation.
- **Identify:** `libjiagu*.so`, `libprotectClass.so`, `libjgdtc*.so`; `com.stub.StubApp` + `com.qihoo.util`; `assets/.appkey`, `.jiagu/`.
- **Unpack:**
  - *Standard (1st-gen):* hook `JNI_OnLoad`/`dvmLoadNativeCode` or monitor temp-file creation in app data; or just `frida-dexdump -U -f pkg --deep`. For the full suite, hook native `interface5()`/`interface7()` and dump the decrypted DEX buffer before load (frida-dexdump may miss dynamically-decrypted resources because the native lib intercepts asset/resource loading).
  - *Function-level mode:* force class init so every method decrypts (enumerate loaded classes, reflect `getDeclaredMethods`, `setAccessible`), then dump; or use **FART/Youpk** active-call to force CodeItem re-fill (see §5).
- **Difficulty:** Medium (standard) → Hard (function-level). **Repack caveat:** scrub `libjiagu*`, `.jiagu`, `libzeus*` from assets before rebuilding from a recovered DEX, or runtime conflicts; and the app may self-check for the packer's presence.

### 2.3 Tencent Legu (腾讯乐固)
- **How it works / tier:** the most widely used CN packer, free, integrated with Tencent's distribution. AES DEX encryption, decrypted in memory by the native shell (`mmap`/`mprotect`); the real code exists only in memory. `TxAppEntry.attachBaseContext()` loads the shell, `load()` injects decrypted classes, `runCreate()` delegates to the real `onCreate()`. Overrides `getPackageName()` with stack-trace inspection to force its ContentProviders to initialize before the app's. Anti-analysis: ptrace self-attach, emulator detection, **anti-Frida** (port 27042 scan, `/proc/self/maps` `frida-agent` string scan, named-pipe `/proc/self/fd` checks), native string encryption, code-segment checksumming. Multi-layer (among the most complex per SMU study).
- **Identify:** `com.tencent.StubShell.TxAppEntry` + `<meta-data TxAppEntry>`; `libshella-<ver>.so`+`libshellx-<ver>.so`; `mix.dex`/`mixz.dex`; DEX header rewritten to `legu`; `tx_shell/` runtime dir; `com.tencent.bugly.legu.CrashReport`. Version from `.so` suffix or `TxAppEntry.c()`.
- **Unpack:** static not feasible (in-memory decrypt). Dynamic: hook `DexClassLoader`/`InMemoryDexClassLoader` and dump after native decrypt, or `frida-dexdump` memory-header scan, or dump decrypted regions from `/proc/<pid>/maps`. First **bypass anti-Frida**: hook `open`/`read` on `/proc/*/maps` and rewrite `frida`/`gadget` strings; intercept `connect` and null out port 27042; run frida-server on a non-standard port with a renamed gadget. Dedicated: **TUnpacker** (DrizzleRisk).
- **Difficulty:** Medium. Root required for frida-server.

### 2.4 iJiami (爱加密)
- **How it works / tier:** commercial, free + paid tiers. Legacy = simple whole-DEX encryption (easy). **v4 is one of the toughest CN shells**, stacking four layers plus heavy anti-analysis:
  1. **Native-loader packing:** `libexec.so`/`libexecmain.so` packed with a UPX-derived **NRV2E** stream + per-literal-byte XOR `0x50` (defeats stock `upx -d` and "is this UPX?" tooling). Position-independent `DT_INIT` bootstrap bypasses the linker; raw `mmap` via `int 0x80`/`sysenter`.
  2. **`.rodata` string obfuscation:** XOR with 16-byte ASCII pad `` c1xsFn`:u[_HiD@r ``, pad resets per NUL-terminated record.
  3. **`ijiami.dat` container:** zlib+PKZIP under the cipher, MD5 integrity tag in header `[0x08:0x28]`.
  4. **DEX cipher = a two-library Dalvik-style bytecode VM** with per-80-byte-chunk key derivation — i.e., a real VMP tier, not just encryption.
  - Native re-implements special method parsing in `libexec.so` (re-parses methods with valid instruction offsets before class definition — PackerGrind). Anti-hook: `RegisterNatives` bypass via `FromReflectedMethod` + direct ART `entryPointFromJni` patching; custom inter-library symbol resolver (dlsym bypass); bundled SandHook+Xposed used privately; OLLVM; build-prop fingerprint loops; `fork+ptrace` cross-process cooperation; a ~60MB stack-probe loop that hangs naive Unicorn/Qiling harnesses. SM4 (GM/T 0002-2012) used for PNG-asset protection (key `vityThread$Packa`), separate from the DEX cipher.
- **Identify:** `libexec.so`(~1MB)+`libexecmain.so`(~65KB)+`libexecoat.so`; `assets/ijiami.dat`; hash-prefixed JNI exports + a no-op `ijiami` export; `core` 32-byte struct export.
- **Unpack:** legacy → runtime DEX dump (frida-dexdump/FART). v4 primary path: runtime DEX dump after the VM decrypts chunks; secondary: Frida intercept on wrapper natives; pure-static requires reversing the NRV2E stub (patch out the stack-probe loop) and the bytecode-VM cipher — very hard.
- **Difficulty:** Easy (legacy) → Hard (v4).

### 2.5 Alibaba / AliProtect, Baidu, NetEase Yidun, Naga, Kiwisec, ApkProtect
- **Ali (`libmobisec.so`, `libsgmain.so`):** Hard; whole-DEX + extraction, deep multi-layer. Hook ClassLoader + deep memory scan; FART for extraction.
- **Baidu (`libbaiduprotect.so`):** Medium; DEX encryption + partial VMP. Runtime dump; FART for extracted methods.
- **NetEase Yidun (`libnesec.so`):** ★★★★★ — deep VMP + kernel-level anti-debug, full anti-Frida. Often **not worth dumping**; prefer API hooking / dynamic analysis.
- **Naga / NagaPT (`libchaosvmp.so`, `libddog.so`):** 2nd/3rd gen, deep VMP + custom SO. FART + VMP reversing in IDA.
- **Kiwisec / 几维安全 (`libkwscmm.so`):** VMP is the core scheme; SecShell lineage. VMP reversing / runtime hooking.
- **ApkProtect (`libAPKProtect.so`):** older; per NDSS'18 DroidUnpack it loaded the original DEX more directly than peers (did not randomize function names the way others do) — generally easy, runtime dump.

`apkprotect`, `Ali`, `Bangcle`, `ijiami`, `Qihoo`, `Tencent` were the six packers characterized in the UC Riverside **DroidUnpack** (NDSS'18) whole-system-emulation study, which documented their multi-layer and native-code hiding behaviors.

---

## 3. Commercial / Western protectors

### 3.1 Guardsquare DexGuard (Belgium)
- **How it works / tier:** build-time **Gradle plugin** (extends ProGuard/R8; needs source). Layers: name obfuscation (aggressive `o`/`oo`/`ooo` single-char classes), **string encryption** (literals become decrypt method calls `ooo.o("...")` — XOR/AES/custom, keys from class/method names), **class encryption** (classes encrypted, loaded by custom ClassLoader), resource/asset encryption, optional **code virtualization** (proprietary bytecode + embedded interpreter, like Virbox but different ISA), native obfuscation, tamper detection (signature/DEX checksum/native integrity → crash or silent corruption), environmental checks (root/emulator/debugger/Frida/Xposed), native SSL pinning. DexGuard 8.3+ introduced class encryption (effectively packing) and code virtualization as the outer static-analysis defenses.
- **Key defensive property — polymorphic builds:** every build is structurally unique (different keys, class names, decryption routines, control flow). A Frida script for build A fails on build B. Unlike DexProtector/CN packers, **no universal unpacking script transfers across samples** — each campaign/wave requires separate effort.
- **Identify:** APKiD `obfuscator/packer : DexGuard`, `anti_disassembly`/`anti_vm : DexGuard`; `o`/`oo`/`ooo` string-decrypt classes; `dexguard-project.txt`/`dexguard-release.txt` in source; methods returning strings instead of literals. Recognizable by its runtime **Class Manager (CM)** resolving class/method names (Lexfo, JEB blogs).
- **Unpack:** RASP bypass first (block `System.exit`/`Runtime.exit`, root/Frida checks); then **frida-dexdump** for encrypted classes after the ClassLoader loads them; **Frida-based string decryption** by hooking the per-build decrypt method; JADX+Frida combined. Code-virtualized methods: not cleanly recoverable (see §6).

### 3.2 Licel DexProtector (US/Licel)
- **How it works / tier:** **post-build** tool (operates on compiled APK/AAB/AAR/IPA — no source), EMVCo-certified, heavy in banking/fintech. Multi-stage native chain: `libdpboot.so` → `libdexprotector.so` (custom ELF loader decrypts payload) → `libdp.so` (32-byte master key + vtable hooking). **Signature technique: asset vtable hooking** — `libdp.so` rewrites the vtable of `android::_FileAsset` in `libandroidfw.so` so all asset reads are transparently decrypted. Class/DEX encryption (bundled as `assets/classes.dex.dat`, decrypted to temp `.odex`/`.dat` and loaded via custom loader). **Hide Access**: method/field calls replaced with native bridge `LibX.i(0x42,...)` where the index resolves against decrypted `assets/dp.mp3` — hides the call graph from jadx/Ghidra (native `invokedynamic`). String encryption with white-box crypto (**vTEE CryptoModule**). Full RASP (ptrace, TracerPid, JDWP, IDA/GDB/JEB/LLDB sigs, anti-Frida/Xposed/Substrate, root/emulator/cloning). **Anti-tamper = key-derived**: tampering makes keys wrong → garbage decryption rather than an explicit check (harder to patch out).
- **Identify:** APKiD `packer/obfuscator : DexProtector`; regex `lib/(arm|x86).*/libdexprotector\.[A-Za-z0-9.]{2,16}\.so`; `libdpboot.so`/`libdp.so`; `assets/dp.mp3`, `dp.arm-v8.so.dat` etc.; `META-INF/MANIFEST.MF` → `Protected-By: <ver> DexProtector (<date>)`; `dexpro-build.properties`.
- **Unpack:** RASP bypass (block exits) → **hook `unlink`, return 0** so decrypted temp DEX/odex stay on disk → hook `android_dlopen_ext` to catch payload load → **frida-dexdump** memory scan after decryption. Recover Hide-Access call graph by hooking the native bridge and logging index→method resolutions; decrypt `dp.mp3` via the recovered master key. One sample's native reversing transfers to all DexProtector apps (deterministic output, unlike DexGuard). vTEE white-box keys resist memory dumping.

### 3.3 Virbox Protector (SenseShield, China) — hardest commercial
- **How it works / tier:** commercial, offers DEX encryption **and true DEX virtualization**. Virtualized methods: original Dalvik bytecode **extracted and destroyed**, replaced by a proprietary ISA executed by a native interpreter in `libvirbox_*.so`. Per-build-randomized opcode table (no universal disassembler), variable-width instructions, threaded-dispatch interpreter (each handler jumps to the next → IDA/Ghidra can't resolve indirect targets; CFG appears as disconnected blocks), separate VM register file, developer-selectable per-method virtualization. Plus `.text` encryption, symbol stripping, function virtualization in native, and full RASP (dual-session ptrace anti-inject, TracerPid, IDA/gdb/jeb/lldb detection, anti-Frida/Xposed, emulator/root/cloning, signature + file-integrity). Stub app `v<hex>.app` with obfuscated JNI `I<hex>_NN` methods.
- **Identify:** `libvirbox_a32/a64/x86/x64/m64.so`; hex stub package; `"virbox"` string; `I<hex>_NN` native method signatures.
- **Unpack (limited):** frida-dexdump recovers only the stub DEX and any **non-virtualized** methods (and sometimes the encrypted original, unusable). It **cannot** recover virtualized methods — there is no DEX form. Options: (1) RASP bypass (block `System.exit`/`Runtime.exit`/`killProcess`, patch `/proc/*/maps` and TracerPid reads); (2) observe **VM boundary crossings** via JNI hooking (the few points where real data flows between VM and ART); (3) the demanding path — hook the native dispatch loop and reconstruct opcode semantics per-sample (scan `.text` for the dispatch pattern, log opcodes). Behavioral analysis usually beats recovery. **Hardest commercial packer to unpack.**

### 3.4 Appdome (no-code RASP/shielding)
- **How it works:** cloud/CI no-code, no-SDK post-build fusion. **ONEShield** app shielding + **TOTALCode** obfuscation + anti-tampering (blocks method/function/API hooking, patching, library loading, re-packaging/re-signing) + anti-debugging (JDWP disconnect, "app misbehaves unpredictably then terminates" under debugger/injector) + Threat-Events telemetry. It's a layered RASP wrapper more than a DEX-encryption packer.
- **Identify:** Appdome adapter/fusion artifacts in the APK; its injected libs. (AWAKE lists an Appdome packer page.)
- **Bypass:** RASP neutralization (block termination paths, defeat anti-debug/anti-hook at native level, handle integrity checks); DEX itself is generally not VM'd, so dumping plus RASP bypass is the route. Very hard in practice due to layered, updated detections.

### 3.5 Promon SHIELD (Norway) — RASP, not a DEX packer
- **How it works / tier:** **RASP, not a packer** — dominant in European banking (>50% of leading FIs). Does **not** encrypt DEX (classes.dex is readable in jadx; strings are externalized to native). Injects a single large native library (randomized name) loaded before everything via `.init_array` (runs before `JNI_OnLoad`), which unpacks its own encrypted `.text`, resolves imports via `dlsym`/direct syscalls (`SVC 0`), decrypts `config-encrypt.txt`/`pbi.bin`, and runs checks natively. Bridge class exposes `native String mXXX(int)` (string-by-index) and `native void mXXX(Class,int)` (class init by ID); library name is XOR-encrypted before `System.loadLibrary`. Defenses: ptrace lock (fork child watchdog + `prctl(PR_SET_PTRACER)` + `PR_SET_DUMPABLE,false`), JDWP kill (patches `JdwpState::HandlePacket`), 20+ root checks + `inotify` dir watches, Frida/Xposed/Substrate memory scans + page-integrity, emulator detection, repackaging detection via `openat` syscall on `base.apk` + signing-block parse, overlay detection, screen-capture blocking, OLLVM native obfuscation.
- **Identify:** APKiD `packer : Promon Shield` (segment-based, not filename); randomized `lib*.so` (legacy `libshield.so`), `config-encrypt.txt`, `pbi.bin`; readable DEX with missing strings + indexed native string retrieval.
- **Bypass:** since DEX isn't encrypted, "unpacking" means **defeating RASP**: enumerate native string indices via Frida; bypass the ptrace lock; bypass root/repackaging checks; patch the native library; or Magisk/Zygisk-based stealth injection. Everything is native, so Java-layer hooks alone are insufficient.

### 3.6 Arxan / Digital.ai (US) — guard network
- **How it works / tier:** post-compile protection injected into the binary (Java/Kotlin + native). Core is the **Guard Network**: a mesh of interdependent **Guards** — Checksum (integrity hash over code range), **Repair** (restore tampered bytes), Anti-Debug, **Damage** (corrupt attacker state during dynamic analysis), Notification (phone home/alert), State. Guards checksum *other guards*, so NOP-ing one triggers others (defend-detect-react; removing guard A trips guard B which activates repair/damage guard C). Plus control-flow flattening, opaque predicates, stack-based obfuscation, symbol stripping, string encryption interleaved with guards, **TransformIT white-box crypto** (key fused into lookup tables, never in memory in standard form), continuous cyclic CRC, signature verification. Anti-debug: ptrace self-attach, TracerPid polling, timing checks (single-step detection), JDWP, breakpoint scanning (0xCC/BKPT), signal-handler hooks.
- **Identify:** APKiD `obfuscator : Arxan (GuardIT)`; `Lcom/arxan/guardit` DEX path; `libAppProtection.so`; fragmented basic blocks + opaque predicates; scattered guard stubs; ELF section anomalies from post-compile injection.
- **Bypass:** very hard — there's no single unpacking stub. Needs guard-aware work: identify/bypass CRC guards (hook the checksum routine or freeze the checked region), Zygisk-Frida stealth injection, timing-aware hooking (avoid tripping timing guards), and binary patching that accounts for repair guards (patch the repair source too). TransformIT keys resist memory dumping.

---

## 4. Memory-dump unpackers (1st-gen, and general)

The workhorse approach: let the app self-decrypt, then grab DEX from memory.

- **frida-dexdump** (hluwa, archived) — scans process memory for DEX magic (`dex\n035\0`/`039`), dumps all; deep/fuzzy search for broken headers; cross-version. `pip install frida-dexdump; frida-dexdump -U -f pkg -o out/ [--deep]`. Needs frida-server (root) or embedded gadget. Best general-purpose 1st-gen tool.
- **fridroid-unpacker / frida-unpack / Frida-Android-unpack** (enovella, dstmath, xiaokanghub) — hook `OpenMemory`/`OpenCommon` in `libart.so`/`libdexfile.so`, get the in-memory DEX address, compute size, dump. Tested against Jiagu, DexProtector, DexGuard, Yidun, Tencent Legu, Mobile Tencent Protect (Android 4.4–11). Fortinet's "Defeating an Android Packer with FRIDA" is the canonical writeup.
- **BlackDex** (CodingGay) — runs **on the phone itself**, no root/PC/env needed; supports Android 5.0–12; uses a VM/instruction-回填 approach, handles 32/64-bit; "unpack an installed or uninstalled APK in seconds." Zero-config but hit-or-miss on hardened shells.
- **drizzleDumper** (DrizzleRisk) — memory-search based: finds pid via `/proc/<pid>/cmdline`, forks a child, `ptrace`-attaches, memory-searches, dumps DEX. Companions **TUnpacker** (Tencent), **BUnpacker** (Bangcle). Root required.
- **DexExtractor** (lambdalang/PeterDing) — anti-Bangcle; modified `libdvm.so` / monitors the dropped DEX (Dalvik era).
- **ZjDroid** (Xposed, pre-2015), **dexdump** (smartdone, Xposed, pre-2018) — legacy Xposed dumpers.
- **eBPFDexDumper** (LLeavesG) — eBPF + process-memory reads: stealth (no injection), passive dump + auto-repair of DEX and native `.so` (rebuilds section headers from `.dynamic`, recovers dynamically-registered JNI symbol names via `RegisterNatives` xrefs). Good against anti-Frida.
- **CheckPointSW/android_unpacker** (Makkaveev/Bashan, DEF CON 25) — patched AOSP emulator that hooks DexFile constructors and dumps.
- **overkazaf/unpack** (2026) — multi-engine orchestrator (Memory/Frida/eBPF) + 10-step DEX repair, claims 24 vendors. **DPT-Shell/unpacker-by-fahad** — static restore for DPT-format + 360 Jiagu/LSParanoid/PairIP.

**Direct dump when hooks are detected:** `Root + dd` on `/proc/<pid>/mem` guided by `/proc/<pid>/maps` is the most reliable fallback when the shell detects Frida.

---

## 5. Active-call unpackers (2nd-gen / function-extraction shells)

When method bodies (CodeItem) are extracted and only re-filled per-call, a whole-DEX memory dump yields **empty methods**. Solution: **force every method to execute** so the shell re-fills each CodeItem, dumping bytecode at the right moment. This is "active call" (主动调用) vs "passive call."

### FART (Fart Android Runtime) — hanbinglengyue, 2019
- **Mechanism:** a **modified AOSP/ART** (originally Android 6.0; CYRUS-STUDIO ports to 10). Three steps:
  1. **Whole-DEX dump** from memory (get the real ClassLoader → reflect to the `DexFile` struct → `Begin()`/`Size()` → write out).
  2. **Active call every method** of every loaded class, forcing CodeItem decrypt/re-fill, then `dumpMethodCode`.
  3. **Re-fill** extracted method bodies into the dumped DEX (5-tuple: name, method_idx, offset, code_item_len, ins/base64).
- **Clever trick:** `myfartInvoke(ArtMethod*)` calls `ArtMethod::Invoke(self=nullptr, ...)`; ART's `Invoke` checks `if (self==nullptr) { dumpArtMethod(this); return; }` — so a null `self` means "this is a FART active call → dump and don't actually run." CodeItem address is `ArtMethod->dex_code_item_offset_` (`GetCodeItemOffset()`), version-dependent.
- **Dump points:** `interpreter.cc Execute()` entry (passive, via `<clinit>`) **and** the active-call `Invoke` hook.
- **Requirements:** rooted device with the **custom FART ROM** (defeats dex2oat AOT so methods stay interpreted); app granted external-storage write (dumps to `/sdcard/fart/`). Output: `_dexfile.dex` (reference) + per-method `.bin` CodeItems for manual/auto re-fill.
- **Limit:** FART's dump depth stops at `ArtMethod::Invoke`. Shells that only decrypt the method body **after** execution begins (e.g., a `goto`→`invoke-static`→`goto` prologue that restores the body mid-execution) defeat FART — hence deeper variants.

### Youpk (Youlor/unpacker) — ART active-call, deeper
- Combines Fupk3 + FART ideas; pushes the dump point deeper — into the **switch interpreter, before each assembly instruction executes**, dumping the CodeItem there (can wait a few instructions for per-instruction-decrypt shells). Flow: dump DEX from memory → build full active-call chain → dump CodeItems → merge (modified google `dx`) via `dexfixer.jar`. Claims Ijiami support. **Only ships a Pixel 1 (sailfish) flash image** — hardware-locked. Practical caveat (arxiv 2509.16340): on an Ijiami test set, Youpk failed to dump in ~86% of apps even with extended waits, and some dumps were incomplete/native-dependent — modern DexLoader-hooking disrupts it.

### FUPK3 (F8LEFT) — semi-automatic, Android 4.4.4 (KTU84P), Nexus 5 only. Archived; modern shells added anti-FUPK3. "思路比方法重要" — change its signatures (export names, config filenames, magic) to revive it.

### FartExt / FART10 and other deeper variants push the active-call depth past `Invoke` for shells that decrypt after entry.

**Academic active-call / instrumented-ART unpackers:** DexHunter (2015, DVM+ART, hooks class loading), AppSpear (RAID'15/JSS'18, bytecode decrypt + DEX reassemble), PackerGrind (adaptive, TSE'22), DexX (double-layer, 2018), Happer (hardware-assisted via ARM ETM+HBRK, 2021 — resists anti-dump because it traces instead of injecting), Gupacker (2025, generalized, customized AOSP, handles mixed packers), DroidUnpack (NDSS'18, whole-system emulation).

---

## 6. LIMITS — what cannot be cleanly dumped

1. **Code virtualization / VMP (3rd-gen, Virbox, DexGuard-virtualized methods, Naga, Kiwisec, Yidun, ijiami-v4 VM cipher).** The original Dalvik bytecode is *converted and destroyed* — it never exists in DEX form at any instant. There is **no dump window**. frida-dexdump/FART/Youpk recover only the stub and non-virtualized methods. Recovery requires reversing the VM interpreter per-sample: extracting the (per-build-randomized) opcode→handler table, handling variable-width instructions and threaded dispatch, writing a custom IDA/Ghidra processor module. This is days-to-weeks of effort per sample and often **not worth it** — pivot to behavioral analysis: hook VM↔ART boundary crossings (JNI), intercept network/crypto APIs, trace sensitive sinks.

2. **Per-method / per-instruction decrypt after `Invoke`.** Shells that restore the body only after execution begins beat FART's `Invoke`-depth dump; need FartExt/Youpk-style interpreter-level depth, and even then incomplete.

3. **White-box crypto (DexProtector vTEE, Arxan TransformIT).** Keys never appear in standard form in memory; full memory access + debugger control is insufficient — you must reverse the mathematical transform / lookup tables.

4. **Guard-mesh integrity (Arxan).** No single stub to pull; patching trips interdependent checksum/repair/damage guards. Requires guard-aware, timing-aware patching.

5. **Polymorphic builds (DexGuard).** No reusable script across samples; each build re-analyzed from scratch.

6. **Multi-layer, transient shells (Jiagu transient unload; Tencent/Bangcle/ijiami/Qihoo layer-by-layer).** A single mistimed dump captures still-packed code; must time the decryption window or use active-call to force full coverage.

7. **Coverage gaps in active-call.** Passive dumping misses never-called methods; active-call improves coverage but accuracy depends on call-chain depth and can still miss native-ized methods (packers can turn selected DEX methods into JNI-invoked native code — those aren't recoverable as DEX at all).

8. **Post-dump obfuscation.** A recovered DEX may still be name/string/control-flow obfuscated — dumping ≠ readable code (deobfuscate with jadx `--deobf`, dex2jar+Procyon, JEB, or Frida tracing).

9. **RASP must fall first.** On every modern commercial protector, anti-debug/anti-Frida/anti-root/anti-repackaging terminate the process before any dump — RASP bypass (block `System.exit`/`Runtime.exit`/`killProcess`, patch `/proc/*/maps` & `/proc/self/status` TracerPid reads, defeat port/pipe scans) is the mandatory prerequisite.

---

## 7. Decision workflow

```
Identify (apkid + .so/manifest/assets)  ──► Not packed ──► jadx directly
   │
   ├─ 1st-gen (whole-DEX)      ──► frida-dexdump / BlackDex / dd from /proc/<pid>/mem ──► jadx
   ├─ 2nd-gen (extraction)     ──► FART / Youpk active-call ──► re-fill CodeItems ──► jadx
   ├─ 3rd-gen (VMP)            ──► worth it?  yes ─► reverse VM interpreter (days–weeks, per sample)
   │                                          no  ─► hook APIs / intercept crypto+network / behavioral
   └─ Commercial RASP (Promon/Appdome/Arxan)  ──► DEX often readable; bypass RASP, patch native, stealth-inject
```
Always: bypass RASP first; dump on **real hardware** (emulator integrity leniency gives false positives); scrub packer artifacts before any repack from a recovered DEX; expect residual obfuscation.

---

## Sources

- Evil0ctal / gods.dev — *Unpacking a Packed APK: Dumping DEX from Memory*: https://gods.dev/blog/unpacking-packed-apks/
- Quarkslab — *Practical Android Software Protection in the Wild (Appetizer)*: https://blog.quarkslab.com/practical-android-software-protection-in-the-wild-an-appetizer.html ; ACM CSUR full: https://dl.acm.org/doi/full/10.1145/3757735
- DroidUnpack (NDSS'18, UC Riverside): https://cs.ucr.edu/~heng/pubs/DroidUnpack_ndss18.pdf
- DexHunter (Springer 2015): https://link.springer.com/chapter/10.1007/978-3-319-24177-7_15
- AppSpear (RAID'15): https://lijuanru.com/publications/raid15.pdf ; (JSS'18): https://sjtu.lijuanru.com/sjtu/publications/jss18.pdf
- PackerGrind (TSE'22): https://cslxue.github.io/papers/packergrind-tse.pdf ; NSF copy: https://par.nsf.gov/servlets/purl/10319602
- Happer (hardware-assisted, 2021): https://ieeexplore.ieee.org/document/9519458
- DexX (double-layer, 2018): https://ieeexplore.ieee.org/document/8490853
- Gupacker (2025): https://ieeexplore.ieee.org/document/10955277
- *To Unpack or Not to Unpack* (arXiv 2025): https://arxiv.org/html/2509.16340
- SMU whole-system emulation study: https://ink.library.smu.edu.sg/cgi/viewcontent.cgi?article=9174&context=sis_research
- PackDiff (FSE'22): https://dl.acm.org/doi/10.1145/3540250.3558969
- Virus Bulletin VB2014 — Android packers: https://www.virusbulletin.com/virusbulletin/2016/01/paper-android-packers-facing-challenges-building-solutions
- Fortinet — *Defeating an Android Packer with FRIDA*: https://www.fortinet.com/blog/threat-research/defeating-an-android-packer-with-frida
- DEF CON 22 (Strazzere/Sawyer, Protection Level 0): https://www.defcon.org/images/defcon-22/dc-22-presentations/Strazzere-Sawyer/DEFCON-22-Strazzere-and-Sawyer-Android-Hacker-Protection-Level-UPDATED.pdf
- DEF CON 25 (Makkaveev/Bashan, Unboxing Android): https://media.defcon.org/DEF%20CON%2025/DEF%20CON%2025%20presentations/DEF%20CON%2025%20-%20Slava-Makkaveev-and-Avi-Bashan-Unboxing-Android-UPDATED.pdf
- overkazaf 逆向 Cookbook — 加固厂商识别: https://overkazaf.github.io/reverse_engineering/android/01-recipes/anti-detection/app_hardening_identification
- funsiooo — 加固壳原理: https://funsiooo.github.io/2024/02/16/移动安全-Android%20APP%20加固壳原理
- juejin 加固特征完整列表: https://juejin.cn/post/7273685263842820152
- crifan — 判断加固方案: https://crifan.github.io/android_re_static_analysis/website/by_file_type/for_dex/crack_export_dex/check_shell_provider.html
- DragonJAR Android-Pentesting-Skill — packing-unpacking.md: https://github.com/DragonJAR/Android-Pentesting-Skill/blob/main/references/packing-unpacking.md
- inliver233/reverse-skills — 05-packers.md: https://github.com/inliver233/reverse-skills/blob/main/references/05-packers.md
- tyrusrc — APK unpacking (packers): https://tyrusrc.github.io/learnfromscratch/learn/topics/mobile/apk-unpacking/
- PiRogue — static analysis of malicious apps: https://pts-project.org/guides/g5/
- AWAKE wiki packers index: https://awakewiki.org/packers/ — Qihoo 360 Jiagu: https://awakewiki.org/packers/qihoo-360-jiagu/ · Tencent Legu: https://awakewiki.org/packers/tencent-legu/ · Bangcle (SecNeo): https://awakewiki.org/packers/bangcle/ · iJiami: https://awakewiki.org/packers/ijiami/ · DexProtector: https://awakewiki.org/packers/dexprotector/ · DexGuard: https://awakewiki.org/packers/dexguard/ · Virbox: https://awakewiki.org/packers/virbox/ · Promon SHIELD: https://awakewiki.org/packers/promon/ · Arxan (Digital.ai): https://awakewiki.org/packers/arxan/
- APKiD (packer YARA): https://github.com/rednaga/APKiD ; packers.yara: https://github.com/rednaga/APKiD/blob/master/apkid/rules/apk/packers.yara ; Chinese-protector detection issue: https://github.com/rednaga/APKiD/issues/389
- ApkCheckPack vendor coverage: https://deepwiki.com/moyuwa/ApkCheckPack/4.2-vendor-coverage ; ApkShellMark: https://github.com/Richard-Tang/ApkShellMark ; check_APPPacker: https://github.com/ppu-zengxin/check_APPPacker ; ApkVulCheck shellDetector: https://github.com/zsdlove/ApkVulCheck
- Guardsquare DexGuard: https://www.guardsquare.com/dexguard ; code virtualization: https://www.guardsquare.com/blog/dexguard-introduces-code-virtualization-android ; fact sheet: https://www.guardsquare.com/hubfs/Website/Resources/Fact%20sheets/NEW_factsheet-DexGuard-2024.pdf
- Lexfo — Reversing DexGuard: https://blog.lexfo.fr/dexguard.html ; JEB — reversing an Android protector: https://www.pnfsoftware.com/blog/reversing-android-protector-encryption/
- Licel DexProtector: https://licelus.com/products/dexprotector ; Android docs: https://licelus.com/products/dexprotector/docs/android ; Romain Thomas — A Glimpse Into DexProtector: https://www.romainthomas.fr/post/26-01-dexprotector/
- DexMonitor (ASU): https://sefcom.asu.edu/publications/dex-mon-access18.pdf
- Promon SHIELD: https://promon.io/products/shield-mobile ; Appdome RASP: https://www.appdome.com/mobile-app-security/mobile-rasp-and-app-shielding ; Digital.ai Android protection: https://digital.ai/products/application-security/application-security-for-android ; Arxan hardening docs: https://docs.digital.ai/arxan-security/docs/what-is-application-hardening
- Tools: frida-dexdump https://github.com/hluwa/frida-dexdump · BlackDex https://github.com/CodingGay/BlackDex · drizzleDumper https://github.com/DrizzleRisk/drizzleDumper · DexExtractor https://github.com/lambdalang/DexExtractor · fridroid-unpacker https://github.com/enovella/fridroid-unpacker · frida-unpack https://github.com/dstmath/frida-unpack · eBPFDexDumper https://github.com/LLeavesG/eBPFDexDumper · android_unpacker https://github.com/CheckPointSW/android_unpacker · overkazaf/unpack https://github.com/overkazaf/unpack · UnpackShellScripts https://github.com/axhlzy/UnpackShellScripts
- FART: https://github.com/CYRUS-STUDIO/FART ; FART process analysis (EN): https://boardor.com/blog/analysis-of-the-android-fart-unpacking-process ; luoyesiqiu FART流程: https://luoyesiqiu.github.io/2021/04/03/Android-FART脱壳机流程分析/ ; kanxue FART原创: https://bbs.kanxue.com/thread-252630.htm ; CYRUS FART主动调用组件: https://cyrus-studio.github.io/blog/posts/fart-主动调用组件深度解析破解-art-下函数抽取壳的终极武器 ; FartExt/FART10: http://missking.cc/2021/07/26/fartext/
- Youpk / unpacker: https://github.com/Youlor/unpacker (mirror https://github.com/Youlor/Youpk) ; FUPK3: https://github.com/F8LEFT/FUPK3
- CN tool roundup: https://www.cnblogs.com/micro-chen/p/17626960.html ; 腾讯云 FART 全链路: https://developer.cloud.tencent.com/article/2680281

---

# 04 — Android Runtime-Environment Integrity: Root, Magisk, Attestation & Hook Detection, and How Each Is Defeated

> Scope: Android client-side anti-tampering / RASP controls and the publicly documented techniques used by penetration testers and security researchers to analyse and bypass them. Primary sources are OWASP MASTG (MASVS-RESILIENCE), the official Android developer/AOSP documentation, XDA, and open-source GitHub projects. Everything here is standard mobile-pentest material (OWASP explicitly ships "Bypassing Root Detection", "Reverse Engineering Tool Detection", and Frida-bypass demos). Where a control is *not* locally bypassable (hardware-backed STRONG integrity, server-side attestation verification), that is stated plainly.
>
> Golden rule that recurs in every section: **a check that runs and is evaluated on the client can always be defeated by someone who controls the device; a check whose verdict is produced by hardware and evaluated on a server cannot.** OWASP states this directly in MASTG-TECH-0144: *"Server-side validation cannot be bypassed using client-side techniques."*

---

## 0. The threat model and the arms-race, in one page

Every control below is a *cost-raising* measure, not a wall. OWASP's own best-practice page (MASTG-BEST-0030) opens by saying root detection "is a cost raising measure and it is bypassable, so it should be used only when rooted device risk materially impacts the app," and recommends **layering**: scatter many checks, place them near sensitive operations rather than a single gate, mix Java/native/property/process checks, and back them with **backend enforcement**.

The hiding arms race, summarised from the *android-security-handbook* (ch. 62) and the SANS 2026 study:

| Era | Hiding technique | How it was defeated |
|---|---|---|
| ~2013–2016 | Rename `su`, hide SuperSU app | Check many paths, check `PackageManager` |
| 2016–2018 | MagiskHide: unmount in target namespace | Read `/proc/self/mountinfo` for leftovers; detect the unmount itself |
| 2018–2020 | Property spoofing + basic SafetyNet | Google moved SafetyNet to hardware-backed attestation |
| 2020–2022 | MagiskHide removed; DenyList + Zygisk | Detection moved to Zygote memory inspection & native scanning |
| 2022–present | Play Integrity w/ hardware attestation | **Not defeated on the client** — the verdict is computed server-side from a TEE signature |

Practical consequence (handbook, §3.10): on a modern device with hardware-backed attestation that is checked properly, local hiding **loses**. Realistic pentest fallbacks are an older device without hardware attestation, an emulator with a patched image, a client-provided build with checks disabled, or a negotiated scope exception.

Two independent 2026 field results anchor this:
- **SANS 2026**: static file-based root detection failed in 2/7 scenarios (renamed Magisk manager; NoHello unmounting root binaries), but heuristic RASP (freeRASP) caught root in all 7. Play Integrity's **basic** verdict held across all 7 bypasses, and the stricter **device** verdict blocked *every* spoofing tool (Play Integrity Fork v16, PIF [INJECT] v4.4) on Android 16. Shamiko failed to mask root on Android 16 and even tripped the static check.
- **Promon 2024**: only ~2% of the 150 most-used Android apps detect even an *unmodified* Frida.

---

## 1. Root Detection

### 1.1 How it works

Root detection on Android is broadly defined (MASTG-KNOW-0027) to include detecting custom ROMs, not just `su`. The common signal families:

**(a) File / binary existence.** The most widely used technique. Look for rooting-app artifacts and `su`/`busybox` binaries at known paths:
```
/system/app/Superuser.apk        /sbin/su              /system/xbin/su
/system/etc/init.d/99SuperSUDaemon /system/bin/su       /system/xbin/busybox
/dev/com.koushikdutta.superuser.daemon/                 /system/sd/xbin/su
/system/xbin/daemonsu             /system/bin/failsafe/su /data/local/su
                                                         /data/local/xbin/su
                                                         /data/local/bin/su
/su/bin/su
```
Also "is `su` on `$PATH`" by iterating `System.getenv("PATH")`. Implemented in Java (`File.exists()`) and/or natively via the `stat()`/`access()` syscalls (JNI), e.g. `rootinspector`'s `statfile`.

**(b) Executing privileged commands.** `Runtime.getRuntime().exec("su")` / `exec("which su")` / `exec("busybox")`; an `IOException` (or empty output) implies absence.

**(c) Running processes.** SuperSU runs an auth daemon `daemonsu`. Enumerate with `ActivityManager.getRunningAppProcesses`, `getRunningServices`, `ps`, or by walking `/proc`, and match `supersu`/`superuser`.

**(d) Installed packages.** `PackageManager.getPackageInfo(...)` for `eu.chainfire.supersu`, `com.noshufou.android.su`, `com.koushikdutta.superuser`, `com.topjohnwu.magisk`, etc. *(Caveat: Android 11+ package-visibility rules make this return `NameNotFoundException` unless the app declares a `<queries>` element or holds `QUERY_ALL_PACKAGES` — so naive package checks produce false negatives.)*

**(e) Writable partitions.** `/system`, `/vendor` normally read-only; if mounted `rw` (parse `/proc/mounts`) or a test file can be created in a system dir, that's a signal.

**(f) Custom-build signals (test-keys).** `Build.TAGS` containing `test-keys` indicates an AOSP/custom image (RootBeer's `detectTestKeys()`). Missing Google OTA certs is another custom-ROM tell. `ro.debuggable=1` / `ro.secure=0` are "dangerous props".

**(g) Native hardening.** Serious implementations push these checks into C/C++ (JNI) using raw syscalls so the Java-layer hooks don't see them, and scatter them near sensitive operations.

### 1.2 How to IDENTIFY it in an APK

- **Static (MASTG-TEST-0324 "References to Root Detection Mechanisms"):** decompile (jadx / apktool) and grep for the tells: path strings above, `test-keys`, `su`, `busybox`, `isRooted`, `Build.TAGS`, `getRuntime().exec`, `Runtime`, package names of root managers, `/proc/mounts`. Semgrep rules (MASTG-DEMO-0087) automate this. Native checks: pull `lib/*/*.so`, run `strings`/`nm`/Ghidra for the same path/property strings and `stat`/`access`/`fopen` calls.
- **Dynamic (MASTG-TEST-0325 "Runtime Use"):** on a rooted device + frida-server, trace candidate APIs — `File.exists`, `Runtime.exec`, `PackageManager.getPackageInfo`, `System.getProperty`, `Build.TAGS` access — with `frida-trace` or the MASTG tool **Frooky**, run the app, and see which fire and what they return. Static→dynamic together is the recommended workflow: static gives the candidate list, dynamic confirms which actually gate behaviour.

### 1.3 STATIC bypass (patch / NOP)

- **Smali patching (MASTG-TECH-0038 "Patching"):** `apktool d app.apk`, locate the detection method, force the result. The cleanest edits make `isRooted()`-style methods return `false` immediately:
  ```smali
  .method public isDeviceRooted()Z
      .locals 1
      const/4 v0, 0x0      # false
      return v0
  .end method
  ```
  Or NOP the branch / invert the `if-eqz`/`if-nez` after the call. Then `apktool b`, re-sign (`apksigner`/`uber-apk-signer`), install. *Note: repackaging changes the APK signature — defeated by signature/integrity checks and Play Integrity `appIntegrity`; this is the subject of the separate signature-verification section.*
- **Native patch:** in the `.so`, patch the detector to return 0 (e.g. overwrite the prologue with `mov w0,#0; ret` on arm64) with Ghidra/radare2, or NOP the comparison. More fragile across ABIs.
- **Rename/relocate `su`:** only defeats naive fixed-path checks; ineffective against modern multi-path/native/heuristic detection (MASTG-TECH-0144 "Manual Bypass").

### 1.4 RUNTIME bypass

- **objection** (MASTG-TOOL-0029): `objection -n <app> explore` then `android root disable` — hooks common root APIs and returns safe values. Fastest first attempt. Can also inject a **frida-gadget** into a repackaged APK when the device can't be rooted.
- **Frida, built-in**: `frida --codeshare` / the many "Universal Android Root Detection Bypass" scripts; they hook `File.exists`, `Runtime.exec`, `PackageManager`, `System.getProperty`, native `fopen`/`stat`, etc.
- **Custom Frida (MASTG-TECH-0144 canonical example):**
  ```js
  Java.perform(function () {
    var File = Java.use("java.io.File");
    File.exists.overload().implementation = function () {
      var path = this.getAbsolutePath();
      if (path.indexOf("su") !== -1 || path.indexOf("magisk") !== -1) {
        console.log("[*] File.exists() bypassed for: " + path);
        return false;
      }
      return this.exists();
    };
  });
  ```
  Run `frida -U -f <pkg> -l bypass_root.js`. For native checks, hook `libc` `fopen`/`open`/`stat`/`access` with `Interceptor.attach(Module.getExportByName("libc.so","fopen"), ...)` and rewrite the filename argument (e.g. to a non-existent path) — this is exactly the RootBeer-native approach (Grizzlysec), where `fopen`'s first arg is inspected and swapped, and `Runtime.exec("which ...")` is redirected to a harmless command.
- **Magisk DenyList / Zygisk + Shamiko**: hide the *environment* rather than hook the app (see §2) — makes the mounts/binaries invisible to the chosen process so the checks naturally return clean. Preferred when you can't inject Frida (e.g. app also has Frida detection).
- **Kernel-level (KernelSU/APatch)**: when userspace hiding is detected, moving root into the kernel means the app's userspace scans never see the mounts (handbook §3.11). Changes nothing about hardware attestation.

### 1.5 Tools & repos

- OWASP: objection (MASTG-TOOL-0029), Frida (MASTG-TOOL-0001/0031), Frooky (MASTG-TOOL-0145), RootBeer (MASTG-TOOL-0146), KernelSU reference.
- `sensepost/objection` · `frida/frida` · `topjohnwu/Magisk` · `tiann/KernelSU` · apktool · jadx · Ghidra/radare2.

### 1.6 LIMITS

- Root is god: RootBeer's own disclaimer — *"root==god, so there's no 100% way to check for root."* Equally, no 100% way to hide it from a heuristic detector.
- Heuristic/RASP detection (freeRASP, Promon, Guardsquare, Digital.ai/Arxan) beats static-artifact hiding (SANS 2026).
- Patching the client does nothing if the real decision is server-side or attestation-based.

---

## 2. The Magisk / root-hiding arms race

### 2.1 How it works

**Magisk = systemless root.** It modifies *nothing* on verified partitions. It patches only `boot.img` (or `init_boot.img` on GKI/Android 13+), runs `magiskinit` before Android's `init`, and presents modifications via **bind mounts in per-process mount namespaces** ("Magic Mount"). dm-verity/AVB stay satisfied because `/system`, `/vendor`, etc. are byte-identical. Mental model (handbook): old root is graffiti on the wall; Magisk is a projector — turn it off for a process and that process sees the original wall.

**MagiskHide (≤ v23, removed Jan 2022 in v24.0).** Unmounted modified files from a target app's namespace and masked sensitive props. John Wu removed it ("conflict of interest" as a Googler; "lost interest in fighting this battle"), leaving only the denylist infrastructure.

**Zygisk (v24+).** "Magisk in Zygote" — Magisk runs code inside `zygote`, the process every app is forked from, via `ro.dalvik.vm.native.bridge`. A Zygisk module is a native `.so` with callbacks: `preAppSpecialize` (in the child after `fork()`, **still root**, before UID drop/seccomp/SELinux transition — the valuable window), `postAppSpecialize` (now the app's UID). Key APIs: `getFlags()` (is this process on DenyList?), `setOption(FORCE_DENYLIST_UNMOUNT)`, `setOption(DLCLOSE_MODULE_LIBRARY)` (unload the module `.so` to reduce detectability), `connectCompanion()` (socket to a root helper forked from `magiskd`, because after UID drop the module can't read `/data/adb`), and PLT/GOT + JNI hook helpers.

**DenyList (v24+).** For a listed process, in the specialize window Magisk: (1) unmounts every Magisk bind mount from that process's namespace (so `/system` looks stock), (2) unmounts the Magisk tmpfs, (3) removes the injected `su` from paths that process sees, (4) blocks non-opted-in Zygisk modules from loading. **It is a retreat, not a cloak** — it removes Magisk's effects rather than lying about them.

**Shamiko (closed-source, LSPosed team).** A Zygisk module that *strengthens* DenyList: it **reads the DenyList as a target/hide-list but requires "Enforce DenyList" to be OFF**, then more aggressively scrubs Magisk/Zygisk artifacts and installed modules from the chosen apps. It hides root artifacts only; by itself it does **not** pass Play Integrity.

**Other modules:** Play Integrity Fix / Fork (property spoofing, §3), TrickyStore (keybox attestation spoofing, §3), Hide-My-Applist (package-list hiding, §4), NoHello / ZygiskNext / NeoZygisk / ReZygisk (Zygisk loaders).

**KernelSU / APatch.** Root logic lives *in the kernel*; mounts are never applied to an app's namespace, so userspace scanning can't observe them. Narrower device support; changes nothing about attestation.

### 2.2 What DenyList does NOT hide (the detection gaps)

From the handbook, these survive DenyList and are where detectors look:

| Vector | DenyList helps? |
|---|---|
| `/system/bin/su` exists | Yes |
| `mount` / `/proc/self/mountinfo` shows Magisk mounts | Yes (that process) |
| Magisk Manager package visible | **No** — hide app separately (random pkg name / repackage) |
| `stat()` on `/data/adb` → `EACCES` vs `ENOENT` difference | **No** |
| `ro.boot.verifiedbootstate == orange` | **No** (that's `resetprop`'s job, detectable elsewhere) |
| **Play Integrity / hardware attestation** | **No. Categorically.** |
| Bootloader-unlock state per the TEE | **No** |
| `magisk` SELinux domain in loaded policy (`/sys/fs/selinux/policy`) | **No** |
| Extra loaded lib in zygote's maps | Partially (`DLCLOSE_MODULE_LIBRARY`) |
| Shamiko's own new artifacts | **No** — Digital.ai found Shamiko removes Zygisk artifacts but introduces new, easier-to-spot ones |

### 2.3 IDENTIFY in an APK

Grep (Java + native) for: `/proc/self/mountinfo`, `/proc/mounts`, `/data/adb`, `magisk`, `zygisk`, `/sbin/.magisk`, `resetprop`, `ro.boot.verifiedbootstate`, `selinux/policy`, package names (`com.topjohnwu.magisk`, `org.lsposed.*`), and maps-scanning loops. Detectors like `im-whoami/snitchtt` enumerate exactly these categories and are useful as a reference checklist for what commercial RASP looks for.

### 2.4 STATIC bypass

Same as §1.3 — patch the Java/native method that evaluates the environment signal to return "clean", then re-sign. Works when the app validates locally; fails against signature + attestation.

### 2.5 RUNTIME bypass (the hiding stack, in order of effort)

1. **Zygisk + DenyList**: enable Zygisk in Magisk, add the target app and *all* its processes to Configure DenyList, reboot, force-stop, retest. Handles simple local root checks.
2. **Shamiko**: install the Zygisk module, turn **Enforce DenyList OFF** (so Shamiko uses the list as a hide-list), reboot. Deeper scrub of Magisk/Zygisk/module traces. (Note SANS 2026: ineffective on Android 16.)
3. **Hide the manager app**: Magisk → "Hide the Magisk app" (random package name) + repackage, because the package check survives DenyList.
4. **Frida/LSPosed hooks** on process-enumeration and file APIs to filter results, for whatever DenyList/Shamiko miss.
5. **KernelSU/APatch** when userspace hiding keeps getting caught.

### 2.6 Tools & repos

`topjohnwu/Magisk` · Shamiko (LSPosed team, magiskmodule.gitlab.io/shamiko) · `Dr-TSNG/Hide-My-Applist` · `tiann/KernelSU` · APatch · ZygiskNext/NeoZygisk/ReZygisk · reference detectors: `im-whoami/snitchtt`, `Dr-TSNG/ApplistDetector`.

### 2.7 LIMITS

Root hiding is an arms race you can lose (handbook §3.10). It is orthogonal to attestation: DenyList/Shamiko/KernelSU address the *app's own local checks* and do **nothing** for Play Integrity's device/strong verdict or hardware key attestation (§3). On Android 13+/16, modern hiding modules are increasingly caught (SANS 2026).

---

## 3. Attestation — SafetyNet (legacy) and Play Integrity API

### 3.1 How it works

**SafetyNet Attestation (legacy, deprecated; replaced by Play Integrity, wind-down through 2024–2025).** Returned `ctsProfileMatch` (device matches a certified profile) and `basicIntegrity`. On modern Android it is hardware-backed; the client gets a JWS the backend verifies.

**Play Integrity API.** Confirms the request comes from your genuine, Play-installed app on a genuine certified device. Flow (standard/classic): app requests an **integrity token** (optionally bound to a server nonce / request hash) → token is signed + encrypted → app forwards to **your backend** → **your backend sends it to a Google Play server which decrypts and verifies** and returns the verdict → your backend decides. The crucial architectural fact: **the verdict is produced and decrypted server-side with Google's keys, not computed on the device.**

**Verdict fields** (`deviceIntegrity.deviceRecognitionVerdict`):
- `MEETS_BASIC_INTEGRITY` — "at least an Android device"; may be rooted/uncertified/custom ROM.
- `MEETS_DEVICE_INTEGRITY` — genuine certified device w/ Play services. On **Android 13+ (since the May 2025 change)** this requires **hardware-backed proof of a locked bootloader + verified boot** (Android Platform Key Attestation). Empty value = signs of attack (API hooking), compromise (root), or non-physical device.
- `MEETS_STRONG_INTEGRITY` — device integrity **plus** hardware-backed boot proof **and** a security patch within the last year (Android 13+). On Android ≤12, STRONG only required hardware boot proof (no recent-patch requirement).
- `MEETS_VIRTUAL_INTEGRITY` — approved emulators.
Labels are cumulative. Also: `appIntegrity` (`PLAY_RECOGNIZED` / `UNRECOGNIZED_VERSION` / `UNEVALUATED`), `accountDetails` (Play license), `playProtectVerdict`.

**The May 2025 shift (announced Dec 2024)** moved the Android 13+ verdict technology to make greater use of **hardware-backed signals via Android Platform Key Attestation**, explicitly "harder and more costly for attackers." After it, the A13+ DEVICE verdict ≈ the old STRONG: you need a valid hardware keybox to pass even DEVICE.

### 3.2 IDENTIFY in an APK

Grep/decompile for: `com.google.android.play.core.integrity` (`IntegrityManager`, `StandardIntegrityManager`, `requestIntegrityToken`), legacy `com.google.android.gms.safetynet.SafetyNetClient` / `attest()`, cloud project number constants, and where the token is sent (which endpoint, whether a server nonce is used). Dynamically, hook `requestIntegrityToken`/`attest` with Frida to confirm it's called and observe how the app reacts to the verdict (does the *client* branch on it, or does it just forward the token?). If the client branches locally, it's weak; if it forwards to a server, local attacks are limited to feeding spoofed device state before token generation.

### 3.3 STATIC bypass

- **Only when the app checks the verdict client-side** (an anti-pattern): patch/hook the method that reads the verdict to always treat it as "passed", exactly as §1.3/§1.4. Works precisely because the app, not the server, made the decision.
- If the backend evaluates the verdict, patching the client does **not** help — the server still receives (or fails to receive) a valid Google-signed verdict.

### 3.4 RUNTIME bypass — spoofing device state before token generation

The goal is to make **DroidGuard / Google Play services** collect "clean" signals so Google returns a higher verdict. None of these hook your target app; they feed Play services spoofed state.

- **Universal SafetyNet Fix (kdrag0n, `kdrag0n/safetynet-fix`)** — legacy module that forced hardware attestation on, hid root from Play services, and made `ctsProfileMatch`/BASIC pass on unlocked bootloaders. Largely superseded for current Android.
- **Play Integrity Fix / PIF (`chiteroman`, `KOWX712`, `jyotidwi` forks) and PlayIntegrityFork (`osm0sis`/`daisixuan`)** — Zygisk modules. They inject a `classes.dex` to rewrite `android.os.Build` fields and hook native `__system_property_get` (via Dobby) to spoof **device fingerprint / props only to Google Play services' DroidGuard**, plus `sys.usb.state` to hide USB debugging, etc. Options include `spoofBuild`, `spoofProps`, `spoofProvider`, `spoofSignature`, `spoofVendingSdk` (fake SDK 32 to get the <A13 verdict path — unstable, test-only). Explicitly **"not made to hide root"**; needs root + Zygisk. These fix the **<A13 "deviceRecognitionVerdict"** (old `ctsProfileMatch`) and still help Google Wallet / RCS on newer Android, but **cannot by themselves produce the A13+ DEVICE verdict** (which needs hardware attestation).
- **TrickyStore (`5ec1cff/TrickyStore`, now closed-source) / TrickyStore-OSS / TEESimulator** — intercept the **Keystore/KeyMint attestation** path. Two modes (trust-chain writeup, DeepWiki):
  - *Leaf-Hack mode* (TEE still works): forward `generateKey()` to KeyMint, intercept the leaf cert, parse the attestation extension `OID 1.3.6.1.4.1.11129.2.1.17`, rewrite `RootOfTrust` in RAM (`deviceLocked=TRUE`, `verifiedBootState=Verified(0)`, patch levels to stock OTA values, KeyMint 4.0 `moduleHash`), then **re-sign the doctored leaf in software using `/data/adb/tricky_store/keybox.xml`**.
  - *Generate-Key fallback* for devices without working TEE attestation.
  - Config: `target.txt` (packages to intercept), `security_patch.txt`. Only listed apps see the spoofed chain. **Needs a valid, unrevoked hardware keybox to reach DEVICE/STRONG**; without one it uses a built-in software keybox that can't produce STRONG. Combined with PIF it can reach STRONG on rooted devices **as long as the keybox is still trusted.** Auto-keybox helpers: `YurikeyDev/yurikey`, `R05P0/TrickyStore-autofetch`, `nercone-labs/replay-integrity` (refresh before revocation).
- **Shamiko** here only hides root from the app's own checks — not the verdict.

### 3.5 Tools & repos

`kdrag0n/safetynet-fix` · `chiteroman/PlayIntegrityFix` + forks (`KOWX712`, `jyotidwi`) · `osm0sis/PlayIntegrityFork` / `daisixuan/PlayIntegrityFork` · `5ec1cff/TrickyStore` + OSS fork + `JingMatrix/TEESimulator` · YuriKey · Play Integrity API Checker app · HackTricks "Play Integrity Attestation Bypass".

### 3.6 LIMITS (why these need root, and where the wall is)

- All these modules **require root + Zygisk** to inject into Play services — so "passing integrity on a rooted phone" ironically depends on root.
- **STRONG integrity is effectively impossible on an unlocked bootloader** without a valid hardware keybox: it requires hardware-backed proof of a locked, verified-boot device + recent patch. PIF README: STRONG "is impossible to pass on unlocked bootloader devices."
- **Keyboxes are revocable and shared.** Google publishes a certificate revocation list; leaked keyboxes get added, and over-use of a keybox for integrity checks triggers revocation. Public repos reserve/relabel the same leaked keys. Google's **server-side** backend can also reject a key that is *not yet* in the public CRL — so "not in the CRL" is a signal, not a guarantee; the only reliable test is a real Play Integrity request.
- Since May 2025, A13+ DEVICE needs hardware attestation, so fingerprint-only spoofing (PIF alone) no longer gets DEVICE on recent devices — confirmed in the field (SANS 2026 on Android 16: both spoofing tools failed hardware-backed device integrity).
- The clean, non-revocable path is simply a **stock ROM + relocked bootloader** — i.e. giving up root.

### 3.7 Hardware-backed Key Attestation (the primitive under all of this) and server-side verification

Play Integrity's strong signals, and many apps' own anti-fraud checks, rest on **Android Keystore key attestation**:
- A key generated in Keystore can be attested with a cert **signed by a key protected in hardware (TEE / StrongBox), chaining to a Google-held attestation root.** `KeyStore.getCertificateChain()` returns leaf→intermediates→root. The leaf's attestation extension carries the challenge, `verifiedBootState`, bootloader-locked flag, OS/patch level, `attestationSecurityLevel` (`Software` / `TrustedEnvironment` / `StrongBox`), and `RootOfTrust`.
- **Correct verification is server-side** (MASTG-KNOW-0044; AOSP sample `external/android-key-attestation`; `android/keyattestation` Kotlin lib; Quarkslab writeup). The server must:
  1. send a fresh CSPRNG **challenge** (anti-replay) and verify `attestationChallenge` matches it;
  2. verify every signature up the chain;
  3. confirm the **root is the Google attestation root** (pinned JSON of valid roots);
  4. check **certificate revocation** against Google's status list;
  5. require `attestationSecurityLevel == TrustedEnvironment`/`StrongBox`;
  6. read device state (`deviceLocked`, `verifiedBootState == Verified`, patch level) and apply policy.
- **Why it can't be locally bypassed:** the private attestation key never leaves secure hardware, and the decision runs on a server with pinned trust anchors + revocation. Android's own docs: *"there's little point in using the attestation in your app itself; if the OS is compromised, any on-device validation is unreliable."* An on-device check "can be made to trust anything" on a rooted device (Quarkslab). The only remaining attacks are (a) a **leaked/extracted hardware key** (revocable; Guardsquare/TrickyStore) or (b) **moving to a clean locked device and patching the app** (loses the root foothold). Both are out of reach of pure local hooking.

---

## 4. Hook / Instrumentation Detection — Frida, Xposed/LSPosed, Substrate

### 4.1 Frida — how it works

Frida (MASTG-TOOL-0031) has two relevant modes:
- **Injected mode** (default, needs root): `frida-server` daemon runs on the device; `frida-core` is exposed over **TCP localhost:27042** by default. Attaching injects a **frida-agent** into the target's memory *after* you attach.
- **Gadget/embedded mode**: `frida-gadget.so` is loaded into the app (e.g. repackaged APK) — no server, no open port; works without root.

Detection signals (MASTG-KNOW-0030 / -0087; Xiangxiang; the burjcdigital paper; Tamandua; Otukan):
- **Open port 27042** (and D-Bus auth handshake on responding ports) — read `/proc/net/tcp`.
- **Named artifacts in memory**: scan `/proc/self/maps` (or `/proc/<pid>/maps`, `/proc/self/smaps`) for `frida-agent-64.so`, `frida-gadget`, `libfrida`, deleted/anonymous executable mappings. *(Note: on Android 12+ an app can read its own `/proc/self/maps`; a Gadget loaded from anonymous memory may not appear.)*
- **Thread names**: Frida's runtime creates recognizable threads (`gmain`, `gum-js-loop`, `pool-frida`) — read `/proc/<pid>/task/<tid>/comm` or `.../status`.
- **Named pipes / fds / temp files**: `/proc/<pid>/fd` for Frida FIFOs; `/data/local/tmp/re.frida.server`, `/data/local/tmp/` artifacts; default `frida-server` binary name.
- **Ptrace / dual-process / parent-process** checks (spawn mode leaves a tracer; `/proc/<pid>/status` `TracerPid`).
- **Runtime integrity verification** (MASTG-BEST-0041): rather than artifacts, detect the *modifications* Frida makes — GOT/PLT hooks, inline trampolines, ART method entry-point changes (the actual hook, which artifact-renaming can't hide). OWASP recommends combining artifact + integrity detection because each covers the other's blind spots.

### 4.2 Frida — IDENTIFY in an APK

Grep Java + native for: `27042`, `frida`, `gum-js`, `gmain`, `/proc/self/maps`, `/proc/net/tcp`, `/proc/%d/task`, `re.frida.server`, `TracerPid`, `BufferedReader.readLine` loops over `maps`, and native `strstr`/`fopen` on those paths. The MASTG demos are the canonical examples: **MASTG-DEMO-0107** reads `/proc/self/maps` for `frida-agent`/`frida-gadget` and calls `Process.killProcess()` if found; **MASTG-DEMO-0108** shows the bypass. Dynamically, `frida-trace` the file/socket APIs and watch for scans.

### 4.3 Frida — STATIC bypass

- Smali/native patch the `detectHooking()`/`isFridaDetected()` method to return `false`, or NOP the `killProcess`/`System.exit` path (MASTG-TECH-0038). Then re-sign.
- Chicken-and-egg: if the app detects Frida you may not be able to *use* Frida to bypass it, so static patching (or Gadget injection) is often the entry.

### 4.4 Frida — RUNTIME bypass

- **Change the obvious artifacts**: run `frida-server` on a **non-default port** (`frida-server -l 0.0.0.0:<port>` and `frida -H`), **rename** the server binary and relocate it off `/data/local/tmp`, and compile a **patched Frida** so visible agent/server/thread strings become custom (e.g. `brida-bgent-*`) — removes string/thread-name tells (ymuu; Otukan).
- **Use Gadget instead of server**: repackage the app with `frida-gadget.so` (autonomous script mode opens no port) — defeats port + server-process checks.
- **Hook the detector's own inputs** (MASTG-DEMO-0108 canonical): hook `BufferedReader.readLine()` (and/or native `fgets`/`fopen`/`read`) to **filter Frida lines out of `/proc/self/maps`** so `detectHooking()` returns false; hook thread-enumeration and `/proc/net/tcp` reads similarly. Community "anti-anti-Frida" / `fridantiroot`-style scripts bundle these.
- **Early instrumentation**: spawn (`-f`) with the bypass loaded before the app's checks run, or use `gadget` with a config that injects at load.
- Expect to iterate; strong protectors run several checks from **native** code, so you'll hook libc, not just Java (bebitwise).

### 4.5 Frida — tools & repos

`frida/frida` (+ custom-compiled Frida) · objection · MASTG-DEMO-0106/0107/0108 · codeshare "fridantiroot" / anti-anti-frida scripts · Frooky (MASTG-TOOL-0145).

### 4.6 Xposed / LSPosed / Substrate — how it works

**Xposed** hooks Java/framework methods in-memory via modules. Lineage: classic Xposed (modified `/system`, stopped at Android 8) → EdXposed (Riru, abandoned) → **LSPosed** (systemless, runs as a **Zygisk module**) → **Vector** (current successor; supports classic API + newer `libxposed`). Modules are scoped per-app. Key property (Talsec): **the APK is genuine and genuinely signed — signature verification passes, static analysis sees a clean artifact, the install came from Play** — everything happens at runtime in memory. **Substrate (Cydia Substrate)** is the older cross-platform equivalent, largely legacy on Android.

Detection signals (handbook ch. 63/64; Talsec; overkazaf; snitchtt), four independent, each weak alone:
- **`XposedBridge` class resolvable** in this process: `Class.forName("de.robv.android.xposed.XposedBridge", false, classLoader)` succeeding means a hooking framework loaded into *this* process (classic **and** LSPosed).
- **Foreign stack frame**: throw and walk `new Throwable().getStackTrace()` for `de.robv.android.xposed.*`, `XposedBridge.handleHookedMethod` (classic), `LSPHooker`/`lsposed` (LSPosed) — a dispatcher frame between method and caller.
- **Method structure**: classic Xposed sets `access_flags_` `kAccNative` on a method that still has bytecode; and ART **entry point outside** the boot image / app `.odex` / JIT cache signals a rewritten entry point (any framework).
- **Package / file artifacts**: `PackageManager` for `org.lsposed.manager`, `de.robv.android.xposed.installer`; daemon process, LSPosed data dir, module names (Shamiko, HMA, ZygiskNext). *(Unreliable post-Android-11 visibility limits + HideMyApplist.)*

### 4.7 Xposed/LSPosed — IDENTIFY in an APK

Grep for: `de.robv.android.xposed`, `XposedBridge`, `XC_MethodHook`, `handleHookedMethod`, `LSPHooker`, `org.lsposed`, stack-trace walking, `Class.forName` on bridge classes, classloader-graph inspection, `access_flags_`/entry-point native checks in `.so`. `im-whoami/snitchtt` and `tyrusrc` "Xposed hooks" list the exact signals as a checklist.

### 4.8 Xposed/LSPosed — STATIC bypass

Patch/NOP the detection method(s) in smali/native and re-sign; because there are 4 independent signals, each must be neutralised (handbook: "any one alone is weak" — but an app may check all four).

### 4.9 Xposed/LSPosed — RUNTIME bypass (hide the framework)

- **LSPosed scoping**: only enable a module for the apps it needs; LSPosed hooks are not loaded into unscoped processes, so an unscoped target's process won't have `XposedBridge` — the single most effective measure. For HMA, in LSPosed select only **"System Framework"** as the hook scope (per HMA docs) to avoid tripping per-app class checks.
- **Hide-My-Applist (HMA, `Dr-TSNG/Hide-My-Applist`)** — an LSPosed/Xposed (now Zygisk) module that **hooks framework `PackageManager` methods** (`getInstalledPackages`, `getInstalledApplications`, `queryIntentActivities`) and removes blacklisted packages (Magisk/LSPosed managers, root apps) from results before the target app sees them. Because the hook lives in the **system framework** process, it isn't visible in the target app's own memory. It hides *package lists only* — **not** root itself, not the Play Integrity verdict. (Android 13 added applist protections; results vary. For apps that crash with full hiding, HMA guides say enable only the first few methods and avoid "File detections"/"Maps scan".)
- **Shamiko / DenyList** to strip Zygisk/module traces from scoped apps (§2).
- **Frida meta-bypass**: hook `Class.forName`, `Throwable.getStackTrace`, `StackTraceElement.getClassName`, and `PackageManager` queries to filter out the Xposed/LSPosed frames and packages — mirror of the Frida-maps bypass.
- Reference detectors to test your hiding: `Dr-TSNG/ApplistDetector`, snitchtt.

### 4.10 Xposed/LSPosed — tools & repos

`LSPosed/LSPosed` (+ Vector successor) · `Dr-TSNG/Hide-My-Applist` · `mmodule/guide_hma` · `Dr-TSNG/ApplistDetector` · `im-whoami/snitchtt` · `tyrusrc` learnfromscratch Xposed notes.

### 4.11 Hook detection — LIMITS

- Artifact checks (names, ports, paths, packages) are **fragile** and changeable by the attacker; OWASP calls them useful only as part of a layered strategy (MASTG-KNOW-0030). Hence OWASP pushes **runtime integrity verification** (detect GOT/inline/entry-point modification), which artifact-renaming can't evade — but even that runs on the client and can be patched out (MASTG-DEMO-0108 bypasses a kill-on-detect check by hooking the detector's inputs).
- The honest ceiling (same as everywhere): a client-side hook detector protects against a *casual* attacker; a determined one who controls the device patches the detector or hides the inputs. The durable defence is **server-side**: bind sensitive logic and integrity signals to a backend (and to Play Integrity / key attestation), so that even a fully instrumented client can't produce a valid server-side verdict.

---

## 5. Cross-cutting conclusions

1. **Client-side = bypassable; server-side + hardware = not.** Root, Magisk-env, Frida, and Xposed checks are all defeated by patching the client or hiding the environment. Play Integrity's server-verified verdict and hardware key attestation are not locally bypassable; the only attacks are leaked/revocable keyboxes or moving to a clean locked device (which sacrifices root).
2. **Layering matters** (MASTG-BEST-0030/0041): scattered, mixed Java+native checks near sensitive operations, combining artifact detection with runtime-integrity verification, all backed by backend enforcement — raise cost far more than any single gate.
3. **The hiding side is losing on modern hardware** (SANS 2026, Google May-2025 changes): on Android 13+/16, fingerprint spoofing no longer yields DEVICE, STRONG needs a locked bootloader, and modern hiding modules (even Shamiko) are increasingly detected.
4. **Most of the hiding stack needs root** — ironic but structural: injecting into Play services / Keystore (PIF, TrickyStore) and scrubbing artifacts (Shamiko) all require root + Zygisk, while the strongest verdict they chase (STRONG) is precisely the one root makes unreachable without a trusted keybox.

---

## Sources

OWASP MASTG / MASVS:
- https://mas.owasp.org/MASTG/knowledge/android/MASVS-RESILIENCE/MASTG-KNOW-0027/ (Root Detection)
- https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0144/ (Bypassing Root Detection)
- https://mas.owasp.org/MASTG/best-practices/MASTG-BEST-0030 (Implementing Root Detection)
- https://mas.owasp.org/MASTG/tests/android/MASVS-RESILIENCE/MASTG-TEST-0324/ (References to Root Detection)
- https://mas.owasp.org/MASTG/tests/android/MASVS-RESILIENCE/MASTG-TEST-0325/ (Runtime Use of Root Detection)
- https://mas.owasp.org/MASTG-DEMO-0087 (Semgrep root detection) · https://mas.owasp.org/MASTG-DEMO-0088 (Frooky runtime)
- https://mas.owasp.org/MASTG/knowledge/android/MASVS-RESILIENCE/MASTG-KNOW-0030/ (Reverse Engineering Tool Detection)
- https://mas.owasp.org/MASTG-KNOW-0087 (Reverse Engineering Tools Detection)
- https://mas.owasp.org/MASTG/best-practices/MASTG-BEST-0041 (Hardening Against Runtime Hooking)
- https://mas.owasp.org/MASTG/demos/android/MASVS-RESILIENCE/MASTG-DEMO-0107/MASTG-DEMO-0107/ (Detecting Frida + kill)
- https://mas.owasp.org/MASTG/demos/android/MASVS-RESILIENCE/MASTG-DEMO-0108/MASTG-DEMO-0108/ (Bypassing Frida /proc/self/maps)
- https://mas.owasp.org/MASTG-TEST-0341 (Runtime Use of Hook Detection)
- https://mas.owasp.org/MASTG/tools/generic/MASTG-TOOL-0031/ (Frida) · https://mas.owasp.org/MASTG/tools/android/MASTG-TOOL-0029/ (objection) · https://mas.owasp.org/MASTG/tools/android/MASTG-TOOL-0146 (RootBeer)
- https://mas.owasp.org/MASTG/knowledge/android/MASVS-STORAGE/MASTG-KNOW-0044/ (Key Attestation)

RootBeer:
- https://github.com/scottyab/rootbeer · https://github.com/scottyab/rootbeer/blob/master/rootbeerlib/src/main/java/com/scottyab/rootbeer/RootBeer.java
- https://captmeelo.com/mobile/2020/06/15/bypass-rootbeer-part2.html · https://secarma.com/bypassing-androids-rootbeer-library-part-2
- https://blog.sketler.com/grizzlysec/android-and-ios-pentesting/in-depth-rootbeer-sdk-bypass-native-pt-1 (+ pt-2)
- https://www.redfoxsec.com/blog/android-root-detection-bypass-using-frida · https://deepwiki.com/scottyab/rootbeer

Magisk / root hiding:
- https://github.com/harshdhamaniya/android-security-handbook/blob/main/62-Magisk/README.md (Magisk internals, DenyList, arms race, KernelSU)
- https://github.com/harshdhamaniya/android-security-handbook/blob/main/63-LSPosed/README.md · .../64-Xposed/README.md
- https://topjohnwu.github.io/Magisk/changes.html (v24.0 changelog) · https://topjohnwu.medium.com/state-of-magisk-2021-fe29fdaee458
- https://magiskguide.com/zygisk · https://deepwiki.com/topjohnwu/Magisk/4.6-denylist-and-process-isolation
- https://magiskmodule.gitlab.io/shamiko/ · https://docs.talsec.app/appsec-articles/articles/zygisk-and-shamiko-how-modern-root-hiding-works-and-how-talsec-detects-it · https://digital.ai/catalyst-blog/magisk-and-the-shamiko-module
- https://github.com/tiann/KernelSU · https://www.sans.org/white-papers/can-root-detection-be-trusted-bypass-techniques-mobile-platforms

Attestation / Play Integrity / SafetyNet:
- https://developer.android.com/google/play/integrity/overview · /verdicts · /setup · /standard · /classic · /improvements · /remediation
- https://android-developers.googleblog.com/2024/12/making-play-integrity-api-faster-resilient-private.html
- https://github.com/chiteroman/PlayIntegrityFix · https://github.com/KOWX712/PlayIntegrityFix · https://deepwiki.com/jyotidwi/PlayIntegrityFix · https://deepwiki.com/chiteroman/PlayIntegrityFix/3-technical-implementation
- https://github.com/osm0sis/PlayIntegrityFork/blob/main/README.md · https://deepwiki.com/daisixuan/PlayIntegrityFork/6.1-integrity-verdicts
- https://github.com/kdrag0n/safetynet-fix (Universal SafetyNet Fix)
- https://github.com/5ec1cff/TrickyStore · https://deepwiki.com/heiha/TrickyStore/3-certificate-manipulation-and-keybox-system · https://github.com/JingMatrix/TEESimulator
- https://evoker.qzz.io/blog/trickystore-keybox-setup · /what-is-a-keybox · /play-integrity-verdicts-explained
- https://maliparag.github.io/trust-chain/android/chapters/16-play-integrity-keybox-wars.html
- https://hacktricks.wiki/en/mobile-pentesting/android-app-pentesting/play-integrity-attestation-bypass.html
- https://www.guardsquare.com/blog/bypassing-key-attestation-api · https://blog.quarkslab.com/bypassing-android-hardware-attestation.html
- https://github.com/YurikeyDev/yurikey · https://github.com/R05P0/TrickyStore-autofetch · https://github.com/nercone-labs/replay-integrity
- https://xdaforums.com/t/pif-ts-faq.4653307/ · https://www.droidrooter.com/blog/play-integrity-fix-rooted-android · https://magiskguide.com/guides/pass-play-integrity

Hardware key attestation:
- https://developer.android.com/privacy-and-security/security-key-attestation · https://source.android.com/docs/security/features/keystore/attestation
- https://github.com/android/keyattestation · https://android.googlesource.com/platform/external/android-key-attestation · https://deepwiki.com/google/android-key-attestation/1.2-server-side-validation-walkthrough
- https://android-developers.googleblog.com/2017/09/keystore-key-attestation.html

Frida detection & bypass:
- https://qweraqq.github.io/security/2024/04/06/android-frida-detection-and-bypass.html
- https://burjcdigital.urjc.es/server/api/core/bitstreams/d249ebbb-5923-48ea-9215-af14cf2cc0b9/content (Detecting/Bypassing Frida tracing)
- https://ymuu.me/posts/advanced-frida-detection-bypass/ · https://otukan.co/how-to-detect-community-sponsored-frida-variants/
- https://tamandua.dev/blog/how-attackers-use-frida-against-mobile-apps · https://bebitwise.io/modules/114-mobile-reverse-engineering-tools/04-anti-analysis-and-bypass-techniques
- https://promon.io/resources/downloads/app-threat-report-hooking-framework-frida-2024

Xposed / LSPosed / Hide-My-Applist:
- https://github.com/Dr-TSNG/Hide-My-Applist (+ /wiki/Documentation) · https://modules.lsposed.org/module/com.tsng.hidemyapplist/
- https://github.com/mmodule/guide_hma · https://magisk.dev/lsposed/hide-my-app-list/
- https://docs.talsec.app/appsec-articles/articles/lsposed-and-xposed-how-runtime-hooking-rewrites-your-apps-reality-and-how-talsec-detects-it
- https://thecustomrom.com/guides/lsposed-xposed · https://github.com/im-whoami/snitchtt · https://tyrusrc.github.io/learnfromscratch/learn/topics/mobile/xposed-hook/

---

# 05 — Google Play PairIP/AIP, Play Licensing (LVL), App-Bundle Splits

> Written from this project's own accumulated analysis (MiCloner engine work, Grok/Auto-Clicker/Horizon test rounds). Scope = enabling a user to run apps they legitimately have, on their own device/clone. See top-level README for the honest limits that bound all of this.

## A. Google Play PairIP / Automatic Integrity Protection (AIP)
**Not the same as the Play Integrity API.** PairIP is a build-time hardening Google applies when a developer opts in on Play Console. It wraps the app so it refuses to run if repackaged/tampered.

### How it works — three tiers
- **T1 — license/signature only.** No `libpairipcore.so`. The app has `com.pairip.*` classes + a `LicenseActivity`/`LicenseClient` that checks the install came from Play and is licensed. Manifest-level.
- **T2 / T3 — VM runtime.** Ships `libpairipcore.so` + `com.pairip.VMRunner.executeVM(...)` + encrypted bytecode blobs in `assets/` (e.g. `assets/pairipcore/...`). Real method bodies are extracted/virtualized and decrypted at runtime by the native VM. `CoreComponentFactory`/`appComponentFactory` runs the init BEFORE the Application, so any hook that loads too early is caught.
- **Self-kill:** on detecting an attached hook/tamper, PairIP raises **SIGSEGV** deliberately (looks like a random native crash).

### Identify
- Classes `com.pairip.application.Application`, `com.pairip.VMRunner`, `com.pairip.licensecheck.*`.
- `libpairipcore.so` under `lib/`; encrypted blobs under `assets/` (often `pairipcore`).
- Manifest `android:appComponentFactory="com.pairip.application.CoreComponentFactory"`.

### Handle it (legit-use / clone)
- **T1 (no libpairipcore):** manifest/LicenseClient no-op works — strip `com.android.vending.splits`, `com.android.dynamic.apk.fused.modules`, neutralise the license activity. This is what MiCloner's `removeTier1` does.
- **T2/T3 (VM):** manifest tricks crash. Only path is **runtime**: let the app boot and attach LATE, with the agent hidden/renamed. No-root option = **Frida Gadget injection** (embed `libfrida-gadget.so` + JS, repack, resign) done PairIP-safe (late attach, renamed gadget). Root+Frida option = dump the decrypted/virtualized code at runtime. Tools seen in this project: `sjshb57/Pairip-Patches` (via **Morphe Manager**, no-root, loads `.mpp`), `ispointer/RePairip` (root+Frida dump), `codebyshoaib/pairip-disabler` & `Anon4You/PKiller` (T1), LSPosed `pairipfix` for the Play-install check.

### LIMITS (honest)
- The VM tiers decrypt real code from encrypted assets keyed to integrity → a static repackage cannot produce runnable code. Observed on-device: AG Auto Clicker (`com.tapassistant.autoclicker`) kept crashing even with splits merged + all patches = this tier needs root+Frida runtime dump; **without root, often not beatable.**
- Server-side license/attestation is never beatable locally.

## B. Classic Google Play Licensing (LVL)
- `LicenseChecker` / `LicenseValidator` / `Policy`; queries Play for a signed `LICENSED`/`NOT_LICENSED` response.
- Historically no-op'd by stubbing the callback to always return LICENSED, but any app that also verifies the response **signature server-side** or feeds the verdict into further logic can't be faked offline.

## C. App Bundle / split APKs
- Play delivers `base.apk` + `split_config.*` (density/abi/language) + dynamic-feature splits. Running base-only → **"missing split" / keeps-stopping crash** (this is the exact crash seen when patching base-only of a split app).
- Fix for clone/sideload: **merge splits first** with `REAndroid/APKEditor` (CLI) or `AntiSplit-M` (GUI) into one universal APK, THEN do signature/integrity handling. MiCloner records multi-APK input and this ordering matters: antisplit → pairip → signature.
- Manifest markers to strip for a merged single APK: `com.android.vending.splits`, `com.android.dynamic.apk.fused.modules`, `isSplitRequired`.

## Order of operations (clone/sideload a protected app)
1. If multi-split → merge (APKEditor/AntiSplit-M).
2. If `libpairipcore.so` present → PairIP VM tier → runtime (Frida/Morphe), likely needs root.
3. Else if `com.pairip.*` T1 only → manifest/license no-op.
4. Then signature/tamper handling (section 01).

## Tools (repos referenced in project)
REAndroid/APKEditor · AntiSplit-M · MorpheApp/morphe-manager · sjshb57/Pairip-Patches · ispointer/RePairip · codebyshoaib/pairip-disabler · Anon4You/PKiller · commonuserlol/fgi (Frida-gadget injector, renames gadget).

## Sources
- Google Play Console docs on Automatic Integrity Protection & Play Integrity API (developer.android.com / support.google.com).
- Project test rounds: Grok 1.2.63, AG Auto Clicker, Horizon Live Wallpapers, Wepod 5.2.0 (see work/MICLONER-BUILD-STATUS.md).

---

# 06 — Native/NDK Protections, Anti-Debug, Emulator Detection, SSL/Network, and Screen/Environment Protections

> **Scope & intent.** This is a defensive-research reference for authorized mobile security testing (your own apps, lab targets, and client-authorized assessments). For every protection it documents: (1) how the control works, (2) how to identify it in an APK, (3) static bypass, (4) runtime bypass, (5) tools & repos, and (6) limits. All techniques are cat-and-mouse; vendors treat each as one layer of a defense-in-depth scheme, and a determined attacker with a rooted/controlled device will eventually defeat any single control (OWASP MASTG states this explicitly for emulator detection, runtime integrity, and anti-debugging).

**Reversing workflow that applies to everything below**

- Triage the package first: `apktool d app.apk` (resources + smali), `jadx-gui app.apk` (Java view), `unzip` to inspect `lib/<abi>/*.so`, `assets/`, `classes*.dex`.
- Fingerprint protections before touching them: **APKiD** (`apkid app.apk`) flags compilers (r8/dx), obfuscators (OLLVM string encryption, unreadable names), packers (iJiami, Bangcle, DexGuard, etc.), and anti-vm/anti-debug signatures per DEX and per `.so` (MASTG-TECH-0165).
- For native `.so`: Ghidra / IDA Pro / radare2-Cutter for disassembly; `nm -D`, `readelf -a`, `strings` for exports/symbols.
- Dynamic: a rooted device or `userdebug` emulator + **Frida** (`frida-server`) or **objection**; `frida-trace`, `jnitrace` for JNI boundary visibility.

---

## A. Native / NDK anti-tamper

Moving security logic from Dalvik bytecode to C/C++ in `.so` files is the foundational hardening step: native code is distributed as compiled machine code rather than easily-decompiled bytecode, raising the analysis cost from the bytecode level to the machine-instruction level (Kim et al., RACS 2017; "Protecting Android Apps from Repackaging Using Native Code", ETH/FPS 2019).

### A1. JNI integrity checks (Java↔native split logic)

**How it works.** Sensitive checks (root/debug/emulator/pin verification, license, crypto) are implemented in `JNI_OnLoad` or `RegisterNatives`-registered functions. Protectors frequently move a *slice of bytecode* `I1` into native code and rewrite it as an equivalent JNI call, so the native method must execute for the app to function at all — you cannot simply NOP out the check without breaking the app. `RegisterNatives` lets the native-to-Java symbol mapping be resolved dynamically at load time, which breaks static cross-referencing between the Java method name and its native implementation ("The Dark Side of Native Code on Android", ACM TOPS 2025).

**Identify in an APK.** Look for `native` method declarations in smali/Java; `System.loadLibrary("x")` calls; `JNI_OnLoad` / `RegisterNatives` exports in the `.so` (`nm -D libx.so | grep -i registernatives`). `jnitrace -l libx.so` at runtime enumerates the JNI calls crossing the boundary.

**Static bypass.** Reverse the `.so` in Ghidra/IDA; locate the registered function via the `RegisterNatives` table (the `JNINativeMethod{name, signature, fnPtr}` array) to recover the name→offset mapping; patch the verdict (e.g., force the return register to the "clean" value) and repack the `.so`. Where logic was moved into native, re-implement it rather than deleting it.

**Runtime bypass.** Hook the native export by module+name or by resolved address:
```js
const addr = Module.getExportByName('libnative-lib.so', 'Java_com_app_Check_verify');
Interceptor.attach(addr, { onLeave(ret){ ret.replace(0x1); } });
```
For non-exported functions use `Module.findBaseAddress('libnative-lib.so').add(offset)`. `jnitrace` reveals arguments/returns to pick the target.

**Tools & repos.** Frida, jnitrace (`github.com/chame1eon/jnitrace`), Ghidra, IDA, radare2.

**Limits.** `RegisterNatives` + stripped symbols means you must find offsets manually. If a bytecode slice was relocated into native, a pure NOP breaks functionality. OLLVM-obfuscated native functions (below) make the offset hunt expensive.

### A2. Symbol stripping

**How it works.** Release `.so` built with `-fvisibility=hidden`, `strip`, and static linking remove function/symbol names, so only the mandatory dynamic exports remain and internal routines are nameless.

**Identify.** `nm -D libx.so` shows few/no symbols; `readelf -s` shows a stripped `.symtab`; Ghidra auto-analysis yields `FUN_xxxxxx` names.

**Static/runtime bypass.** Work from offsets, not names. Use signature/pattern scanning (`Memory.scan` / Frida `Module.enumerateRanges`), string cross-references, and `JNI_OnLoad`/`RegisterNatives` tables to anchor. Rebuild a symbol map in Ghidra and share it via `.json`/BinDiff for repeat runs.

**Tools.** Ghidra + BinDiff, IDA FLIRT, `frida-trace -i '*'` for exported funcs, `Stalker` for coverage.

**Limits.** Labor-intensive; combined with CFF it is slow but never impossible.

### A3. OLLVM / native obfuscation (control-flow flattening, bogus control flow, instruction substitution)

**How it works.** Obfuscator-LLVM passes transform the IR: **control-flow flattening (CFF)** replaces the call graph with a single dispatcher switch driven by a state variable; **bogus control flow (BCF)** inserts opaque predicates and dead branches; **instruction substitution (SUB)** replaces simple ops with equivalent complex sequences; **MBA** (mixed boolean-arithmetic). Anti-tamper/integrity routines are frequently wrapped in these passes so the checksum algorithm and the expected constant are hard to read ("From Opaque to Clear: Reversing Obfuscator-LLVM's Anti-Tampering Checks", 2026). Hikari/O-MVLL are modern forks; O-MVLL additionally ships an **anti-hooking** pass (see A6/§runtime-integrity) that occupies X16/X17.

**Identify.** APKiD prints `obfuscator : Obfuscator-LLVM ... (string encryption)` per `.so`. In the disassembler: a giant dispatcher `switch`, a state variable updated every block, inflated basic-block count, opaque predicates (`x*(x+1) % 2 == 0`).

**Static bypass.** Deobfuscate before reading: **D-810** (IDA Hex-Rays microcode plugin), **ollvm-deobfuscator**, **Triton**-based symbolic simplifiers, `deflat` scripts (angr-based CFF recovery), Miasm. For iJiami-class dispatchers, AWAKE wiki recommends `ollvm-deobfuscator` / `D-810` / Triton before reading the dispatcher.

**Runtime bypass.** Obfuscation hides *logic*, not *behavior* — you can often skip static analysis entirely and hook the function boundary (inputs/outputs) with Frida, or use `Stalker` to trace the real executed path through the flattened graph, ignoring the dead branches.

**Tools & repos.** D-810 (`joydo/d810`), Triton (`JonathanSalwan/Triton`), angr `deflat` (`cq674350529/deflat`), Miasm, Ghidra+emulation.

**Limits.** Deobfuscation is heuristic and can fail on nested/virtualized passes. Dynamic hooking avoids the problem but requires the function to be reachable and not itself anti-hook-protected.

### A4. Native string encryption

**How it works.** Constant strings (URLs, keys, detection paths like `/su`, `frida`, property names) are stored encrypted in the `.so` and decrypted on demand at the use site; the decryption key is embedded in the library (so it is reversible in principle). Tools: JNIC (ChaCha20 variant, also hides Java method references), OLLVM string-encryption pass, DexProtector's native `s(String)` JNI mapper.

**Identify.** `strings libx.so` yields little useful; APKiD flags "string encryption"; in the disassembler constants appear as byte blobs passed to a common decrypt routine.

**Static bypass.** Identify the single decrypt stub (many callers converge on it), recover the algorithm+key, and script bulk decryption (IDAPython/Ghidra script) to annotate all call sites. Emulate the stub with Unicorn/Qiling to decrypt without re-implementing.

**Runtime bypass.** Hook the decrypt routine and log plaintext at each call:
```js
Interceptor.attach(decryptAddr, { onLeave(ret){ console.log(ret.readUtf8String()); } });
```

**Tools.** Unicorn, Qiling, FRIDA, flare-floss (for standard patterns), Ghidra scripting.

**Limits.** Per-string/per-build keys and inlined decryptors increase effort; keys rotate across releases.

### A5. Syscall-based file reads (dodging Java/libc hooks)

**How it works.** Detection code that reads `/proc/self/maps`, `/proc/self/status`, `/proc/self/task`, `/proc/self/fd` avoids `fopen`/`open`/`read` in libc (which Frida/Xposed routinely hook) by invoking the raw syscalls directly (`__NR_openat`, `__NR_read`, `__NR_lseek`, `__NR_close`, `__NR_readlinkat`, inline `svc #0`). This defeats libc-level and Java-level hooks because nothing in the normal API path is traversed. The **DetectFrida** project is the canonical example: it reimplements `my_openat/my_read/my_lseek/my_close` as inline-syscall wrappers (`mylibc`) and uses them for all `/proc` access, a `__attribute__((constructor))` that runs at load, and a 5-second polling thread.

**Identify.** In the `.so`: `svc #0` / `syscall` instructions near string refs to `/proc/self/...`; absence of calls to imported `open`/`read`; inline-syscall helper cluster. `strace`/`seccomp` logging the app shows raw `openat` from app code paths.

**Static bypass.** Patch the comparison/verdict after the raw read in the `.so` and repack; or NOP the constructor-registered check.

**Runtime bypass.** Hook at the **syscall** layer rather than libc:
- Frida `Interceptor.attach(Module.getExportByName(null,'syscall'), ...)` only catches the libc `syscall()` wrapper, **not** inline `svc`. For inline syscalls, hook the SVC via `Interceptor` on the instruction address, or use a **seccomp** `SIGSYS` redirector.
- **Strongest generic answer:** use a seccomp-based redirect (as in NPatch's "FunPatch/Seccomp V2" levels) to trap `openat` and rewrite the path (e.g., `/proc/self/maps` → a sanitized copy), transparently defeating both libc and inline-syscall readers.
- Provide a clean `/proc/self/maps` (no `frida`/`gum`/injected `.so`) and a `status` with `TracerPid: 0`.

**Tools & repos.** DetectFrida (`darvincisec/DetectFrida`), NPatch seccomp signature-bypass (`7723mod/NPatch`), Frida Stalker/Interceptor, `jackalope`/seccomp tooling, Magisk for mount tricks.

**Limits.** Inline syscalls evade ordinary Frida export hooks — people falsely conclude "no detection". A seccomp redirector is powerful but fiddly to set up and can destabilize the app; path-spoofing must be consistent across every `/proc` artifact or a cross-check catches it.

### A6. Native CRC / checksum of `.so`, `.dex`, and resources

**How it works.** At build time the app records an expected checksum/hash over `classes.dex`, `AndroidManifest.xml`, native `.so` executable sections, or resource files; at runtime it recomputes and compares, so any patched byte (smali edit, inline hook, re-signed repack) changes the value (MASTG-KNOW-0029 File Integrity Checks). Two common forms:
- **File-backed CRC of the DEX on disk** — e.g., CRC over `classes.dex` compared to a stored constant (Android Cracking blog sample; also Dex-CRC+Blake2 academic scheme). Protectors may read the CRC from the ZIP central directory or recompute it.
- **In-memory executable-section checksum** — sum/hash the `r-xp` text/PLT sections of a loaded `.so` and compare against the value computed from the on-disk file, which also catches inline hooks and injected trampolines. DetectFrida computes checksums of the executable sections of `libnative-lib.so` and `libc.so` by parsing the ELF (`SHF_EXECINSTR` sections) and comparing disk-vs-memory in a loop. "Memory Checksums" in MASTG-KNOW-0032 describes the general technique.

**Identify.** APKiD/manual: references to `classes.dex`, `getPackageCodePath`, ZIP/CRC APIs, or ELF parsing + `/proc/self/maps` in native code; a background thread recomputing hashes; strings like `.text`, section-header walking.

**Static bypass.** The classic repackaging problem: after you patch, you must also fix the stored expected value. Options: (a) find and patch the comparison (force "equal"); (b) recompute and write back the correct checksum for your modified file; (c) remove/disable the check routine. If the expected constant and algorithm are OLLVM-hidden, deobfuscate first (A3).

**Runtime bypass.** Patch the comparison branch in memory, or hook the hash/compare function to return the expected value. For disk-vs-memory in-memory checks, hooking is harder because you must not perturb the very memory being summed — prefer hooking the final comparison or the file-read of the "known good" value.

**Tools & repos.** MASTG-KNOW-0029/0032, DetectFrida, APKiD, Frida, Ghidra.

**Limits.** In-memory section checksums specifically detect Frida inline hooks and are a strong anti-instrumentation layer; a naive Frida hook may itself trip them. Multiple redundant checks spread through hot paths (MASTG-BEST-0047 "continuous checks") mean one patch is insufficient. Conversely, checksum code is itself patchable, and on a rooted device all memory is attacker-controlled.

---

## B. Anti-debugging

OWASP: "There's no generic way to bypass anti-debugging; the best method depends on the particular mechanism(s) used." Android has two debug surfaces — **JDWP** (Java/Kotlin, via the Java Debug Wire Protocol) and **ptrace-based native** debugging (lldb/gdb) — and robust apps check both (MASTG-TECH-0031, MASTG-KNOW-0028).

### B1. `ptrace` self-attach (fork-and-ptrace)

**How it works.** Only one tracer can `ptrace` a process at a time. The app forks a child that calls `ptrace(PTRACE_ATTACH, parent, …)` (or the parent `ptrace`s itself); once occupied, any debugger that later tries to attach fails with `EPERM`. OWASP gives the canonical `fork_and_attach()` snippet. Variants call `ptrace(PTRACE_TRACEME)` early in `JNI_OnLoad`.

**Identify.** Native `ptrace` import or inline `svc` for `__NR_ptrace`; a child process sharing the package name (`ps -A | grep pkg` shows two PIDs); `PTRACE_TRACEME`/`PTRACE_ATTACH` constants in the `.so`.

**Static bypass.** Patch out the `ptrace` call (NOP the call / force success path) in the `.so` and repack; or remove the fork.

**Runtime bypass.** Hook `ptrace` to no-op/return 0:
```js
Interceptor.replace(Module.getExportByName(null,'ptrace'),
  new NativeCallback(()=>0,'long',['int','int','pointer','pointer']));
```
If the app uses inline syscalls for ptrace (to dodge the libc hook), hook the SVC address or use seccomp redirection. You must attach **before** `JNI_OnLoad` runs — spawn with `frida -f pkg --no-pause`.

**Limits.** Inline-syscall ptrace evades the libc hook; timing of injection matters (self-attach may win if Frida attaches late). The child/parent relationship can be re-checked continuously.

### B2. `TracerPid` in `/proc/self/status`

**How it works.** When any ptrace-based debugger (lldb-server) attaches to native code, the kernel sets `TracerPid:` in `/proc/<pid>/status` to the debugger PID (nonzero). The app reads `/proc/self/status`, parses `TracerPid`, and flags any nonzero value (MASTG-KNOW-0028, MASTG-DEMO-0116). **Applies to native debugging only** — a Java-only debug session leaves `TracerPid` at 0. Strazzere's anti-emulator has a Java `hasTracerPid()`; hardened apps do it in native with inline syscalls (DEMO-0116 includes `tracerpid_check.cpp`, `tracerpid_ptrace_self.cpp`, `tracerpid_inline_syscall.cpp`).

**Identify.** String `/proc/self/status` or `TracerPid` in DEX/`.so`; `openat`+parse in native; MASTG-DEMO-0116 is the reference sample. Manual check: `adb shell cat /proc/<pid>/status | grep TracerPid`.

**Static bypass.** Patch the parse/compare to treat any value as 0; repack.

**Runtime bypass.**
- Java/libc path: hook the file read or the string parse and rewrite `TracerPid: 0`.
- Native with `fopen`/`open`: hook `fgets`/`read` and sanitize the buffer.
- Inline-syscall path (the hard case): seccomp `openat` redirect to a sanitized copy of `status`, or hook the inline SVC.

**Limits.** Inline-syscall reads defeat ordinary hooks; multiple `/proc` artifacts (status + maps + wchan `ptrace_stop`) should be spoofed consistently.

### B3. `Debug.isDebuggerConnected()` / `android:debuggable` / JDWP checks

**How it works.**
- `Debug.isDebuggerConnected()` returns true when a JDWP debugger is attached (MASTG-DEMO-0115). Native equivalent reads `gDvm.debuggerConnected/debuggerActive`.
- `ApplicationInfo.FLAG_DEBUGGABLE` check: if the manifest's `android:debuggable` was flipped (common repack step), the app detects tampering.
- Advanced JDWP sabotage: corrupt JDWP data structures so a debugger cannot attach — `DvmGlobals` (Android <5) or the ART `JdwpAdbState` vtable (Android ≥5), e.g. overwrite `JdwpAdbState::ProcessIncoming` with `::ShutDown` so the debugger disconnects instantly.

**Identify.** DEX refs to `android/os/Debug;->isDebuggerConnected`, `ApplicationInfo;->flags`, `FLAG_DEBUGGABLE`; native refs to `libart.so` symbol `_ZTVN3art4JDWP12JdwpAdbStateE`.

**Static bypass.** In smali, force `detectDebugger()` to `const/4 v0, 0x0; return v0`; or restore `android:debuggable="false"` so the flag check passes while you still debug via JDWP after re-enabling.

**Runtime bypass.** Hook the Java method:
```js
Java.perform(()=>{ Java.use('android.os.Debug').isDebuggerConnected
  .implementation = ()=>false; });
```
And the flag getter if used.

**Limits.** JDWP checks don't catch ptrace/native debuggers (use B1/B2 for those). Trivial to bypass alone — their value is in combination.

### B4. Timing checks

**How it works.** Debugging/single-stepping slows execution; the app measures elapsed time across a loop or code region using `Debug.threadCpuTimeNanos()`, `System.nanoTime()`, `clock_gettime`, or `rdtsc`-equivalents and flags when a delta exceeds a threshold (OWASP timer-check snippet). Native timing with monotonic clocks is harder to fool.

**Identify.** Tight loops bracketed by time calls; threshold comparisons; `threadCpuTimeNanos`/`nanoTime`/`clock_gettime` refs.

**Static/runtime bypass.** NOP/patch the threshold comparison; hook the time source to return a small, consistent delta:
```js
Java.use('android.os.Debug').threadCpuTimeNanos.implementation = ()=>1000;
```
Or hook native `clock_gettime`.

**Limits.** False positives on slow/loaded devices force loose thresholds, which also makes them easy to beat; but hooking the clock can disturb legitimate timing elsewhere and be itself detected.

### B5. Breakpoint detection

**How it works.** Software breakpoints overwrite an instruction with a trap (`BRK`/`0xCC`-equivalent, ARM `BKPT`). The app scans its own `.text` for unexpected breakpoint opcodes, or verifies function prologues against known-good bytes (overlaps with inline-hook/checksum detection, A6/§runtime-integrity).

**Identify.** Code scanning `.text` ranges from `/proc/self/maps`; comparisons against `BKPT`/`BRK` encodings; prologue byte tables.

**Static/runtime bypass.** Prefer **hardware** breakpoints (debug registers) over software breakpoints so no bytes change; or hook the scanner/comparison. Patch the detection routine.

**Limits.** Hardware-breakpoint count is limited; memory-scanning detection is itself patchable. This overlaps heavily with code-integrity checks.

### B6. JDWP (general) hardening and continuous checks

**How it works.** Beyond detection, apps make JDWP unusable (B3 vtable sabotage) and re-run all checks continuously in hot paths rather than once at startup (MASTG-BEST-0047), so attaching after init still trips a check.

**Bypass.** One-time static patches miss continuous checks — enumerate *all* check sites (search for the detection helper's callers) and neutralize each, or hook the shared helper so every call site is covered at once.

**Limits.** Finding every call site in obfuscated code is the real cost; a single missed continuous check re-triggers the response.

---

## C. Emulator / VM detection

Goal (MASTG-KNOW-0031): force the analyst to defeat checks or move to physical hardware (slower, costlier per instance). Inherently cat-and-mouse; a custom AOSP build with realistic properties beats local checks. The Android emulator is QEMU-based (dynamic binary translation / TCG), which leaves many artifacts (MASTG-TECH-0036).

### C1. Build properties (`android.os.Build`)

**How it works.** Emulators ship default/vendor values. Checked fields and tell-tale patterns (MASTG-KNOW-0031):
- `Build.FINGERPRINT` starts with `generic`, contains `test-keys`, `generic/sdk/generic`, `vbox86p`, `ttvm`.
- `Build.MODEL`: `sdk`, `google_sdk`, `Emulator`, `Android SDK built for x86`, `droid4x`, `genymotion`, `nox`.
- `Build.MANUFACTURER`: `unknown`, `Genymotion`, `droid4x`, `andy`.
- `Build.HARDWARE`: `goldfish`, `ranchu`, `vbox86`, `nox`, `ttvm`.
- `Build.PRODUCT`: `sdk`, `sdk_x86`, `vbox86p`, `nox`, `itoolsavm…`.
- `Build.BOARD`/`BRAND`/`DEVICE`, `Build.TAGS`=`test-keys`, `Build.USER`=`android-build`.

Historically, AOSP exposed emulation via `Build.IS_EMULATOR` reading `ro.kernel.qemu` (up to Android 11); Android 12+ reads `ro.boot.qemu`. `ro.kernel.qemu=1` and `ro.secure=0` are classic signals (also used by adb `should_drop_privileges`).

**Identify.** DEX refs to `android/os/Build;->FINGERPRINT/MODEL/...`; `SystemProperties.get`/`__system_property_get("ro.kernel.qemu"|"ro.hardware"|"ro.boot.qemu")`; APKiD prints `anti_vm : Build.TAGS check, possible ro.secure check`.

**Static bypass.** Patch each comparison to the "real-device" branch in smali/`.so`.

**Runtime bypass.** Hook `android.os.Build` static fields (they're final — use Frida field writes) and `SystemProperties.get`/native `__system_property_get` to return physical-device values (MASTG-DEMO-0114 traces these; hpandro write-up shows rewriting `ro.hardware` and the `FileInputStream` feeding `/proc/cpuinfo`):
```js
Java.perform(()=>{ Java.use('android.os.Build').MODEL.value = 'Pixel 7'; });
```

**Limits.** Many fields to cover consistently; a single missed property (e.g., native-read `ro.boot.qemu`) betrays you. Easiest to defeat by building a custom AOSP image.

### C2. Telephony characteristics

**How it works.** `TelephonyManager` returns fixed emulator values: `getLine1Number()` ∈ `15555215554…15555215584`, `getNetworkOperatorName()`=`Android`, `getVoiceMailNumber()`=`15552175049`. Guarded by telephony feature + permissions.

**Identify.** Refs to `TelephonyManager;->getLine1Number/getNetworkOperatorName/getDeviceId`.

**Bypass.** Static patch returns, or hook the getters to realistic values. `TelephonyManager.getDeviceID` override is the OWASP-cited example.

**Limits.** Permission-gated and deprecated on newer APIs (`getLine1Number` deprecated API 33; non-resettable IDs restricted API 29+), so apps increasingly can't read them — reducing both the check's value and the need to spoof.

### C3. Package-name & activity/service indicators

**How it works.** Scan installed packages/launcher activities for emulator prefixes: `com.vphone.`, `com.bignox.`, `com.nox.mopen.app`, `com.bluestacks`, `cn.itools.`, `com.microvirt.`, `com.google.android.launcher.layouts.genymotion`.

**Identify.** `PackageManager.getInstalledPackages/queryIntentActivities`; the prefix string set.

**Bypass.** Hook `PackageManager` to drop emulator packages from results. Note Android 11+ package-visibility (`<queries>`/`QUERY_ALL_PACKAGES`) already blinds many of these checks, causing false negatives in the app's favor.

**Limits.** Visibility rules make this weak on modern Android; cheap to hook.

### C4. File-system artifacts

**How it works.** `File.exists()` on emulator nodes (MASTG-KNOW-0031): `/dev/socket/qemud`, `/dev/qemu_pipe`, `/dev/goldfish_pipe`, `/sys/qemu_trace`, `/dev/socket/genyd`, `/dev/socket/baseband_genyd`; also `/proc/tty/drivers`, `/proc/cpuinfo` containing `goldfish`.

**Identify.** The path string set; `java.io.File`/native `stat`/`openat` on these paths.

**Static/runtime bypass.** Hook `File.exists`/`stat`/`openat` to report absent for emulator paths, or feed real-device content for `/proc/cpuinfo`/`/proc/tty/drivers` (Cesar Rodriguez hooked the `FileInputStream`/`File` constructor to avoid returning files with `goldfish`). Patch comparisons statically.

**Limits.** Must cover both Java and native file APIs and keep `/proc` content internally consistent.

### C5. Sensors, OpenGL renderer, battery, and behavioral signals

**How it works.**
- **Sensors:** real phones expose 15+ sensors; emulators few/none — `SensorManager.getSensorList(TYPE_ALL).size()` thresholding (marginaldeer). Stronger (reveny 2026): cross-check `hasSystemFeature(FEATURE_SENSOR_*)` (reads `/system/etc/permissions` XML) against `getDefaultSensor()`/`getSensorList()` (reads the sensor HAL) — two different sources that are rarely faked together; a feature-flag-true but sensor-null mismatch flags emulation (mind permission-gated sensors like heart-rate/step that legitimately return null).
- **OpenGL:** `GLES20.glGetString(GL_RENDERER/GL_VENDOR)` containing `Android Emulator OpenGL ES Translator`, `SwiftShader`, `Bluestacks`, `Translator`, `Google` vendor.
- **Battery:** exactly 50% / level 0 scale 100 / never-changing level (Evading Android Runtime Analysis, 2014).
- **QEMU timing/TCG:** translation artifacts, `-d in_asm` limitations (MASTG-TECH-0036).

**Identify.** Refs to `SensorManager`, `hasSystemFeature`, `GLES20.glGetString`, `BatteryManager`/`ACTION_BATTERY_CHANGED`.

**Bypass.** Hook sensor/GL/battery getters to realistic values and a consistent set; for the feature-vs-HAL cross-check you must make *both* sources agree. Patch thresholds.

**Limits.** The feature-vs-sensor cross-check is specifically designed to catch single-source spoofing — partial hooks fail. Behavioral/battery monitoring over time is harder to fake convincingly.

### C6. Google Play Integrity API (server-side verdict)

**How it works.** The app requests a device/app integrity verdict (`MEETS_DEVICE_INTEGRITY`, `PLAY_RECOGNIZED`) from Google; emulators/rooted/repacked environments fail. This is attested off-device.

**Bypass.** No reliable local bypass — the verdict is cryptographically signed by Google and validated server-side. Attacks center on environments that still pass (unlocked GMS devices, certain integrity-fix modules) and are brittle. **This is the hard limit of client-side emulator detection.**

**Limits (for the app).** Requires network + Play services; adds latency; but it is the single most robust environment check available.

### C-tools & repos
Frida (field/property hooks), objection, MASTG-DEMO-0114 (Frida emulator-detection trace), Strazzere Anti-Emulator (`strazzere/anti-emulator`), APKiD, hpandro / AndroGoat / UnCrackable test apps, custom AOSP/userdebug builds for the strongest bypass.

---

## D. SSL pinning (certificate / public-key pinning)

Pinning restricts accepted certs/keys so a trusted-CA MITM is rejected. **Pinning is a resilience control, not the TLS security itself.** Bypass only after proving (1) traffic reaches your proxy and (2) your CA is trusted by the store the app actually reads — most "pinning" failures are really proxy-routing or trust-store problems (crusaderproxy).

### D0. Prerequisite — trust store (Android 7 and Android 14 changes)

- Since **Android 7**, apps trust only the **system** CA store unless `network_security_config` opts into `<certificates src="user"/>`. A user-installed Burst/Burp cert alone does nothing against a non-opted-in app.
- Since **Android 14**, the system trust store moved to the **Conscrypt APEX** (`/apex/com.android.conscrypt/cacerts/`) plus the system partition. The old ritual of dropping `<hash>.0` into `/system/etc/security/cacerts` **silently fails** — the cert is present but not consulted. Mount into the conscrypt APEX or use a current Magisk module (AlwaysTrustUserCerts-style). Get this right and *every non-pinning app* decrypts without touching Frida.

### D1. OkHttp `CertificatePinner` (most common)

**How it works.** `new CertificatePinner.Builder().add("host","sha256/…").build()` on the `OkHttpClient`; the check runs in `CertificatePinner.check(host, peerCertificates)` and throws on mismatch. Under the hood OkHttp uses a custom `TrustManager`.

**Identify.** jadx: `okhttp3.CertificatePinner`, `sha256/` pins; `OkHttpClient$Builder.certificatePinner`.

**Static bypass.** Remove the `.certificatePinner(...)` call in smali, or add an NSC with `<certificates src="user"/>` and re-sign; `apk-mitm app.apk` automates decompile→strip pins/NSC→re-sign.

**Runtime bypass.** No-op `check` (both overloads):
```js
Java.perform(function(){
  var P = Java.use('okhttp3.CertificatePinner');
  P.check.overload('java.lang.String','java.util.List').implementation=function(){};
  // newer builds: check$okhttp
});
```
`objection → android sslpinning disable` covers it; `frida-multiple-unpinning` (CodeShare) covers more cases.

**Limits.** Won't touch a *second* native pin (double pinning). Obfuscated/renamed OkHttp needs trace-based discovery.

### D2. Custom `TrustManager` / `X509TrustManagerExtensions`

**How it works.** App implements `X509TrustManager.checkServerTrusted` (or `X509TrustManagerExtensions.checkServerTrusted`) to validate against a pinned `KeyStore`/hash and throws otherwise. Must also handle hostname verification (`HostnameVerifier`) — a frequent weak spot.

**Identify.** Custom `TrustManager`/`SSLContext.init(...)` with non-default managers; `checkServerTrusted` bodies that compare certs.

**Static bypass.** Replace the custom manager with a permissive one and re-sign, or patch `checkServerTrusted` to return.

**Runtime bypass.** Hook `checkServerTrusted` to no-op, and/or hook `SSLContext.init` to inject a trust-all manager. To *discover* a renamed custom pinner, hook `SSLContext.init` and print the `TrustManager[]` class names (e.g., `com.target.security.PinningTrustManager`) then hook it by name (crusaderproxy, 0xashfaq). objection/`frida-multiple-unpinning` hook `TrustManagerImpl.checkTrustedRecursive` and friends.

**Limits.** Preserve **client** cert (mTLS KeyManagers) — a blanket "trust all" nukes client auth and the server drops you. Native/below-TrustManager verification (Conscrypt `Platform`) needs the next layer.

### D3. Network Security Config `<pin-set>` (declarative, API 24+)

**How it works.** `res/xml/network_security_config.xml` `<pin-set>` lists SHA-256 SPKI digests per `<domain>`; the framework validates the chain contains a pinned key. Applies to `HttpsURLConnection`/framework stack and WebView (not custom TrustManagers, not native).

**Identify.** `android:networkSecurityConfig` in `AndroidManifest.xml` → the referenced XML → `<pin-set>`/`<pin>`. TrustKit-Android backports this to API 17+.

**Static bypass (NSC patch).** Decompile, edit `network_security_config.xml` to remove `<pin-set>` and add `<certificates src="user"/>` (and `<debug-overrides>`), re-sign, reinstall. `apk-mitm` does exactly this.

**Runtime bypass.** Covered by universal Frida scripts/objection since it routes through the TrustManager path; or simply system-trust your CA if the app also relies on framework validation.

**Limits.** An expired `<pin-set>` stops being enforced (check the `expiration` attr). Backup-pin presence doesn't help the defender against you; NSC is the easiest layer to patch statically.

### D4. Native pinning (BoringSSL/OpenSSL in `.so`, Cronet) and "double pinning"

**How it works.** Verification in C via BoringSSL `SSL_CTX_set_custom_verify` / `SSL_set_verify` (in `libssl.so`), or pins embedded in a `.so`; NSC/Java hooks do **not** reach it. Cronet (Chromium net stack) pins here too. **Double pinning:** app pins at *both* OkHttp and native — you unpin Java, most calls flow, a few handshakes still fail; those stragglers are the native pin.

**Identify.** `nm -D libssl.so | grep -i verify`; `libssl.so`/`libcronet…`/`libflutter.so` present; traffic still fails after Java unpin.

**Static bypass.** Patch the verify callback in the `.so` to return success (`ssl_verify_ok`=0) and repack.

**Runtime bypass.** Force custom verify to OK:
```js
const f = Module.findExportByName('libssl.so','SSL_CTX_set_custom_verify');
Interceptor.attach(f,{ onEnter(a){ a[2]=new NativeCallback(()=>0,'int',['pointer','pointer']); }});
```
Discover the firing function via `frida-trace -i 'SSL_*'`.

**Limits.** Stripped/static BoringSSL needs pattern scanning; Cronet/custom builds move symbols. This is the layer universal scripts miss.

### D5. WebView pinning

**How it works.** `onReceivedSslError` overridden to reject your cert (or NSC applies to WebView).

**Bypass.** Hook `WebViewClient.onReceivedSslError` to `handler.proceed()`; or rely on NSC/system-trust.

**Limits.** Separate surface from the app's main HTTP stack; easy to forget.

### D6. Flutter (`libflutter.so`) — the wall

**How it works.** Two stacked problems: (1) Dart `HttpClient` **ignores the system proxy**, so nothing reaches your proxy; (2) Flutter bundles its own **BoringSSL + embedded CA store** inside `libflutter.so`, so system-trusting your CA is invisible to it.

**Bypass.** (1) Use **transparent/VPN-mode capture** (`iptables` redirect of outbound 443) so proxy-ignore stops mattering. (2) Hook the engine's stripped verify function `ssl_crypto_x509_session_verify_cert_chain` by **byte-pattern/offset scan**, or patch the engine with **reFlutter** (rebuilds `libflutter.so` to disable verification and reroute). You need *both* fixes.

**Tools & repos.** reFlutter (`Impact-I/reFlutter`), Frida pattern scan, mitmproxy/transparent mode.

**Limits.** Release builds strip the symbol (pattern scan required); engine version churn breaks offsets.

### D-anti-instrumentation (apps that fight the bypass)
Hardened apps detect the tooling: scan `/proc/self/maps` for `frida`/`gum`, probe port **27042**, look for thread `gum-js-loop`, stat `/data/local/tmp/re.frida.server`; root via **RootBeer** (`su`/Magisk paths). Counter: rename/relocate `frida-server` and change its port, prefer the **gadget** (no server/port), or hook the detector (`File.exists`/`String.contains`/`Runtime.exec("su")`). If runtime hooking keeps tripping anti-tamper, abandon it and **statically patch** the pinning method out of smali / use `apk-mitm`, re-sign, reinstall (HackTricks Step 8).

### D-tools & repos
objection (`sensepost/objection`, `agent/src/android/pinning.ts`), Frida + `frida-multiple-unpinning` (CodeShare), `apk-mitm`, reFlutter, Burp/mitmproxy/Crusader, TrustKit-Android (defender), MASTG-TECH-0012.

---

## E. Screen / environment protections

### E1. `FLAG_SECURE` (block screenshots / screen recording / non-secure displays)

**How it works.** `getWindow().setFlags(FLAG_SECURE, FLAG_SECURE)` marks a window secure: system screenshots refuse or produce a black image, screen recordings show a black rectangle, the window won't render on non-secure/cast displays, and it's excluded from the Recents thumbnail. It's per-window, not app-global (Android devs fraud-prevention; Ostorlab; Nightwatch). On Android 17 (target API 37) it's also the way to keep content out of Content Capture.

**Identify.** DEX refs to `WindowManager.LayoutParams.FLAG_SECURE`, `Window.setFlags`, `SurfaceView.setSecure`; test by trying `adb shell screencap` / screen record on the target screen (black/blocked = set).

**Static bypass.** Decompile, remove/invert the `setFlags(FLAG_SECURE,…)` / `addFlags` call (or `const` the mask to 0) in smali, re-sign, reinstall.

**Runtime bypass (Frida).** Neutralize the flag at the `Window.setFlags` and `SurfaceView.setSecure` level (shadow.red / serializethoughts):
```js
Java.perform(function(){
  var W = Java.use('android.view.Window');
  var LP = Java.use('android.view.WindowManager$LayoutParams');
  W.setFlags.overload('int','int').implementation=function(flags,mask){
    flags = flags & ~LP.FLAG_SECURE.value;   // strip FLAG_SECURE
    this.setFlags(flags,mask);
  };
  var SV = Java.use('android.view.SurfaceView');
  SV.setSecure.overload('boolean').implementation=function(b){ this.setSecure(false); };
});
```
An Xposed module exists for the same effect. Then `screencap`/record normally.

**Limits.** Must hook before the window is created (spawn/`--no-pause`); covers the app's own windows only. Doesn't stop a hardware camera photographing the screen (the control's inherent limit). IME/soft-keyboard content isn't covered by the host window's FLAG_SECURE. On a rooted device, raw framebuffer/`screenrecord` via a patched system can still capture.

### E2. Overlay / tapjacking detection & prevention

**How it works.** Tapjacking = a malicious overlay (`SYSTEM_ALERT_WINDOW`, `FLAG_NOT_TOUCHABLE`) tricks the user into tapping a security control. Defenses (MASTG-BEST-0040, Android devs):
- **Prevent:** `setFilterTouchesWhenObscured(true)` / `android:filterTouchesWhenObscured="true"` on sensitive views discards touches delivered while obscured; override `onFilterTouchEventForSecurity` for custom policy. Android 12+ blocks touches passed through non-trusted overlays from another UID by default (SAW/animation caveat: only opacity ≥0.8 blocked). `HIDE_OVERLAY_WINDOWS` hides untrusted overlays.
- **Detect:** inspect `MotionEvent.FLAG_WINDOW_IS_OBSCURED` / `FLAG_WINDOW_IS_PARTIALLY_OBSCURED`; enumerate windows/running overlays.

**Identify.** DEX refs to `filterTouchesWhenObscured`, `onFilterTouchEventForSecurity`, `FLAG_WINDOW_IS_OBSCURED`, `HIDE_OVERLAY_WINDOWS`, overlay enumeration.

**Static/runtime bypass.** Hook `View.onFilterTouchEventForSecurity`/the obscured-flag check to always "not obscured"; patch `setFilterTouchesWhenObscured` to false. (In an assessment this is used to prove the overlay defense can be defeated, not to attack users.)

**Limits.** This is primarily a *defensive* control against third-party malware; "bypassing" it only matters when demonstrating that the app relies on it incorrectly. Platform-default protections (Android 12+) sit below the app and aren't app-patchable.

### E3. Accessibility-service detection

**How it works.** Banker-malware abuses `AccessibilityService` (`CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT`, events `TYPE_WINDOW_STATE_CHANGED`/`TYPE_WINDOW_CONTENT_CHANGED`) to read/drive other apps. Apps defend by enumerating enabled accessibility services and flagging suspicious/non-tool ones (`AccessibilityManager.getEnabledAccessibilityServiceList`, parsing `Settings.Secure enabled_accessibility_services`, inspecting `AccessibilityServiceInfo.getCapabilities()`), and by marking sensitive views **accessibility-data-sensitive** (`accessibilityDataSensitive`, Android 14+) so non-tool services can't read them (MASTG-DEMO-0160, MASTG-TEST-0404; DevSec blog).

**Identify.** Refs to `AccessibilityManager.getEnabledAccessibilityServiceList`, `enabled_accessibility_services`, `accessibilityDataSensitive`, `isAccessibilityDataSensitive`; `adb shell settings get secure enabled_accessibility_services`, `adb shell dumpsys accessibility`.

**Static/runtime bypass.** Hook `getEnabledAccessibilityServiceList`/`Settings.Secure.getString` to hide your service from the app's view, or hook `setAccessibilityDataSensitive`/the detection verdict. Patch the allow/deny list statically.

**Limits.** `accessibilityDataSensitive` only restricts services *not* declared as accessibility tools; declared screen-readers still read everything. MDM can enforce `ACCESSIBILITY_ENFORCEMENT_DEFAULT_DENY` (Android 13+). Pre-Android-14 views lack the sensitive flag.

### E4. VPN / proxy detection

**How it works (VPN).** `ConnectivityManager.getNetworkCapabilities(activeNetwork).hasTransport(TRANSPORT_VPN)`, or string-matching `IS_VPN`/`VpnTransportInfo` in `NetworkCapabilities.toString()`; enumerating interfaces `tun0`/`ppp0` via `NetworkInterface.getNetworkInterfaces()`; checking routes (RKNHardering catalog; vpn-detector-android). **Proxy:** `System.getProperty("http.proxyHost"/"http.proxyPort")`, `ConnectivityManager.getDefaultProxy()`, or `ProxySelector` (Wultra; gulertech). Used to refuse interception or flag fraud.

**Identify.** Refs to `TRANSPORT_VPN`, `getNetworkCapabilities`, `NetworkInterface`, `http.proxyHost`, `getDefaultProxy`.

**Static/runtime bypass.** Hook `hasTransport(TRANSPORT_VPN)`→false, `getNetworkCapabilities`/`.toString()` to drop VPN markers, `NetworkInterface.getNetworkInterfaces()` to hide `tun0`, and `System.getProperty`/`getDefaultProxy` to return null. For capture without triggering proxy checks, use **transparent/VPN-mode `iptables` redirection** instead of a device HTTP proxy (also solves proxy-ignoring stacks). `vpnhide`/`RKNHardering` document per-signal evasion; patch verdicts statically.

**Limits.** Many independent signals (capabilities, interfaces, routes, DNS, proxy) — cover all or get caught; server-side VPN/ASN detection and `DevicePolicyManager.retrieveNetworkLogs` (managed devices) are outside app-local hooking. Proxy detection is a resilience control, not a network-security control (MASTG) — note and move on.

### E5. Repackaging / installer-source / signature checks

**How it works.**
- **Signature check:** `PackageManager.getPackageInfo(pkg, GET_SIGNING_CERTIFICATES)` (API 28+) / legacy `GET_SIGNATURES`; compare the signer cert hash to the embedded release-cert hash — a re-signed repack (attacker lacks the key) mismatches (Otukan).
- **Installer source:** `getInstallerPackageName()` / `getInstallSourceInfo()` must equal `com.android.vending` (Play) to reject sideloads (Ostorlab anti-sideloading; the classic Huawei/360 trick even starts a `VpnService` to cut the installer's network so the source check defaults to pass).
- **Play Integrity** `PLAY_RECOGNIZED` server-side for the genuine build.
- Best practice: do the signer + installer comparison in **native (JNI)** so it can't be trivially smali-patched, paired with signature verification.

**Identify.** Refs to `getPackageInfo`/`GET_SIGNING_CERTIFICATES`/`GET_SIGNATURES`, `signingInfo`, `getInstallerPackageName`/`getInstallSourceInfo`, embedded cert-hash constants, or the equivalent in a `.so`.

**Static bypass.** Patch the smali comparison to always-equal; set the expected installer. Harder when the check is native + obfuscated (then reverse the `.so`, A1/A3).

**Runtime bypass.** Spoof signatures/installer (Java level):
```js
Java.perform(function(){
  var PM = Java.use('android.app.ApplicationPackageManager');
  PM.getInstallerPackageName.implementation=()=> 'com.android.vending';
});
```
Hook `getPackageInfo` to return the original signer (NPatch "signature-bypass" tiers: BASIC Java hooks → SECCOMP redirect for anti-hook/SVC apps). kstools intercepts `getInstallerPackageName` to return the Play package.

**Limits.** Native + Play Integrity is the strong combination: Java hooks don't reach native, and Play Integrity is attested server-side (no reliable local bypass). Hardware-backed signing and server-side signer validation defeat local spoofing. Seccomp-level spoofing (NPatch SECCOMP) is needed against SVC-based native readers and is fragile.

---

## Cross-cutting limits (reality check)

- **Defense-in-depth only.** OWASP repeats for emulator detection, runtime integrity, and anti-debugging: on an attacker-controlled rooted device, any single client-side control is eventually bypassable; the value is raising cost and forcing an escalation.
- **Server-side attestation is the hard wall.** Google Play Integrity (`MEETS_DEVICE_INTEGRITY`/`PLAY_RECOGNIZED`) is the one control with no reliable local bypass because the verdict is signed off-device.
- **Inline syscalls + native checks beat naive Frida.** Ordinary `Interceptor` export hooks and Java hooks miss inline-`svc` reads, native integrity loops, and native pinning — these require seccomp redirection, SVC hooking, `.so` patching, or `/proc` spoofing kept consistent across every artifact.
- **Continuous + redundant checks** (MASTG-BEST-0047) defeat one-shot patches; you must neutralize every call site or the shared helper.
- **Repackaging feedback loop.** Any static patch must also satisfy integrity/CRC/signature checks, or the app self-detects — often the real work is finding and fixing the stored expected value, not the edit itself.

---

## Sources

OWASP MASTG / MASVS / MASWE
- MASTG-KNOW-0028 Anti-Debugging — https://mas.owasp.org/MASTG/knowledge/android/MASVS-RESILIENCE/MASTG-KNOW-0028
- MASTG-DEMO-0116 Native Anti-Debugging Checks with TracerPid and ptrace — https://mas.owasp.org/MASTG/demos/android/MASVS-RESILIENCE/MASTG-DEMO-0116/MASTG-DEMO-0116
- MASTG-DEMO-0115 JDWP Debugging Checks — https://mas.owasp.org/MASTG/demos/android/MASVS-RESILIENCE/MASTG-DEMO-0115/MASTG-DEMO-0115
- MASTG-TECH-0031 Debugging — https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0031/
- MASTG-BEST-0047 Continuous Anti-Debugging Checks — https://mas.owasp.org/MASTG/best-practices/MASTG-BEST-0047
- MASTG-TEST-0352 / 0353 Debugging Detection APIs — https://mas.owasp.org/MASTG-TEST-0352 · https://mas.owasp.org/MASTG/tests/android/MASVS-RESILIENCE/MASTG-TEST-0353/
- MASWE-0064 Debugger Detection Not Implemented — https://mas.owasp.org/MASWE/MASVS-RESILIENCE/MASWE-0064
- MASTG-KNOW-0031 Emulator Detection — https://mas.owasp.org/MASTG/knowledge/android/MASVS-RESILIENCE/MASTG-KNOW-0031
- MASTG-DEMO-0114 Detecting Emulator Detection with Frida — https://mas.owasp.org/MASTG/demos/android/MASVS-RESILIENCE/MASTG-DEMO-0114/MASTG-DEMO-0114/
- MASTG-TECH-0036 Emulation-based Analysis — https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0036
- MASTG-KNOW-0015 Certificate Pinning — https://mas.owasp.org/MASTG/knowledge/android/MASVS-NETWORK/MASTG-KNOW-0015
- MASTG-KNOW-0014 Android Network Security Configuration — https://mas.owasp.org/MASTG/knowledge/android/MASVS-NETWORK/MASTG-KNOW-0014
- MASTG-TECH-0012 Bypassing Certificate Pinning — https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0012/
- MASTG-TOOL-0029 objection — https://mas.owasp.org/MASTG/tools/android/MASTG-TOOL-0029
- MASTG-KNOW-0029 File Integrity Checks — https://mas.owasp.org/MASTG/knowledge/android/MASVS-RESILIENCE/MASTG-KNOW-0029/
- MASTG-KNOW-0032 Runtime Integrity Verification — https://mas.owasp.org/MASTG/knowledge/android/MASVS-RESILIENCE/MASTG-KNOW-0032/
- MASTG-TECH-0165 Identifying Compilers, Obfuscators, Packers (APKiD) — https://mas.owasp.org/MASTG/techniques/android/MASTG-TECH-0165
- MASTG-BEST-0040 Preventing Overlay Attacks — https://mas.owasp.org/MASTG/best-practices/MASTG-BEST-0040/
- MASTG-DEMO-0160 Accessibility Data Sensitivity with Frida — https://mas.owasp.org/MASTG/demos/android/MASVS-PLATFORM/MASTG-DEMO-0160/MASTG-DEMO-0160/
- MASTG-TEST-0404 Runtime Verification of Accessibility Data Sensitivity — https://mas.owasp.org/MASTG/tests/android/MASVS-PLATFORM/MASTG-TEST-0404/
- MASTG-KNOW-0022 Overlay Attacks — https://mas.owasp.org/MASTG/knowledge/android/MASVS-PLATFORM/MASTG-KNOW-0022/
- Resiliency chapter (v1) — https://github.com/OWASP/owasp-mastg/blob/v1.5.0/Document/0x05j-Testing-Resiliency-Against-Reverse-Engineering.md

Android developer / Google docs
- Network security configuration — https://developer.android.com/privacy-and-security/security-config
- Secure sensitive activities (FLAG_SECURE, HIDE_OVERLAY_WINDOWS) — https://developer.android.com/security/fraud-prevention/activities
- Tapjacking — https://developer.android.com/privacy-and-security/risks/tapjacking
- WindowManager.LayoutParams (FLAG_SECURE) — https://developer.android.com/reference/android/view/WindowManager.LayoutParams
- FLAG_SECURE / REQUIRE_SECURE_ENV (Play Console) — https://support.google.com/googleplay/android-developer/answer/14638385

RE blogs / guides
- Crusader — SSL pinning bypass with Frida (layer-by-layer; Android 14 APEX; Flutter; double pinning) — https://crusaderproxy.com/research/en/posts/ssl-pinning-bypass-with-frida-android/
- Ashfaqul Haq — Defeating Android SSL pinning 2026 (Frida-first) — https://0xashfaq.github.io/blog/mobile-pentest/android-frida-ssl-pinning-bypass/
- ROBINX0 — Complete Guide to Android SSL Pinning Bypass — https://robinx0.github.io/blogs/mobile-security/complete-ssl-pinning-bypass/
- HackTricks — Android anti-instrumentation & SSL pinning bypass — https://hacktricks.wiki/en/mobile-pentesting/android-app-pentesting/android-anti-instrumentation-and-ssl-pinning-bypass.html
- HackTricks — Accessibility Services Abuse — https://hacktricks.wiki/en/mobile-pentesting/android-app-pentesting/accessibility-services-abuse.html
- shadow.red — Frida FLAG_SECURE bypass — https://shadow.red/notes/frida-flag-secure-bypass/
- serializethoughts — Bypassing Android FLAG_SECURE using Frida — https://serializethoughts.com/2018/10/07/bypassing-android-flag_secure-using-frida
- Just Mobile Security — Bypassing Android Anti-Emulation (part I) — https://www.justmobilesec.com/en/blog/bypassing-android-anti-emulation-part-i
- 0x0v1 — Bypassing Emulation Detection (CashApp/Revolut) — https://www.0x0v1.com/bypassing-emulation-detection-for-android-on-major-apps-such-as-cashapp-revolut-banking-apps/
- reveny — Detecting Android Emulators the Right Way (sensor/feature cross-check) — https://reveny.me/posts/detecting-android-emulators-the-right-way
- marginaldeer — Root/Emulator detection bypass — https://www.marginaldeer.com/blog/android-root-emulator-detection-bypass/
- Cesar Rodriguez — hpandro QEMU/Genymotion property spoofing — https://cmrodriguez.me/blog/hpandro-6/
- From Opaque to Clear — Reversing OLLVM anti-tampering in Android native code — https://androidmobiles.org/from-opaque-to-clear-reversing-obfuscator-llvms-anti-tampering-checks-in-android-native-code/
- Guardsquare — Securely implement TLS certificate checking — https://www.guardsquare.com/blog/how-to-securely-implement-tls-certificate-checking-in-android-apps
- Ostorlab — FLAG_SECURE — https://blog.ostorlab.co/understanding-android-flag-secure-screen-security.html · Anti-sideloading — https://docs.ostorlab.co/kb/ANTI_SIDELOADING_MISSING/index.html
- Otukan — Detect repackaging in Android apps — https://otukan.co/how-to-detect-repackaging-in-android-apps
- Wultra — HTTP Proxy Detection — https://developers.wultra.com/components/malwarelytics-android/develop/documentation/HTTP-Proxy-Detection · SSL pinning Android — https://developers.wultra.com/components/ssl-pinning-android/develop/documentation
- DevSec Blog — Detecting banker malware / accessibility abuse — https://devsec-blog.com/2024/03/detecting-banker-malware-installed-on-android-devices

GitHub repos / tools
- DetectFrida (syscall reads, native section checksums, Frida thread/pipe detection) — https://github.com/darvincisec/DetectFrida (source: app/src/main/c/native-lib.c)
- objection (pinning.ts) — https://github.com/sensepost/objection/blob/master/agent/src/android/pinning.ts
- TrustKit-Android (defender, NSC backport) — https://github.com/datatheorem/trustkit-android
- Strazzere Anti-Emulator — https://github.com/strazzere/anti-emulator
- RKNHardering (VPN/proxy detection catalog) — https://github.com/xtclovver/RKNHardering/blob/main/docs/README.en.md
- vpn-detector-android (anti-fraud VPN signals) — https://github.com/s1mb1o/vpn-detector-android
- vpnhide (selective VPN-signal hiding) — https://github.com/okhsunrog/vpnhide/blob/main/docs/detection-vectors.md
- NPatch signature-bypass tiers (Java→seccomp) — https://deepwiki.com/7723mod/NPatch/4.5-signature-bypass-system
- android-security-handbook (emulator detection, tapjacking labs) — https://github.com/harshdhamaniya/android-security-handbook

Academic / papers
- The Dark Side of Native Code on Android (ACM TOPS 2025) — https://dl.acm.org/doi/10.1145/3712308
- Protecting Android Apps from Repackaging Using Native Code (FPS 2019) — https://tik-db.ee.ethz.ch/file/e2ba6bcc3019e242a35218be8c3297e4/Repackaging_Protection__FPS_Paper.pdf
- An Anti-Reverse Engineering Technique using Native code and OLLVM (RACS 2017) — https://dl.acm.org/doi/10.1145/3129676.3129708
- Practical Android Software Protection in the Wild (ACM CSUR 2025) — https://dl.acm.org/doi/10.1145/3757735
- Analysis and Bypass of Android Anti-Reverse Engineering Mechanisms (TU Wien 2023) — https://repositum.tuwien.at/bitstream/20.500.12708/188163/1/Kalauner%20Paul%20Gabriel%20-%202023%20-%20Analysis%20and%20Bypass%20of%20Android%20Application...pdf
- Evading Android Runtime Analysis via Sandbox Detection (ASIA CCS 2014) — https://dl.acm.org/doi/pdf/10.1145/2590296.2590325
- You Shall not Repackage! Demystifying Anti-Repackaging on Android — https://arxiv.org/html/2009.04718v3
- Signature Verification Based on Dex CRC and Blake2 — https://doi.org/10.3991/ijim.v17i19.42575

---

