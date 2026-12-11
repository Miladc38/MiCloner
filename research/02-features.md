# 02 — Android App-Cloner Feature Research

_Compiled 2026-12-05. Sources are listed at the bottom; every source marked [opened] was fetched and read. Sources marked [search excerpt] were seen only as search snippets, and claims that rest on them are weaker._

---

## 0. TL;DR

- **Three architectures exist, and the one you pick decides which features are possible:**
  1. **Repackaging (R)**: rewrite the APK with a new package name and re-sign it, optionally injecting a hook runtime. This produces a real, standalone installed app. Used by App Cloner (AppListo), TwinnDroid (open source), SavedByLight AppCloner, MT Manager, and LSPatch/Xpatch (hooks only, no rename).
  2. **Virtualization (V)**: a host app runs guest APKs inside its own process space by proxying Binder/system services and redirecting file I/O. Used by Parallel Space, Dual Space, 2Accounts / Multiple Accounts / Multi App / Parallel App (Excelliance), Super Clone, Do Multiple Accounts, Water Clone, Multi Parallel, VirtualApp, BlackBox / NewBlackbox, and VirtualXposed.
  3. **OS profiles (P)**: an Android work profile (DevicePolicyManager) or a clone/secondary user (`pm create-user`, which needs Shizuku or root). Used by Island, Insular, Shelter, TwinnDroid Sandbox/Spaces, CubClone, and OEM "Dual Apps / App Twin / Secure Folder".
- **App Cloner is the feature superset.** It has 300+ premium options in about 17 groups (listed in full in §1). Most competitors offer only 5–10 features: clone, label/icon, lock, hide/incognito, notification control, and sometimes location or a theme.
- **What users praise most:** clones that are real standalone apps, deep per-clone customization and privacy spoofing (App Cloner), and free, ad-free, OS-level isolation with freezing (Island/Shelter).
- **What users complain about most:** ads and battery drain in virtual-space apps (Parallel Space), broken notifications, Google sign-in/push/IAP failing in repackaged clones, Play Protect "Unsafe app blocked" warnings, App Cloner's layered paywalls and forced updates, and the one-work-profile limit plus file-transfer friction in Island/Shelter.
- **Recommendation:** use a **hybrid engine**. Repackaging is the main path (real apps, per-clone options). A work-profile or clone-user "Sandbox" is the fallback for apps that refuse modification. Virtualization stays an optional v2 "Lab". Details are in §3.

---

## Legend: feasibility tags

| Tag | Meaning |
|---|---|
| **Easy** | Manifest/resource edit at build time (no code runs inside the clone), or a plain host-app UI feature. |
| **Medium** | Needs an injected **Java-level hook/runtime** inside the clone (R: inject dex + a hook engine such as LSPlant/Pine/SandHook; V: proxy the system service in the host). Doable without root. |
| **Hard** | Needs **native/syscall-level** hooks (inline hooks, seccomp-bpf, `/proc` and build.prop faking, anti-detection) or large maintenance across Android versions. |
| **Root** | Not reasonably achievable without root/Shizuku/ADB privileges. |

Columns: **R** = repackaging, **V** = virtualization, **P** = work profile / clone profile. "—" means not applicable or not possible in that architecture.

Key architectural facts behind the tags:
- In **R**, the new package name gives the clone its own `/data/data` directory, so storage is isolated for free. Anything that depends on the **original signing certificate** breaks: Google Sign-In, Play Services/FCM push, Play Games, Drive backup, IAP, Play Integrity/key attestation, and reCAPTCHA. App Cloner documents this ([appcloner.app]) and TwinnDroid says the same ([TwinnDroid]).
- In **V**, one host APK holds every clone, so everything shares the host's UID and permissions. GMS has to be virtualized as well, and the host process stays alive. Users blame that for battery drain and missed notifications ([Parallel Play reviews], [Parallel FAQ]).
- In **P**, apps run **unmodified**, so anti-tamper apps and Google login work. The limits: Android allows **one work profile**, a clone user has OEM-dependent limits, there are no spoofing options at all, and SMS/OTP is only received in the personal profile ([TwinnDroid], [Island], [Insular FAQ]).

---

## 1. Master list of customizable options

Most option names come from App Cloner's official option list ([appcloner.app]) and its package summary ([AC packages]). Competitor equivalents are noted in the "Seen in" column. Abbreviations: AC = App Cloner, PS = Parallel Space, DS = Dual Space, SC = Super Clone, DO = Do Multiple Accounts, 2A/MA = 2Accounts / Multiple Accounts (Excelliance), WC = Water Clone, IS = Island/Insular, SH = Shelter, TD = TwinnDroid, BB = BlackBox family.

### 1.1 Cloning engine and clone management

| Option | What it does | R | V | P | Seen in |
|---|---|---|---|---|---|
| Clone installed app | Duplicate an app already on the device | Easy | Easy | Easy | all |
| Clone from APK / split APKs (.apks/.xapk/.apkm) | Clone without installing the original; also lets you clone an older version | Easy (split handling: Medium) | Easy | Easy | AC, TD, BB |
| Add APK from Play Store / APKMirror / APKPure / URL | Fetch the source APK inside the app | Medium (Play bundle download is fragile) | same | same | AC (4.0) |
| Clone number / multiple clones | Number of copies per app (AC: unique number per clone; reusing a number updates that clone) | Easy (new package suffix) | Easy (virtual user IDs) | Hard (one work profile; clone users capped by OEM) | AC, SC ("99"), DO/DS Pro ("unlimited"), PS (2 free) |
| Batch cloning | Make N clones at once with auto names/placeholders | Easy | Easy | — | AC |
| Cloning mode: Default / Manifest-only / Skip native libs / Single process | Compatibility modes when a clone crashes | Medium | n/a | — | AC |
| Compatibility workarounds | Process-name, package-name-check, APK-check, clone-check, User-Agent workarounds; "Return original package name"; "Disable signature verification"; "Disable license validation" | Hard (hooks PackageManager/getPackageName/signatures) | Medium (host already fakes package info) | not needed | AC |
| Custom package name / custom certificate | Choose the clone's package ID / signing key | Easy | — | — | AC (Red/Magenta tier), TD ("own signing key") |
| Architectures (32/64-bit choice) | Force an ABI | Easy | Medium (32-bit plugin APK) | — | AC, BB, PS ("64-bit support" extension) |
| Update clone / Update all / Pending updates | Rebuild a clone from the new original version and install over it, keeping data | Easy | Automatic (clone follows original; DS FAQ) | Automatic | AC, TD (auto-update via Shizuku), DS |
| Safe update / revert to previous version | Keep the previous working APK so a bad update can be rolled back | Easy | — | — | AC (add-on) |
| No auto-update (version pinning) | Clone stays on its version while the original updates | Easy (inherent) | Hard (V follows original) | — | AC (selling point) |
| Runtime settings ("Send settings") | Change certain options on an installed clone without recloning | Medium (clone reads config from host via provider/broadcast) | Easy | — | AC (add-on) |
| Save/backup clone settings and presets, merge settings, default settings | Reusable configs ("privacy presets") | Easy | Easy | Easy | AC |
| AI clone settings | Describe the clone in plain language and the settings are generated | Medium (LLM call) | same | — | AC 4.0 (Ultra) |
| Export / import app data | Encrypted backup of a clone's internal data and login tokens, movable between devices | Medium (needs a runtime inside the clone, or `run-as`) | Easy (host owns the data) | Hard | AC (add-on), TD (backs up clone list + signing key, not data) |
| Backup host (clone list, signing key) | Keep the ability to update clones after reinstalling the host | Easy | Easy | Easy | TD (critical in R: lose the key and you can't update clones) |
| Install methods | PackageInstaller prompt, Shizuku/wireless-ADB silent install, root | Easy / Medium | n/a | Medium | AC, TD |
| Tamper pre-scan and "Why won't it start?" | Detect Promon/anti-tamper SDKs before building; read logcat after a failed launch | Medium | Medium | — | TD |
| Report app issue | Report a failing clone, with device info pre-filled | Easy | Easy | Easy | AC, TD |
| Export app details (CSV) | List clones with package names and clone numbers | Easy | Easy | Easy | AC 4.0 |

### 1.2 Name and launcher icon

| Option | What it does | R | V | P | Seen in |
|---|---|---|---|---|---|
| Rename (label) | Custom app name, optionally per launcher activity | Easy | Easy (shortcut label) | — (OS badge only) | AC, SC, DO, Multi Parallel, TD, Samsung Clone App |
| Change icon color | Hue, saturation, lightness, contrast; "automatic hue" gives each clone number its own color | Easy (generate new drawable) | Easy (shortcut bitmap) | — | AC, TD |
| Rotate / flip icon | Mirror or rotate the icon to tell copies apart | Easy | Easy | — | AC (classic free option, per [Cool3c], [Phandroid], [ilovefreesoftware]), TD |
| Add badge | Number or text badge; image badges in higher tiers | Easy | Easy | OS briefcase badge | AC, TD, Samsung Clone App, Dual Space Lite (number badges) |
| Replace icon (gallery / icon pack / AI-generated / themed monochrome icon) | Any custom image; pick from an installed icon pack; AI "Generate app icon"; Android 13 themed icon | Easy (AI: Medium) | Easy | — | AC (icon packs since 1.4.13; AI icons in 3.0) |
| Gold/neon icon styles, icon transparency | Decorative presets | Easy | Easy | — | SC (premium) [search excerpt] |
| Remove launcher icon / add extra launcher icons | Hide the clone from the drawer (open it via shortcut, dialer code, etc.), or expose extra activities as icons | Easy (manifest intent-filters) | Easy | Medium (Island "hide") | AC, IS |
| Remove / add launcher shortcuts | Edit static shortcuts | Easy | — | — | AC |
| Desktop shortcut for a clone | Pin a home-screen shortcut | Easy | Easy (primary launch method) | Easy | SC, DS, IS, TD |
| Disguise: Fake Calculator / decoy icon | Clone looks like a calculator and opens after a code | Medium | Medium | — | AC |
| Clone description | Notes stored per clone | Easy | Easy | Easy | AC |

### 1.3 Identity and anti-tracking (spoofing)

Every row needs hooks. In **R**, a runtime is injected into each clone. In **V**, the host's service proxies do the work. **P cannot spoof anything** (Island: "Device-bound data (SMS, IMEI and etc) is still accessible" [Island]).

| Option | What it does | R | V | P |
|---|---|---|---|---|
| Change Android ID (SSAID) | Per-clone `Settings.Secure.ANDROID_ID` (already differs per signing key on 8.0+) | Medium | Medium | — |
| Change GSF ID, Advertising ID (Google/Amazon/Huawei), App Set ID, OAID, Facebook attribution ID | Randomize ad and tracking identifiers | Medium | Medium | — |
| Change IMEI/IMSI/serial; hide SIM and operator info | TelephonyManager spoofing (IMSI follows locale MCC/MNC in AC 4.0) | Medium | Medium | — |
| Change Wi-Fi / Bluetooth / Ethernet MAC; hide Wi-Fi info (SSID/BSSID); randomize AP MAC; fake Wi-Fi networks | Network-identity spoofing (AC uses a real OUI vendor database) | Medium | Medium | — |
| Build props / device profiles | Spoof `Build.*` and `ro.*` system properties (model, fingerprint, board, security patch). AC 4.0 ships 10,000+ real device profiles and covers 250 property identifiers | Medium (Java `Build` fields) / Hard (native `__system_property_get`) | same | — |
| Hide CPU/GPU info; randomize battery level/temperature/serial; randomize memory/storage totals; randomize sensors to match profile; randomize boot ID, uptime, user creation time; randomize MediaStore version; randomize input method; randomize DRM (Widevine) IDs; randomize file timestamps and install paths | Defeat device fingerprinting | Medium–Hard | Medium–Hard | — |
| Change install/update time (for all installed apps too) | Fake PackageInfo timestamps | Medium | Medium | — |
| Change WebView / system User-Agent | Custom UA strings | Medium | Medium | — |
| New identity / Reset identity / identity seed & index / scan identity values (QR) | One tap regenerates every ID and clears data (AC 4.0 also removes the clone's Android accounts) | Medium | Medium | — |
| Hide Meta Install Referrer; disable AppsFlyer tracking; disable Firebase Crashlytics; installer source spoof; custom referrer | Block SDK telemetry and attribution | Medium | Medium | — |
| Hide root / developer mode / emulator / Knox warranty bit / mock-location flag | Make the clone think the environment is clean | Hard | Hard | — |
| Hide other apps / hide system apps / hide all installed apps / hide App Cloner / hide cloned apps | Filter `getInstalledPackages` and package-visibility queries | Medium (R: removing `QUERY_ALL_PACKAGES` is Easy, as TD does) | Medium | P isolates naturally |

### 1.4 Privacy and security

| Option | What it does | R | V | P | Seen in |
|---|---|---|---|---|---|
| Password / PIN / pattern lock | Lock screen shown when the clone launches | Medium (injected activity) | Easy (host gate) | — | AC, PS, DS, SC ("Privacy Locker"), DO, 2A/MA (VIP), WC, Parallel App |
| OTP-protect app | TOTP code required to open | Medium | Easy | — | AC (Yellow) |
| Fingerprint / biometric unlock | BiometricPrompt instead of a password | Medium | Easy | — | Competitor "secure lock" (implementation not documented); AC has fingerprint gestures as actions, but biometric unlock is **not confirmed** in AC docs; AC's "Disable biometric authentication" is the opposite feature |
| Lock host app vs. specific clones | Global lock or per-clone lock | — | Easy | — | Multi Parallel |
| Stealth mode / incognito installation / secret zone | Hide clones from launcher and recents | Medium | Easy | Medium (freeze/hide) | AC, PS ("Incognito Installation"), DS, 2A/MA ("Secret Zone") |
| Incognito mode | Wipe the clone's data on exit | Medium | Easy | Medium (reset app data) | AC, TD sandbox |
| Panic mode; exit on screen off; "sneeze to exit"; exit timer | Quick-kill triggers | Medium | Medium | — | AC |
| Prevent screenshots (set FLAG_SECURE) / allow screenshots (strip FLAG_SECURE) / prevent screenshot & screen-recording detection | Force or remove secure-window flags | Medium | Medium | — | AC (allowing screenshots is in a paid extension) |
| Exclude from recents / auto-remove from recents | Hide from the task switcher | Easy (`excludeFromRecents`) | Easy | — | AC, Dual App Lite |
| Remove permissions / disable permission prompts / auto-grant permissions | Strip `<uses-permission>` or deny at runtime | Easy (manifest) | Medium | Medium (DPM policy) | AC, TD, TD sandbox "Block permissions" |
| Disable access to contacts, calendar, call log & SMS, accounts, sensors, photos & media, clipboard, fonts | Fine-grained denials (return empty data rather than crashing) | Medium | Medium | Easy for contacts/media (profile isolation) | AC, IS ("isolate from call logs, contacts, photos even if granted"), SH (block contact search) |
| Disable clipboard; clipboard timeout; set clipboard on start | Clipboard controls | Medium | Medium | Easy (cross-profile copy/paste policy) | AC, TD |
| Incognito keyboard / in-app floating keyboard / keystroke dynamics anonymization / disable autofill & Smart Lock | Input privacy | Medium–Hard | Medium–Hard | — | AC |
| Disable device admin / accessibility services detection; prevent accessibility discovery | Hide the system environment | Medium | Medium | — | AC |
| Disable / flush Logcat logging | Stop the clone leaking logs | Medium | Medium | — | AC |
| Prohibit USB / ADB access to the space | Hardening | — | — | Easy (DPM) | Insular, IS |
| Hardened clone flags (no backups, private components, no boot start, no internet, no ad ID) | Manifest-enforced walls | Easy | — | — | TD |

### 1.5 Storage and data

| Option | What it does | R | V | P | Seen in |
|---|---|---|---|---|---|
| Separate data per clone | Core isolation | Easy (inherent) | Medium (I/O redirect) | Easy | all |
| Redirect external storage | Clone's `/sdcard` writes go to a private folder | Medium (hook File/MediaStore) | Medium | Easy (per-profile storage) | AC |
| Block / redirect file access by rules | Path-based block or redirect, including native | Hard | Medium (built into V) | — | AC 4.0 |
| Bundle app data / original app / files into the APK | Ship a pre-configured clone | Easy | — | — | AC |
| Delete files on exit, clear cache; secure delete | Hygiene | Medium | Medium | — | AC |
| Install to SD; allow backup; keep data on uninstall | Manifest flags | Easy | — | — | AC |
| Data directory FTP server / accessible data directory / documents provider | Browse the clone's private files | Medium | Easy | — | AC |
| File shuttle / send files in and out of the space | Move files across the boundary | — | Easy | Medium | SH, TD |

### 1.6 Display and UI

| Option | What it does | R | V | P |
|---|---|---|---|---|
| Display size (DPI / screen density) | Per-app density override | Medium (override `Configuration`/`DisplayMetrics`) | Medium | — |
| Font scale; change default font | Per-app text size and typeface | Medium | Medium | — |
| Rotation lock / orientation (portrait, landscape, sensor) | Force orientation | Easy (`screenOrientation` in manifest) / Medium at runtime | Medium | — |
| Immersive mode / fullscreen; hide notch; larger aspect ratios | Hide system bars; layout in cutout; `maxAspectRatio` | Easy–Medium | Medium | — |
| Status bar, navigation bar, toolbar color; light status bar | Recolor system bars | Medium | Medium | — |
| Invert colors / force dark mode (scheduled); allow dark mode; color filter; color mode | Dark mode for apps without one (`forceDarkAllowed` is Easy; inversion filter is Medium) | Easy–Medium | Medium | — |
| Language / locale per app; RTL support | Per-clone language (Android 13 per-app locales make this Easy) | Easy–Medium | Medium | — |
| Flip screen / HUD mode | Mirror the UI (car HUD use) | Medium | Medium | — |
| Floating app / free-form window / multi-window / picture-in-picture support | Window modes (`resizeableActivity`, PiP flags in manifest) | Easy–Medium | Medium | — |
| Keep screen on; prevent brightness change; palm rejection; screen saver | Window flags | Medium | Medium | — |
| Splash screen (image/GIF/video); welcome message; add snow | Cosmetic | Medium | Medium | — |
| Replace text on screen; modify / hide / enable views; layout inspector; zoomable/blurred images; hide menu items | View-hierarchy modding at runtime | Hard | Hard | — |
| Skip / dismissable dialogs; disable in-app reviews; popup blocker | UX annoyance removal | Medium | Medium | — |
| Host-app theming (themes for the cloner itself and clone spaces) | Look of the cloner | Easy | Easy | Easy | 

(Themes appear in PS's "theme store" [search excerpt] and in TD's 12 presets and animated backgrounds.)

### 1.7 Notifications and toasts

| Option | What it does | R | V | P |
|---|---|---|---|---|
| Enable/disable notifications | Per-clone on/off | Easy (OS settings per package) | Medium | Easy |
| Notification filter (keyword block/mute), quiet time, snooze, timeout, auto-hide, clear on exit | Rules | Medium | Medium | — |
| Custom sound, vibration, LED/color, priority, heads-up, visibility (lock screen) | Per-clone channel overrides | Medium | Medium | — |
| Replace/remove notification icon; replace text; prefix clone name; simple/long-text; single group/category; remove actions/people | Distinguish which clone notified | Medium | Medium (V must re-post as host) | OS badge only |
| Hide notification content ("mock notification") / show count only | Privacy | Medium | Medium | — |
| Forward notifications to Telegram | Remote delivery | Medium | Medium | — |
| Toast → notification; toast filter, position, duration, opacity | Toast control | Medium | Medium | — |
| **Reliable push (FCM)** | Messages arrive while the clone is in the background | **Hard/often impossible** (FCM is bound to the original signature) | Medium (host keep-alive + virtual GMS; frequent complaints) | **Easy** (real app, real GMS) |

(Competitor coverage: SC and DO have "manage notifications of each clone"; Dual App Lite can "hide notifications / show count"; AC has the full list above, plus Telegram forwarding in 4.0.14.)

### 1.8 Location and time mocking

| Option | What it does | R | V | P |
|---|---|---|---|---|
| Spoof location (fixed, favorite list, random, IP-based, city database); hide mock location | Per-clone GPS without enabling system mock location | Medium | Medium | — |
| GPS joystick; spoof GPS track (route, speed, bearing, positional noise) | Movement simulation | Medium | Medium | — |
| Fake time zone (IP-based); fake date/time; freeze time | Time spoofing | Medium | Medium | — |
| Fake environment sensors; fake camera (images from gallery, EXIF fix); fake brightness/volume; fake headphones | Sensor and media spoofing | Medium–Hard | Medium–Hard | Image-chooser-as-camera (IS/SH via SAF) |

(BB/NewBlackbox list "Fake Location" and "Device Spoofing" [NewBlackbox]. VirtualApp's commercial version adds location and device-model ("改机") code [VirtualApp].)

### 1.9 Networking

| Option | What it does | R | V | P |
|---|---|---|---|---|
| Disable all networking / mobile data / background networking / networking while screen off / networking without VPN | Network kill-switches | Medium (R: removing the `INTERNET` permission is Easy, as TD's "No internet" does) | Medium | Medium (per-profile VPN) |
| Per-clone SOCKS/HTTP/WebView proxy, proxy lists, UDP/IPv6 test | Different IP per clone | Hard (per-app VpnService routing by UID, like AC VPN, or socket hooks) | Medium | Medium (Island: "different VPN on both sides") |
| Hide VPN / proxy connection; WebRTC leak guard; DNS-over-HTTPS; hosts blocker; host mapper | Leak protection and ad blocking | Medium–Hard | Medium | — |
| Mock Wi-Fi/mobile/Ethernet connection; hide hotspot; roaming; trust all certificates; disable cleartext | Connectivity spoofing | Medium | Medium | — |

### 1.10 Navigation, launching and automation (power-user)

| Option | What it does | R | V | P |
|---|---|---|---|---|
| Floating Back button, press-Back-again-to-exit, confirm exit, minimize on Back, swipe back | Navigation tweaks | Medium | Medium | — |
| Kiosk mode; volume/fingerprint/shake key actions; key mapper | Input remapping | Medium | Medium | — |
| Auto-start, persistent app, no background services, disable wake locks, force-close on exit, ignore battery optimizations | Background control (AC "No kill") | Easy–Medium | Medium | Easy (**Freeze**/auto-freeze in IS/SH/TD) |
| Freeze / unfreeze / auto-freeze on screen lock | Stop the app from running at all until it is opened | — | Medium (stop virtual process) | Easy (DPM `setPackagesSuspended`/hide) |
| Quick-settings tile, lock-screen launch, secret dialer code, launch from browser/NFC/USB | Alternative launch paths | Easy–Medium | Medium | — |
| Open links with / default browser / file & URL associations / disable app defaults | Link handling, so the clone doesn't hijack links | Easy (strip intent-filters) | Medium | — |
| Clone switcher; "Bring app to front" notification; quick switch between recent clones | Switching UX | Medium | Easy | — |
| Auto-press buttons, auto-scroller, Tasker tasks, broadcasts on start/exit, shell hooks, API, Remote Control, device farm | Automation | Hard | Hard | — |

(Quick switch appears in SC and PS. Multi-account automation, Remote Control, and Device Farm are AC Ultra-tier extensions [AC packages].)

### 1.11 Media, WebView, games, developer

- **Media:** mute on start / in foreground, set volume, volume lock, disable sound effects and haptics, force front/back camera, disable cameras, mute mic. Medium (R/V).
- **WebView:** safe browsing, metrics opt-out, disable Custom Tabs, URL monitor/override, text zoom, custom JS injection, view source, WebView proxy. Medium–Hard.
- **Game/TV/Wear:** OBB/expansion files, Play Asset Delivery, FPS monitor, enable TV version, DeX, joystick pointer, make watch app. Medium.
- **Manifest/resources:** version name/code, min/target SDK, manifest editor, XML resource editor, app translator, hex patcher. Easy–Medium (R only).
- **Developer:** make debuggable, show touches, logcat viewer, memory info, Frida script, custom code, DEX dumper. Medium–Hard (R only). These are dual-use reverse-engineering tools, so treat them with caution.

### 1.12 Host-app and product features (not per-clone)

- App lists: installed apps, APKs, clones, cloned APKs, search, multi-select bulk actions, "show system apps" (AC).
- Pinned/starred options, option descriptions, preview of locked options (AC 3.0).
- Account, devices and licensing; login locations (AC). This is a source of user friction.
- Two-pane tablet/foldable layout (AC 4.0); 23 languages with RTL (TD); 24 languages (PS).
- In-app updater with signature verification (TD); "Official build" badge (TD).
- APK extractor: export `.apk`/`.apks`/`.xapk`/`.apkm` or one merged APK (TD).
- Built-in support assistant (AC).

---

## 2. What users rate highly and what they complain about

### 2.1 Praised

| Feature / trait | Evidence |
|---|---|
| **Real standalone clones**, no host process, survive uninstalling the cloner, can pin an old version | AC's own positioning ("only multi-account app that creates true, installable clones"; "clones don't auto-update") [appcloner.app]. Reddit: "No delays, and works exactly like original app" [r/androidapps u34gh1 search excerpt]. Unstore: "output is a standalone app that survives the cloner being uninstalled" [Unstore]. |
| **Depth of customization and privacy spoofing** | r/PrivacyGuides: "it gets expensive, but it's the best in the business"; wanted for "false information such as IMSI, Android ID, hide SIM info" [r/PrivacyGuides excerpt]. r/androidapps: "It's so capable, I'm not even using 5% of its features" [r/androidapps 11ga6n6]. |
| **Icon/label customization to tell clones apart** | A headline feature of SC, DO, Multi Parallel, Samsung Clone App, TD. Reviewers list "customize app icon and name" as a top feature [ipeeworld, rumman excerpts]. |
| **Free, ad-free, open-source isolation (Island/Shelter/Insular)** | Recommended repeatedly on Reddit ("used Island for years, it's free" [r/AndroidQuestions 186k1fg]). Insular is liked for Shizuku-fast cloning [r/fossdroid 11gu1xv]. |
| **Freezing** apps so they can't run in the background | Core to IS, SH, Insular ("Freeze app, to completely block its background behaviors") [Island Play, Shelter README]. |
| **More than two accounts** | DO/SC/DS Pro/Multi Parallel all advertise "unlimited"/"99" clones. PS FAQ admits it doesn't support a third online account [PS FAQ], which pushes users elsewhere. |
| **Lite mode / low resource use** | DO "Lite Mode to reach best memory and battery usage"; Dual Space Lite markets "lightest installation package" [Play listings]. |

### 2.2 Complained about

| Complaint | Where / evidence | Design takeaway |
|---|---|---|
| **Ads**: "wait through 2 video ads" before reaching messages | Parallel Space Play review (Jul 2025) [Parallel Play en_CA]; r/AndroidQuestions: "they massively suck and have tons of ads… eat more RAM" [r/AndroidQuestions f3v48b excerpt]; AirDroid on Super Clone: "frequent ads drive me crazy" | No interstitial ads at clone launch, ever. |
| **Notifications don't arrive** | PS review: "you can't get notifs from messages. It ruins the entire purpose"; DS Pro asks users to whitelist the app in boost apps; nek4d on Reddit asks whether Island/Shelter give real-time notifications | Make notification reliability the #1 quality metric. Route messaging apps to Sandbox/Space mode (real GMS push) when repackaged push is unreliable. Show a per-clone "push health" indicator. |
| **Battery drain**: "38% in background a day" | PS review; PS FAQ blames GMS first-run; Beebom: "drains the battery in the background even with the screen off" | Prefer R/P over V. Add freeze/auto-freeze and "no background services". |
| **Google login / Play Services / IAP / push broken in repackaged clones** | AC Incompatibilities (official) [appcloner.app]; TD "Which apps work?" [TwinnDroid] | Detect and warn before building; offer the Sandbox fallback. |
| **Anti-tamper / banking apps crash** | AC and TD docs; Reddit "YouTube Vanced… keeps closing" | Pre-build tamper scan plus a "run unmodified in Sandbox" button (TD pattern). |
| **Play Protect "Unsafe app blocked"** warnings | AC docs (false positives, targeting older SDK, custom cert) | Target a current SDK, sign with v2/v3, give a clear explainer screen. |
| **Paywall layering and subscription switch** in App Cloner | r/androidapps 11ga6n6: tiers don't include each other, a one-time premium became yearly, "app won't launch until you upgrade"; another user: "my cloned apps stopped working because he switched it to a yearly subscription". AC's own docs confirm that tiers are separate, the Ultra edition ($1,000–3,000/yr) exists, and device/login-location limits apply [AC packages, AC overview] | Simple, transparent pricing (or FOSS). Clones must never stop working because a licence lapses or the host is out of date. |
| **APK size** (often double the source) | Unstore on App Cloner | Strip unused hook payloads; inject only the modules a clone actually uses (AC 4.0.14 also reduced size). |
| **Work-profile limits**: only one profile, conflicts with employer MDM, no shared storage, file transfer pain, OTP SMS not visible | Reddit (Workspace One conflict; "no access to phone storage"; File Shuttle not working); TD notes | Offer file shuttle, clear limits UI, and Spaces (clone users via Shizuku) for more instances. |
| **Clone deleted when the original is uninstalled** (virtual-space apps) | DS FAQ | R clones are independent; advertise that. |
| **Trust and data collection** | Unstore: PS "SDK has been criticised for collecting device data"; Reddit "non-sketchy" requests; BlackBox repo was taken down over a misuse "event" [BlackBox] | No third-party analytics/ad SDKs; open source or audited; local-only processing. |
| **Maintenance / abandonment** | Shelter is in "maintenance mode"; Island had no update for about a year (ComputerBase, Dec 2026); VirtualApp's open-source code stopped in 2017 and the commercial licence is restrictive | Budget for annual Android-version adaptation. Don't fork VirtualApp's open-source code for commercial use (licence/legal warning in its README). |

---

## 3. Recommended feature set

### 3.1 Architecture decision

**Primary: repackaging.** The clone becomes a real app, has its own data, survives the host, and gets per-clone build-time options. This is what both App Cloner, the market leader in depth, and TwinnDroid, the modern FOSS reference with ARSCLib + apksig, do.

**Fallback: OS profiles.** A work-profile "Sandbox", plus "Spaces" via Shizuku clone users, runs apps unmodified, which fixes anti-tamper apps, Google login and push.

**v2 optional: an injected hook runtime** (LSPlant-class) for spoofing and runtime options. Virtualization is not recommended as a core engine: it brings battery and notification complaints, needs Android-version upkeep, and carries VirtualApp licensing risk.

### 3.2 MVP (v1)

Mostly Easy items, plus the few Medium ones that drive satisfaction.

1. **Clone engine (R):** clone from installed app or APK/split bundle (.apk/.apks/.xapk/.apkm). Rewrite package name, providers, permissions and taskAffinity; re-sign v2/v3; 16 KB page alignment.
2. **Multiple clones per app** (clone number), with batch create (N copies).
3. **Name and icon:** rename, hue/saturation/brightness, auto-hue per clone number, rotate/flip, number/text badge, custom image, icon-pack picker, live preview.
4. **Launcher:** hide launcher icon, create home-screen shortcut.
5. **Permissions:** remove any permission at build time; quick toggles for INTERNET, location, contacts, camera, mic, and `QUERY_ALL_PACKAGES`.
6. **Manifest-level privacy and display:** exclude from recents, disable backups, private (non-exported) components, no boot start, fixed orientation, allow multi-window/PiP, `forceDarkAllowed`, per-app language (13+).
7. **Link handling:** strip intent filters so clones don't hijack links.
8. **Update flow:** detect when the original updates, rebuild and install over the clone keeping data; keep the previous APK for one-tap revert ("safe update").
9. **Backup/restore of the host:** clone list, settings and **signing key**. Without the key, clones can't be updated later.
10. **Compatibility guardrails:** pre-build scan for anti-tamper/Play Integrity/Google Sign-In dependencies, with a red warning and a "use Sandbox instead" button. Add "Test launch / why won't it start" via Shizuku logcat.
11. **Sandbox (P) mode:** create a work profile; add apps unmodified; freeze/unfreeze with auto-freeze on lock; send files in and out; block copy-paste and contact lookups.
12. **Install paths:** standard PackageInstaller, plus optional silent install via Shizuku.
13. **Host UX:** search, multi-select, clone list with status (installed / update available / push-risk), dark/light theme, RTL and Persian localisation, no ads or trackers, in-app "report an app" form.

### 3.3 v2 (needs the injected runtime, privileged helpers, or heavy UI)

**Lock and privacy (most-requested after the MVP):**
- App lock per clone: PIN/pattern/**biometric**, with lock timeout.
- Incognito (wipe on exit) and panic/exit-on-screen-off.
- Prevent screenshots (force FLAG_SECURE) or allow screenshots (strip it).
- Clipboard block or timeout.
- Disguise as calculator.

**Notifications:**
- Per-clone filters, rename/prefix, icon tint, hide content/count-only, quiet hours.
- Push-health check, with a recommendation to move messaging apps to Sandbox/Space.

**Identity spoofing:**
- Android ID, ad IDs, Build props from a device-profile DB, IMEI/IMSI/MAC.
- Hide SIM/Wi-Fi info, User-Agent, "New identity" one tap.
- Hide root/dev-mode/mock-location.
- Hide installed apps.

**Mocking:** per-clone location (fixed, favorites, joystick), fake time zone and locale.

**Display (runtime):**
- DPI/display size, font scale.
- Immersive fullscreen, status/nav bar colors, color inversion/dark mode.
- Keep screen on.

**Storage:** redirect external storage; delete files and clear cache on exit; export/import clone data (encrypted).

**Runtime settings:** change options on an installed clone without rebuilding.

**Networking:** per-clone network kill-switches (mobile data, background, screen-off); later, per-clone SOCKS proxy via a local VpnService that routes by UID (Hard).

**Spaces:** multiple clone users via Shizuku/root for more unmodified instances, where the OEM allows it.

**Power user (v3+ or never):**
- Auto-press/automation, layout inspector/view modding, WebView script injection.
- Manifest/XML/hex editors, Frida/custom code, remote control, device farm, batch identity farms.
- These are high-effort, high-maintenance and dual-use (reverse engineering, platform-abuse/account farming). Decide deliberately whether they fit the product's intent.

### 3.4 Explicit non-goals / risks to surface to the user
- **Google Sign-In, FCM push, IAP, and Play Integrity** won't work in repackaged clones. This is inherent, not a bug. The Sandbox is the answer.
- **WhatsApp/banking/anti-tamper apps:** App Cloner gates WhatsApp to its $1,000+/yr Ultra tier, and TwinnDroid cannot clone Promon-protected apps. Plan for the Sandbox route.
- **Legal/ToS:** cloning and spoofing can violate target apps' terms. VirtualApp's open-source code carries a commercial-use legal warning, and BlackBox was pulled after a misuse incident.

---

## Sources

Opened and read:
- App Cloner official home + full premium option list — https://appcloner.app/
- App Cloner Overview (docs) — https://appcloner.blog/2020/04/19/app-cloner-overview/
- What's new in App Cloner 4.0 — https://appcloner.blog/2026/08/28/whats-new-in-app-cloner-4-0/
- What's new in App Cloner 3.0 — https://appcloner.blog/2025/01/17/whats-new-in-appcloner-3-0
- App Cloner packages summary (tiered options) — https://appcloner.blog/2020/01/28/app-cloner-packages-summary
- VirtualApp (README, architecture, commercial changelog) — https://github.com/asLody/VirtualApp
- Shelter README — https://github.com/PeterCxy/Shelter
- BlackBox (deleted-project notice) — https://github.com/FBlackBox/BlackBox
- TwinnDroid README (FOSS repackaging + sandbox + spaces) — https://github.com/starlightjulie/TwinnDroid
- Reddit r/androidapps "Any good non-sketchy cloning apps other than App Cloner?" — https://www.reddit.com/r/androidapps/comments/11ga6n6/

Search excerpts only (not opened; treat as weaker):
- Parallel Space Play listing + reviews — https://play.google.com/store/apps/details?id=com.lbe.parallel.intl&hl=en_CA ; FAQ — http://parallel-app.com/faq_en.php?lan=en
- Island site / FAQ / Play — https://island.oasisfeng.com/ , https://island.oasisfeng.com/faq , https://play.google.com/store/apps/details?id=com.oasisfeng.island
- Insular FAQ (Island vs Shelter vs Insular table) — https://secure-system.gitlab.io/Insular/faq.html ; F-Droid — https://f-droid.org/packages/com.oasisfeng.island.fdroid/
- Dual Space Pro / FAQ — https://play.google.com/store/apps/details?id=com.ludashi.dualspaceprox , http://www.dualspace.com/pc/en/faq.html
- Multiple Accounts (Excelliance) — https://play.google.com/store/apps/details?id=com.excelliance.multiaccounts ; 2Accounts — https://play.google.com/store/apps/details?id=com.excelliance.multiaccount ; Multi App — https://play.google.com/store/apps/details?id=virtual.app.clone.app
- Super Clone — https://play.google.com/store/apps/details?id=com.polestar.super.clone ; rumman.net review — https://rumman.net/app/super-clone-multiple-accounts/
- DO Multiple Accounts — https://play.google.com/store/apps/details?id=do.multiple.cloner
- Multi Parallel — https://play.google.com/store/apps/details?id=multi.parallel.dualspace.cloner
- Water Clone (Techworm list) — https://www.techworm.net/2022/03/best-android-app-cloners.html
- NewBlackbox — https://github.com/ALEX5402/NewBlackbox ; VirtualXposed — https://github.com/android-hacker/VirtualXposed ; LSPatch — https://github.com/LSPosed/LSPatch ; Xpatch — https://github.com/WindySha/Xpatch ; CubClone — https://github.com/cubsync/CubClone ; SavedByLight AppCloner — https://github.com/SavedByLight/AppCloner ; ApkRename — https://github.com/sjitech/ApkRename
- Unstore cloner comparison — https://unstore.io/discover/best-android-app-cloner-apps/
- AirDroid cloner review — https://www.airdroid.com/app-tips/best-app-cloners/
- Reddit threads: r/AndroidQuestions 186k1fg, r/fossdroid 11gu1xv, r/androidapps k21iv7, u34gh1, r/PrivacyGuides r9m4j9, r/AndroidQuestions f3v48b
- Icon rotate/flip/badge in App Cloner: https://www.cool3c.com/article/105182 , https://phandroid.com/2016/03/23/app-cloner-for-android-video , https://www.ilovefreesoftware.com/08/android-2/free-app-clone-installed-apps-android.html
- Beebom Parallel Space alternatives — https://beebom.com/best-parallel-space-alternatives/

## Gaps / not verified
- Detailed option menus for Water Clone, 2Accounts, MultiApp and Do Multiple came only from store-listing excerpts; no per-option docs exist publicly.
- I didn't find App Cloner documentation confirming **fingerprint/biometric unlock** for clones. Its docs show password, pattern and OTP locks, plus fingerprint *gesture actions*.
- Review sentiment is qualitative (selected reviews and threads), not a statistical sample of ratings.
- XDA threads were not opened. The Island XDA thread exists: https://xdaforums.com/t/app-5-0-beta-island-app-freezing-privacy-protection-parallel-accounts.3366295/
