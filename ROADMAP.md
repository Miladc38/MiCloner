# Mi Cloner (codename Āyineh / آینه) — App Cloner roadmap (2026-12-05)

## Architecture
- On-device APK repackaging (Kotlin): ARSCLib (manifest/resources: package, providers, permissions, label, icon) + APKEditor (merge splits) + apksig (v2/v3 sign, 16KB align) + PackageInstaller session (Shizuku optional).
- Fallback: work-profile Sandbox (DevicePolicyManager, Shelter-style) for apps that break when repackaged.
- Modules: :app (Compose UI), :engine, :installer, :sandbox, :data. Own code, TwinnDroid (GPL) used as reference only.
- Distribution outside Google Play (REQUEST_INSTALL_PACKAGES + QUERY_ALL_PACKAGES).

## Design
- Material 3 Expressive (material3 1.5.0, BOM 2026.12.00), Vazirmatn, full RTL.
- Palette: lapis #2E4AA8, turquoise #14A39A accent, saffron #F0A43A rare; bg #F6F7FB / #0E1222 / AMOLED.
- Hero moment: icon splits into its twin + shape morph on Clone.
- Screens: Home grid (blurred floating toolbar), Clone editor (live launcher preview, shapes, color/flip/badge, gallery crop), Clones list, Settings.
- Libs: Haze, Lottie, colorpicker-compose, MaterialKolor, CanHub cropper, Coil 3, Reorderable.

## Phases
1. MVP: app list, clone (multiple copies), name/icon editor, remove permissions, manifest-level options, update/rollback, signing-key backup, break-warning + Sandbox, Persian/RTL, no ads.
2. v2: ~~locks (PIN/fingerprint)~~ (v1.1.0), screenshot/clipboard controls, notification rules, identity & location spoofing, DPI/fullscreen/dark, storage redirection, edit installed clone, proxy/kill-switch.

## Known limits
- Repackaged clones: Google sign-in, FCM push, in-app purchase, Play Integrity, signature-checking apps break.
- Google developer verification (2027) may require advanced install flow for clones; reportedly not enforced in sanctioned countries.

## Build env
- Sandbox is ARM64; source /workspace/tools/setup-android-env.sh; see feasibility/BUILD-NOTES.md. Debug APK builds in ~25s.

## Status — MVP v1.0.0 built (2026-12-05)
APK: `dist/MiCloner-v1.0.0.apk` (4.2 MB, R8 on, signed v2+v3 with `micloner/keystore/micloner-release.p12`, apksigner-verified). Source: `micloner/` (see `micloner/README.md`).

Done:
- [x] Engine (pure JVM, own code): ARSCLib 1.4.0 + apksig 9.5.3; package rename (manifest + arsc), absolute class names vs original pkg, authorities (+@string), custom permissions + refs, taskAffinity, sharedUserId/instrumentation/testOnly strip, label (app + launcher activities), icon injection (PNG per density), permission removal, tweaks (backup off, debuggable off, exclude from recents, orientation, resizeable), signature strip, arsc stored, v2/v3 (+v1 if minSdk<24), 16 KB lib alignment. Base+splits signed with one key.
- [x] Per-install signing key (hand-built X.509, PKCS#12), export/import with password.
- [x] Installer: one PackageInstaller session for all splits, Flow progress, user-action handling, error mapping; uninstall.
- [x] Multiple clones (.cloneN), records in DataStore, update detection (original versionCode) + one-tap rebuild keeping data, forget/uninstall.
- [x] Compat warning (GMS login, FCM, licensing, billing, integrity, anti-tamper libs, banks incl. Iranian) with "use Sandbox" route.
- [x] Sandbox: managed-profile provisioning, profile-owner setup, cross-profile bridge, installExistingPackage (API 28+), freeze/unfreeze, launch, remove.
- [x] UI: M3 Expressive (material3 1.5.0), lapis/firouzeh/saffron, Vazirmatn, Persian default + English, RTL, light/dark/AMOLED/dynamic, Haze floating toolbar, apps grid with search + filters, clone editor with live launcher preview, icon editor (gallery+crop, tint, hue, flips, badge, 8 shapes), hero split/morph animation, progress, clones list, sandbox, settings. Adaptive launcher icon (two mirrored tiles).
- [x] JVM tests: clone sample + base/split, apksig verify, key round-trip (also cloned Mi Cloner's own release APK).

## v1.0.1 (2026-12-05) — after first on-device test
APK: `dist/MiCloner-v1.0.1.apk` (4.3 MB, versionCode 2, same release key as 1.0.0 → installs as update, apksigner v2+v3 verified).
- [x] Telegram-style folder tabs with sliding pill + counts + swipeable pager; "From APK" → icon button by search; overlap/cut-off fixed; collapsing title.
- [x] Language: Phone default (new default) / فارسی / English; Persian moved to values-fa (fixes fa-selected-but-English bug); v1.0.0 forced fa undone on upgrade.
- [x] Startup: core-splashscreen (no white flash); disk-cached app list + bulk PM queries + parallel labels + icon memory/disk cache + package broadcasts; hand-written baseline profile. Research: `research/04-app-list-performance.md`.
- [x] Split label → small badge on icon.

## v1.1.0 (2026-12-05) — versionCode 3 (folds in the planned 1.0.2)
APK: `dist/MiCloner-v1.1.0.apk` (same release key → installs over 1.0.1; apksigner v2+v3 verified).
- [x] Tabs fit on 360 dp (adaptive padding); default tab All; per-tab scroll restored after navigation, reset on tab switch.
- [x] Apps selection mode (long-press, contextual bar, select all, Clone/Edit/Update/Delete); Cloned tab = clones; per-original clones bottom sheet.
- [x] Language back to the two-segment فارسی | English, tick = language actually shown.
- [x] Update detection (runtime receiver + app start + WorkManager 6 h) → notifications, Clones badge, "Update clones" screen with per-group checkboxes.
- [x] Sequential build/install queue in a foreground service with per-clone + overall progress; background install confirmations via notification.
- [x] Batch clone 1–20 (auto names, badges, hue-spread colours); icon presets + save your own; per-clone lock (hidden launcher + pinned shortcut gate, biometric/PIN); colour groups; encrypted .micloner full backup/restore + rebuild all.
- [ ] Shizuku silent install (deferred → done in 1.2.0).

## v1.2.0 (2026-12-05) — versionCode 4
APK: `dist/MiCloner-v1.2.0.apk` (same release key → installs over 1.1.0; apksigner v2+v3 verified). Test checklist: `micloner/docs/TEST-1.2.0-fa.md`.
- [x] App data export/import (research/05 §6): injected plain-Java helper dex + appComponentFactory wrapper + guarded provider in `:micloner_data`; `.mcdata` v1 (gzip + chunked AES-256-GCM, PBKDF2 600k, manifest first / SHA-256 index last); verify-before-write, safety backup + undo, two-phase journaled swap with crash recovery; batch export; rebuild prompt for pre-1.2.0 clones; hidden on Android 8.x.
- [x] Shizuku: status/permission, silent install (shell session; HyperOS approval path via setPermissionsResult), silent uninstall, force-stop before data ops, Settings section + HyperOS guide; normal installer fallback.
- [x] Batch clone without the 20 cap: number field, >50 warning, lazy per-clone icons, persisted/resumable queue, Stop.
- [x] 14 new JVM tests (injection, .mcdata round trip + tamper, SQLite WAL, journal crash recovery, path safety, 1.2 GiB streaming).
- [ ] Not done: debuggable + Shizuku `run-as` fallback, root (libsu) export of original apps, zstd, Argon2, batch import, create-clone-from-backup, permission re-grant after import.

Next:
- [ ] **On-device pass for 1.2.0** (priority): Telegram export → import on the same phone, undo, kill during import, second-phone move; Shizuku Auto/Shell/Approve on HyperOS with "Install via USB" on/off.
- [ ] On-device pass for 1.1.0: selection mode, lock gate on HyperOS launcher (pinned shortcut prompt), restore on a second phone.
- [x] Shizuku silent install for first-time clone installs (v1.2.0, untested on device).
- [ ] Second on-device pass: confirm cold/warm start timings (`adb logcat -s MiClonerPerf`), RTL tab bar, splash on HyperOS.
- [ ] Generate a real baseline profile with Macrobenchmark once a device/emulator is available.
- [ ] Import .apks/.xapk/.apkm bundles; "Open with" for bundles.
- [x] Background update check + notification (WorkManager) — v1.1.0. [ ] keep previous APK for rollback.
- [x] Shizuku silent install (v1.2.0); [ ] hide launcher icon / home-screen shortcut options; strip intent filters (link handling).
- [ ] Phase 2 items (locks, spoofing, dex-level package-name workaround).

## v1.2.1 (2026-12-06) — versionCode 5 — clone-quality fix after real-device report
APK: `dist/MiCloner-v1.2.1.apk` (same release key → installs over 1.2.0). Analysis: `research/06-clone-quality-root-cause.md`.
- [x] Root cause 1: ARSCLib re-encoded resources.arsc and truncated sparse type specs (Plus Messenger) → byte-exact `ArscPatcher`.
- [x] Root cause 2/3: icon id collided with split-only drawables; every component icon was replaced → id above all splits, narrow icon edit.
- [x] Root cause 4: hard-coded authorities in dex → same-length in-place dex string rewrite (+ FileProvider dual authority).
- [x] Root cause 5: `helper_died: null` = helper self-kill race after the safety backup → generation-guarded exit, wait + one restart, stack traces.
- [x] Fence TTL 90 s; nothing in isolated/app-zygote processes; correct same-phone / Keystore warnings.
- [x] Diagnostics screen + share report; old-engine clones offered a data-preserving rebuild.
- [ ] On-device: rebuild Plus clones, camera/gallery/share/notification images, dark-mode toggle, export→import (same clone, other clone).
- [ ] Optional "same-length package name" mode for NEW clones (App Cloner style) so bare package constants in dex/.so can be rewritten too.

## v1.3 — planned (research: `research/07-clone-methods-and-device-identity.md`, 2026-12-06)
- [ ] Diagnostics categories for package-derived strings (dex / res/xml / .so).
- [ ] Same-length ("compatible") package name for NEW clones (user choice; `.cloneN` stays for existing).
- [ ] Classified, consistent rename of package-derived strings: dex (in-place when order holds, ARSCLib full rewrite fallback in `:engine` process), res/xml (accountType, sync-adapter, targetPackage, searchSuggestAuthority), manifest P-prefixed actions/categories/process names. Never: class names, JNI paths, store links, sibling packages.
- [ ] Link-handling options (keep / strip https / strip all).
- [ ] Per-clone signing key for new clones (unique OS ANDROID_ID per clone) + backup v2.
- [ ] Privacy preset (remove AD_ID, READ_PHONE_STATE, …).
- [ ] Device profile picker (`research/data/devices.json`) + deterministic unique generator (`research/data/identity_generator_reference.py`), stored as `assets/micloner/identity.json` in the clone + mirrored; stub applies Build.* (Java readers, Android 9–16 / target<37); per-field honest status chips; ID-probe debug screen.
- Later: v1.4 LSPosed companion module (full identity, root); Shizuku clone-profile route. Not planned: virtual container.

## v2.0.0 (2026-12-13) — versionCode 38
- [x] Permanent clone delete (`core/ClonePurge.kt`): no "Recently deleted"; record + icon + rollback + safety backups + leftovers + shortcuts + folder/pin/update-card/activity entries wiped; 1.x recently-deleted records purged at start; single delete confirmed.
- [x] Backups: zstd + Argon2id defaults on fresh install.
- [x] Apps screen: Share (APK/APKS, ACTION_SEND_MULTIPLE) and Delete (confirm, uninstall; clones → permanent delete); selection bars unified with the Clones tab.
- [x] Apps list layout (Morphe-style cards) in every tab; Settings → Appearance → Layout & style (environments, spacing, corners, cards; `MiLayout` / `LocalMiLayout`), 3 new theme presets.
- [x] Bundle icons (`core/ArchiveIcons.kt`): base + splits as splitSourceDirs, XAPK icon.png and ic_launcher fallbacks; editor + progress screens.

## v2.1.0 (2026-12-13) — versionCode 39
- [x] Settings → Appearance: "Look & mode" live preview (light + dark phones drawn with the real scheme via `miColorScheme`, palette swatches, mode segmented button, AMOLED + dynamic colour); "Reset appearance" (keeps My themes).
- [x] Contrast levels (`ThemeKit.withContrast`, tone-only shifts with MCU HCT; unit-tested for every preset + a custom theme): system (Android 14+ `UiModeManager.getContrast` live) / standard / medium / high, applied to presets, My themes, brand palette and dynamic colour.
- [x] Motion (expressive / standard `MotionScheme`) and font (Vazirmatn / system) — `MiAppearance` / `LocalMiAppearance`; LockGateActivity uses the full theme.
- [x] 4 presets (Āsemān, Nārenj, Pesteh, Lājvard) → 17.
- [x] Clones sort by source app (`ListSorting.Mode.SOURCE`) + reverse order (`v150.cloneSortDesc`).
- [x] Backup: dated file name, last-backup time (`v150.lastBackupAt`, not carried in backups), Home reminder after 30 days (snooze 14 days); `SettingsNav` deep link to a Settings page.
- [x] Components: SectionCard icon tile + heading semantics, SwitchRow toggleable + Role.Switch + haptics + check thumb, EmptyHint cookie-shape entrance + optional action; Home greeting.
- New v150 keys in .micloner backups: uiContrast, uiMotion, uiFont, cloneSortDesc.
- [ ] On-device pass (not device-tested).

## v2.3.1 (2026-12-13) — versionCode 43
- [x] `CloneProgressScreen`: content is a weighted `BoxWithConstraints` → scroll `Column` → inner `Column(heightIn(min = viewport))` with weighted spacers (no fixed 48 dp top gap / 260 dp hero; hero 184 dp, 156 dp + tighter stage rows when the viewport is < 600 dp); buttons in a pinned bottom bar (`navigationBarsPadding` + `imePadding`); `scrollFadeEdges` (DstIn fade, draw phase) only on the side that can scroll. Checked by reasoning for 360×640, 393×873, 412×915 and font scale 1.3 (393×873 fits with ~110 dp spare; 360×640 and 1.3 scroll with buttons pinned).
- [x] Install flow: `INSTALLING` / `WAITING_USER` show Cancel + `InstallingButton` (disabled tonal, spinner, "در حال نصب…"); `ShowInstallerAgain` (text button, only after 3 s RESUMED while waiting and `PendingConfirm.intent` exists) replaces the primary "Open installer" here and in the batch banner (`open_installer` string removed). `NotInstalledActions` locks Install/Close/Save on tap (`starting`, 2 s fallback) on top of `installAgain`'s own `finished` guard. Title "در حال نصب قرینه…" while installing; `open_clone` = "باز کردن قرینه".
- [x] `BubbleField`: 9 bubbles (3 large ≤ 0.60 diameter, 4 medium 0.24–0.34, 2 small 0.10–0.12), `tone` (primary / secondary / tertiary, muted), `centerFade` clear zone used by `BuildBackdrop` (`clearCenter`). `AmbientBubbles`: unit-radius radial-gradient brushes built once per theme (centre α → 0.6 α at the rim), translated/scaled in the draw phase (no per-frame allocation); light base α 0.05, dark 0.065.
- [x] Home: greeting removed (`home_greet_*` strings dropped); `QuickThemeToggle` (moon in light / sun in dark, scale+fade+turn) writes `SettingsRepository.setTheme(LIGHT|DARK)` (from System → opposite of what is shown); colour scheme animation now `tween(300)`.
- [x] Tests: `V231Test` (bubble size caps, small ones, tones, clear zone).
- [ ] On-device pass (not device-tested).

## v2.3.0 (2026-12-13) — versionCode 42
- [x] Progress screen: stats card (progress / speed / time left) removed with `BuildStats`, `Stat`, `StatDivider`, `BuildProgress.bytesPerSecond` and the `stat_progress / stat_speed / stat_left / speed_per_second` strings; ETA stays for the notification; wavy ring, breathing current-stage dot and stage list unchanged.
- [x] Clones uninstalled outside Mi Cloner leave the list (`CloneAutoRemove` + pure `engine/CloneReconcile`): manifest `PackageRemovedReceiver` now also on `PACKAGE_REMOVED` (EXTRA_REPLACING ignored), live receiver in `InstalledApps`, and a reconcile pass on every `MainActivity.onResume`. Removal = `ClonePurge.purge` (same as Delete). Only packages *seen installed on this phone* (SharedPreferences `clone_presence`; marked on install success and by every reconcile; upgrade seed = installed now + ActivityLog created/rebuilt) are removed; never a package a build/install is working on (`CloneCoordinator.busyPackages`). Backup restore and Mi Cloner's own uninstall-to-rebuild (`rekey`, editor downgrade) clear the mark, so those records stay as "Not installed". `isInstalled` = `getApplicationInfo(MATCH_DISABLED_COMPONENTS | MATCH_UNINSTALLED_PACKAGES)` + `FLAG_INSTALLED`; only NameNotFound counts as gone (QUERY_ALL_PACKAGES already declared).
- [x] `AmbientBubbles` (app-wide): 8 solid low-contrast circles from `engine/BubbleField` (composed layout, sine drift 20–60 s, size breathing), theme primary muted toward onBackground at ~5 % (dark slightly lighter), one shared drift clock read in the draw phase, ~30 fps, RESUMED only, still with animator scale 0 / calm motion. Behind all main tabs inside the haze source (floating nav blurs it); tab screens' gradients now end transparent over the root background. `BuildBackdrop` is now a wrapper (faster drift while working, swell on done, dim on failure). Settings → Appearance → Background bubbles (on by default) + Low / Normal; carried in backups (`uiBubbles`, `uiBubbleLevel`), reset by "Reset appearance".
- [x] Tests: `V230Test` (reconcile: uninstalled outside, never-seen kept, busy kept, seen pruning, broadcast decision, upgrade seed; bubble layout/periods/speed bounds).
- [ ] On-device pass (not device-tested).

## v2.2.1 (2026-12-13) — versionCode 41
- [x] Install cancelled ≠ build failed: `JobPhase.NOT_INSTALLED`, `InstallOutcome.isUserCancel` (STATUS_FAILURE_ABORTED / "INSTALL_FAILED_ABORTED" / "User rejected"; storage/conflict hints stay failures); built APKs moved to `cache/kept/` (protected from launch cleanup via `StorageCleanup.inUse`) until the screen is closed; result screen "Clone built · Install was cancelled" with Close / Install (`CloneCoordinator.installAgain`, same session flow, no rebuild) / Save (`ActivityResultContracts.CreateDocument`, `BuiltCloneExport`: .apk or stored-zip .apks readable by `BundleReader`); batch rows get Install / Save; neutral notification.
- [x] Progress screen: stage pill removed (it overlapped during its cross-fade); current stage dot breathes (`rememberBreath`, animator scale 0 → still, calm motion → slower/shallower); stats card (progress / speed / time left) kept.
- [x] Bidi: `TextBidi` (FSI/PDI isolates, RLM/LRM-led joins); `BuildProgress.size/line/stageLine`; fa `stage_apk_of` with LRI-isolated "APK"; placeholders isolated in speed, import progress/space, storage strings, notification titles, done/cancel/busy bodies.
- [x] Diagnostics: report lists logcat error lines first; ApkAssets/IconCustomizer/recycled-bitmap/HandWriting noise hidden; old "install failed: aborted" events not counted as errors. Settings "Free up space" skips the work dir while a build runs (`freeUp(busy)`).
- [x] CI: release signing from project variables (MC_KEYSTORE_B64 / MC_KEYSTORE_PASSWORD / MC_KEY_ALIAS / MC_KEY_PASSWORD, or a File-type MC_KEYSTORE_FILE), tag builds refuse to fall back to the debug key, apksigner prints the signer certificate.
- [x] Tests: `V221Test` (install-cancel classification, bidi isolates, .apks export round-trip through `BundleReader.pickEntries`, log triage).
- [ ] On-device pass (not device-tested).

## v2.2.0 (2026-12-13) — versionCode 40
- [x] Engine (`engine/BuildPlanning.kt`): `CloneStage` (analyse / manifest / resources / code / native / write / sign) on every `CloneEvent.Progress` with `until`, APK index/count and total bytes; `ProgressPlan` size-weighted slots per APK + `creep` (eased progress inside a long stage) + `etaMs`.
- [x] Engine: `SourceSet.order` (each APK read once; refuses two bases, foreign-package splits, duplicate split names, splits without a base); `Preflight` free-space check (`CloneRequest.freeBytes`); `CloneException.Kind.STORAGE / MEMORY` + `CloneErrors.classify` (ENOSPC / OOM anywhere in the cause chain); output dir removed on failure and cancellation; cancellation no longer reported as a parse error; more cancellation points inside an APK. Tests: `V220Test` (16).
- [x] App: `BuildBackdrop` (soft drifting blobs, theme colours, 30 fps, lifecycle-paused, animator-scale 0 → still, calm motion → slower) on the single and batch progress screens; stage pill, progress / speed / time-left stats, 7-step list, keep-screen-on, cancel confirmation, "Keep in background"; storage / memory error cards with advice + storage-settings shortcut.
- [x] App: coordinator preflight (build + install copy), OOM catch order fixed (was unreachable), AntiSplit merge dir + built APKs removed on cancel (NonCancellable); notification shows the stage, APK n of m and time left; Clones-tab running card with stage + bar; busy guard before a new build replaces a running one (editor, multi-clone, update, rebuild).
- [x] File import (`importApk`): streamed copy with progress dialog + cancel, free-space check from the document size, partial copy / extracted bundle removed on failure.
- [ ] On-device pass (not device-tested).

