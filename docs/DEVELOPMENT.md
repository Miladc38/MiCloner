# Mi Cloner — developer notes (architecture, tests, changelog)

## Architecture

```
micloner/
├── engine/      pure-JVM (Kotlin) — unit-tested on desktop
│   ├── ArscPatcher       (1.2.1) byte-exact resources.arsc edits: package-name field in place; icon entry appended
│   │                     (pool strings at the end, spec extended, dense type chunks) above every split's ids
│   ├── DexStrings        (1.2.1) same-length, order-preserving in-place rewrite of hard-coded authorities /
│   │                     content:// URIs in dex (string ids untouched; Adler-32 + SHA-1 recomputed)
│   ├── ManifestPatcher   package rename, relative→absolute class names (against the ORIGINAL pkg),
│   │                     provider authorities (+ @string refs), declared permissions + every reference,
│   │                     taskAffinity, sharedUserId/instrumentation/testOnly removal, label (app +
│   │                     launcher activities), icon injection (new drawable entry + PNG per density,
│   │                     icon/roundIcon re-pointed), uses-permission removal, manifest tweaks
│   ├── CloneEngine       Flow<CloneEvent>: plan (authorities in dex, icon id) → patch each APK → strip META-INF sigs + signing block
│   │                     → resources.arsc STORED → apksig sign (v1 only if minSdk<24, v2+v3, 16 KB libs)
│   ├── SigningKeys       per-install RSA-2048 key, self-signed X.509 DER-encoded by hand (no BouncyCastle),
│   │                     PKCS#12 store, export/import with user password
│   ├── CompatScanner     risk heuristics (GMS sign-in, FCM, licensing, billing, integrity, anti-tamper libs, banks)
│   └── ApkReader         package/label/version/permissions of a loose APK
│   ├── StubInjector      (1.2.0) data helper: stub dex as next classesN.dex, micloner/stub.properties,
│   │                     appComponentFactory wrapper (original kept + chained), meta-data, provider in
│   │                     process :micloner_data guarded by signature permission CLONE_DATA
│   ├── McData            (1.2.0) .mcdata v1: header + key slots (PBKDF2-HMAC-SHA256 600k / raw key), gzip,
│   │                     AES-256-GCM STREAM segments (1 MiB, counter+last-flag nonce, header as AAD),
│   │                     manifest.json first / index.json (SHA-256 per file) last; McDataReader.verify
│   └── AppDataTransfer   (1.2.0) helper TAR ⇄ .mcdata (re-hash + compare with the helper's index)
├── cloneloader/ (1.7.0) plain Java + AndroidHiddenApiBypass, d8 → assets/stub/micloner-loader.dex: Redirect (loader-mode
│                runtime, binder-boundary name mapping); started by clonestub's LoaderBridge on Android 9+
├── clonestub/   (1.2.0) plain Java, no deps, d8 → assets/stub/micloner-stub.dex (~53 KB): StubFactory, DataProvider,
│                Guard (calling uid → package → cert SHA-256 + one-time token), Fence, Exporter, Importer
│                (staging + verify + two-phase journaled swap + crash recovery), Tar (ustar+pax), Index, Json
├── installer/   SessionInstaller (all splits in one PackageInstaller session, Flow<InstallState>,
│                USER_ACTION_NOT_REQUIRED on 31+ for silent clone updates, optional silent approver), uninstall;
│                (1.2.0) ShizukuBridge (status/permission) + ShizukuInstaller (shell session via
│                ShizukuBinderWrapper, setPermissionsResult approval, silent uninstall, force-stop)
├── sandbox/     (1.7.2) LegacyProfile: removes a work profile made by Mi Cloner 1.4–1.7.1 on request
├── data/        DataStore: CloneRecord list (JSON; + groupId, lock, styleJson), CloneGroup list, StylePreset list,
│                AppSettings (theme, AMOLED, dynamic color, lock-PIN hash, …) + JSON export/import for backups
└── app/         Compose UI + glue
    ├── core/data (1.2.0) HelperClient (unstable provider client), AppDataManager (export / batch export /
    │            import check → confirm → safety backup → stage → commit, undo), AppDataService (FGS), SafetyBackups
    ├── core/    AppGraph (manual DI), InstalledApps, IconRenderer (+ IconStyle JSON, BuiltInPreset, batchColor),
    │            CloneCoordinator (sequential queue: BatchState of CloneJobState), CloneService (dataSync FGS +
    │            progress notification), UpdateMonitor (+ UpdateCheckWorker, 6 h), Notifications, LockShortcuts
    │            (+ PinHash), BackupManager (.micloner), QuickClone
    ├── lock/    LockGateActivity (biometric / screen lock / PIN, then explicit start of the hidden launcher activity)
    └── ui/      theme, Apps grid (+ selection mode, ClonesSheet), Clone editor (+ CropDialog, presets, batch, lock),
                 Progress (hero) + BatchProgress, Clones (+ groups), UpdateClones, Settings, PinPad
```

Libraries: REAndroid ARSCLib 1.4.0 (Apache-2.0, Maven Central — repacked in `engine/libs/` without its bundled
`android.*`/`org.xmlpull.*` stubs and old framework tables), apksig 9.5.3, Compose BOM 2026.12.00
(material3 1.5.0 expressive), Haze 2.2.0 (+ haze-blur), Accompanist DrawablePainter 0.37.3,
graphics-shapes 1.1.0, palette, DataStore 1.3.0, AppCompat 1.8.0 (per-app language). Font: Vazirmatn v33.003 (OFL).
TwinnDroid (GPL) was used as an architectural reference only; all code here is original.

## Build

```bash
source /workspace/tools/setup-android-env.sh        # ARM64 sandbox: JDK 17, SDK, arm64 aapt2, local proxy
cd micloner
./gradlew :engine:test          # JVM tests (20): cloning, helper injection, .mcdata, WAL, journal, large files
./gradlew :app:assembleRelease  # builds clonestub → d8 → asset, R8 on, signed with keystore/micloner-release.p12
```

Run Gradle detached in this sandbox (`setsid nohup … & disown`, poll a log).

Release signing reads `keystore/release.properties` (not committed; see `.gitignore`).
Notes for this host (also in `gradle.properties`):
- `android.aapt2FromMavenOverride` → static arm64 aapt2.
- `android.enableResourceOptimizations=false` and `isShrinkResources = false`: with the arm64 aapt2,
  AGP 9.5's resource optimize/shrink steps silently produce an APK **without AndroidManifest.xml**.
- `-Pmicloner.minify=false` turns R8 off if ever needed.

## Tests

`engine/src/test/.../CloneEngineTest.kt` (uses `engine/src/test/resources/sample.apk`, the feasibility hello app):
1. clones it to `com.example.hello.clone1` with label, generated icon PNGs, permission removal and tweaks;
   re-parses: package, label, absolute class names, re-scoped authorities/permissions, icon entry, table package,
   debuggable off; **apksig verifies v2+v3 with our cert**;
2. fabricates a config split and clones base+split together (same package, same signer);
3. self-signed key generate/load/export/import round-trip;
4. authority rewrite rules and compat heuristics.
Output APKs were also checked with `aapt2 dump badging` and `apksigner verify`.

`engine/src/test/.../DataExportTest.kt` (1.2.0, heap capped at 512 MB):
5. helper injection into the sample and into Mi Cloner's own 1.1.0 release APK (multi-dex + androidx
   CoreComponentFactory): contiguous `classesN.dex`, stub bytes, `stub.properties`, `appComponentFactory` =
   StubFactory with the original chained, provider name/authority/permission/process/exported, attributes sorted by
   resource id, meta-data, apksig v2+v3;
6. `.mcdata` round trip of a realistic data tree (unicode + 150-char paths, 0 B/1 B/1 MiB±1 files, in-root symlink,
   excluded lib/code_cache/cache/WebView caches/gms appid, outside symlink skipped) into a target with stale data:
   exact tree, `lib` + `code_cache` kept, stale `-wal` gone;
7. tamper detection: header/slot/segment flips, 12 random bit flips, dropped/truncated/swapped segments, appended
   junk → each fails **before anything is written** (target tree unchanged, no leftovers); wrong password fails fast;
   corrupt or truncated helper stream rejected; raw-key + password slots;
8. SQLite (xerial sqlite-jdbc) WAL database with 1000 uncheckpointed rows exported while open → restored db has 1000
   rows + integrity ok (control: db without -wal is incomplete);
9. journaled swap: simulated crash at every step + recovery → always all-old (before the commit marker) or all-new,
   ext untouched, idempotent; crash during staging → untouched;
10. malicious archives (`..`, absolute, unknown root, escaping symlinks, write-through-symlink, reserved names) rejected;
11. 1.2 GiB file streamed helper TAR → pipe → .mcdata → verify with a 512 MB heap (no OOM), SHA-256 matches.

`engine/src/test/.../V160Test.kt` (1.6.0, 14 tests): pattern gap rule (AOSP), salted pattern hash separate from PINs,
PIN / calculator code 4–16 digits, separated calculator code + legacy 1.5.0 props, gate injection (pattern + fingerprint,
calculator only), signature verification + helper dex recognition, clone of a clone, helper dex stored like the app's
dex, compressed resources.arsc stored in the clone, in-place resource string rewrite, library chunk rename, bundletool
layout + feature ABI splits, permissions declared in another split.

## Not done yet / known gaps
- Not run on a real device (no emulator on this ARM host) — first on-device run may surface UI/runtime bugs.
- `.apks/.xapk/.apkm` bundles are not imported (single `.apk` files and installed split apps are).
- Dex rewriting is limited to provider authorities (1.2.1). Apps that use their bare package name as a code constant
  (e.g. Plus builds `"org.telegram.plus" + ".provider"` in 6 places) can still reach the original app on those paths.
- Package broadcasts (`PACKAGE_REPLACED/ADDED`) can't reach a manifest receiver on Android 8+, so update detection
  = runtime receiver while the process lives + check on app start + WorkManager every 6 h.
- Shizuku install paths (shell session, HyperOS approval path, silent uninstall, force-stop) use hidden APIs through
  reflection + HiddenApiBypass and are **untested on a device**; every path falls back to the normal installer.
- App data export/import is verified on the JVM only; the Android side (provider, factory, pipes, fence, process
  kill) has not run on a device yet. Keystore-bound app data (Signal, banking, EncryptedSharedPreferences) cannot
  move to another phone — the app warns. Android 8.x: feature hidden (no appComponentFactory).
- Not implemented (documented as future): debuggable-clone + Shizuku `run-as` fallback, root (libsu) export of
  original apps, zstd compression (format byte reserved; gzip used), Argon2 (PBKDF2-HMAC-SHA256 600k used),
  batch import, re-granting runtime permissions after import.
- App lock is a gate, not encryption: a locked clone can still be started from App info, recents or other apps;
  on Android 10+ launchers may show a synthetic "App info" icon for apps without a launcher activity.

## Changelog

### v1.7.2 (2026-12-09) — versionCode 19 — `dist/MiCloner-v1.7.2.apk`
One clean cloning method, a launcher-style Clones tab, and App Cloner–documented compatibility options
(tracker: `CHECKLIST-2026-12-09-v172.md`, plan: `docs/plans/2026-12-09-v172-plan.md`, research: `research/17-appcloner-documented-behaviour.md`).
- **One cloning method:** the Virtual engine (modules `virtual`, `virtual-reflection`, `virtual-compiler`, `libblackbox.so`)
  and the Container / Sandbox engine are removed with their UI; the engine picker on "New clone" is gone. The engine is
  chosen internally (`EngineAdvisor`: Repackage or Loader); a clone keeps its own engine on update, so Loader clones
  from 1.7.0/1.7.1 keep updating in place. `sandbox/` only keeps a bridge that removes an old work profile on request.
- **Legacy cleanup on update:** old virtual-engine data and `virtual_*` / `sbx_*` shortcuts are removed once.
- **Home-screen shortcuts follow the clone:** uninstalling a clone (in Mi Cloner or in Android settings) disables and
  removes its pinned / dynamic shortcuts; an orphan sweep at start cleans up shortcuts left by earlier versions.
- **Clones tab = icon grid** like Apps → All; 2+ clones of one app form a phone-style folder (preview layout adapted
  from AOSP Launcher3 `ClippedFolderIconLayoutRule`, Apache-2.0, centred to stay inside the tile); a folder opens a
  bottom sheet grid. Health badges removed.
- **Compact clone actions sheet:** header, four primary actions (Open, Edit, Lock, App data), grouped Organize / Share /
  Advanced sections, Uninstall last; duplicates removed.
- About without the "original version" block; same-size icons on Home tiles; text-size preview shows a sample clone
  row; the Apps tab search is cleared when you leave the tab.
- **Compatibility & sign-in** (editor section, all off by default): sign in through the browser (Play Services hidden
  from the clone, Loader runtime), single process, optional dependencies, Google Maps API key, **ignore harmless
  crashes** (known benign background-thread crashes are recorded, not fatal — `CrashRecorder.BENIGN`), **local
  activities** (res/xml `targetPackage` names the clone also in Loader / manifest-only clones), **grant all
  permissions at install** (Shizuku `pm grant` for every requested dangerous permission). Link handling for sign-in
  ("open links in this clone", Shizuku `pm set-app-links`).
- 153 unused strings removed (fa/en).

### v1.7.0 (2026-12-08) — versionCode 16 — `dist/MiCloner-v1.7.0.apk`
Clone engines + core test (details: `research/15-core-test-matrix.md`, `research/16-engines.md`, progress: `work/v170-progress.md`).
- **Engine picker for every new clone:** *Auto* (default) / *Repackage* / *Loader* / *Virtual* / *Container*, each with
  a short explanation; Auto runs a read-only pre-scan (`EngineAdvisor`) and shows its choice and the reason
  ("Flutter app (libflutter.so)", "a regular app …"). Persian + English, RTL, dark mode, Material 3 Expressive
  shapes and motion. An engine the phone can't run falls back to Repackage. `ui/editor/EngineMode.kt`.
- **Loader engine (engine v6):** the manifest is renamed, the app's dex / res-xml / resource strings stay byte-for-byte;
  a small runtime (`cloneloader/`, `assets/micloner/loader.dex`, started by the helper on Android 9+) maps the
  original package, authorities and permissions to the clone's at the binder boundary. For Flutter, React Native,
  Unity, Xamarin and native-heavy apps.
- **Virtual engine:** the original app runs inside Mi Cloner without being installed — modules `virtual`,
  `virtual-reflection`, `virtual-compiler` adapted from NewBlackbox (Apache-2.0); split sets are merged first
  (`VirtualPrep`); launcher shortcut, Clones-tab section (open / shortcut / clear data / remove); runtime permissions
  are requested by Android only when the app inside asks. Android 9–15, ARM.
- **bundletool SDK variants:** `.apks` sets with `base-master.apk`, `base-master_2.apk`, … no longer fail with "two base
  APKs" — `toc.pb` is read (`BundleToc`) and the variant for the phone's SDK is used (name fallback without a toc).
- **Core test:** corpus of real apps (F-Droid + Telegram forks + bundletool / SAI / XAPK / APKM / loose split sets) ×
  option mixes incl. `loader`, each clone checked with apksigner, zipalign, 16 KB `.so` alignment, stored arsc, D8
  parse of every changed dex, authority/permission collisions, helper-once, label/icon, resource counts.
- **Fuzzing:** truncated / corrupt zips, duplicate entries, odd name encodings, path tricks and huge entries for every
  parser (`FuzzTest`) — all end with a clean error, no crash, no hang.
- Credits: NewBlackbox (Apache-2.0), REAndroid APKEditor (Apache-2.0), LSPosed AndroidHiddenApiBypass (Apache-2.0); see
  `NOTICE`.

### v1.6.0 (2026-12-08) — versionCode 15 — `dist/MiCloner-v1.6.0.apk`
Clone core review + lock/gate rework (details: `research/14-clone-core-v160.md`, progress: `work/v160-progress.md`).
- **Engine choice per new clone:** *Repackage* (default, separate install, every option) or *Container* — no
  repackaging: the original, unmodified app (installed app, or the APKs of an imported file) is placed in Mi Cloner's
  container (the Android work profile behind the Sandbox), with a guided one-time setup. `ui/editor/EngineMode.kt`.
- **Clone engine (v5):**
  - compression we set is now honoured: ARSCLib chose STORED/DEFLATED from the load-time list of stored paths, so new or
    replaced STORED entries (resources.arsc of apps with a compressed table, icon PNGs, helper dex) were compressed —
    raising the target SDK of an older app then failed to install (`ZipMethods.sync`);
  - helper dex stored like the app's own dex (uncompressed dex from Play / `useEmbeddedDex`);
  - an older Mi Cloner helper dex in the source (clone of a clone) is replaced instead of shadowing the new one;
  - resource strings that hold an authority or a package-derived value follow the rename, same length and in place
    (`ArscPatcher.rewriteGlobalStrings`), so `getString()` agrees with the manifest;
  - `RES_TABLE_LIBRARY_TYPE` entries renamed with the package;
  - permissions declared by one APK of a split set are renamed in every other APK's references;
  - bundletool `.apks` (splits / standalones / universal), feature-module ABI splits and duplicate splits handled;
  - every signed APK is checked with apksig `ApkVerifier` (scheme + signer) before install.
- **Lock inside the clone:** lock type None / PIN / Pattern, fingerprint or face as an extra; PIN 4–16 digits confirmed
  with ✓; 9-dot pattern lock (framework view in the clone, Compose in the editor), stored as a salted PBKDF2 hash.
- **Calculator disguise:** its own code (4–16 digits), separate from the PIN; code + "=" opens the clone's lock (or the
  app when no lock is set); the calculator really computes, the result is never shown, wrong codes just calculate.
  1.5.0 clones keep working with their old code.
- Home: the time-of-day greeting is gone; only the "Mi Cloner" title.
- Credits: AOSP `LockPatternView` (Apache-2.0) — grid, touch handling and gap rule adapted for the pattern lock.

### v1.5.0 (2026-12-08) — versionCode 14 — `dist/MiCloner-v1.5.0.apk`
34 items from research/13 (tracker: `CHECKLIST-2026-12-08-v150.md`, per-item sources and reused code).
- **Inside the clone (helper stub v4):** allow screenshots (#14), hide only the Recents preview (#15, off by default),
  close when the screen turns off (#23, off by default), incognito fresh start (#24), clear notifications on exit (#25),
  no autofill + incognito keyboard (#27), in-clone lock with fingerprint/PIN and relock timer (#38), calculator disguise
  whose calculator really works and opens only on code + "=" (#39; grammar ported from AOSP ExactCalculator, Apache-2.0).
- **Privacy:** one-tap tracker components off (#40), privacy report with grade (#41), permission usage timeline via
  Shizuku/root (#42).
- **Management:** usage & storage per clone with a confirmed Clear cache (#49), name templates `{app} {n} {n:fa} {tag}
  {group} {version} {date}` (#65), editor search (#71), patch once / sign many — source analysis cached per batch (#78),
  build timings in Diagnostics (#80).
- **#2 Per-app recipes:** `assets/recipes.json` (11 recipes: Telegram & forks, WhatsApp, Instagram/Threads,
  Facebook/Messenger, Signal, messengers, short video, social, private browser, music, games) → "Recommended for this
  app" card in the editor with Apply / Undo and tips; only the options a recipe names change.
- **#73 What will change:** button beside Clone; a read-only dry run of the plan step (`engine/BuildPreview`,
  `CloneEngine.analyse` now shared with `plan`) lists package, providers, dex strings, protection notes, permissions,
  options, helper features, lock, components, version edits and device profile, and warms the analysis cache.
- **#47 Apply to many clones:** Apps selection bar or Clones ⋯ menu → pick clones → template, quick preset or each
  clone's own recipe (optional template icon style, number badges kept) → one rebuild queue (same package + key).
- **#4 Also install in the Sandbox:** editor switch (kept with the clone) and a clone-menu action; APKs go across the
  bridge as read-granted uris and the work profile installs them with its own PackageInstaller session
  (`OP_INSTALL_APKS`, `SandboxInstallReceiver`), with `installExistingPackage` as the fallback.
- **Backup:** zstd compression (#58, zstd-jni BSD-2) and Argon2id passwords (#59, ported from Bouncy Castle).
- **Icons & look:** launcher icon choices (#67), Home dashboard with Remind me later / Close on updates (#68), theme
  presets + theme designer on Material Color Utilities (#69), text size 85–140 % (#70), text/emoji badge (#61),
  brightness & contrast (#62), adaptive background designer (#63).
- **Pro tools:** APK info & signature viewer (#83, after APKEditor), manifest viewer + diff (#84, java-diff-utils),
  root channel via libsu 6.0.0 from JitPack (#89), LSPatch hand-off (#90), "Official build ✓" in About (#77).
- Credits (in-app About and here): ARSCLib & APKEditor (Apache-2.0), libsu (Apache-2.0), zstd-jni (BSD-2-Clause),
  Bouncy Castle (MIT-style), AOSP ExactCalculator (Apache-2.0), java-diff-utils (Apache-2.0), Material Color
  Utilities (Apache-2.0). Ideas studied (logic only, nothing copied): App Manager, Hail, Inure, TwinnDroid, LSPatch,
  Shelter, Canta (GPL/LGPL).

### v1.4.3 (2026-12-07) — versionCode 13 — `dist/MiCloner-v1.4.3.apk`
- **Version & SDK card loads instantly.** Root cause: the card was gated on `CompatScanner.scan`, which opens every APK
  with ARSCLib and reads every `classes*.dex` fully into memory for API markers (hundreds of ms per APK on a desktop JVM,
  seconds on a phone, in parallel with the tracker scan of the components list). Any exception or OOM in that scan was
  swallowed by `runCatching { }.getOrNull()`, leaving `report == null` and the card on "Reading the app…" forever.
  Now: new engine `AppVersionInfo` / `VersionInfoLoader` — PackageManager `PackageInfo`/`ApplicationInfo` first
  (versionName, versionCode, min/target/compile SDK, install location, flags), then only the base APK's binary
  `AndroidManifest.xml` on Dispatchers.IO with an 8 s hard timeout for exact tri-state values; the state always ends in
  Ready or Failed (error text + Try again). Compile SDK is shown. The compatibility chip keeps its own scan, now bounded
  (45 s) and logged on failure. Engine: `VersionInfoTest` (9 tests, incl. hanging/failing readers and a real-APK timing:
  manifest-only 4–15 ms vs full scan 177–462 ms).
- **Sort & filter sheet** opens fully expanded (`skipPartiallyExpanded = true`), content scrolls, nav-bar insets applied.
- **About:** developer photo (Real-ESRGAN ×4, colour-matched, 512 px WebP in `drawable-nodpi`) as a circular avatar next to "Milad".
- What's new sheet: shows "1.4.3" and the 1.4.3 items (the header still said "1.3.2").

### v1.4.2 (2026-12-07) — versionCode 12 — `dist/MiCloner-v1.4.2.apk`
- Text and docs cleanup. No functional changes; same signing certificate.

### v1.4.1 (2026-12-07) — versionCode 11 — `dist/MiCloner-v1.4.1.apk`
The three items left from v1.4.0 plus three from research/12 (CHECKLIST-2026-12-07-v141.md has the per-item status).
- **#24 Clone from a data file** (Clones → ⋮ → "Clone from data file"): pick a `.mcdata`, enter its password → the whole
  file is decrypted and every checksum verified (nothing written) → plan: original app, new clone package (the backup's
  own package when free = same fixed key and ANDROID_ID as before, otherwise the next compatible / `.cloneN` name — the
  existing clone is never touched), settings from the file, version/device/keystore warnings, blocks (original missing,
  original older than the data, Android < 9, no space) → build + install through the normal clone queue → wait for the
  data helper → import through the existing verified import → helper check. Any failure after the install uninstalls
  the new clone again (rollback; Shizuku silent, otherwise the system dialog). Exports from 1.4.1 carry the clone's
  record, 192 px icon and colour group (`clone`, `cloneIcon`, `groupInfo` in the encrypted manifest), so the clone comes
  back as it was; older files get the defaults of a new clone. Engine: `CloneFromData` (parse/plan + .mcdata round trip, 11 tests).
- **#31 Game files (OBB)** (clone ⋮ → "Game files (OBB)"): with Shizuku, lists `Android/obb/<original>`, renames
  `main|patch.<vc>.<original>.obb` → `<clone>`, streams each file `cat` → SHA-256 → `dd of=<file>.part`, checks size +
  `sha256sum`, then `mv`; also copies the `Android/obb/<pkg>/…` entries of a picked `.xapk`. Fixed verbs only (ls, stat,
  mkdir, cat, dd, sha256sum, mv, rm), every path checked to be an obb folder or a file directly in one; progress,
  cancel, no partial files left. Without Shizuku: why it is needed (Android 11+ scoped storage), buttons to start /
  allow / get Shizuku and the manual file-manager steps. Engine: `ObbPlan` (5 tests).
- **#28 Sandbox extras** (all through profile-owner APIs, nothing inside the apps): "Unfreeze & open" (button for frozen
  apps + pinned launcher shortcut), "Freeze again when the screen locks" (foreground service inside the profile waits for
  SCREEN_OFF, then hides the apps; "Freeze now" action), rules "Block copy and paste across"
  (`DISALLOW_CROSS_PROFILE_COPY_PASTE`) and "Block sharing into the Sandbox" (`DISALLOW_SHARE_INTO_MANAGED_PROFILE`, 9+),
  file shuttle personal → Sandbox (Download/Mi Cloner in the profile), "Reset app data" (`clearApplicationUserData`, 9+).
- **research/12 picks:** clone **tags** (several per clone, filter chips, searchable, kept on rebuild and in clone.json;
  `CloneTags`, 2 tests); Android 14+ **update ownership** for new clones (`setRequestUpdateOwnership`,
  ENFORCE_UPDATE_OWNERSHIP is a normal permission; switch in Settings → Updates; Shizuku shell installs are exempt by
  Android); "What's new" sheet updated for 1.4.1 (it still showed 1.3.2 items in 1.4.0).
- Not device-tested: everything above ran only through compile + engine JVM tests.

### v1.4.0 (2026-12-07) — versionCode 10 — `dist/MiCloner-v1.4.0.apk`
Overnight batch (CHECKLIST-2026-12-07-v140.md has the per-item status).
- **Device profiles:** 939 models (2024+) across 23 brands with brand logos (Huawei/Honor names from KHwang9883/MobileModels, CC BY-NC-SA 4.0).
- **Permission remover:** grouped list with icons and warnings; removes `uses-permission(-sdk-23)` and marks matching `uses-feature` not required; saved in clone.json and re-applied on update; optional runtime revoke through Shizuku.
- **Lucky Patcher-style study (research/11):** manifest-only clone mode, sharedUserId handling, component editor; tracker/library scan.
- **Icon editor:** vivid palette, full colour picker (HSV, hue, alpha, HEX, recent, from icon), crop-shape picker with live preview.
- **Settings:** 9 category pages with larger icons; per-clone Network page; About (Milad · github.com/Miladx75 · Miladx75/MiCloner · Telegram @Miladz).
- **Self-update from GitHub releases:** INTERNET permission used only for `api.github.com/repos/Miladx75/MiCloner/releases/latest` (max every 12 h, switch in Settings → Updates, "Check now") and the APK download. Dialog with version, Markdown notes, Download / Later / Skip this version; download with progress; installs only if package, versionCode and signer cert (12d350ea…baa8b) match; silent via Shizuku when available.
- **Notifications:** first-launch explainer card → POST_NOTIFICATIONS (13+), re-offered in Settings; new crisp monochrome status-bar icon from the logo; progress (with %), success (green) and failure (red) styles with the clone's icon as large icon.
- **Apps sort & filter:** name, recently installed, recently updated, size, target SDK + reverse; filters user/system, has clones, split APKs, compatibility risk, favourites; remembered.
- **Gaps closed:** S3 clone templates (save / apply / default for new clones), S10 clone crash reports screen (Diagnostics), #12 home-screen shortcuts to a clone's exported activities, #37 Quick Settings tile "Clone updates", #38 home-screen widget (4 recent clones; locked ones via the lock gate), S17 first-run hints (TalkBack live region, resettable).
- **Log noise:** HyperOS `deliverResultsIfNeeded`/`LongScreenshotUtils` lines filtered.
- **Not done:** S8 icon-pack picker, #24 clone from .mcdata, #31 OBB via Shizuku, #28 Sandbox extras, #13, #30, #39.

### v1.3.2 (2026-12-07) — versionCode 9 — `dist/MiCloner-v1.3.2.apk` (5 097 767 bytes, SHA-256 df3ca444…63a8f9c)
P0 from Milad's report (Clear data emptied the Clones tab). Design per research/10, after his key-design change: no vault and no folder.
- **Fixed signing keys** (`engine/KeyDerivation.kt` `FixedKeys`): HKDF-SHA256(compiled-in master, "pkg:<clone package>") → deterministic EC P-256 key and a byte-identical self-signed cert. Fixed dates, seed-derived serial, deterministic ECDSA nonce, hand-encoded DER. Each clone has its own key, so each keeps its own ANDROID_ID. Shared mode = fixed too. Nothing is stored. The engine signs with the key of the final package (`CloneRequest.signingKeyFor`). EC needs signing minSdk ≥ 18 for v1.
- **Self-describing clones:** a `com.milad.micloner.CLONE` meta-data entry plus `assets/micloner/clone.json` (full record, group and icon; no secrets).
- **Scan on every start and package change** (`core/recovery/Recovery.kt`), merged by `engine/CloneRecovery.kt`. A one-time "Your clones are back" dialog appears after a start with an empty database. Missing apps show as "Not installed" with Reinstall / Remove.
- **Legacy 1.0–1.3.1 clones:** detected by the `O=Mi Cloner` cert or stub traces and marked "Old key — rebuild once", with a guided sheet: export .mcdata → uninstall + rebuild with the fixed key → import. Old key files left by 1.3.x and keys in old .micloner backups (format 1/2) are read-only fallbacks. New backups (format 3) carry no keys.
- **Settings "Recovery & backup":** Find my clones, the fixed shared-key fingerprint, auto-update (Wi-Fi / charging), keep previous version, and clear skipped/pinned versions. Removed: key export/import, vault password, backup folder.
- **Test launch** sheet (Shizuku: force-stop → start → pid check → classified log hint; without Shizuku it just opens the clone). Also: rollback, Recently deleted (30 days), Activity history, What's new 1.3.2.
- **Tests:** engine 70 pass / 1 skipped. New: fixed keys identical across two fresh JVMs, different per package, golden value, apksig v2+v3 with EC, final-package key.

### v1.3.1 (2026-12-06) — versionCode 8 — `dist/MiCloner-v1.3.1.apk` (5 011 304 bytes, SHA-256 e4e647af…ae7b8fc)
Milad's feedback on 1.3.0 (Xiaomi 22101320G, HyperOS 2, Android 14) + research/09 "Ship now" items.

**Feedback items**
1. **Calm compatibility hint.** The red "This app probably won't work as a clone" card is gone. A one-line amber tonal chip
   "Possible issues (N) ›" sits under the preview; it opens a bottom sheet with a plain-language line per risk, the evidence
   ("Found: FCM service PushService", "code uses GoogleSignIn"), and — only there — the Sandbox option with one sentence on what it is.
   "Don't warn for this app again" (per app) + Settings → Compatibility → "Show compatibility warnings" (default on) and
   "Warn again for all apps". Cloning is never blocked (the HIGH-risk confirm dialog was removed).
   `CompatScanner` now needs evidence of real use: Google sign-in only when the dex references the sign-in API
   (GoogleSignIn/Client, Identity SignInClient, Credential Manager GetGoogleIdOption / TYPE_GOOGLE_ID_TOKEN_CREDENTIAL,
   Firebase GoogleAuthProvider) — manifest leftovers like SignInHubActivity / the c2dm permission no longer count; push only
   when an FCM `MESSAGING_EVENT` service or c2dm receiver is declared; Integrity from dex (IntegrityManager / SafetyNet) or Play
   Games APP_ID; licensing/billing from the uses-permission; anti-tamper from known protector libraries/assets.
2. **"Number of clones" back at the top** (compact card under the preview / compat chip, above presets). Subtitle follows the
   setting ("Names stay the same unless “Add number to name” is on" / "each with its own number"). New clones no longer get a
   "1" badge by default; turning on "Add number to name" adds the number to the name AND the badge (badge can still be changed
   under Icon); batch clones get badges only when numbers are on.
3. **Bottom button never covers content.** The bar is measured (`onSizeChanged`, includes nav-bar insets) and the scroll content
   gets that much bottom padding + 16 dp; short soft scrim with a solid base, slight button elevation.
4. **Cold start.** WorkManager's startup initializer removed (on-demand `Configuration.Provider`); notification channels,
   update-check scheduling and Sandbox component sync moved to an IO coroutine; Shizuku init waits for the main thread's first
   idle; app-level `baseline-prof.txt` (wildcard rules for Mi Cloner's own UI/data/startup classes). Target < 10 skipped
   frames — **not measured on a device here**. Diagnostics: new `LogTriage` hides HyperOS noise (zram, avc denials,
   vendor_display props, mi_exception_log, FramePredict/FrameInsert, perf hooks …), marks real E/F lines with ‼, and the
   report starts with "Mi Cloner errors: N (logcat N, events N)".
5. **Version & SDK section** (Apktool M "Quick edit" style, own collapsible section): version name; version code keep / +1
   (recomputed from the original on every rebuild) / set, with a downgrade warning against the installed clone and buttons
   "Use N+1 instead" / "Uninstall clone…"; min SDK (Android names, values above the phone disabled, warning below the
   original, note on which Mi Cloner helper features need Android 9+ on the phone); target SDK (< 23 blocked on Android 14+,
   < min blocked, behaviour-change warnings, Android 17 + target ≥ 37 device-profile note); install location (Original / Not
   set / Auto / Internal only / Prefer external); safe flags with default "Original": largeHeap, supportsRtl,
   extractNativeLibs (On only — Off would need page-aligned stored libs). Stored in `CloneOptions` (record + queue + backups),
   re-applied on update; the coordinator drops SDK values the phone can't install (restores from another phone).
   Engine: `VersionEdits` (versionCode on base AND splits — Android requires them equal; versionCodeMajor kept).
   Already elsewhere: allowBackup (Storage), debuggable (Compatibility), resizeableActivity (Display), usesCleartextTraffic
   (Network), requestLegacyExternalStorage (Storage). Not offered: making a clone debuggable (exposes its data via run-as),
   app theme (breaks layouts).

**research/09 Ship-now items shipped**
- **S9 adaptive + themed icons**: with the launcher's own shape (default for new clones; switch "Adaptive icon"), the clone gets
  foreground/background/monochrome layers (badge inside the 66 dp safe zone; monochrome = the app's own layer on API 33+ or the
  foreground's alpha) as three appended drawable entries + an `anydpi-v26` variant of the icon entry pointing to a compiled
  `<adaptive-icon>` — append-only table edit, flat PNGs kept for API < 26. Old clones keep their flat icon on rebuild; custom
  gallery images and our 8 fixed shapes stay flat.
- **S5** share-sheet / "Open with" for APKs and bundles (`ACTION_SEND` + VIEW for apkm/xapk/apks/octet-stream); `BundleReader`
  opens .apks / .xapk / .apkm (plain zips), finds the base by manifest, drops ABI splits the phone can't run, ignores OBB,
  refuses encrypted APKM with a clear message.
- **S1** Apps sort (Name with locale collation / Recently updated / Size) + Pin/Unpin in selection mode (pinned first, saffron dot).
- **S2** Clones search (name, package, original, note) + sort (Name / Recently created / Recently updated) + per-clone **note**
  (kept on rebuild, in backups).
- **S6** Share clone APK (.apk, or .apks for split clones) via FileProvider.
- **S7** "What changed" sheet (summary lines + the stored per-clone build summary).
- **S12** Freeze / Unfreeze clones via Shizuku (whitelisted `pm disable-user|enable --user N <clone>`), "Frozen" pill.
- **S15** after a data import, the clone's saved after-install settings are re-applied through Shizuku.
- **S16** static launcher shortcuts: Clone from APK file / Update clones / Diagnostics.
- **S4** "What's new" sheet once after an update (and Settings → About).
- **S17 (partial)**: content descriptions on new icon-only controls, heading semantics in the new sheet.

**Left out (not finished safely in this build):** S3 clone templates, S8 icon packs, S10 in-clone crash reporter (stub change),
S11 test launch via Shizuku, S13 background auto-update, S14 rollback + recently deleted, rest of S17 (coach marks, full
TalkBack pass), Apps filter sheet (Has clones / Split / Compat / Favourites) and "Recently installed" sort.

**Tests:** engine JVM tests 56 passed, 0 failed, 1 skipped (manual RealApkProbe) — was 42. New: `VersionEditsTest` (8),
`AdaptiveIconTest` (2, incl. aapt2 xmltree/resources/badging), `BundleReaderTest`, `LogTriageTest`, `ListSortingTest` (2).
No INTERNET permission added.

### v1.3.0 (2026-12-06) — versionCode 7 — `dist/MiCloner-v1.3.0.apk`
Implements research/07 C.1 + C.2 plus Milad's 03:48 (fast splash) and 03:55 (no number in names) requests.
Same signing cert (SHA-256 12d350ea…baa8b) → installs over 1.2.2.

**Clone robustness (research/07 A.4–A.7)**
- *Compatible package name* (`CompatPackageName`): same length as the original, only the last 1–2 characters change,
  candidates ordered by closeness to the original character (keeps dex string tables sorted more often). Filtered against
  installed packages, recorded clones and the app's `<queries>`; the engine takes the first candidate that keeps every dex
  sorted in place (`DexStrings`-style neighbour check) and reports the final name. Short names (< 5 chars or last segment
  < 2) fall back to `.cloneN`. Editor: "Compatible (recommended)" / ".cloneN", default compatible for new clones; existing
  clones keep their package.
- *Classified rewrite* (`DerivedStrings`, A.5 table): bare `P`, `P.`, `P.x` (not a class, not a Java package prefix of a
  class, not a sibling/queried/installed package), `P:proc`, `P_x`, `package:P`, `/data/data/P/…`, `/data/user/0/P/…`,
  `Android/data/P/…`, `content://P…`, contacts MIME `vnd.…/vnd.P.…`. Never: class names, type descriptors, JNI paths,
  Play-store links, sibling packages, other text. Same classifier for dex, manifest and res/xml.
- *Dex* (`DeepRewrite`): in place when same length + order holds; otherwise ARSCLib full string-pool rewrite of that dex
  only, in `DexRewriteService` (process `:dexrw`, largeHeap; killed afterwards), verified twice (header/checksum/file size,
  sorted pool, exactly the expected strings changed, id counts unchanged, re-parse). Any failure / OOM → whole deep rewrite
  aborted → v1.2.1 behaviour (same-length authority rewrite only). Skipped for apps the CompatScanner flags as
  anti-tamper/banking/integrity/licensing (Sandbox route unchanged).
- *Manifest* (coupled — only when the dex rewrite succeeded): P-prefixed intent-filter actions/categories, absolute
  processes `P:x`. *res/xml* (`ResXmlRewriter`): `accountType` (coupled), sync-adapter `contentAuthority` (only own renamed
  authorities), `searchSuggestAuthority`/`authorities`, `<intent targetPackage>` (always), `action`/`mimeType` (coupled);
  each changed file re-parsed.
- *.so*: scan + report (C string, `/data/data/P/`, `P:`); same-length patch behind "Patch native libraries — Experimental"
  (off by default; only with compatible name + successful deep rewrite).
- *Links*: Keep / Strip verified web links (autoVerify http/https; default for new clones) / Strip all BROWSABLE filters.
- *Diagnostics*: per-clone build summary (package mode, deep result, in-place/full dex count, per-category counts, res/xml
  hits, .so hits, manifest renames, link filters, key, profile) in Diagnostics → "Clone builds" and in the shared report.
- Existing clones: deep rewrite off by default on rebuild (switch available, with a warning), links Keep, shared key.

**Per-clone signing key** (`CloneKeys`): new clones get their own RSA-2048 key (default on; "shared key" switch) → Android
derives a separate ANDROID_ID. PKCS#12 blob encrypted with an AES-256-GCM key in the Android Keystore
(`files/keys/clones/<id>.key`; app-private fallback if the Keystore fails). Rebuilds/updates reuse the record's key.
`.micloner` backup format 2 adds every clone key (PKCS#12 with the backup password); format 1 still reads. The data
helper still checks Mi Cloner's own cert, unaffected.

**Privacy preset**: Remove Advertising ID (`AD_ID`), phone state (`READ_PHONE_STATE`, `READ_PHONE_NUMBERS`), location
(fine/coarse/background), Wi-Fi state — visible switches, default off, disabled when the app doesn't request them.

**Device profile (research/07 B)**
- Picker: brand grid (13 brands, colour + monogram) → searchable model list (155 models from `assets/devices/devices.json`,
  Google Play supported-devices list); "Real device" (default), "Random <brand> model", "Regenerate"/"New identity" (with
  clear-data advice).
- `IdentityGenerator` (engine, Kotlin port of `research/data/identity_generator_reference.py`): 32-byte SecureRandom seed,
  HMAC-SHA256 per-field streams, rejection sampling, Luhn IMEIs (brand RBI prefix), unicast locally-administered MACs,
  UUIDv4 Ad ID, Build fields from devices.json + brand templates, fingerprint uses the phone's real release + Build.ID
  (re-computed at every build and by the stub at runtime). Clash check against every known profile (records + identity.json
  of installed clones) with re-roll. Verified bit-for-bit against the Python reference.
- Storage: canonical `assets/micloner/identity.json` in the clone (+ meta-data `micloner.profile`), mirror in CloneRecord
  and backups; on start Mi Cloner re-syncs records from installed clones (APK wins), rebuilds read it from the APK if the
  record lost it.
- Stub (`IdentityApplier`): before the Application is created sets Build MANUFACTURER/BRAND/MODEL/DEVICE/PRODUCT/
  FINGERPRINT (+ BOARD/HARDWARE where the data has them — only Google, inferred) and `http.agent`; skipped below API 28,
  on Android 17+ when targetSdk ≥ 37, in isolated/app-zygote/`:micloner_data`/GMS processes; everything in try/catch.
  The stub is now injected when either the data helper or a profile is on (provider only with the data helper).
- Honest status per field: Applied · Unique per clone (by Android) / Shared · Hidden by Android · Zeros (AD_ID removed) ·
  Needs LSPosed (root) · Not applied on this Android · Real (no data). Generated IMEI/serial/MAC/GSF/DRM shown as
  reference only.
- *ID probe*: tiny plain-Java app (`idprobe/`, built by `idprobe/build.sh` into `assets/probe/idprobe.apk`); Diagnostics →
  "Clone the ID probe" opens the editor on it. Shows Build fields, ANDROID_ID, http.agent, WebView UA,
  SystemProperties/getprop model, AD_ID declared, Advertising ID via Play services binder, stub status; Copy all.

**Clone-menu options (research/08 §2.1, all 25 + "No start at boot")** — editor regrouped into research/08 §3's 12
collapsible sections (Name & icon · Lock · Home screen & menus · Privacy · Network · Display · Storage & data · Background &
battery · Permissions · Device identity · Compatibility · How many), spring expand, "changed" dot per section, quick presets on
top (*Recommended privacy*, *Hardened*, *Quiet duplicate* — they only set switches). Each row shows a status chip from a
manifest pre-scan (`ManifestScan`): no effect for this app / needs Android 9 / 13 / needs Shizuku / app uses its own network rules.
- Manifest (`CloneOptionsPatcher`, framework attr ids checked against android-35 `android.jar`): hide app icon (hidden launcher +
  gate shortcut without lock), share menu / text-selection menu (SEND, SEND_MULTIPLE, PROCESS_TEXT + chooser-target meta), static
  app shortcuts (meta-data removed), widgets & QS tiles (`enabled=false`, not deleted), auto-remove from recents, private
  components (`exported=false` except launcher/locked, links when kept, permission-guarded, widgets, our stub), block cleartext
  (skipped when the app has a network security config), official analytics switches as **typed booleans** (Firebase Analytics
  ×3, Crashlytics, Performance, Facebook ×2; existing entries replaced), keep data on uninstall (`hasFragileUserData`, default on
  for new clones), no shared storage (`requestLegacyExternalStorage=false` + storage/media permissions removed). Permission-type
  switches (hide other apps incl. HyperOS `GET_INSTALLED_APPS`, no shared storage, no internet, no boot start) go through the
  existing removal path.
- Engine: native libs of ABIs the phone can't run are left out (default on for new clones; never a supported ABI).
- Stub (`StubUi`, registered on the app's Application before attach; all in try/catch): prevent screenshots (FLAG_SECURE),
  keep screen on, full screen (+ notch area; focus listener re-hides bars), per-clone UI language via `LocaleManager` on 13+
  (once per chosen value, marker in no-backup dir), clear cache at start (main process only, no other process of the clone running,
  CE+DE `cache/` contents, never `code_cache`/`lib`). The stub is injected whenever one of these is on.
- After install, Shizuku (`ShizukuShell`: whitelisted `pm grant|revoke`, `cmd appops set`, `cmd deviceidle whitelist`, package
  validated, no free-form shell; `PostInstall`): battery Unrestricted/Optimized/Restricted, same runtime permissions as the original
  (dangerous only, not POST_NOTIFICATIONS), deny silently (App Ops ignore: contacts, calendar, call log, SMS, camera, mic,
  location, clipboard; removed choices go back to default), "Re-apply now". Editor buttons for installed clones: notification
  settings, turn notifications off (Shizuku, 13+), all-files / install-apps / overlay access (Shizuku grant or the clone's own
  settings page; only when the clone declares the permission).
- Options are stored per clone (`CloneRecord.optionsJson`, queue, backups); clones built before 1.3.0 keep "nothing changed".
- Not shipped from research/08: nothing from the Ship list was left out; the Later list (except No start at boot)
  stays for later.

**Names**: no number by default ("Next Movie", not "Next Movie 1"); "Add number to name" switch in the editor and batch
section (off → all batch clones share the label; icon badge/colour still differ). Multi-select quick clone also unnumbered.

**Splash (fast)**: enter AVD 420 ms (was 800; disc 0–220, pill 50–230, clone-out 170–370, sparkle 290–420; snappier spring,
~11 % overshoot), `windowSplashScreenAnimationDuration` 420. Exit no longer waits for the icon animation: it starts as soon as
the cached app list is published (keep-on-screen capped at 500 ms) and interrupts the AVD; splash fade 170 ms, icon 120 ms
(scale 1.08), content slide/fade 220 ms. "Remove animations" → instant. Previews re-rendered:
`dist/preview/splash-preview-{light,dark}.mp4`, `splash-preview-light-slowmo-4x.mp4` (full animation shown, i.e. the case
where the list takes ≥ 420 ms; on a warm start it is cut earlier).

**Tests**: engine JVM tests — see the build report; new `DeepRewriteTest` (fixture APK `work/fixture/build.sh`: one string per
A.5 row, coupled manifest/res-xml, links, .so, abort fallback, legacy full rewrite, d8 re-dex of every output dex, ID probe
clone) and `IdentityTest` (Python parity, 5×S26 uniqueness, determinism, Luhn/MAC/UUID shapes, non-sequential).

**Not verified on a device**: everything new — Build reflection on HyperOS, WebView UA, AccountManager behaviour of the
renamed account type, Keystore wrapping on HyperOS, the `:dexrw` process on a phone (memory/time), link stripping. ENGINE_VERSION
is 3, but older clones are only offered a rebuild below 2 (no new nag).

### v1.2.2 (2026-12-06) — versionCode 6 — `dist/MiCloner-v1.2.2.apk` (4 778 320 bytes)
Only change: the app-open (splash) animation. Same signing cert (SHA-256 12d350ea…baa8b).
- **Square box fixed.** v1.2.1 used `Theme.SplashScreen.IconBackground` + `windowSplashScreenIconBackgroundColor`; HyperOS
  (Android 14) drew that background as an unmasked 160 dp square. Now the lapis disc is drawn *inside* the icon
  (r = 30 of the 108 viewport = 160 dp; the system mask is r = 36, so even the 6 % overshoot never touches it) and
  `Theme.MiCloner.StartingBase` sets `android:windowSplashScreenIconBackgroundColor = transparent` on v31+ so no OEM theme
  can paint a box. Disc = launcher background gradient (#3753B8 → #1B2D74) + firouzeh glow; logo = launcher foreground at 0.75.
- **Icon animation** (`res/drawable/splash_icon_animated.xml`, AVD, 800 ms, `windowSplashScreenAnimationDuration` 800, API 31+):
  0–420 ms disc scales 0.5 → 1 with a spring (~12 % overshoot), fades in over 160 ms, glow 120–420 ms ·
  100–440 ms white pill scales 0.4 → 1 (spring) and fades in · 340–720 ms the firouzeh twin "clones out": white slides
  −7, twin +7 (spring), the mint overlap is the white pill clipped to the twin (clip-path, so the overlap is exact at
  every frame) · 560–800 ms saffron 4-point sparkle at the twin's corner: scale 0 → 1 → 0 with a 90° spin.
  Below API 31 the compat splash cannot run an AVD → `drawable/mc_splash_icon` alias = `splash_icon_static.xml`
  (the final frame, no sparkle). Night: same icon on #0E1222.
- **Exit** (`ui/SplashExit.kt`, `setOnExitAnimationListener`): waits only for whatever is left of the icon animation
  (`iconAnimationStartMillis + iconAnimationDurationMillis − now`, clamped 0–700 ms), then splash fades out in 340 ms
  while the icon scales to 1.12 and fades in 240 ms (emphasized-decelerate 0.2,0,0,1); at the same moment the Compose
  content slides up 24 dp → 0 and fades in over 420 ms. Keep-on-screen now = cached app list not published yet, capped
  at 1 s (was 0.5 s). "Remove animations" (`ValueAnimator.areAnimatorsEnabled() == false`) → splash removed at once,
  no content animation (the platform jumps the AVD to its final frame). Safety nets: content is revealed anyway if no
  splash was shown (in-app relaunch, recreation) or the exit listener never fires; `provider.remove()` is guaranteed by
  a delayed fallback.
- Single source of truth: `tools/splash/splash_spec.py` (geometry, colours, timeline, bezier easings) →
  `gen_drawables.py` writes both drawables, `render_preview.py light|dark OUT [slow]` renders the same animation
  frame-exactly (analytic SDF shapes, 1080×2400 @ 60 fps) → `dist/preview/splash-preview-{light,dark}.mp4`,
  `splash-preview-light-slowmo-4x.mp4`.
- Launcher adaptive icon unchanged (already full-bleed background + safe-zone foreground; no square artifacts).
- Untested on a device: AVD playback/timing on HyperOS, exit listener behaviour on HyperOS, API 26–30 static splash.

### v1.2.1 (2026-12-06) — versionCode 5 — `dist/MiCloner-v1.2.1.apk`
Root-cause analysis with evidence: `research/06-clone-quality-root-cause.md` (Plus Messenger 13.4.3.0 + official Telegram).
**Clone quality**
- resources.arsc is no longer re-encoded by ARSCLib (which truncated sparse `typeSpec`s: Plus string spec 65 535 → 13 352,
  drawable 2 600 → 556, dropping config flags of ~13 700 resources). `ArscPatcher` writes the package name in place; the
  table is byte-identical otherwise.
- Clone icon entry id = above the highest id of the type in the base **and all splits** (1.2.0 collided with split-only
  `drawable/widget_bg` in Plus). Only the app icon, components sharing it and default launcher entries are re-pointed
  (alternate icons keep theirs).
- Hard-coded provider authorities in dex (`…provider`, `…notification_image_provider`, `content://…/theme`, …) get a
  same-length replacement that keeps the dex string table sorted, written in place; the manifest uses the same name;
  androidx FileProvider (core ≥ 1.7) also keeps the package-based name. Collisions checked with
  `PackageManager.resolveContentProvider`. Bare package-name constants are reported, not rewritten.
- `CloneRecord.engineVersion`; clones built by ≤ 1.2.0 show up in "Update clones" ("built with the old cloning method —
  rebuild to fix it, keeps data").
**Data export / import**
- Fixed `helper_died: null`: the 1.2.0 helper killed itself 600 ms after `end`, racing the import that follows the
  safety backup. Helper (stub v2) now exits after 5 s only if no new session began; Mi Cloner waits 1.5 s after the
  safety backup (fixes clones still on the v1 helper) and restarts the helper once on `DeadObjectException`.
- Errors carry class + message + stack trace, including the helper's own trace from inside the clone.
- Restore fence TTL 15 min → 90 s; the factory does nothing in isolated / app-zygote processes.
- Same-phone detection: install id in `noBackupFilesDir` (sync write) + ANDROID_ID + model; "another phone" only when it
  surely is. Keystore warnings now depend on other phone **or other clone**, with correct wording.
**Diagnostics** (Settings → Diagnostics): last clone build log, recent errors/events with stack traces, Mi Cloner's own
logcat, device/HyperOS info, "Share report" (text file via FileProvider) and "Copy". Mi Cloner's own crashes are logged.
**Tests**: +7 JVM tests (`CloneQualityTest`): arsc byte-identical except the name field; append keeps every existing
value; icon id above split-only ids; manifest diff limited to expected attributes; dex rewrite valid/ordered/checksummed;
neighbour handling; fence TTL. `:engine:probeRealApk` runs the engine on real APKs (`REAL_APK_DIR`, `OUT_DIR`).
Not verified on a device (no emulator possible on this ARM host without KVM).

### v1.2.0 (2026-12-05) — versionCode 4 — `dist/MiCloner-v1.2.0.apk` (4.7 MB, 4 717 229 bytes)
**App data export / import (research/05 §6)**
- Clones built by 1.2.0 carry a ~53 KB plain-Java helper (`clonestub` → javac + d8 at build time → asset, appended as
  the next `classesN.dex`) plus `micloner/stub.properties`. Manifest: `appComponentFactory` wrapper (original factory
  saved and chained; returns a bare Application in `:micloner_data`; refuses to start other processes while the fence
  is up; runs journal recovery before app code), meta-data, exported provider in `:micloner_data` protected by the
  signature permission `com.milad.micloner.permission.CLONE_DATA` (declared by Mi Cloner) + runtime check
  (calling uid → package → `hasSigningCertificate(SHA-256 baked in at clone time)`) + one-time session token.
- Export: Shizuku force-stop when available, helper kills sibling processes, streams a TAR of CE data (files,
  databases incl. -wal/-shm as one set, shared_prefs, no_backup, app_webview minus caches, other dirs), DE storage
  and `Android/data/<pkg>`; options: media, cache, no_backup. Mi Cloner re-hashes every file, compares with the
  helper's index, gzips and encrypts (chunked AES-256-GCM, PBKDF2 600k) into a SAF document
  (“Telegram 2 – 2026-12-05.mcdata”), then re-reads and verifies the whole file (“Export verified ✓”).
- Import: password → full decrypt + checksum verification (nothing written) → summary with blocks (other app, older
  clone version, needs rebuild, free space) and warnings (other clone, other phone, Keystore risk, newer Android,
  ABI) → automatic verified safety backup (private, raw-key slot, last 3 kept) → staged + re-hashed by the helper →
  two-phase journaled swap (rename only; `lib`/`code_cache` kept) → “Undo import”. Precise progress (files N/M, bytes).
- Entry points: “Data” in the clone sheet, “App data…” in the Clones list menu, “Export data” in selection mode
  (batch export into a chosen folder). Pre-1.2.0 clones show “Rebuild to enable data export” (one tap, keeps data).
  Android 8.x: hidden with an explanation. Editor switch “Data export helper” (on by default).
**Shizuku**
- `dev.rikka.shizuku:api/provider 13.1.5` + HiddenApiBypass 6.1. Status (not installed / not running / permission /
  connected, root or shell), permission request, open Shizuku, Settings section with install method:
  Auto (shell session, installer of record = Mi Cloner; on `INSTALL_FAILED_USER_RESTRICTED` remembers and switches to)
  / Shell / Approve (Mi Cloner's own session, confirmation answered via `IPackageInstaller.setPermissionsResult` through
  Shizuku, 20 s watchdog falls back to the dialog). Silent uninstall for clones; batch updates fully silent.
  HyperOS guide (Developer options, USB debugging (Security settings), Install via USB). Falls back to the normal
  installer whenever Shizuku is unavailable.
**Batch clone without a cap**
- Number field + stepper (Persian digits accepted), gentle warning above 50 with storage/time estimate and a tap-count
  hint without Shizuku; preview strip limited to 24 (+N). Icons are rendered per clone at build time from one base
  bitmap (flat memory); the remaining queue is persisted after every clone and offered for resume after a process
  death; Stop clears it; progress notification throttled.
- Tests: 14 new JVM tests in `DataExportTest` (see Tests). Same release key, R8 on, resource shrinking/optimization off.

### v1.1.0 (2026-12-05) — versionCode 3 (replaces the planned 1.0.2; includes all of its changes)
**From the 1.0.2 feedback**
- **Folder tabs fit**: tab padding now adapts (16 → 6 dp) so All / User / System / Cloned fit on a 360 dp phone;
  scrolling is only a fallback (very large font scale). Fixes the clipped "All" tab with "Cloned" selected.
- **Selection mode** on the Apps screen: long-press any tile → spring checkbox overlay, animated contextual top bar
  (count + select all for the current tab) and a bottom action bar replacing the floating nav. Clones: Edit (opens the
  editor prefilled with that clone's saved settings, rebuilds and installs as an update), Update, Delete (batch,
  PackageInstaller uninstall confirmations one after another). Originals: Clone (one → editor, several → quick clones
  with default settings in one queue).
- **"Cloned" tab now lists the clones themselves**; tapping a cloned original (or a clone) opens a bottom sheet with all
  its clones and per-clone Open / Edit / Update / Delete plus "New clone".
- **Language**: back to the v1.0.0 two-segment "فارسی | English" control. Until the user picks, the app follows the
  phone and the tick shows the language actually displayed; tapping a segment overrides.
- **Default tab = All** on every start.
- **Scroll position**: one saveable `LazyGridState` per tab + `SaveableStateHolder` around the main screen and each
  bottom tab, so returning from the editor/sheet restores the exact position (also across configuration changes).
  Switching tabs by tap or swipe shows the new tab from the top.
- **Update clones**: `UpdateMonitor` compares each original's versionCode with the version the clone was built from
  (runtime package receiver, app start, WorkManager every 6 h) → one notification per updated original
  ("X was updated — N clones need updating", POST_NOTIFICATIONS asked on Android 13+), saffron badge on the Clones tab
  and an "Updates" card. "Update clones" screen: grouped by original, all checked by default, tri-state select per
  group + select all/none → "Update N clones".
- **Sequential queue** (`CloneCoordinator` → `BatchState`) running under a dataSync foreground service with an
  overall-progress notification; batch progress screen with overall wavy ring + per-clone rows, "Open installer"
  when a confirmation is pending, heads-up notification to confirm when the app is in the background, retry failed.

**New in 1.1.0**
- **A. Batch clone**: editor "How many" (1–20) → N clones in one queue, names "Base 1, 2, 3…", number badge and evenly
  spread distinct colours (toggle), live strip of all N icons.
- **B. Icon presets**: Mirror, Neon, Mono, Saffron, Night, Pastel, Twin (shape / tint / hue / saturation / badge colour)
  rendered live with the app's own icon; "Save" stores the current style as a preset (long-press to delete).
  `IconStyle` gained `saturation` and JSON (stored per clone → Edit reopens the exact style).
- **C. Per-clone lock**: Off / Fingerprint (BIOMETRIC_WEAK | DEVICE_CREDENTIAL, falls back to the PIN) / PIN.
  Engine tweak `hideLauncher`: the clone's launcher activities get `LAUNCHER` replaced by
  `com.milad.micloner.category.LOCKED` and `exported=true`; Mi Cloner pins a home-screen shortcut (clone icon + name)
  to `LockGateActivity`, which authenticates and starts that activity by explicit component. PIN = salted SHA-256,
  set in the editor or Settings. Limits documented in-app (gate, not encryption).
- **D. Colour groups**: create/rename/recolour/delete, reorder (up/down), assign from a clone's menu or the editor;
  Clones screen filter chips with counts and grouped sections.
- **E. Full backup & restore**: one `.micloner` file — AES-256-GCM, key from PBKDF2-HMAC-SHA256 (120k iterations) —
  holding the signing key, every clone record + its icon, groups, presets and settings. Restore merges them and offers
  to rebuild every clone whose original is installed (queued, data-preserving because the key matches).
- JVM test for lock mode (no LAUNCHER category left, LOCKED category + exported, apksig verifies).
- Deps: androidx.work 2.11.2, androidx.biometric 1.4.0. Same release key, R8 on, resource shrinking off.
- Not included: **Shizuku** silent install (needs hidden-API binder plumbing; skipped to keep the release stable).

### v1.0.1 (2026-12-05) — first real-device feedback
- **Home filter tabs redesigned** (Telegram chat-folder style): one rounded bar, tabs share the width or scroll,
  a primary pill tracks the pager continuously (follows the finger, springs on tap), live count badges per tab,
  swipeable `HorizontalPager` between All / User / System / Cloned. Colours/position are read in the draw phase,
  so swiping never recomposes the bar. Works LTR/RTL and light/dark.
- **"From APK file"** moved out of the chips into a tonal icon button next to the search field (always visible).
  The cut-off last chip and the "253 apps" text overlapping the chips are gone (counts live in the tabs now).
- **Collapsing title**: scrolling the grid folds "Apps" + subtitle away; search + tabs stay pinned.
- **Split badge**: the noisy "• Split" row under labels is now a small layers badge on the icon's corner.
- **Language bug fixed**: Persian strings lived in default `values/` and English in `values-en/`; with a per-app
  locale of `fa` Android still matched `values-en` from the system locale list, so the UI stayed English while
  Settings showed فارسی. Now English is `values/`, Persian is `values-fa/`, and Settings offers
  **Phone default (new default)** / فارسی / English as radio rows that reflect `AppCompatDelegate.getApplicationLocales()`.
  The v1.0.0 forced-`fa` first-run default is undone once on upgrade.
- **Startup & app list speed** (see `research/04-app-list-performance.md`):
  - core-splashscreen 1.2.0 with themed background (no white window); held ≤500 ms until the cached list is ready.
  - App list loaded at process start by `InstalledApps` repository: disk cache (JSON) published instantly, then one
    bulk `getInstalledPackages(0)` + one launcher `queryIntentActivities` (was: per-app `getPackageInfo` +
    `getLaunchIntentForPackage` + `loadLabel` + file stats, sequential). Labels reused when `lastUpdateTime` and
    locale are unchanged; otherwise loaded in parallel (4 workers), published in chunks of 40 on a cold start.
  - Icons rendered once at display size; byte-sized memory LRU + lossless WebP disk cache keyed by
    `pkg_lastUpdateTime_px`; synchronous memory peek so recycled cells never flash; bounded IO parallelism.
  - Package add/remove/replace/change broadcasts → debounced incremental refresh.
  - Grid: stable keys, `contentType`, `@Immutable` model, filtering outside item lambdas.
  - Hand-written `baseline-prof.txt` for the app package (+ profileinstaller); Compose ships its own profiles.
  - Timing logs: `adb logcat -s MiClonerPerf`.
- versionCode 2 / versionName 1.0.1, same release key (installs as an update).
