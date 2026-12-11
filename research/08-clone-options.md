# 08 — Clone-menu options: what other cloners offer, and what Mi Cloner should add (v1.3.x input)

Date: 2026-12-06 · Research only. No code in `micloner/` was edited and nothing was built.
Read first: `micloner/README.md` (v1.2.2), `ROADMAP.md`, `research/02-features.md`, `research/07-clone-methods-and-device-identity.md`,
and the current engine/stub sources (`engine/.../CloneModels.kt` `ManifestTweaks`/`CloneRequest`, `clonestub/.../StubFactory.java`, `StubConfig.java`).

**Evidence marks.** **[opened]** = page or source file fetched and read (AOSP files were downloaded and grepped);
**[excerpt]** = seen only as a search-result excerpt; **[r02]/[r07]** = established in research/02 or research/07; **[inferred]** = my
engineering reasoning, not verified on a device. Nothing here has run on a phone; every stub/Shizuku item needs the on-device pass.

---

## 0. Summary

- **App Cloner is still the superset.** Its official page lists 300+ premium options in 17 groups [opened appcloner.app]. Most of them need its
  injected hook runtime. Virtual-space apps (Parallel Space, Dual Space, Super Clone, DO Multiple, 2Accounts, Water Clone) offer only a
  handful of options: name/icon, lock, hidden/incognito space, notification on/off, quick switch [excerpt Play listings]. MT/NP Manager's
  "APK 共存" offers only a package name, scheme choice (manifest+arsc vs global replace), auto-sign and (NP 3.2.8/3.2.9) random package name and
  "inject FileProvider" [excerpt]. TwinnDroid adds a **"Sandbox and isolation"** block of eight manifest-enforced hardening switches
  [opened]. LSPatch has no clone options; it embeds an Xposed loader (manager / integrated mode) [opened].
- **Mi Cloner already covers the common core** (name, icon editor, batch, lock, colour groups, permissions removal, backup off, exclude from
  recents, orientation, multi-window, data export/import, Shizuku, Sandbox), and v1.3.0 adds compatible package names, deep string rewrite,
  link handling, per-clone key, privacy permission toggles, device profile and the number-in-name toggle.
- **What is missing and cheap:** a set of options that need **only a manifest edit** (share menu, app shortcuts, widgets, QS tiles,
  private components, no boot start, hide other apps incl. the HyperOS permission, no shared storage, block cleartext HTTP, keep data on
  uninstall, auto-remove from recents, official tracker opt-out switches); **four runtime switches our injected stub can do with no hooks**
  because we already own `appComponentFactory` and can register `ActivityLifecycleCallbacks` on the app's `Application` before it is
  attached (prevent screenshots, keep screen on, fullscreen, clear cache at start, plus per-clone language via `LocaleManager` on API 33+);
  one engine tweak (drop native libraries for ABIs the phone cannot run); and **post-install controls through Shizuku** (battery
  Unrestricted/Optimized/Restricted, copy granted permissions from the original, "deny without crashing" through App Ops, notifications off).
- **Recommended "Ship now" list: 25 options** (§2.1), all off by default except three safe ones. Hook-only features (fake location, IMEI,
  clipboard without Shizuku, notification rewriting, per-clone proxy that really covers all traffic, storage redirect) stay in "Later /
  LSPosed" or "not possible".

---

## 1. Master table of clone options

Legend for **Mi Cloner** column:
`DONE` exists (≤1.2.2) · `PLAN` in v1.3.0 build · `NOW-M` manifest/resources only · `NOW-E` engine/zip edit · `STUB` injected stub runtime
(API 28+, no hooks) · `SHZ` post-install via Shizuku (shell) · `UI` host-app feature only · `LSP` needs a hook engine (LSPosed module or an
embedded LSPatch-style engine) · `CONT` only in a container / work profile / clone user · `NO` not possible.
**How** column: M = manifest, R = resources, D = dex, S = injected stub runtime, H = hooks, C = container/virtual space, P = OS profile, X = system (shell/appops).
**Risk**: L/M/H = chance it breaks the clone.
Tool keys: AC App Cloner · TD TwinnDroid · SBL SavedByLight AppCloner · MT MT Manager · NP NP Manager · LSP LSPatch · AES apk-editor-studio ·
PS Parallel Space · DS Dual Space · SC Super Clone · DO DO Multiple Accounts · 2A 2Accounts/Multiple Accounts · WC Water Clone ·
IS Island · INS Insular · SH Shelter. Sources are numbered in §5.

### 1.1 Identity & launcher

| Option | What it does | Seen in | How | Mi Cloner | Risk | Src |
|---|---|---|---|---|---|---|
| Rename | New label (app + launcher activities) | AC, TD, SC, DO, MT/NP (manual), AES, PS | M/R | DONE | L | 1,2,9,10 |
| Icon recolour/flip/rotate/badge/custom image/presets | Tell copies apart | AC, TD, SBL (badge), SC, DO | R | DONE | L | 1,2,3 |
| Number in name toggle | "Next Movie" vs "Next Movie 1" | AC (batch placeholders) | UI | PLAN | L | 1 |
| Clone count / batch | N copies at once | AC, SBL (5 slots), DO ("unlimited") | UI | DONE | L | 1,3,10 |
| Custom / random / compatible package name | Choose the new package id | AC, MT (custom, free since 2.15), NP (random, 3.2.8), SBL (.cloneN) | M/R/D | PLAN | M | 1,5,6,7 |
| Remove launcher icon | Clone not in the drawer; open via shortcut/Mi Cloner | AC, PS/DS/2A ("incognito / secret zone") | M (drop LAUNCHER) | NOW-M (reuse `hideLauncher`) | L | 1,9,11 |
| Add launcher icons | Expose another exported activity as an extra icon | AC | M | Later | M | 1 |
| Remove app shortcuts (static) | Drop long-press shortcuts (they point to the original package) | AC "Remove launcher icon shortcuts" | M (meta-data `android.app.shortcuts`) | NOW-M | L | 1, r07 |
| Add launcher shortcuts | New long-press entries | AC | R (new xml) | Later | M | 1 |
| Home-screen shortcut | Pin a shortcut to the clone | SC, DS, IS, TD, PS | UI (`ShortcutManager.requestPinShortcut`) | NOW (infra exists for lock) | L | r02 |
| Remove widgets | Clone's widgets don't duplicate the widget picker | AC "Remove widgets" | M (`enabled=false` on AppWidget receivers) | NOW-M | L | 1 |
| Remove Quick Settings tiles | No duplicate tiles in QS editor | — (inferred from AC "Remove widgets" class) | M (`enabled=false` on `QS_TILE` services) | NOW-M | L | [inferred] |
| Hide from share menu / text-selection menu | Clone not listed twice in share sheet / "Process text" | AC "Disable share actions" (in-app, runtime) | M (remove `SEND`/`SEND_MULTIPLE`/`PROCESS_TEXT` actions) | NOW-M | L | 1 |
| Link handling (keep / strip https / strip all) | Clone doesn't steal links | AC "Open links with", TD (private components keep links) | M | PLAN | L | 1,2 |
| Fake calculator / decoy icon | Disguise | AC | S+R | Later | M | 1 |
| Clone description / notes | Per-clone note | AC | UI | NOW (trivial) | L | r02 |
| Lock (PIN/biometric/pattern) | Gate on launch | AC (password/pattern), PS, DS, SC ("Privacy Locker"), DO, 2A (VIP), WC | UI gate (+M hide) | DONE | L | 1,9–13 |
| Quick switch between clones | Switch accounts in one tap | SC, DO, 2A, PS | UI | Later (Mi Cloner shortcut sheet) | L | 10,11,12 |
| Install into Sandbox (work profile) | Hardened clone inside the profile | TD ("Install in the sandbox") | P | Later | M | 2 |
| Install original into a space | Unmodified copy for apps that refuse clones | TD (Spaces, Shizuku), SBL (ROM clone profile, root) | P | Later (v1.4, research/07) | M | 2,3 |
| Per-clone signing key | Unique ANDROID_ID per clone | TD ("Own signing key") | signing | PLAN | L | 2, r07 |
| Device profile (brand/model) | Build.* for Java readers | AC (10k profiles, hooks) | S (+H for the rest) | PLAN | M | 1, r07 |

### 1.2 Display & UI

| Option | What it does | Seen in | How | Mi Cloner | Risk | Src |
|---|---|---|---|---|---|---|
| Rotation lock / orientation | Force portrait/landscape/sensor | AC | M (`screenOrientation`) | DONE (extend values) | L | 1 |
| Multi-window / free-form | Allow split screen | AC | M (`resizeableActivity`) | DONE | L | 1 |
| Picture-in-picture support | Auto-PiP when going home | AC (Display + Game groups) | M `supportsPictureInPicture` + S `setPictureInPictureParams(autoEnter)` (API 31+) | Later | M–H (activity may recreate on PiP) | 1,20 |
| Immersive / fullscreen | Hide status + nav bars | AC | S (`WindowInsetsController` / sysUI flags) | STUB | M | 1 |
| Hide notch (use cutout area) | Draw into the display cutout | AC | S (`layoutInDisplayCutoutMode`, API 28+) | Later (bundle with fullscreen) | M | 1 |
| Keep screen on | No sleep while in foreground | AC | S (`FLAG_KEEP_SCREEN_ON`) | STUB | L | 1 |
| Language per clone | Different UI language per clone | AC | X/S (`LocaleManager.setApplicationLocales` self, API 33+; or Shizuku `cmd locale set-app-locales`) | STUB (33+) | L | 1,18,19 |
| Status / nav / toolbar colour, light status bar | Recolour bars | AC | S (`Window.setStatusBarColor`) — no effect when edge-to-edge is enforced (target 35+ on Android 15+) | Later | M | 1, [inferred] |
| Force dark / invert colours | Dark mode for light-only apps | AC "Invert colors / dark mode", "Allow dark mode" | R+S: theme attr `forceDarkAllowed` (ViewRootImpl reads it from the activity theme [opened AOSP]); needs an appended style + `Theme.applyStyle` in `onActivityPreCreated` | Later | M | 1,24 |
| Font scale / display size (DPI) | Per-clone text size / density | AC | S (`Resources.updateConfiguration` per activity) or H | Later (experimental) | M–H | 1 |
| RTL support | Turn on RTL layout | AC | M (`supportsRtl`) [opened docs] | Later (advanced) | M | 1,23 |
| Larger aspect ratios | Old apps letterboxed | AC | M (`maxAspectRatio`/`android.max_aspect`) | Later (low value) | L | 1 |
| Keyboard adjust | `windowSoftInputMode` resize/pan | AC | M | Later | M | 1 |
| No relayout on rotation | Add `configChanges` | AC | M | Not recommended | H | 1 |
| Flip screen/HUD, splash, welcome, snow, padding, replace text, modify/hide views, zoomable images, skip dialogs | View-level mods | AC | H | LSP | H | 1 |
| Show app on lock screen | Launch over keyguard | AC | M (`showWhenLocked`, API 27) | Later (privacy trade-off) | L | 1 |
| Android TV version | Show on TV launcher | AC "Enable TV version" | M (LEANBACK_LAUNCHER + `uses-feature` leanback/touchscreen `required=false` + banner) | Later | L | 1 |

### 1.3 Privacy

| Option | What it does | Seen in | How | Mi Cloner | Risk | Src |
|---|---|---|---|---|---|---|
| Remove permissions | Strip `<uses-permission>` | AC, TD, IS/TD-sandbox ("Block permissions") | M | DONE | M | 1,2 |
| Privacy preset (AD_ID, READ_PHONE_STATE, location, Wi-Fi state) | One-tap removals | TD ("No advertising ID") | M | PLAN | L–M | 2, r07 |
| Hide other apps | Clone can't list installed apps | TD, AC (hook version "Hide other apps") | M (drop `QUERY_ALL_PACKAGES` + HyperOS `com.android.permission.GET_INSTALLED_APPS`) | NOW-M | L | 1,2,21 |
| Private components | Other apps can't start/bind the clone's components | TD | M (`exported=false` except launcher/links/system-bound) | NOW-M | M | 2,22 |
| No shared storage | Only its own folder + system pickers | TD | M (drop storage/media perms, `requestLegacyExternalStorage=false`) | NOW-M | M | 2 |
| Tracker opt-out (official SDK switches) | Firebase/GA/Crashlytics/Perf/Facebook auto-collection off | AC ("Disable AppsFlyer tracking", "Firebase Crashlytics" – hooks) | M (`<meta-data>` the SDK vendors document) | NOW-M | L | 1,25,26,27 |
| Disable tracker components | `enabled=false` on analytics receivers/services | AC description ("disable in-app tracking and analytics components") | M | Later (needs curated list) | M | 1 |
| Prevent screenshots / recents thumbnail | Force `FLAG_SECURE` | AC | S | STUB | L | 1 |
| Exclude from recents | — | AC | M | DONE | L | 1 |
| Auto-remove from recents | Task disappears when closed | AC | M (`autoRemoveFromRecents`) | NOW-M | L | 1 |
| Stealth / incognito installation | Hidden from launcher | AC, PS, DS, 2A | M | NOW-M (= remove launcher icon) | L | 1,9,11 |
| Incognito mode (wipe data each start/exit) | Fresh every time | AC, TD sandbox ("Reset app data") | S (wipe in `instantiateApplication` before app code) | Later | H (multi-process apps) | 1,2 |
| Exit on screen off | Kill the clone when screen turns off | AC | S (runtime `ACTION_SCREEN_OFF` receiver) | Later | M | 1 |
| Disable contacts / calendar / call log & SMS / accounts / sensors access | Return empty data instead of crashing | AC (hooks), IS (profile isolation) | X: App Ops `ignore` via Shizuku for contacts/calendar/call log/SMS/camera/mic/location; sensors need H | SHZ (most) / LSP (sensors) | L–M | 1,16, r02 |
| Disable clipboard access | Block reads | AC (hooks), TD sandbox (cross-profile) | X: App Ops `READ_CLIPBOARD ignore` via Shizuku | SHZ | M (paste stops working in the clone) | 1,16,17 |
| Incognito keyboard | `IME_FLAG_NO_PERSONALIZED_LEARNING` | AC | S (walk View tree; Compose fields not covered) | Later | M | 1 |
| Disable auto-fill | No autofill popups | AC | S (`setImportantForAutofill(NO_EXCLUDE_DESCENDANTS)` on decor view, API 26+) | Later | L | 1 |
| Hide password chars, keystroke anonymisation, floating keyboard | Input privacy | AC | H | LSP | H | 1 |
| Disable Logcat / flush on exit | Stop log leaks | AC | H | LSP | M | 1 |
| Spoof location / hide mock location | Fake GPS per clone | AC, NewBlackbox | H (or C) | LSP / CONT | M | 1, r02 |
| IMEI/IMSI/MAC/GSF/Android ID/ad IDs, Build props, install time, uptime… | Identity spoofing | AC | H (Build.* via S) | PLAN partial / LSP | M | 1, r07 |

### 1.4 Storage & data

| Option | What it does | Seen in | How | Mi Cloner | Risk | Src |
|---|---|---|---|---|---|---|
| Separate data | Core isolation | all | package rename | DONE | — | — |
| Export / import / bundle app data | Move logins between phones | AC ("Bundle app data", add-on export) | S | DONE (.mcdata) | M | 1 |
| Allow / disable backup | `allowBackup` | AC "Allow backup", TD "No backups" | M | DONE (off switch) | L | 1,2 |
| Prompt to keep data on uninstall | System uninstall dialog offers "keep app data" | AC | M (`hasFragileUserData`, API 29+) [opened docs] | NOW-M | L | 1,23 |
| Clear cache (at start) | Delete `cache/` before the app runs | AC "Clear cache" | S | STUB | L | 1 |
| Delete files & directories on exit | Hygiene | AC | S/H | Later | M | 1 |
| Redirect external storage / separate Downloads | Clone's `/sdcard` writes go to a private folder | AC | H (File/MediaStore) or P | LSP / CONT (Sandbox has its own storage) | H | 1,2 |
| Request All files access / special access helper | Clone's "open settings" goes to the original's page | TD ("Needs … tap to grant") | UI deep link to the clone's own page + SHZ appops | NOW (UI/SHZ) | L | 2 |
| Install to SD card | `installLocation` | AC | M | Later (most HyperOS phones have no adoptable storage) | L | 1 |
| Data directory FTP / documents provider | Browse private files | AC | S | Later | M | 1 |

### 1.5 Launch, background & battery

| Option | What it does | Seen in | How | Mi Cloner | Risk | Src |
|---|---|---|---|---|---|---|
| No start at boot | Doesn't wake after reboot | TD | M (drop `RECEIVE_BOOT_COMPLETED`) | NOW-M | L | 2 |
| Battery: Restricted / Optimized / Unrestricted | Background limits per clone | AC ("Disable wake locks", "No background services", "Request ignore battery optimizations") | X: `cmd appops set <pkg> RUN_ANY_IN_BACKGROUND ignore|allow` [excerpt d.android.com] / doze whitelist | SHZ | L | 1,15 |
| Ask for "unrestricted battery" on first launch (no Shizuku) | System dialog inside the clone | AC "Request ignore battery optimizations" | M (+`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) + S (fire intent once) | Later | L | 1 |
| Auto-start / persistent / launch on boot | Start without the user | AC | — background activity starts are blocked on Android 10+ | NO | — | 1 |
| Freeze / auto-freeze | Clone can't run until opened | IS, SH, INS, TD sandbox | P (DPM) | CONT (Sandbox already) | L | 2, r02 |
| Force-close on exit, disable wake locks/jobs | Hard background kill | AC | H (removing `WAKE_LOCK` crashes apps) | LSP | H | 1 |
| Quick settings tile / secret dialer code / launch from browser / NFC / USB | Alternative launch paths | AC | M/S | Later | M | 1 |
| min/target SDK tweak | Change behaviour level | AC, AES | M | Later (advanced) — Android 14 blocks target<23, Android 15+ blocks target<24 [excerpt] | H | 1,14 |
| Version name/code | Edit version | AC, AES | M | Later (name suffix only; code must stay ≥ for updates) | M | 1 |

### 1.6 Networking

| Option | What it does | Seen in | How | Mi Cloner | Risk | Src |
|---|---|---|---|---|---|---|
| No internet | Block all network | TD, AC "Disable all networking" | M (drop `INTERNET`) | NOW-M | M ("test first") | 1,2 |
| Disable clear-text (HTTP) | Refuse plain HTTP | AC | M (`usesCleartextTraffic=false`; ignored when the app ships a Network Security Config) [opened docs] | NOW-M | M | 1,23 |
| Mobile data / background / screen-off / no-VPN kill switches | Fine network rules | AC | H or per-UID VPN | LSP / Later (VPN) | M | 1 |
| Per-clone proxy | Different IP per clone | AC (VPN/proxy suite) | S (`http(s).proxyHost`/`socksProxyHost` system properties → Java stacks only; WebView, Cronet, native, UDP, DNS leak) or per-UID VpnService | Later (honest "Java-only" label) | M | 1, [opened AOSP ActivityThread: proxy set before app is made] |
| User-Agent (system / WebView) | Custom UA | AC | S (`http.agent`) / H (WebView) | Later / LSP | M | 1 |
| Trust user CAs (network security config) | Debug own traffic | — (dev practice) | R+M (`networkSecurityConfig` xml) | Later (Developer section, off) | M | 23 |
| Hide VPN, WebRTC guard, DoH, hosts blocker, mock connection | Leak protection | AC | H | LSP | M | 1 |

### 1.7 Notifications

| Option | What it does | Seen in | How | Mi Cloner | Risk | Src |
|---|---|---|---|---|---|---|
| Notifications on/off | Per clone | AC, DO, SC, PS ("block/DND") | X: system page deep link; Shizuku `pm revoke POST_NOTIFICATIONS` (13+) | NOW (UI) / SHZ | L | 1,10,11,12 |
| Tell which clone notified | Clone name in header | PS, SC ("clearly tagged") | already true: the header shows the app **label** = clone name [inferred from platform behaviour] | DONE (by rename) | — | 10,12 |
| Filter, quiet time, sound, vibration, priority, timeout, prefix, replace icon/text, hide content, Telegram forward, toasts | Rules | AC | H (or binder proxy of `INotificationManager`, hidden API) | LSP / Later | M–H | 1 |
| Reliable FCM push | — | — | bound to the original signature | NO in repackaged clones → Sandbox | — | r02 |

### 1.8 Permissions & system access (post-install)

| Option | What it does | Seen in | How | Mi Cloner | Risk | Src |
|---|---|---|---|---|---|---|
| Copy granted permissions from the original | Clone starts with the same grants | TD (special access grant via Shizuku) | X: read original `requestedPermissionsFlags`, `pm grant <clone> <perm>` | SHZ | L | 2 |
| Deny without crash (App Ops ignore) | Contacts, calendar, call log, SMS, camera, mic, location, clipboard read return empty | AC (hooks), IS | X: `cmd appops set <pkg> <OP> ignore` | SHZ | L–M | 1,16,17 |
| Auto-grant / disable permission prompts | No prompts | AC | X / H | SHZ (grant) / LSP | M | 1 |

### 1.9 Developer & compatibility

| Option | What it does | Seen in | How | Mi Cloner | Risk | Src |
|---|---|---|---|---|---|---|
| Drop native libs for ABIs the phone can't run | Smaller clone | AC "Architectures", BB | E (zip filter `lib/<abi>/` not in `Build.SUPPORTED_ABIS`) | NOW-E | L | r02 |
| 16 KB alignment | Page-size ready | — | E | DONE | L | — |
| `pageSizeCompat` | Force 16 KB compat mode on/off | — | M [opened docs] | Later | L | 23 |
| Debuggable | Attach debugger / `run-as` | AC (Developer), MT | M | Later (off, warning) | M (privacy) | 1 |
| Large heap | Bigger Java heap | — | M (`largeHeap`) [opened docs] | Later | L | 23 |
| Make test-only | `testOnly` | AC | M | Not offered | — | 1 |
| Cloning modes (manifest-only, skip native libs, single process) | Compat fallbacks | AC | M/D | PLAN (deep rewrite on/off, .so patch on/off) | — | 1, r07 |
| Deep string rewrite / "Change app references" | Package-derived strings | AC, MT old scheme, SBL | D/R | PLAN | M | 1,3,5 |
| Inject FileProvider | Fix FileProvider conflicts | NP 3.2.9 | M+D | DONE (dual authority, 1.2.1) | — | 7 |
| Embedded Xposed modules | Run modules in one app | LSP (manager / integrated mode) | D+native | Not planned (research/07: LSPosed companion v1.4 instead) | H | 4 |
| Logcat viewer, show touches, memory info, Frida/custom code, DEX dumper | Dev tools | AC | S/H | Not planned (dual-use) | — | 1 |

### 1.10 Media, WebView, automation, games (all hook-level)

Mute on start/foreground, volume lock, disable sound effects/haptics, force front/back camera, disable cameras, fake camera, mute mic,
WebView safe browsing/metrics/text zoom/URL monitor/JS injection, auto-press buttons, auto-scroller, Tasker, broadcasts on start/exit,
key mapper, FPS monitor, DeX, joystick pointer, make watch app [opened AC]. → **LSP**. Exceptions that are manifest-only: "Expansion files"/PAD support (engine already keeps assets) and "Enable TV version" (§1.2).

---

## 2. Recommendation for Mi Cloner v1.3.x

All "Ship now" items are build-time manifest/zip edits, a few lines in the injected stub, or post-install Shizuku calls. None needs hooks.
Defaults below are for **new clones**; editing an existing clone keeps its saved value (`styleJson`/record), and a rebuild keeps data (same key).

### 2.1 Ship now (25)

Grouped as they would appear in the editor. "Applies to" = which engine layer.

#### A. Launcher & system menus

1. **Hide app icon** — `NOW-M`. Reuse `ManifestTweaks.hideLauncher` without a lock: launcher activities lose `android.intent.category.LAUNCHER`
   (replaced by `LOCKED_CATEGORY`, `exported=true`), and Mi Cloner pins a shortcut to `LockGateActivity` with **lock mode = None** (gate starts the
   activity at once). Default **off**. Note in UI: Android 10+ launchers may show a synthetic "App info" icon for apps without a launcher activity
   (already documented for lock mode).
2. **Add home-screen shortcut after install** — `UI`. `ShortcutManagerCompat.requestPinShortcut` with the rendered clone icon, intent = clone's
   launch intent (or the gate when hidden/locked). Default **off**.
3. **Show in share menu** — `NOW-M`. When off: in every `<activity>`/`<activity-alias>` remove `<action android:name="android.intent.action.SEND">`
   and `SEND_MULTIPLE`; drop the `<intent-filter>` if no `<action>` remains; also remove `<meta-data android:name="android.service.chooser.chooser_target_service">`.
   Direct-share targets need a `<share-target>` in the shortcuts XML, so item 5 removes those too. Default **on** (= keep). Disabled with chip
   "This app isn't in the share menu" when no SEND filter exists.
4. **Show in text-selection menu** — `NOW-M`. Same as 3 for `android.intent.action.PROCESS_TEXT`. Default **on**.
5. **Keep app shortcuts** — `NOW-M`. When off: remove `<meta-data android:name="android.app.shortcuts">` from activities. Rationale: the static
   shortcut XML still targets the original package (`targetPackage`, research/07 A.5), so long-press shortcuts of a clone open the original
   until the res/xml rewrite lands. Default **on**; if the deep rewrite is off and the XML has a foreign `targetPackage`, pre-select **off** and
   show "Shortcuts would open the original app". Dynamic shortcuts pushed at runtime are not affected.
6. **Keep widgets** — `NOW-M`. When off: on every `<receiver>` that has `<meta-data android:name="android.appwidget.provider">` set
   `android:enabled="false"` (do **not** delete the element: some apps call `setComponentEnabledSetting` on their own widget receiver, which
   throws for an unknown component [inferred]). Default **on**.
7. **Keep Quick Settings tiles** — `NOW-M`. When off: `android:enabled="false"` on services with intent-filter action
   `android.service.quicksettings.action.QS_TILE`. Default **on**.
8. **Remove from recents when closed** — `NOW-M`. `android:autoRemoveFromRecents="true"` on activities that carry LAUNCHER (or LOCKED) category.
   Mutually compatible with the existing "Exclude from recents". Default **off**.

#### B. Privacy

9. **Hide other apps** — `NOW-M`. Remove `android.permission.QUERY_ALL_PACKAGES` **and** `com.android.permission.GET_INSTALLED_APPS` (Xiaomi
   HyperOS/vivo/OPPO runtime permission gating `getInstalledPackages`, per the Xiaomi HyperOS developer doc [excerpt, src 21]). Keep `<queries>`
   (specific, needed for features). Chip "No effect: app targets Android 10 or lower" when `targetSdkVersion < 30`. Default **off**.
10. **Private components** — `NOW-M`. Set `android:exported="false"` on activities, activity-aliases, services, receivers and providers **except**:
    entries with LAUNCHER / LEANBACK_LAUNCHER / `com.milad.micloner.category.LOCKED` category; activities with a `VIEW`+`BROWSABLE` filter when link
    mode is "keep"; any component with an `android:permission` attribute (covers `BIND_*` system bindings, FCM `c2dm.permission.SEND`, SMS
    `BROADCAST_SMS`, etc.); our stub provider; `<receiver>`s with `android.appwidget.provider` meta-data. Non-exported receivers still get broadcasts
    "sent by the system" [docs excerpt, src 22]; broadcasts from privileged non-system-UID senders (telephony, Bluetooth) may not arrive, hence the
    permission exemption. Effect: other apps can't open the clone's screens, so "Share to clone" and "Open with clone" stop working (that is the
    point). Default **off**. Report count `componentsPrivatized`.
11. **No shared storage** — `NOW-M`. Remove `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `MANAGE_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`,
    `READ_MEDIA_VIDEO`, `READ_MEDIA_AUDIO`, `READ_MEDIA_VISUAL_USER_SELECTED`, `ACCESS_MEDIA_LOCATION`; set `requestLegacyExternalStorage="false"`.
    The app keeps its own `Android/data/<pkg>` folder and user-picked files (system photo picker / SAF). Default **off**.
12. **Turn off built-in analytics (official switches)** — `NOW-M`. Add, or overwrite the value of, these `<application>` meta-data, written as
    **typed booleans** (ARSCLib `ValueType.BOOLEAN`, not strings — the SDKs read them with `Bundle.getBoolean`, which returns the default on a
    type mismatch; FB SDK source: `ai.metaData.getBoolean(…, true)` [excerpt, src 27]):
    `firebase_analytics_collection_deactivated=true`, `google_analytics_adid_collection_enabled=false`,
    `google_analytics_ssaid_collection_enabled=false` [src 25], `firebase_crashlytics_collection_enabled=false` [src 26],
    `firebase_performance_collection_deactivated=true` [src 26b], `com.facebook.sdk.AutoLogAppEventsEnabled=false`,
    `com.facebook.sdk.AdvertiserIDCollectionEnabled=false` [src 27]. If an existing entry uses `android:resource`, drop it and set `android:value`.
    Never touch `FirebaseInitProvider`, FCM, Installations or auth. The app can re-enable at runtime by API call; say so ("asks the
    SDKs to stop; the app can still override"). Default **off**; part of the "Recommended privacy" preset.
13. **Prevent screenshots** — `STUB`. `window.addFlags(FLAG_SECURE)` in `onActivityPreCreated` (API 29+) / `onActivityCreated` (28). Blanks
    screenshots, screen recording and the recents thumbnail of activity windows; separate dialog/popup windows are not covered (honest note).
    Default **off**. Pairs well with the lock.

#### C. Network

14. **No internet** — `NOW-M`. Remove `android.permission.INTERNET` (and nothing else). TwinnDroid's warning applies: "Most apps need it, so test
    first" [src 2]. Default **off**.
15. **Block unencrypted HTTP** — `NOW-M`. `android:usesCleartextTraffic="false"` on `<application>`. Docs: ignored on Android 7.0+ when a Network
    Security Config is present [opened, src 23] → if `android:networkSecurityConfig` exists, show chip "App uses its own network rules — no
    effect" and keep the switch disabled. Default **off**.

#### D. Display

16. **Keep screen on** — `STUB`. `addFlags(FLAG_KEEP_SCREEN_ON)` in `onActivityResumed`. Default **off**.
17. **Full screen** — `STUB`. In `onActivityResumed` and on window-focus regain (`decorView.getViewTreeObserver().addOnWindowFocusChangeListener`,
    never `setOnApplyWindowInsetsListener`, which would replace the app's own listener): API 30+
    `getInsetsController().hide(WindowInsets.Type.systemBars())` + `setSystemBarsBehavior(BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE)`; API 28–29
    `setSystemUiVisibility(IMMERSIVE_STICKY|FULLSCREEN|HIDE_NAVIGATION|LAYOUT_STABLE|LAYOUT_FULLSCREEN|LAYOUT_HIDE_NAVIGATION)`. Sub-option "Use notch
    area" sets `layoutInDisplayCutoutMode = SHORT_EDGES` (28+). Default **off**.
18. **App language** — `STUB` (Android 13+). Picker lists locales found in the app's `resources.arsc` type configs (ArscPatcher can enumerate
    `ResTable_config` language/region; show "System default" first). Stub, in the first `onActivityPreCreated` of the process:
    `LocaleManager.setApplicationLocales(LocaleList.forLanguageTags(tag))` — public API that "sets the UI locales for the calling app" [src 19] —
    only when `tag` differs from a marker file `noBackupFilesDir/micloner_locale` (so a later change made in system settings is not fought on every
    start; a rebuild with a new value writes again). Below 13: hide the row ("Needs Android 13"). Fallback when Shizuku is connected: post-install
    `cmd locale set-app-locales <pkg> --locales <tag>` [src 18]. Default **System default**.

#### E. Storage & data

19. **Ask to keep data on uninstall** — `NOW-M`. `android:hasFragileUserData="true"` on `<application>`: the uninstall dialog shows "keep app
    data" [opened docs, src 23]; reinstalling the same clone (same key) gets the data back. Android 10+. Default **on** (useful for clones, no
    side effects; the box in the dialog is unticked by default).
20. **Clear cache at every start** — `STUB`. In `StubFactory.instantiateApplication`, before delegating, only when: not `:micloner_data`, not
    isolated, process name == package name (main process), fence inactive, and no other process of our UID is running
    (`ActivityManager.getRunningAppProcesses()` filtered by `uid`). Delete the *contents* of `<dataDir>/cache` and `<deDataDir>/cache`
    (never `code_cache`, never `lib`). Default **off**.

#### F. Compatibility (advanced)

21. **Leave out native code this phone can't use** — `NOW-E`. While copying each APK, skip `lib/<abi>/…` entries whose ABI is not in the
    device's `Build.SUPPORTED_ABIS` (typically `x86`, `x86_64` on ARM phones). Never drop an ABI the device supports (32-bit libs stay on phones
    that run them). Applies to single fat APKs; config-split apps already carry only the device ABI. Report `abisDropped` + bytes saved.
    Default **on**.

#### G. After install (Shizuku; hidden when Shizuku isn't connected)

22. **Battery: Unrestricted / Optimized / Restricted** — `SHZ`. Restricted = `cmd appops set <pkg> RUN_ANY_IN_BACKGROUND ignore` (the same as the
    system "Restricted" battery setting [excerpt d.android.com, src 15]); Optimized = `… allow`; Unrestricted = `… allow` + `cmd deviceidle
    whitelist +<pkg>` [inferred standard shell command; verify on HyperOS]. HyperOS keeps its own per-app battery saver: add "Open battery
    settings" (App info deep link). Default **Optimized (no change)**.
23. **Same permissions as the original** — `SHZ`. Read the original's `PackageInfo.requestedPermissions` + `requestedPermissionsFlags`
    (`REQUESTED_PERMISSION_GRANTED`) and `pm grant <clone> <perm>` for runtime permissions the clone still declares (skip removed ones and
    `POST_NOTIFICATIONS` unless the user wants notifications). Default **off**.
24. **Deny without crashing** — `SHZ`. Multi-select: Contacts (`READ_CONTACTS`/`WRITE_CONTACTS`), Calendar, Call log, SMS, Camera, Microphone
    (`RECORD_AUDIO`), Location (`COARSE_LOCATION`/`FINE_LOCATION`), Clipboard (`READ_CLIPBOARD`) → `cmd appops set <pkg> <OP> ignore` [src 16,17].
    `ignore` = silent failure (empty data), unlike a revoked permission that may crash. Caveats shown in UI: clipboard ignore also breaks paste
    inside the clone; Android's permission sync may reset an op when the user changes that permission in Settings → offer "Re-apply" on the clone
    sheet. Default **none**.
25. **Notifications & special access** — `UI` + `SHZ`. Buttons on the clone sheet: "Notification settings" (`Settings.ACTION_APP_NOTIFICATION_SETTINGS`
    + `EXTRA_APP_PACKAGE=<clone>`), "All files access" / "Install unknown apps" / "Display over other apps" opening **the clone's own** page
    (`ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION` / `ACTION_MANAGE_UNKNOWN_APP_SOURCES` / `ACTION_MANAGE_OVERLAY_PERMISSION` with
    `package:<clone>`), and with Shizuku: "Turn notifications off" (`pm revoke <pkg> android.permission.POST_NOTIFICATIONS`, 13+) and "Grant"
    for special access (`cmd appops set <pkg> MANAGE_EXTERNAL_STORAGE allow`, `REQUEST_INSTALL_PACKAGES allow`, `SYSTEM_ALERT_WINDOW allow`) —
    shown only for permissions the clone declares (TwinnDroid's "Needs … tap to grant" pattern [src 2]).

**Presets** (chips at the top of the editor, they only set switches):
- *Recommended privacy* (حریم خصوصی پیشنهادی): v1.3.0 privacy preset (AD_ID, READ_PHONE_STATE) + 12 analytics off + 9 hide other apps.
- *Hardened* (سخت‌گیرانه), TwinnDroid-style: Recommended privacy + 10 private components + 11 no shared storage + backup off + no boot start (Later
  list item "No start at boot" — see note) + per-clone key.
- *Quiet duplicate* (کلون بی‌صدا): 3/4/5/6/7 off (no duplicate share/selection/shortcuts/widgets/tiles) + battery Restricted (Shizuku).

> Note: "No start at boot" (drop `RECEIVE_BOOT_COMPLETED`, TwinnDroid) is equally cheap and safe; if the build has room it should be item 26 in
> group G-less form (manifest). It is listed under Later only to keep the Ship list at 25; it is the first item to pull forward.

### 2.2 Engine & stub implementation notes (for the agent building v1.3.x)

**`ManifestTweaks` additions** (all default to "keep original"):
```kotlin
val shareTargets: Boolean = true,          // false → strip SEND/SEND_MULTIPLE (+chooser_target_service meta)
val processText: Boolean = true,           // false → strip PROCESS_TEXT
val staticShortcuts: Boolean = true,       // false → remove meta-data android.app.shortcuts
val widgets: Boolean = true,               // false → enabled=false on appwidget receivers
val qsTiles: Boolean = true,               // false → enabled=false on QS_TILE services
val autoRemoveFromRecents: Boolean = false,
val hideOtherApps: Boolean = false,        // removes QUERY_ALL_PACKAGES + com.android.permission.GET_INSTALLED_APPS
val privateComponents: Boolean = false,
val noSharedStorage: Boolean = false,
val noInternet: Boolean = false,
val noBootStart: Boolean = false,          // (Later #1)
val blockCleartext: Boolean = false,       // skipped when networkSecurityConfig present
val analyticsOff: Boolean = false,         // typed-boolean meta-data list in §2.1 #12
val keepDataOnUninstall: Boolean = true,   // hasFragileUserData
```
Permission-type toggles (9, 11, 14, Later #1) should just add names to `CloneRequest.removePermissions`, so the existing removal path and
`PatchReport.permissionsRemoved` stay the single source of truth; the UI shows them as named switches. Attribute writes must keep attributes
sorted by resource id (as `StubInjector` already does for the provider). Resource ids for the new attributes (`hasFragileUserData`,
`autoRemoveFromRecents`, `usesCleartextTraffic`, `requestLegacyExternalStorage`, `enabled`, `exported`): **look them up from the framework
`R.attr` table ARSCLib ships rather than hard-coding** (this document deliberately gives no ids).

**`ArchiveWriter` (zip copy) addition:** `dropAbis: Set<String>` computed on the device from `Build.SUPPORTED_ABIS` (engine stays pure JVM:
the app passes the set in `CloneRequest`). Keep `resources.arsc` STORED and 16 KB alignment as today.

**Stub (`clonestub`) additions** — one new class `StubUi implements Application.ActivityLifecycleCallbacks`:
- Config: new keys in `micloner/stub.properties` read by `StubConfig`: `ui.secure`, `ui.keepScreenOn`, `ui.fullscreen`, `ui.cutout`,
  `start.clearCache`, `locale` (BCP-47 or empty), bump `stubVersion`.
- Hook point: in `StubFactory.instantiateApplication`, after `Application app = d != null ? d.instantiateApplication(…) : super…;` and only when
  `!isDataProcess() && !isIsolated()`: `if (cfg.anyUi()) app.registerActivityLifecycleCallbacks(new StubUi(cfg));` then return `app`.
  This is safe before `attach()`: `Application.mActivityLifecycleCallbacks` is a field initialised at construction and
  `registerActivityLifecycleCallbacks` only adds to it [opened AOSP Application.java L58, L300]. The callbacks fire for every activity of that
  process, including Compose activities.
- `start.clearCache` runs inside `instantiateApplication` **before** delegating (same place as `guardStartup`), with the main-process and
  no-sibling-process checks in §2.1 #20.
- `onActivityPreCreated` (29+) / `onActivityCreated` (28): `FLAG_SECURE`; first-activity locale apply. `onActivityResumed`: keep-screen-on,
  fullscreen. Everything wrapped in `try/catch Throwable` → `Log.w("MiClonerStub", …)`; the stub must never crash the app.
- The stub must be injected when any STUB option is on even if the data helper is off: use the 1.3.0 `stubProvider=false` path ("factory +
  profile without the provider"). API 26–27 have no `appComponentFactory` → STUB rows show "Needs Android 9".
- Size: StubUi is plain Java, no androidx; expect < 4 KB of dex.

**Shizuku post-install (`SHZ`)**: run after `SessionInstaller` reports success and again from a "Re-apply" button. Prefer a tiny Shizuku
`UserService` that executes a **whitelist** of commands as shell (`pm grant|revoke <pkg> <perm>`, `cmd appops set <pkg> <OP> <mode>`,
`cmd deviceidle whitelist +|-<pkg>`, `cmd locale set-app-locales <pkg> --locales <tag>`) with `<pkg>` validated against Mi Cloner's own clone
records — never a free-form shell. Store the chosen settings in `CloneRecord` (+ backup v2) so restores and rebuilds re-apply them. Updates keep
the UID, so grants/app-ops survive a data-preserving rebuild [inferred]; re-apply anyway after each install.

**Diagnostics (`PatchReport`)**: add `shareFiltersRemoved`, `processTextRemoved`, `shortcutsMetaRemoved`, `widgetsDisabled`, `tilesDisabled`,
`componentsPrivatized`, `analyticsMetaSet`, `cleartextSkippedReason`, `abisDropped`, `abiBytesSaved`, `stubUi` (flags string), and one summary
line "options: …". Post-install Shizuku results go to the Diagnostics event log.

**JVM tests to add** (sample APK + Mi Cloner's own release APK, like `CloneQualityTest`): each toggle's manifest diff limited to the expected
elements/attributes; typed boolean meta-data; exported exemptions (launcher, BROWSABLE with link keep, permission-protected, locked category);
widget receivers disabled not removed; `dropAbis` removes only listed ABIs and keeps alignment; stub properties written; apksig verifies.

### 2.3 Later (ordered by value ÷ effort)

1. **No start at boot** — `NOW-M`, drop `RECEIVE_BOOT_COMPLETED` (TwinnDroid). Pull into 2.1 first if possible. Default off.
2. **Close when screen turns off** — `STUB`: register `ACTION_SCREEN_OFF` at runtime from `StubUi` (first activity), then `finishAndRemoveTask()`
   on tracked activities + `Process.killProcess`. Off; pairs with lock.
3. **Picture-in-picture on Home** — `M` `supportsPictureInPicture="true"` on chosen activity + `STUB` `setPictureInPictureParams(new
   Builder().setAutoEnterEnabled(true).build())` in `onActivityResumed` (API 31+, documented to auto-enter without calling
   `enterPictureInPictureMode` [src 20]). Needs a per-activity picker and `configChanges` care; test with video apps.
4. **Force dark** — append a style resource `MiClonerForceDark { android:forceDarkAllowed=true; android:isLightTheme=true }` with ArscPatcher (new
   bag entry) and call `activity.getTheme().applyStyle(id, true)` in `onActivityPreCreated`; ViewRootImpl reads both attributes from the activity
   theme when night mode is on [opened AOSP ViewRootImpl `determineForceDarkType`]. Android 16+ also has a system "force invert" path (same method)
   → offer a tip.
5. **Incognito (fresh start each time)** — wipe CE/DE data dirs except `lib`/`code_cache` in `instantiateApplication` under the same guards as
   clear-cache; strong warning; off.
6. **Font size / display size per clone** — `Resources.updateConfiguration` on each activity in `onActivityPreCreated` + `ComponentCallbacks`
   for config changes; experimental.
7. **Disable autofill / incognito keyboard** — decor-view `setImportantForAutofill`; EditText `IME_FLAG_NO_PERSONALIZED_LEARNING` walk.
8. **Ask for unrestricted battery on first launch (no Shizuku)** — add `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, stub fires
   `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` for its own package once.
9. **Per-clone HTTP/SOCKS proxy (Java stacks only)** — stub sets `http.proxyHost/Port`, `https.proxyHost/Port`, `socksProxyHost/Port` in
   `instantiateApplication` (after the platform sets proxy properties in `handleBindApplication` [opened AOSP ActivityThread L7611 vs L7680]);
   re-apply on `Proxy.PROXY_CHANGE_ACTION`. Label honestly: WebView, Cronet/native, UDP and DNS are not covered. A real per-clone IP needs a local
   VpnService routing by UID (big project).
10. **Status/nav bar colour** — stub `setStatusBarColor/NavigationBarColor`; disabled when the clone targets 35+ on Android 15+ (edge-to-edge).
11. **Install clone into the Sandbox** and **Original in a clone profile (Shizuku)** — research/07 C.3.
12. **Remove tracker components** — curated list (Exodus-style signatures) applying `enabled=false` to analytics-only receivers/services; never
    Firebase core/FCM.
13. **TV version, show on lock screen, RTL force, large heap, pageSizeCompat, debuggable, trust user CAs (NSC), version-name suffix,
    keyboard adjust, add launcher icons for other activities, custom-scheme "launch from browser"** — each a small manifest edit; put under an
    "Advanced" sub-page with warnings.
14. **min/target SDK edit** — advanced only; enforce floors: Android 14 refuses target < 23, Android 15+ refuses target < 24 [excerpt src 14];
    warn about Play Protect flags for low targets.

### 2.4 Not possible

- **Needs hooks (LSPosed companion, research/07 v1.4) or a container:** fake location, sensors, camera; IMEI/IMSI/MAC/GSF/ad-ID values beyond
  the planned Build.* + per-key ANDROID_ID; clipboard block without Shizuku; notification filter/prefix/icon/text rewriting; toast control;
  WebView UA; network kill-switches at runtime; storage redirection/separate Downloads; view modding, automation, media controls.
- **Not possible in any repackaged clone:** reliable FCM push, Google sign-in, Play Games, IAP; launch on boot / persistent auto-start (Android
  10+ background-activity limits).

---

## 3. Proposed clone-editor structure

Top: live launcher preview (exists) · preset chips · then collapsible sections. Each row has a status chip from a manifest pre-scan:
*Applied when built* / *Needs Android 9* / *Needs Android 13* / *Needs Shizuku* / *No effect for this app — reason*. "Changed" dot on sections
that differ from defaults. Order and defaults (✓ = on by default):

1. **نام و آیکون — Name & icon** (exists): name · number in name (PLAN, off) · icon editor/presets · colour group · note (new).
2. **قفل — Lock** (exists): Off / Fingerprint / PIN.
3. **صفحهٔ اصلی و منوها — Home screen & menus**
   - پنهان کردن آیکون برنامه — Hide app icon (off)
   - افزودن میان‌بر به صفحهٔ اصلی — Add home-screen shortcut (off)
   - نمایش در منوی «هم‌رسانی» — Show in share menu (✓)
   - نمایش در منوی انتخاب متن — Show in text-selection menu (✓)
   - میان‌برهای برنامه (نگه‌داشتن آیکون) — App shortcuts (✓)
   - ابزارک‌ها — Widgets (✓)
   - کاشی‌های تنظیمات سریع — Quick Settings tiles (✓)
   - پنهان از «اخیر» — Exclude from recents (exists, off)
   - حذف از «اخیر» پس از بستن — Remove from recents when closed (off)
   - پیوندها — Links: keep / strip web links / strip all (PLAN)
4. **حریم خصوصی — Privacy**
   - پیش‌تنظیم حریم خصوصی (شناسهٔ تبلیغاتی، وضعیت تلفن، …) — Privacy preset (PLAN)
   - پنهان کردن برنامه‌های دیگر — Hide other apps (off)
   - خاموش کردن آمارگیری داخلی (Firebase، Facebook) — Turn off built-in analytics (off)
   - جلوگیری از اسکرین‌شات — Prevent screenshots (off) · *Android 9+*
   - اجزای خصوصی (برنامه‌های دیگر به آن دسترسی ندارند) — Private components (off)
   - بدون دسترسی به حافظهٔ مشترک — No shared storage (off)
5. **شبکه — Network**
   - بدون اینترنت — No internet (off)
   - مسدود کردن HTTP رمزنشده — Block unencrypted HTTP (off)
6. **نمایش — Display**
   - جهت صفحه — Screen orientation (exists)
   - چندپنجره‌ای — Multi-window (exists)
   - تمام‌صفحه (+ استفاده از ناحیهٔ بریدگی) — Full screen (+ use notch area) (off) · *Android 9+*
   - روشن ماندن صفحه — Keep screen on (off) · *Android 9+*
   - زبان برنامه — App language (System default) · *Android 13+*
7. **ذخیره‌سازی و داده — Storage & data**
   - ابزار خروجی/ورود داده — Data export helper (exists, ✓)
   - پیشنهاد نگه‌داشتن داده هنگام حذف — Offer to keep data on uninstall (✓)
   - پاک کردن حافظهٔ موقت در هر اجرا — Clear cache on every start (off) · *Android 9+*
   - پشتیبان‌گیری سیستم — System backup (exists; on = original)
8. **پس‌زمینه و باتری — Background & battery**
   - باتری: بدون محدودیت / بهینه / محدود — Battery: Unrestricted / Optimized (✓) / Restricted · *Shizuku*
   - (Later) بدون اجرای خودکار پس از روشن شدن — No start at boot
9. **مجوزها — Permissions**
   - حذف مجوزها — Remove permissions (exists)
   - همان مجوزهای برنامهٔ اصلی — Same permissions as the original (off) · *Shizuku*
   - رد بی‌صدا (بدون بسته شدن برنامه): مخاطبین، تقویم، تماس‌ها، پیامک، دوربین، میکروفون، مکان، کلیپ‌بورد — Deny silently (none) · *Shizuku*
   - (clone sheet) تنظیمات اعلان · دسترسی به همهٔ فایل‌ها · نصب برنامه‌ها · نمایش روی برنامه‌های دیگر — Notification settings · special access
10. **هویت دستگاه — Device identity** (PLAN): real device / brand → model / random · new identity · status chips.
11. **سازگاری (پیشرفته) — Compatibility (advanced)**
    - نوع نام بسته: سازگار / ‎.cloneN‎ — Package name style (PLAN)
    - بازنویسی عمیق رشته‌ها — Deep string rewrite (PLAN)
    - وصلهٔ کتابخانه‌های بومی — Patch native libraries (PLAN, off)
    - کلید امضای جدا برای هر کلون — Separate signing key per clone (PLAN, ✓)
    - حذف کتابخانه‌های پردازنده‌های نامرتبط — Leave out code for other processors (✓)
12. **تعداد کلون — How many** (exists; batch).

Wording rules (match the app): plain verbs, no "API"/"manifest" in labels; put technical detail in the row's info sheet (ⓘ) in both languages;
RTL-safe (Latin tokens like `.cloneN` wrapped in LRM as the existing strings do).

---

## 4. Files

- This file: `research/08-clone-options.md`.
- Checklist updated: `CHECKLIST-overnight-2026-12-06.md` (items appended under "More clone-menu options").
- No other files changed.

## 5. Sources

Opened:
1. App Cloner official home + full premium option list (4.0.15) — https://appcloner.app/
2. TwinnDroid README (hardened clones, sandbox, spaces, special access) — https://github.com/starlightjulie/TwinnDroid
3. SavedByLight AppCloner README — https://github.com/SavedByLight/AppCloner
4. JingMatrix LSPatch README (manager/integrated mode) — https://github.com/JingMatrix/LSPatch
23. Android `<application>` element reference (hasFragileUserData, usesCleartextTraffic + NSC note, largeHeap, supportsRtl, pageSizeCompat,
    localeConfig, networkSecurityConfig) — https://developer.android.com/guide/topics/manifest/application-element
24. AOSP sources (downloaded, grepped): `core/java/android/app/Application.java` (callbacks list field, `registerActivityLifecycleCallbacks`),
    `core/java/android/view/ViewRootImpl.java` (`determineForceDarkType`: `isLightTheme` && `forceDarkAllowed`, force invert),
    `core/java/android/app/ActivityThread.java` (`handleBindApplication`: proxy set before `makeApplicationInner`) —
    https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/
- research/02 and research/07 sources (App Cloner overview/4.0 notes, Shelter, VirtualApp, BlackBox, AOSP SettingsProvider, …).

Search excerpts only (weaker):
5. MT Manager manual, APK 共存 (new scheme manifest+arsc / old scheme global replace) — https://www.kancloud.cn/jouyo/mtdoc/959667 ,
   https://www.bookstack.cn/read/mt-manual/939622ad9877bdce.md ; MT changelog (custom package name made free) — https://mt2.cn/releases
6. MT 共存 UI description ("two switches + package name field", auto-sign) — https://bbs.tatans.cn/topic/107647
7. NP Manager releases (3.2.8 random package name, 3.2.9 inject FileProvider) — https://github.com/githubXiaowangzi/NP-Manager/releases
8. apk-editor-studio discussion #39 (via research/07) — https://github.com/kefir500/apk-editor-studio/discussions/39
9. Parallel Space Play listing (incognito installation, secure lock, 24 languages) — https://play.google.com/store/apps/details?id=com.lbe.parallel.intl
10. Super Clone Play listing (label/icon, Privacy Locker, one-tap switch) — https://play.google.com/store/apps/details?id=com.polestar.super.clone
11. 2Accounts Play listing (Secret Zone, security lock) — https://play.google.com/store/apps/details?id=com.excelliance.multiaccount
12. DO Multiple Accounts Play listing (notification management, Privacy Locker, Lite mode) — https://play.google.com/store/apps/details?id=do.multiple.cloner
13. Water Clone / DO summary (Techworm) — https://www.techworm.net/2022/03/best-android-app-cloners.html ; Beebom (PS task manager, DND) —
    https://beebom.com/how-use-install-multiple-whatsapp-facebook-snapchat-accounts-android/
14. Minimum installable targetSdk (Android 14: 23; Android 15+: 24) — https://developer.android.com/about/versions/15/behavior-changes-all ,
    https://bayton.org/android/android-minimum-targetsdk-matrix/
15. Background restriction via App Ops (`RUN_ANY_IN_BACKGROUND`) — https://developer.android.com/topic/performance/power/test-power ,
    https://developer.android.com/topic/performance/background-optimization
16. App Ops `READ_CLIPBOARD ignore` and other ops via shell — http://xda-developers.com/stop-apps-reading-android-clipboard ,
    https://github.com/Kurumilog/DeYandex/blob/main/docs/yandex-browser.md
17. App Ops modes overview — https://blog.skyfalls.xyz/en/p/android-clipboard.html
18. `cmd locale set-app-locales` (Android 13+) — https://android.stackexchange.com/questions/249780/ ,
    AOSP `LocaleManagerShellCommand.java` (excerpt) — https://android.googlesource.com/platform/frameworks/base/+/12f5992e4df6/services/core/java/com/android/server/locales/LocaleManagerShellCommand.java
19. `LocaleManager.setApplicationLocales(LocaleList)` "Sets the UI locales for the calling app" (API 33) — https://developer.android.com/reference/android/app/LocaleManager
20. PiP `setAutoEnterEnabled` (API 31) — https://developer.android.com/reference/android/app/PictureInPictureParams.Builder ,
    https://developer.android.com/develop/ui/views/picture-in-picture
21. Xiaomi HyperOS "获取应用列表" permission `com.android.permission.GET_INSTALLED_APPS` — https://dev.mi.com/xiaomihyperos/documentation/detail?pId=1619
22. `<receiver android:exported>` ("only messages … sent by the system, components of the same application …") —
    https://developer.android.com/guide/topics/manifest/receiver-element ; broadcasts from privileged non-system-UID apps note —
    https://developer.android.com/develop/background-work/background-tasks/broadcasts
25. Firebase Analytics data-collection meta-data — https://firebase.google.com/docs/analytics/android/configure-data-collection ;
    `google_analytics_ssaid_collection_enabled` seen in https://github.com/invertase/react-native-firebase/issues/8699
26. Crashlytics `firebase_crashlytics_collection_enabled` — https://firebase.google.com/docs/reference/kotlin/com/google/firebase/crashlytics/FirebaseCrashlytics ;
    26b. Performance `firebase_performance_collection_deactivated` — https://firebase.google.com/docs/perf-mon/disable-sdk?platform=android
27. Facebook SDK `AutoLogAppEventsEnabled` / `AdvertiserIDCollectionEnabled` (read with `metaData.getBoolean`) —
    https://developers.facebook.com/docs/app-events/getting-started-app-events-android ,
    https://github.com/facebook/facebook-android-sdk/blob/sdk-version-4.39.0/facebook-core/src/main/java/com/facebook/FacebookSdk.java

## 6. Gaps / not verified

- No on-device test of anything here. Highest-risk to verify first on HyperOS: stub `FLAG_SECURE`/fullscreen on Compose and View apps;
  `LocaleManager` self-call from a clone; App Ops `ignore` persistence after permission changes; `cmd deviceidle whitelist` from Shizuku shell.
- Manifest attribute resource ids are to be taken from ARSCLib's framework table, not from this document.
- The "Remove Quick Settings tiles" item is my extension of App Cloner's "Remove widgets" idea; no competitor documents it.
- Virtual-space apps' option menus (PS/DS/SC/DO/2A/WC) are known only from store listings and reviews; none publishes a per-option list.
- App Cloner's own implementation of each option is not documented; the "How" column gives how *we* would do it.
