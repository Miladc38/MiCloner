# 01 — Cloning engines for an Android "App Cloner" (research, Dec 2026)

Scope: how to make side-by-side copies of installed apps (own name / icon / data) on Android 12–15+ with a host app targeting SDK 34–36. Researched 2026-12-05. Repo stats (stars, license, last commit) were read from the live GitHub pages and `commits.atom` feeds on that date; two source repos (NewBlackbox, TwinnDroid) were shallow-cloned and inspected directly.

---

## TL;DR

* **Two real ways to do it:** (a) **repackage** the APK under a new package name and install it as a real app, or (b) **virtualize** — run the unmodified APK inside your own process space via a hook-based "virtual engine". A third, OS-native option is (c) **work profile / clone profile** (Shelter/Island style), which gives exactly one extra copy per profile.
* **For a solo developer in 2026, build (a) as the core and (c) as a fallback.** Use REAndroid **ARSCLib** (binary manifest + `resources.arsc` editing, pure Java, Apache-2.0) + Google **apksig** (signing + 16 KB alignment, Apache-2.0) + `PackageInstaller` sessions (+ optional **Shizuku** for silent installs). The best open reference is **TwinnDroid** (GPL-3.0, Kotlin/Compose, actively developed — last commit 2026-12-05), which implements exactly this pipeline plus a work-profile sandbox.
* **Do not build (b) yourself.** Open-source engines (BlackBox forks) are a moving target that breaks on each Android release (ART offsets, hidden APIs, removed internal classes), must target **SDK 28** (NewBlackbox's `targetSdkVersion = 28`) — which Play forbids and Play Protect flags — and the most mature engine (VirtualApp) is commercially licensed.
* **Distribution:** plan to ship **outside Google Play** (GitHub releases / F-Droid / own site). A cloner is not among Play's permitted uses for `REQUEST_INSTALL_PACKAGES`, and `QUERY_ALL_PACKAGES` is hard to justify. App Cloner itself ships its real app as an APK from its website.
* **2027 risk to plan for:** Android developer verification goes global in 2027. Every clone is a new, unregistered package signed with a user key, so on certified devices the user will need the one-time "advanced flow" (24 h wait) or ADB-class installs. Virtualization and the work-profile route (which installs the *original*, registered app) are not affected the same way.

---

## 1. The approaches and their trade-offs

### 1(a) APK repackaging ("true clones")

**What it is.** Copy the installed app's APK(s), change the package name and other identity fields in the binary manifest/resources, re-sign with your own key, and install as a separate app. Android gives the new package its own UID and data directory, so logins are separate.

Installed APKs are readable by any app: `ApplicationInfo.sourceDir` + `splitSourceDirs` (Approov explains this "quirk" that cloners rely on: https://approov.io/blog/cloner-apps-playing-in-a-shared-sandbox).

**Concrete pipeline (as implemented in TwinnDroid's `engine/CloneEngine.kt` + `engine/ManifestPatcher.kt`, read from source):**

```
source APKs (base + every split)
 └─ ARSCLib ApkModule.loadApkFile() for EACH apk
     • manifest package → new package (also in resources.arsc PackageBlock name,
       because Resources.getIdentifier(..., getPackageName()) resolves against it)
     • relative class names (".Foo") → absolute (oldPkg + ".Foo")
     • remove android:sharedUserId; remove <instrumentation>
     • <permission>/<permission-group>/<permission-tree> declared by the app → renamed,
       and every reference to them (uses-permission, android:permission=…) rewritten
     • <provider android:authorities> → re-scoped under new package
       (also follow @string/ references — e.g. Reddit stores the authority in a string resource)
     • taskAffinity starting with oldPkg → newPkg
     • base APK only: android:label, icon (inject a new drawable entry + PNG), remove
       user-chosen permissions, optional debuggable
     • optional "hardening": remove QUERY_ALL_PACKAGES / INTERNET / AD_ID, un-export components,
       disallow backup, etc.
 └─ strip old signatures (META-INF/*.SF|RSA|DSA|EC|MF, stamp-cert-sha256, APK Signing Block)
 └─ store resources.arsc uncompressed (required for targetSdk ≥ 30 apps on Android 11+)
 └─ apksig ApkSigner: v2 + v3 (v1 only if minSdk < 24),
    setLibraryPageAlignmentBytes(16384)  ← 16 KB page alignment for .so (Android 15+ devices)
 └─ PackageInstaller session with ALL splits written into one session
    (setRequireUserAction(USER_ACTION_NOT_REQUIRED) on API 31+ so later updates of
     clones you installed can skip the prompt), or Shizuku `pm install-*`
```
Source: https://github.com/starlightjulie/TwinnDroid (README "How cloning works" + `app/src/main/java/com/twinndroid/engine/*`, `install/SessionInstaller.kt`).

Note that apksig handles alignment, so **no separate zipalign step is needed** if you sign with apksig and set page alignment.

**Two depth levels of repackaging:**

| Level | What changes | Pros | Cons |
|---|---|---|---|
| Manifest/resources only (TwinnDroid, App Cloner's "Manifest cloning mode") | binary XML + arsc, no dex | fast, low crash risk, works on obfuscated apps | code that hard-codes its own package name/authority, or checks its signature, breaks |
| Manifest + dex (+ injected runtime) (App Cloner default mode) | also rewrites string constants / injects a small runtime (hooks) into `classes*.dex` | enables "package name check workaround", identity spoofing, 300+ mod options | much harder: dex rewriting/multidex limits, more crashes, more AV/Play Protect flags |

App Cloner's own help says: "If the cloned app crashes, try enabling Cloning mode > Skip native libraries or switch to the Manifest cloning mode," and lists workarounds like *Package name check workaround*, *APK check workaround*, *Clone check workaround* (https://appcloner.blog/2020/04/19/app-cloner-overview/). Its premium option list (Change Android ID, fake camera, notification filters, etc.) shows it injects runtime code into clones (https://appcloner.app/).

**How App Cloner (appcloner.app, by AppListo) does it — what is publicly confirmed:**
* "The only multi-account app that creates true, installable clones" — i.e. repackaging, not virtualization. Distributed as a direct APK download (v4.0.15, 2026-11-23); Google Play only hosts a purchase companion app. (https://appcloner.app/)
* "Cloning an app will change its certificate … Features that depend on the app certificate like Google logins, Google Play Services, Google Play Games, Google Drive backup or in-app purchases WILL NOT WORK." (https://appcloner.app/)
* Clones "intentionally target older Android versions," which makes Play Protect show "Unsafe app blocked" — users must tap *More details → Install anyway* (https://appcloner.blog/2024/04/16/unsafe-app-blocked-message/).
* Google sign-in fails because Google verifies package name + signing certificate against the developer's OAuth client (https://appcloner.blog/2019/10/03/google-logins-in-cloned-apps).
* Supports split/bundle inputs: `.apks`, `.apkm`, `.xapk`, and APKs from installed app-bundle apps (https://appcloner.blog/2020/10/23/app-bundle-support-for-apk-files).

**Known problems with repackaging (and the fix where one exists):**

| Problem | Symptom | Mitigation |
|---|---|---|
| Split APKs / App Bundles | base alone won't install or crashes (missing `config.arm64_v8a`, density splits) | Patch + re-sign **every** split with the same key and same new package, commit all in one `PackageInstaller` session; or merge into one APK (APKEditor `m` command removes `isSplitRequired`, `splitTypes`, `com.android.vending.splits*` metadata — https://github.com/REAndroid/APKEditor) |
| Content-provider authority clash | install fails (`INSTALL_FAILED_CONFLICTING_PROVIDER`) | rewrite every `android:authorities` incl. `@string` refs (TwinnDroid does this) |
| Custom permission name clash | install fails (`INSTALL_FAILED_DUPLICATE_PERMISSION`) | rename declared permissions + all references |
| Hard-coded package name / authority in code | crash, or clone talks to the original app's provider | dex string rewriting (App Cloner default mode) or runtime hook — not available in manifest-only mode |
| App checks its own signature / anti-tamper (Promon SHIELD, Supercell games, many banks) | closes immediately | none without injected hooks; even then often detected. TwinnDroid detects common protectors up front (`engine/TamperScan.kt`) and offers the work-profile route instead |
| Google Sign-In, Play Games, Drive backup, in-app billing | fail | none (certificate bound) — fundamental |
| FCM push | may not arrive | registration is bound to original package/cert; generally broken |
| Play Integrity / key attestation / reCAPTCHA | fail | none |
| Android 14+ min installable targetSdk = 23 | `INSTALL_FAILED_DEPRECATED_SDK_VERSION` | don't lower targetSdk below 23 (https://developer.android.com/about/versions/14/behavior-changes-all) |
| Play Protect warnings | "Unsafe app blocked" for clones with old targetSdk / unknown cert | keep clone targetSdk as original; educate user |
| Clone updates | clone doesn't auto-update | re-clone from the updated original with the **same key** → installs over, keeps data (TwinnDroid has an update worker for this); back up the signing key or clones become un-updatable |
| Developer verification (2027 global) | clone packages are unregistered | user must enable "advanced flow" once (24 h wait) or install via ADB-class path (see §4) |

### 1(b) Virtualization / sandbox engines

**How they work (common architecture, from VirtualApp's README and NewBlackbox source):**
* **Host app declares a pool of stub components** in its manifest — NewBlackbox's `Bcore` manifest has 151 `<activity>`, 103 `<service>`, 52 `<provider>` across **51 processes** (`:p0` … `:p49` + core), e.g. `.proxy.ProxyActivity$P0`. Guest components are launched "inside" these stubs.
* **Framework (Java) layer:** replaces system-service binder proxies (`IActivityManager`, `IPackageManager`, …) with dynamic proxies that rewrite arguments (guest package → host package) on the way out and back on the way in. NewBlackbox has **88** service proxy classes under `fake/service/` (IActivityManagerProxy, IPackageManagerProxy, ILocationManagerProxy, GmsProxy, IXiaomiMiuiServicesProxy …) plus its own virtual `BActivityManagerService`, `BPackageManagerService`, `BPackageInstallerService`, `BJobManagerService` under `core/system/`.
* **Native layer:** IO redirection (guest's `/data/data/<pkg>` → host's private dir), `getCallingUid` / libc hooks, ART method hooks. NewBlackbox: `cpp/Hook/{BinderHook,FileSystemHook,UnixFileSystemHook,DexFileHook,RuntimeHook,VMClassLoaderHook}.cpp`, `JniHook/ArtMethod.h`, inline hooking via **Dobby** + **xDL**, hidden-API bypass (`hidden_api.cpp`), `Utils/AntiDetection.cpp`.
* **32/64-bit:** a process can only be one ABI, so engines ship a second "plugin/ext" APK for the other ABI (VirtualApp README).
* **Fundamental limits:** every guest shares the host's kernel UID, so anything the kernel sees (e.g. `SO_PEERCRED`) can't be spoofed in user space — BlackBoxReborn documents WhatsApp companion-link failing for this reason; strong Play Integrity fails (https://github.com/fdavids77/BlackBoxReborn).

**Why it's hard on Android 14–17 (documented breakages):**
* `targetSdkVersion = 28` in NewBlackbox's root `build.gradle` (compileSdk 35, minSdk 21) — needed for hidden-API and behaviour leniency. Play now requires new apps/updates to target **API 36** (since 2026-08-31; https://support.google.com/googleplay/android-developer/answer/11926878), and Play Protect blocks apps targeting old SDKs (TwinnDroid Lab, which targets 28 for the same reason, triggers "Unsafe app blocked").
* Android 14 "safer dynamic code loading": for targetSdk ≥ 34 every dynamically loaded dex/apk must be read-only (https://developer.android.com/about/versions/14/behavior-changes-14) — engines load guest code dynamically.
* BlackBoxReborn's COMPAT notes list per-version fixes: `PackageParser` no longer usable on API 34+, ART `ArtMethod` offsets changed in 15/16, hidden-API exemption path changed in 17 (https://github.com/fdavids77/BlackBoxReborn — treat with caution: its docs reference `com.lody.virtual` paths that don't match BlackBox's `top.niunaijun` packages, and its README badge says GPL-3.0 while GitHub detects Apache-2.0).
* VirtualApp's commercial changelog (2024-2026) shows the scale of upkeep: hundreds of fixes for Android 15/16/17, 16 KB pages, seccomp-bpf, AttributionSource, per-OEM services (https://github.com/asLody/VirtualApp).
* **Play policy:** "On-device Android containers" must honour apps that declare `<property android:name="REQUIRE_SECURE_ENV" android:value="1"/>` and must not load them or proxy for them (https://support.google.com/googleplay/android-developer/answer/9888379, https://developer.android.com/training/basics/intents/limit-play-loading).

**Engine inventory (checked 2026-12-05):**

| Project | URL | Stars | License | Last commit | Android support (as claimed) | Notes |
|---|---|---|---|---|---|---|
| VirtualApp (asLody) | https://github.com/asLody/VirtualApp | 11.2k | none detected; README demands a paid commercial licence for *any* use and threatens legal action | 2026-12-01 (README/changelog only; open code frozen Dec 2017) | open code: old; commercial: 5.0–17 | The original engine. Commercial version: Binder interception instead of dynamic proxies, seccomp-bpf, 16 KB pages, GMS. Not usable for an open project. |
| VirtualXposed | https://github.com/android-hacker/VirtualXposed | 16.1k | GPL-3.0 (but derived from VA; README forbids commercial use) | 2022-06-07 | 5.0–10 | VA + epic Xposed. Dead for modern Android. |
| BlackBox (FBlackBox) | https://github.com/FBlackBox/BlackBox | 2.6k | none detected | 2024-04-12 | — | Author deleted the code after an incident (issues #121/#122); README is now only a notice. |
| AlienWolfX/BlackBox | (not found) | — | — | — | — | Repo page returned nothing on 2026-12-05; could not verify. |
| NewBlackbox (ALEX5402) | https://github.com/ALEX5402/NewBlackbox | 515 | Apache-2.0 | 2026-07-19 | 5.0–14+ (README mentions 15) | Best-known maintained BlackBox continuation. Modules: `Bcore`, `black-reflection`, `compiler` (annotation processor), `app`. Dobby + xDL native hooks. targetSdk 28. |
| BlackBoxReborn | https://github.com/fdavids77/BlackBoxReborn | 13 | Apache-2.0 (README badge says GPL-3.0) | 2026-08-14 | claims 14–17 working | Fork of NewBlackbox with documented API 34–37 fixes; young, tiny. |
| Blacks-BlackBox | https://github.com/Black00Z/Blacks-BlackBox | 34 | Apache-2.0 | 2026-05-12 | 14+, 16 hardening | Another fork. |
| ZENINXOP/BlackBox (ZCore) | https://github.com/ZENINXOP/BlackBox | 12 | — | — | free 5–14; paid 5–17 | Ships a zip, not real source. |
| renjana | https://github.com/josskixg/renjana | 500 | Apache-2.0 | 2026-08-25 | 10+ | Newer container app; changelog mentions Android 14/15 hardening. |
| ServenScorpion/VirtualApp | https://github.com/ServenScorpion/VirtualApp | 1.6k | none | 2026-10-21 | up to 12/14 | Leaked/derived VA; licence unclear — avoid. |
| ISEKHON/VirtualApp, BaltzarL/VirtualApp-A16 | https://github.com/ISEKHON/VirtualApp | 8 / 0 | Apache-2.0 | 2026-03-05 | 5–14 | Self-described "highly unstable". |
| MultiApp (WaxMoon) | https://github.com/WaxMoon/MultiApp | 1.0k | AGPL-3.0 | 2026-10-28 | 6–13 (open snapshot) | UI open, **core is precompiled JARs/APKs**; README says GitHub no longer maintained, product moved to Google Play. |
| SpaceCore | https://github.com/FSpaceCore/SpaceCore | 861 | free **closed-source** SDK | 2024-02-01 | 6–14 | Usable binary SDK, but not open. |
| Twoyi | https://github.com/twoyi/twoyi | 2.0k | MPL-2.0 | archived (2023-04) | runs an Android 8.1 container | System-level container; archived. |

**Hooking building blocks** (if you ever go this way): LSPlant (ART hook, LGPL-3.0, 1.4k★, last commit 2026-12-04, https://github.com/LSPosed/LSPlant); Pine (ART hook, 1.6k★, 2025-11, https://github.com/canyie/pine); Dobby (inline hook, Apache-2.0, 4.9k★, 2024-03, https://github.com/jmpews/Dobby); ByteDance bhook (PLT hook, MIT, 2.6k★, 2026-06, https://github.com/bytedance/bhook); AndroidHiddenApiBypass (Apache-2.0, 2.6k★, 2026-10, https://github.com/LSPosed/AndroidHiddenApiBypass).

### 1(c) Work profile / clone profile (OS-native isolation)

| Project | URL | Stars | License | Last commit | How |
|---|---|---|---|---|---|
| Shelter | https://github.com/PeterCxy/Shelter (mirror of gitea.angry.im) | 3.7k | GPL-3.0 | 2026-09-28 | Becomes profile owner of a work profile via `DevicePolicyManager` provisioning; clones apps into it, freeze, etc. README: "effective maintenance mode", but kept current for new Android releases. On F-Droid. |
| Island | https://github.com/oasisfeng/island | 4.0k | Apache-2.0 | 2021-09-02 (repo) | Same idea; public repo inactive since 2021. |

* **Pros:** runs the *original, unmodified, correctly signed* app — Google sign-in, FCM, Play Integrity basic, anti-tamper apps all work. No hooking, no targetSdk games. Installs registered apps, so developer verification doesn't bite.
* **Cons:** **one work profile per device** (TwinnDroid: "If Shelter, Island or your job already has it, you'll need to remove that one first"); one extra copy per profile; OTP SMS don't reach profile apps; some banking apps refuse work profiles. Play treats enterprise-style work-profile apps as *not* on-device containers (https://support.google.com/googleplay/android-developer/answer/13609005).
* **Clone profiles** (the OEM "dual apps" user type) can give more copies on some phones but need shell privileges — TwinnDroid creates them through **Shizuku** ("Spaces"); count varies by device (author reports 5 on a Moto G, 1 on an S25 Ultra).

---

## 2. Recommended architecture for a solo-built open app (2026)

**Recommendation: a repackaging cloner (1a, manifest-level first) + an optional work-profile sandbox (1c) + optional Shizuku integration. No home-grown virtual engine.**

Reasoning:
1. **Maintainability.** The repackaging engine is ~1.3k lines of Kotlin in TwinnDroid (`engine/` = 1,302 lines total) on top of two well-maintained libraries. A virtual engine is tens of thousands of lines of hooks that break every Android release (§1b) — VirtualApp needs a paid team for that.
2. **Compatibility ceiling is set by Google, not by you.** Certificate-bound features (Google login, FCM, Integrity) fail in *both* repackaged clones and open-source virtual engines. The only route that keeps them is the work profile — so offer it as the fallback, exactly as TwinnDroid does ("Add original to sandbox").
3. **Modern targetSdk.** Repackaging + work profile work with your host app at targetSdk 36; virtualization needs 28.
4. **Licensing is clean:** ARSCLib (Apache-2.0) + apksig (Apache-2.0) + Shizuku-API (MIT/Apache-2.0). If you copy TwinnDroid code you inherit **GPL-3.0 plus its ADDITIONAL-TERMS** (keep credit, new name/icon, mark as modified) — study it, but write your own code if you want licence freedom.
5. **Phase 2 (optional):** dex-level package-name/signature workaround by injecting a small loader into the clone (the technique LSPatch uses for signature spoofing — https://github.com/JingMatrix/LSPatch, GPL-3.0, 4.5k★, active 2026-10-23; original LSPosed/LSPatch archived). Only after the manifest-level engine is solid.

**Suggested module/package structure (Kotlin, Jetpack Compose), modelled on TwinnDroid's layout:**

```
:app                      Compose UI, navigation, onboarding
  ui/  (AppPicker, CloneEditor, IconEditor, Clones list, Sandbox tab, Settings)
:engine                   pure-JVM, unit-testable on desktop
  ApkSources        – collect base+splits from ApplicationInfo / .apks/.xapk/.apkm files
  ManifestPatcher   – package rename, relative→absolute names, authorities (+@string),
                      custom permissions, taskAffinity, sharedUserId/instrumentation removal,
                      label/icon, permission removal, hardening flags
  ResourcePatcher   – resources.arsc package name, authority strings, new icon drawable
  IconFactory       – badge / hue / custom bitmap → PNG (adaptive + legacy)
  TamperScan        – detect Promon/DexGuard/signature-check libs, warn before building
  Signer            – apksig v2+v3 (v1 if minSdk<24), 16 KB lib alignment
  SigningKeys       – per-install key (or per-clone key) in Android Keystore/PKCS12, export/import
  CloneEngine       – orchestrates: load → patch each split → strip sigs → store arsc → sign
:installer
  SessionInstaller  – PackageInstaller multi-APK session, status receiver
  ShizukuInstaller  – optional silent install / `pm` operations
:sandbox (optional)
  DeviceAdminReceiver, profile provisioning, cross-profile bridge (intent forwarding),
  freeze/unfreeze, install-original-into-profile
:data
  CloneConfig (id, sourcePkg, clonePkg, label, icon, removedPerms, keyAlias), Room/DataStore,
  Backup (configs + signing key), UpdateWorker (WorkManager: detect original updated → rebuild)
```

TwinnDroid's real paths for reference: `engine/{ManifestPatcher,CloneEngine,ApkExporter,ApkSources,TamperScan,IconFactory,SigningKeys,CrashClassifier}.kt`, `install/{SessionInstaller,ShizukuInstaller,ShellService}.kt`, `sandbox/{SandboxPolicy,SandboxBridge,SandboxBridgeActivity,SandboxAdminReceiver,SandboxFileProvider}.kt`, `data/{CloneConfig,CloneRepository,BackupManager}.kt`, `UpdateWorker.kt`. Build: compileSdk 36, minSdk 26, targetSdk 36; deps `arsclib-1.4.0-android.jar` (Maven Central release with bundled `android.*`/`org.xmlpull.*` stub classes stripped — needed to avoid clashes on Android), `com.android.tools.build:apksig:8.13.2`, `dev.rikka.shizuku:api/provider:13.1.5`.

**If you nonetheless want a virtual engine** (e.g. as a separate experimental "Lab" app like TwinnDroid Lab): fork **NewBlackbox** (Apache-2.0) — structure `Bcore/` (`core/system/{am,pm,accounts,location,notification,os,permission,user}`, `fake/{hook,service,delegate,provider,frameworks}`, `proxy/`, `cpp/{Hook,JniHook,Dobby,xdl}`), `black-reflection/` + `compiler/` (annotation-generated reflection stubs, package `black.android.*`), `app/`. Ship it separately, off-Play, and enforce `REQUIRE_SECURE_ENV`.

---

## 3. On-device (pure Java/Kotlin) libraries for APK parsing/editing/signing

| Library | URL | License | Stars / activity | Use |
|---|---|---|---|---|
| **ARSCLib** (REAndroid) | https://github.com/REAndroid/ARSCLib | Apache-2.0 | 422★, last commit 2026-11-05 | Read/write `resources.arsc` and binary XML (AndroidManifest + res XML) with no aapt/aapt2; `ApkModule`, `AndroidManifestBlock.setPackageName/setApplicationLabel/...`, `TableBlock/PackageBlock/Entry`; also a dex reader/writer (APKEditor's "internal" dex lib, dex ≤ 042). Maven: `io.github.reandroid:ARSCLib`. Runs on Android. |
| **APKEditor** (REAndroid) | https://github.com/REAndroid/APKEditor | Apache-2.0 | 2.5k★, last commit 2026-11-24 | CLI built on ARSCLib: decode/build/**merge splits** (XAPK/APKM/APKS → one APK)/refactor/protect/info. Good source to read for split-merge and manifest sanitising logic. |
| **apksig** (Google) | https://android.googlesource.com/platform/tools/apksig/ (Maven `com.android.tools.build:apksig`, latest on Google Maven `9.6.0-alpha08`; TwinnDroid uses 8.13.2) | Apache-2.0 | AOSP | `ApkSigner` v1/v2/v3/v4 signing + verification; `setLibraryPageAlignmentBytes(16384)` does the 16 KB `.so` alignment, so zipalign is unnecessary. Runs on Android (keys via JCA). |
| Bouncy Castle | https://www.bouncycastle.org/ | MIT-style | — | Generate self-signed X.509 cert for the signing key on device (TwinnDroid uses it). |
| zipalign-java | https://github.com/Iyxan23/zipalign-java | MIT | 79★, 2025-06-20 | Pure-Java zipalign, only needed if you don't sign with apksig. (MuntashirAkon/zipalign-android is archived.) |
| zip4j | https://github.com/srikanth-lingala/zip4j | Apache-2.0 | 2.2k★, 2026-03-11 | General zip I/O (reading .xapk/.apkm containers) if needed. |
| smali/baksmali + dexlib2 | https://github.com/google/smali (maintained fork; JesusFreke/smali last 2022) | BSD-3 (original); GitHub shows NOASSERTION | 411★, 2026-08-25 | Dex-level rewriting for "phase 2" (package-name string rewriting, injecting a loader). Heavy on memory for big apps. |
| Apktool | https://github.com/iBotPeaches/Apktool | Apache-2.0 | 27.5k★, 2026-12-01 | Desktop reference; needs aapt2 binaries → **not suitable on-device**. |
| apk-mitm | https://github.com/niklashigi/apk-mitm | MIT | 5.2k★, 2024-04 | Node.js CLI (uses apktool) — desktop only; useful only as a reference for "patch + re-sign + handle bundles". |
| Shizuku / Shizuku-API | https://github.com/RikkaApps/Shizuku , https://github.com/RikkaApps/Shizuku-API | Apache-2.0 / MIT | 35.6k★ / 2.9k★ (API last commit 2026-11-19) | Optional: silent multi-APK install, grant special access, manage clone profiles via shell UID. |
| LSPatch (JingMatrix) | https://github.com/JingMatrix/LSPatch | GPL-3.0 | 4.5k★, 2026-10-23 | Reference for injecting a loader + signature-spoofing into a repackaged APK. |

Not needed: aapt/aapt2 native binaries (ARSCLib replaces them).

---

## 4. Permissions, platform rules and Play Store policy

**Host app manifest (repackaging + sandbox design):**

| Permission | Why | Play status |
|---|---|---|
| `REQUEST_INSTALL_PACKAGES` | `PackageInstaller` sessions to install clones (required for targetSdk ≥ 26) | **Restricted.** Permitted only when core purpose is one of: web browsing/search, communication with attachments, file sharing/transfer/management, enterprise device management, backup & restore, device migration; requires Permissions Declaration Form (https://support.google.com/googleplay/android-developer/answer/12085295). An app cloner is not on that list → high rejection risk. |
| `REQUEST_DELETE_PACKAGES` | uninstall clones from inside the app | normal-ish; fine |
| `QUERY_ALL_PACKAGES` | list every installed app as a clone source | **Restricted.** Permitted for device search, antivirus, file managers, browsers, (exceptions: gambling, banking) — must justify that `<queries>` isn't enough (https://support.google.com/googleplay/android-developer/answer/10158779). Alternative: `<queries><intent><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent></queries>` lists launchable apps only. |
| `POST_NOTIFICATIONS` | "clone update available" notices | runtime permission (API 33+) |
| `FOREGROUND_SERVICE` (+ type) | long clone builds / sandbox helpers | declare a type (Android 14+) |
| `BIND_DEVICE_ADMIN` on the admin receiver | work-profile sandbox (profile owner) | fine; Play doesn't treat work-profile apps as containers |
| `INTERNET` | update check only (optional) | — |
| `moe.shizuku.manager.permission.API_V23` | Shizuku (optional) | — |

**Platform rules that affect clones (Android 12–15+):**
* Android 14+: can't install APKs with targetSdk < 23 (`INSTALL_FAILED_DEPRECATED_SDK_VERSION`) (https://developer.android.com/about/versions/14/behavior-changes-all).
* Android 15+ / 16 KB-page devices: native libs must be 16 KB-aligned — use apksig's page alignment.
* Android 11+: `resources.arsc` must be stored uncompressed and aligned for apps targeting ≥ 30.
* Play Protect: unknown cert + old targetSdk ⇒ "Unsafe app blocked" (App Cloner blog, link above).
* **Android developer verification:** live since 2026-09-30 for installs from 7 participating stores in Brazil, Indonesia, Singapore, Thailand; global rollout begins January 2027 and expands to *all installation sources* on certified devices (Android 8+). Unregistered apps can be installed only after the user's one-time "advanced flow" (developer mode → restart → 24 h wait → biometric confirm; can stay enabled indefinitely) or via ADB; updates to unregistered apps also need the advanced flow or ADB. Checks don't run on devices physically in comprehensively sanctioned countries. (https://developer.android.com/developer-verification/guides/faq , https://developer.android.com/developer-verification/guides). **Impact:** every repackaged clone is an unregistered package → users outside exempt regions will need the advanced flow from 2027. Whether Shizuku (shell UID) installs count as "ADB installs" is **not documented** — verify on a device once enforcement is live.
* Your *own* host app will also need to be registered (Android Developer Console; free "limited distribution" account caps at 50 devices) unless your users are in exempt regions or use the advanced flow.

**Play Store verdict:** Publishing a repackaging cloner on Play is unlikely to pass (restricted `REQUEST_INSTALL_PACKAGES` + `QUERY_ALL_PACKAGES`, plus Device & Network Abuse rules against "interfering with other apps" and "circumventing security protections"). A virtual engine on Play would additionally need targetSdk 36 and must honour `REQUIRE_SECURE_ENV`; it may also not download executable code from outside Play (https://support.google.com/googleplay/android-developer/answer/9888379). **Plan for GitHub Releases + F-Droid (+ own website).** App Cloner and TwinnDroid both distribute outside Play.

---

## Open questions / not verified

* AlienWolfX/BlackBox fork: repo not reachable on 2026-12-05.
* BlackBoxReborn's compatibility claims are self-reported by a 2-month-old, 13-star repo; its docs look partly inconsistent with the code base.
* Exact behaviour of Shizuku-based installs under developer verification (2027).
* App Cloner's internal dex-patching method is proprietary; only its user-facing behaviour is documented.

---

## Summary — recommended approach

Build an **open-source, off-Play repackaging cloner**: on-device pipeline **ARSCLib → (manifest + resources.arsc: new package, unique authorities & custom permissions, label, icon) → strip signatures → apksig v2/v3 with 16 KB alignment → multi-split PackageInstaller session** (Shizuku optional for silent installs), with clone configs + signing-key backup and auto-rebuild when the original updates. Add a **work-profile "sandbox"** (DevicePolicyManager profile owner) as the fallback for apps that reject clones (signature checks, Google login, anti-tamper). Skip building a virtualization engine; if ever needed, ship a NewBlackbox-based engine as a separate experimental app. Use **TwinnDroid** (GPL-3.0) as the architectural reference, and expect 2027 developer verification to require users to enable Android's one-time advanced install flow for clones.
