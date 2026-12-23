# Mi Cloner

**Clone Android apps and customize everything — name, icon, version, device profile, data export/import.**
Kotlin + Jetpack Compose (Material 3 Expressive). Current version: **2.5.0**.

Mi Cloner takes an installed app (or an APK / app bundle file), repackages it under a **new package name** and re-signs it on the phone itself, so a second copy installs next to the original with its own name, icon and data.

[Download the latest release](https://github.com/Miladx75/MiCloner/releases/latest)

---

## Features

### Cloning engine
- Runs entirely on the device: ARSCLib edits the binary manifest and `resources.arsc`, apksig signs with v2/v3 (v1 when needed) and 16 KB-aligned native libraries.
- Base APK and every split are signed with the same key and installed in one PackageInstaller session.
- Byte-exact resource table edits (only the package name is changed in place, so "sparse" tables are not corrupted).
- **Compatible package name** (same length as the original, default for new clones) plus categorized rewriting of package-name references in dex code, `res/xml` and the manifest — accounts and contact sync, internal messages, process names and data paths point at the clone. Falls back safely to the previous method on any error.
- Hard-coded authorities (FileProvider, notification images, …) fixed with same-length dex rewrites.
- Multiple clones per app (`.clone1`, `.clone2`, …).
- **Compatibility hints** before building (Google sign-in, FCM, Play licensing/billing, Play Integrity, anti-tamper protectors, banking apps) — evidence-based, shown as a calm "Possible issues (N)" chip, never blocking.

### Customization
- **Name** and **icon**: gallery image with crop, tint, hue shift, horizontal/vertical mirror, colored number badge, 8 mask shapes, icon presets.
- **Adaptive icon** with the launcher's own shape, including a monochrome layer for themed icons.
- **Version & SDK**: version name, version code (keep / +1 / set, with downgrade warning), min and target SDK with Android names and install rules, install location, largeHeap / RTL / extractNativeLibs — saved with the clone and re-applied on updates.
- **Device profile**: 939 models from 2024 on across 23 brands, with brand logos; a random, unique identity per clone that survives reinstalling Mi Cloner. Privacy switches for advertising ID, phone state, location and Wi-Fi. A small **ID Probe** app shows what a clone really sees.
- Links option (keep / remove verified web links / remove all), permission removal, disable backup, strip debuggable, hide from Recents, fixed orientation, multi-window.

### Batch cloning and numbering
- Multi-select on the Apps screen; batch clone with automatic numbers and colors.
- Unlimited batch queue that persists, resumes after the app is closed, and can be stopped.
- Names have no number by default; "Add number to name" adds the number to both name and badge.

### Organization and security
- **App lock** per clone with fingerprint, screen lock or PIN.
- Colored **groups**, clone search, sort and per-clone notes; Apps sort and pinning.

### Backup and data
- Full encrypted **`.micloner` backup**.
- **Clone data export / import** (`.mcdata`, AES-256-GCM in segments): every checksum verified before anything changes, automatic safety backup and "undo import", journaled crash-safe swap. Batch export of several clones to one folder.
- **Clone from a data file** (1.4.1): turn a `.mcdata` backup into a new clone — verified, built, installed and restored in one guided run, removed again if the restore fails.

### Shizuku
- Silent install, update and uninstall (with a HyperOS fallback path and an in-app guide).
- Freeze / unfreeze clones; re-apply after-install settings after a data import.
- **Game files (OBB)** (1.4.1): copy a game's `Android/obb` files (or the OBB inside an `.xapk`) to its clone, renamed for the clone and verified with SHA-256.
- **Test launch**: force-stop → start → process check → classified log hint (without Shizuku it just opens the clone).

### Clone recovery (1.3.2)
- Every clone carries its own settings (`assets/micloner/clone.json` + meta-data). Mi Cloner finds them on every start and package change — after Clear data, uninstall/reinstall, or on a new phone — with no folder, password or backup.
- **Fixed, deterministic signing keys**: each clone's key is derived from its package name (HKDF-SHA256 → EC P-256, byte-identical certificate). Each clone keeps its own key and Android ID, and the key is the same on every phone, forever.
- Clones made by 1.0–1.3.1 are recognized and marked "Old key — rebuild once", with a guided export → rebuild → import sheet.

### Updates and history
- Detects updates of the original app (notification + "Update clones" screen); rebuild keeps the clone's data.
- Auto-update (Wi-Fi / charging), keep previous version and **rollback**, pin / skip versions.
- **Recently deleted** (30 days), activity history, "Not installed" state with Reinstall / Remove.

### Sharing and import
- Open **`.apks` / `.xapk` / `.apkm`** bundles and receive APKs from the share sheet (e.g. Telegram).
- Share a clone's APK (`.apk`, or `.apks` for split clones). "What changed" summary per clone.

### Diagnostics
- Diagnostics screen with build report, full error details and "Share report"; HyperOS log noise filtered, with a "Mi Cloner errors: N" summary line.

### Interface
- Material 3 Expressive, lapis / turquoise / saffron palette, Vazirmatn font.
- Light / dark / AMOLED themes, dynamic color, 17 colour themes and your own; layout styles (spacing, corners, cards, grid or list); contrast levels (Standard / Medium / High or follow the phone), calm or expressive motion, Vazirmatn or the phone's font.
- Fully right-to-left aware; Persian and English (follows the phone, selectable in the app).
- Short, interruptible launch animation; launcher shortcuts; "What's new" sheet.

### New in 2.5.0
- **Display & UI (App Cloner-inspired):** Picture-in-Picture support (`supportsPictureInPicture` + `resizeableActivity`), maximum screen brightness while open, Force Dark mode (Android 10+ View-based apps, set in both manifest and resume hook), per-clone text size scale (`0.8×`–`1.5×`), and soft keyboard mode (`Keep` / `Resize` / `Pan` / `Hidden`).
- **Launcher & system:** Show on lock screen (`showWhenLocked`) and Android TV launcher support (`LEANBACK_LAUNCHER` + optional `leanback`/`touchscreen` features); resolves `<activity-alias>` targets for launcher attributes.
- **Network (Java stacks):** Custom `User-Agent` (`http.agent`) and per-clone HTTP/SOCKS proxy (clearly scoped to Java network stacks; WebView/native/UDP are not routed).
- **Storage & battery:** Clear cache on exit (when the last screen closes) and one-shot **Ask for unrestricted battery on first open** (shown after unlocking if app lock is on; no Shizuku required).
- **Developer:** **Make debuggable** toggle (`android:debuggable="true"`).
- All new options default to off/keep, are searchable in the clone editor, and appear in the Build preview ("What changed").

### New in 2.4.2
- **Removed clone diagnostics injection (`Breadcrumbs`):** completely deleted the `v2.3.4` `Breadcrumbs` collector and all of its hooks from `StubFactory` and `CrashRecorder`, fixing the universal clone launch crash (`NullPointerException` before `Application.attach()`) and keeping clones lean.
- **Batch install flow:** multi-clone batches now build every clone first (in index order from 1 upward) and then present install dialogs one by one with install-only progress (0–100%).
- **Accurate install verdict (`InstallOutcome.verdict`):** checks whether the package was actually installed and treats HyperOS cancels / vague installer errors as `NOT_INSTALLED` (keeping the built APK for retry or Save) instead of false failures.
- **Save report to file & folder bar polish:** adds a **Save to file** (`.txt`) button in Diagnostics and balances the folder action bar next to Back; keeps the dark-mode `LocalContentColor` readability fix.

### New in 2.4.1
- **Signature spoof proxy fix (`SigKill`):** uses `SigKill`'s own class loader for the `IPackageManager` proxy so `ProxyMarker` is visible on Android ART instead of silently failing with `IllegalArgumentException`, and handles `hasSigningCertificate` by UID.
- **PairIP license neuter fix:** allocates two free local registers for `long`/`double` return types so `CONST_WIDE_16` / `RETURN_WIDE` cannot trigger `VerifyError` or overwrite arguments.
- **Cache/incognito cleanup fix (`StubUi`):** replaces the `canonicalPath != absolutePath` symlink check with `Fs.isLink` (API 26+) / parent-canonical fallback so `/data/user/0` → `/data/data` paths clean nested directories properly.
- **Engine bounds & safety fixes:** tighter `APK Signing Block` bounds checks in `OriginalSignature`, detached-element guard in `PairipRemoval.removeTier1`, and unmodified-buffer scanning in `NativeSignatureBypass`.
- **Dark-mode readability & installer reliability:** provides `LocalContentColor` from `colorScheme.onSurface` so unstyled text stays legible in dark mode, starts `InstallEvents` listeners with `UNDISPATCHED` to avoid missing fast broadcasts, and drains `ShizukuShell` stderr concurrently to avoid pipe deadlocks.
- **CI test gate:** runs `:engine:test` and `:app:assembleRelease` on merge requests.

### New in 2.3.4
- **Clone diagnostics without root:** `Breadcrumbs` runs inside clones and attaches a startup timeline, last activity, and environment snapshot to crash/session diagnostics.

### New in 2.3.3
- **Robust original-certificate reader:** adds v1 PKCS#7 and direct v2/v3/v3.1 APK Signing Block parsing fallbacks for **Bypass signature check**.

### New in 2.3.2
- **Wider tamper/root neuter coverage:** recognizes additional VPN/proxy, ADB, emulator, Frida, Xposed, debug, and resign detector names.

### New in 2.3.1
- **Buttons always in view:** on the building / result screens (ready, failed, install cancelled) the action buttons sit in a bar pinned at the bottom, above the navigation bar. The empty space above the icons shrinks to fit, so on a normal phone everything is on one screen; only on small screens or with a large font does the content scroll (with a soft fade under the buttons).
- **Clear install state:** after tapping **Install** the button becomes a non-clickable "Installing…" with a small spinner while Android's install window is open — one tap, one install. If the window was hidden, a small "Show the install window again" appears after a few seconds; cancelling it brings back Close / Install / Save. The success button now reads **Open clone**.
- **Smaller, subtler bubbles:** the largest is about 60 % of the screen's short side (some were wider than the screen), with medium and two small ones for rhythm, a very soft radial edge, a touch of the theme's secondary / tertiary colours, and a clear area behind the icons and title on the building screen.
- **Home header:** the time-of-day greeting is gone; a quick moon / sun button next to the title switches between dark and light right away (the same setting as Settings → Appearance, which can still go back to System). Colours ease over in ~300 ms.

### New in 2.3.0
- **Simpler building screen:** the progress / speed / time-left card is gone. The wavy ring around the twin shows the progress and the stage list (with its gently pulsing current stage) shows where the build is; time left is still in the notification.
- **Uninstalled outside Mi Cloner? Gone from the list too:** when a clone Mi Cloner built and installed is uninstalled from the phone's settings or the launcher, Mi Cloner removes it from its list together with everything it kept for it (record, edited icon, rollback copies, build scratch, cached exports, shortcuts), just like Delete in the app. It reacts to Android's package-removed broadcast (updates are ignored) and double-checks every time the app comes back to the screen, so nothing is missed. Clones restored from a backup that are not installed yet, and clones Mi Cloner uninstalls itself to rebuild them, are kept. Files you saved yourself (exported APKs, backups) are never touched.
- **Soft background bubbles on every screen:** large, calm circles in the theme's own colour drift slowly behind Home, Apps, Clones, Settings (also under the floating bar) and the building screen. Light, dark, pure black and every colour theme are supported. They stay still with calm motion or Android's "Remove animations", and Settings → Appearance → **Background bubbles** turns them off or makes them fainter (Low / Normal).

### New in 2.2.1
- **Cancelling the install isn't a failure:** if you press Cancel on Android's install dialog, the screen says the clone was built and offers **Close**, **Install** (opens the install dialog again with the APK already built — no rebuild) and **Save** (pick a place in the file manager; one `.apk`, or an `.apks` for split apps that Mi Cloner and SAI can open). The built files stay until the screen is closed. Batches show the same per item.
- **Calmer building screen:** the stage chip is gone; the current stage in the list gently pulses (still with "Remove animations", slower with calm motion). (The stats card was removed in 2.3.0.)
- **Persian text in the right order:** speed ("۷۱ MB/ثانیه"), "APK ۲ از ۳", sizes and app names are bidi-isolated on the building screen, notification, Clones card, storage messages and the file-import dialog.
- **Diagnostics:** a shared report lists the real error lines first (they could be cut off by a long log), hides framework asset/icon noise, and no longer counts a cancelled install as an error. "Free up space" in Settings no longer deletes the work folder of a build that is running.
- **Fixed release key:** from this version on, release APKs built by CI are signed with one fixed key, so later versions install over it as updates.

### New in 2.2.0
- **A new building screen:** soft light drifts behind the twin while it is made, in the theme's own colours (inspired by Morphe Manager's patcher backgrounds; original code). It is cheap by design — one tinted sprite per blob, ~30 fps, paused when the app is in the background — and rests with Android's "Remove animations" or the calm motion setting.
- **Big apps and games never look stuck:** progress is split by the real size of every APK (a 400 MB base no longer sits at 4 % while 20 tiny splits get the rest), each stage is named (reading, manifest, resources, code, writing, signing, installing; "APK 2 of 5" for split sets), and the bar eases forward through long write/sign stages without ever claiming a stage is done. Progress, speed and time left sit under the stage.
- **Keeps going:** "Keep in background" leaves the build running with its stage and time left in the notification; the Clones tab shows it too. The screen stays on while you watch. Cancel asks first; a cancelled or failed build deletes what it had written.
- **Clear failures:** free space is checked before building (it says how much is needed and how much is free, with a shortcut to storage settings); running out of memory or storage gets its own message instead of a generic error.
- **Safer sets:** two base APKs, a split from another app or the same split twice are refused up front with a clear message; each APK of a set is read once (bundles with many splits start faster).
- Starting a clone while another one is being built asks first instead of silently stopping it.
- **Opening a big APK or bundle from a file** shows a progress dialog (copied / total, cancellable), checks free space first and removes the partial copy if it fails.

### New in 2.1.0
- **Look & mode** card at the top of Settings → Appearance: the current theme drawn as two live phones (light and dark) with its palette; tap a phone to switch mode. Pure black and wallpaper colours live right under it.
- **Readability & motion:** contrast levels for every theme — including the phone's wallpaper colours — computed with Material Color Utilities (Medium: text 7:1, accents 4.5:1; High: text 11:1, accents 7:1), or follow Android 14+'s own contrast setting; calm (standard) or expressive motion; Vazirmatn or the phone's font. The clone lock screen follows the chosen look too.
- **Four new colour themes:** Āsemān, Nārenj, Pesteh, Lājvard.
- **Clones:** sort by original app, plus a Reverse order switch for every sort.
- **Backups:** dated file name, "Last backup" in Settings, and a gentle Home reminder when there has been no backup for 30 days (Later hides it for two weeks).
- **Polish:** section icons in tinted tiles, switches with a check mark, haptics and proper TalkBack roles, animated empty states, a greeting on Home, and **Reset appearance** (keeps "My themes").

### New in 2.0.0
- **Permanent delete:** deleting a clone wipes it and everything Mi Cloner kept for it (record, note, tags, icon, rollback copy, safety backups, build scratch, exported APKs, shortcuts, folder, pin, history lines). "Recently deleted" is gone; whatever it still held is purged on the first start of 2.0.0. Single deletes are confirmed too.
- **Backups:** zstd compression and Argon2id password protection are on by default on a fresh install (a saved choice is kept).
- **Apps screen:** the selection bar (same look as the Clones tab) adds **Share** (APK, or APKS for split apps, through the share sheet) and **Delete** (uninstall after a confirmation; clones use the permanent delete).
- **List layout** for the Apps screen after Morphe Manager's picker — rounded cards with icon, name, package, version and size — in every tab, with selection.
- **Bundle icons:** a picked .apks / .apkm / .xapk now shows the app's real icon and label (base + splits loaded together, XAPK icon.png / ic_launcher fallback) in the editor and on the building screens.
- **Layout & style** (Settings → Appearance): four ready-made environments (Expressive, Airy, Cards, Compact) and separate spacing, corner and card settings, applied app-wide with a live preview; three new colour themes (Shab, Nilufar, Mes) next to Material You and AMOLED black. Settings categories are one connected Material 3 Expressive list; friendlier empty states.

### New in 1.7.8
- **Remove ads also hides the app's own "wait for the ad" box:** texts like "Please do not leave the screen while … watching the ad" are found in every language the app ships, and only the code that puts them on screen is redirected, so the box is hidden and such wait dialogs are not shown (for example MaxRay VPN's connecting box). Rebuild existing clones with Remove ads on.

### New in 1.7.7
- **Remove ads** at the code level (works on obfuscated AdMob) and a stronger **Allow screenshots** (FLAG_SECURE cleared in code, runtime check kept).

### New in 1.7.4
- **Apps → Cloned works like the Clones tab:** the same launcher grid, so clones of one app share a folder and single clones stay plain icons. A tap opens the same full-screen folder page or the same actions sheet; folder names, colors and pins are the same in both places. While selecting, a tap ticks a clone or a whole folder, and the actions sheet has **Select**.
- **New folder icon:** an even 2×2 layout with larger icons, a "+N" chip for folders with more than four clones, a soft fill in the folder's color with a light top edge and a 1 dp rim, light and dark, mirrored for right-to-left. Pinned folders show a small pin, folders that need an update a saffron dot. (Folder preview order, layout and background follow AOSP Launcher3, Apache-2.0.)
- **Folder long-press menu:** Open, Edit folder, Rename, Color, Pin to top, Add or remove clones, New clone, Order inside (like the list / name / newest / oldest), and **Ungroup** (back to plain icons; for an app folder new clones of that app stay plain too).
- **Edit folder** on the folder page: a tap takes a clone out (red badge), **Add** brings clones in through a checklist that shows who joins and who leaves, and rename, color, pin and ungroup are right there. **New folder** in the Clones menu makes a folder of your own, which can hold clones of different apps; **Move to folder** in a clone's actions moves one clone anywhere.
- **Groups:** add or remove clones from the group itself (Add on its section, or the checklist), and from a clone's actions (Add to group / Move to group / Remove from group). Long-press a group chip for rename & color, move earlier or later, and delete (with confirmation; clones move to No group). A new group made from a clone takes that clone in. The actions sheet shows the clone's group and folder.

### New in 1.7.3
- **Version & SDK:** type the version code directly in its own field under the version name (the original value is shown below it). Keep / +1 / Set stay in sync with the typed value; the no-downgrade warning stays.
- **Tap a clone for its actions:** a tap in the Clones tab opens the clone's actions sheet (Open is its first button). The sheet also has **New clone**, for another clone of the same source app.
- **Folders open full screen** in the same icon grid as the Clones tab, with a back button on top and a spring transition.
- **Selection bar:** the update/reinstall button now matches the other icon buttons.
- **Editor:** "Compatibility & sign-in" is a collapsible section placed above the lock, and the package-name field shows the original package for reference.

### New in 1.7.2
- **One cloning method:** the Virtual and Container (Sandbox) engines and the engine picker are gone. Mi Cloner chooses internally between Repackage and the Loader runtime; a clone keeps its own engine on update, so existing Loader clones update in place. Data and shortcuts left by the old engines are cleaned up once; an old work profile can be removed from Settings.
- **Home-screen shortcuts follow the clone:** uninstalling a clone (in Mi Cloner or in Android settings) disables and removes its pinned shortcuts; shortcuts orphaned by earlier versions are cleaned up at start.
- **Clones tab as a launcher-style icon grid:** two or more clones of the same app form a phone-style folder (opens full screen since 1.7.3) (folder preview layout adapted from AOSP Launcher3, Apache-2.0). Health badges removed.
- **Compact clone actions sheet:** four primary actions (Open, Edit, Lock, App data), grouped Organize / Share / Advanced sections, Uninstall last.
- **Compatibility & sign-in options** in the editor, all off by default: sign in through the browser (Google Play Services hidden from the clone so apps use their browser sign-in), open sign-in links in this clone (Shizuku), single process, optional dependencies, own Google Maps API key, ignore harmless crashes, local activities (shortcuts open the clone), grant all requested permissions at install (Shizuku).
- About without the "original version" block, same-size Home tile icons, a sample clone row as the text-size preview, Apps-tab search cleared when you leave the tab, and many unused strings removed.

### New in 1.7.0
- **Choose the engine for every new clone:** *Auto* (default — looks at the app and shows why it picked an engine), *Repackage*, *Loader*, *Virtual* or *Container*, each with a short explanation (Virtual and Container were removed in 1.7.2).
- **Loader engine:** the clone gets its new name in the manifest while the app's code and resources stay byte-for-byte; a small runtime maps the old names to the new ones while it runs. Made for Flutter, React Native, Unity, Xamarin and other native-heavy apps (Android 9+).
- **Virtual engine:** the original app runs inside Mi Cloner without being installed, in its own space — open it from the Clones tab or a home-screen shortcut; Android asks for a permission only when the app inside needs it (Android 9–15, ARM). Adapted from NewBlackbox (Apache-2.0).
- **bundletool split sets with several SDK variants** now open correctly: the variant for your Android version is picked from `toc.pb`.
- **A damaged or truncated APK stops at once** with a clear message instead of hanging the build. **Fixes from the corpus run:** EC-signed clones of apps that support Android 4.x now verify on every Android version they install on (minSdk 21), a provider authority that is also a Java package prefix, or one whose neighbours in the dex left no same-length name in sort order, now follows the manifest's new name in the code; the dex rewriter checks every section of the rewritten file and keeps the original dex when one is missing.
- **Tested on a corpus of real apps** (F-Droid apps, Telegram forks, bundletool / SAI / XAPK / APKM / loose split sets) with several option mixes, and **fuzzed** file readers (damaged, truncated, duplicated or oversized entries end with a clean error).

### New in 1.6.0
- **Choose how to clone:** *Repackage* (a separate app with every option, the default) or *Container* — no repackaging: the original app, untouched, runs in Mi Cloner's private space (the work profile behind the Sandbox) with its own data, for apps that don't run as a rebuilt copy.
- **Stronger clone engine:** the resource table is always stored uncompressed and the helper code is stored like the app's own code; resource strings holding provider authorities or package-derived values follow the new name; permissions declared in one split are renamed everywhere; bundletool `.apks`, feature-module ABI splits and duplicated splits are handled; cloning a clone replaces its older helper; every signed APK is verified before install.
- **Lock inside the clone:** None / PIN / Pattern, with fingerprint or face as an extra; PINs of 4 to 16 digits; a 9-dot pattern lock stored only as a salted hash.
- **Calculator disguise with its own code**, separate from the PIN; code + "=" opens the clone's lock (or the app when no lock is set). Each clone's PIN, pattern and code are independent.
- Home shows just the "Mi Cloner" title.

### New in 1.5.0
- **Privacy inside each clone:** in-clone lock (fingerprint or PIN, relock timer, lock on screen off), a calculator disguise whose calculator really works and opens the app only on your code + "=", incognito fresh start, no autofill with an incognito keyboard, allow screenshots, hide only the Recents preview, close when the screen turns off, clear notifications on exit.
- **Recommended for this app:** ready-made recipes for Telegram and its forks, WhatsApp, Instagram/Threads, Facebook/Messenger, Signal, other messengers, TikTok, social apps, private browsers, music and games — one tap applies them, with tips and Undo.
- **What will change:** a dry run of the build shows every change (package, providers, code strings, permissions, options, lock, version edits, device profile) before you tap Clone.
- **Apply to many clones:** pick clones, then a template, quick preset or each clone's own recipe, and rebuild them all in one queue with their data kept.
- **Also install in the Sandbox:** clones can be installed in the work profile too, after every build or from the clone menu.
- **Privacy tools:** privacy report with a grade, one-tap tracker cleanup, permission usage timeline, usage and storage per clone with a confirmed Clear cache.
- **Pro tools:** root support (libsu), APK info and signature viewer, manifest viewer with diff, LSPatch hand-off, build timings in Diagnostics, faster batches.
- **Backups:** zstd compression and optional Argon2id passwords.
- **Look:** Home dashboard (updates with Remind me later and Close), ten theme presets and your own themes, text size, alternative launcher icons, text/emoji icon badges, icon brightness and contrast, designed icon backgrounds, name templates, search in the clone editor, and an "Official build ✓" check in About.

### New in 1.4.3
- The **Version & SDK** card in the clone editor fills in instantly (from Android's package manager, then the app's manifest in the background) and always finishes — with the values, or with a clear message and a *Try again* button. It also shows the app's compile SDK.
- **Sort & filter** on the Apps screen opens fully expanded right away.
- **About** shows the developer's photo next to his name.

### New in 1.4.1
- **Clone from a data file**: pick a `.mcdata` backup and its password; Mi Cloner checks the whole file first, shows which app and clone it belongs to, builds and installs the clone with the settings saved in the file, then restores the data. If the restore fails, the new clone is removed again. Your existing clones are never replaced.
- **Game files (OBB)** with Shizuku: copies `Android/obb/<original>` (or the OBB inside an `.xapk`) to the clone, renaming `main/patch.<version>.<package>.obb` for the clone, with progress, byte-for-byte verification and no partial files left. Without Shizuku the app explains why it is needed and how to do it by hand.
- **Sandbox extras**: "Unfreeze & open" launcher shortcuts, optional re-freeze on screen lock, rules to block copy/paste across and sharing into the Sandbox, a file shuttle into the Sandbox, and reset app data.
- **Tags**: give clones several tags, filter and search by them.
- **Update ownership** (Android 14+): new clones can't be silently replaced by another installer.

### New in 1.4.0
- **Self-update from GitHub releases**: checks this repository's latest release at most every 12 hours (switch in Settings → Updates, plus "Check now"), shows the release notes, downloads the APK with progress and installs it only if its signing certificate is Mi Cloner's own (SHA-256 `12d350ea…baa8b`). Silent through Shizuku when available.
- **Permission remover** with grouped permissions, warnings and optional runtime revoke through Shizuku; **manifest-only clone mode**, sharedUserId handling and a **component editor**; **tracker/library scan**.
- **Icon editor**: vivid palette, full colour picker (HSV, hue, alpha, HEX, recent colours, colours from the icon), crop-shape picker with live preview, and an **icon-pack picker** (ADW/Nova packs, suggested match).
- **Clone templates**: save the options, icon style and build switches of a clone and apply them to others, or make one the default for new clones.
- **Notifications**: first-launch explainer before asking for permission (Android 13+), new monochrome status-bar icon, progress / success / failure notifications with the clone's icon.
- **Apps sort & filter**: name, recently installed, recently updated, size, target SDK (ascending or descending); filters for user/system apps, apps with clones, split APKs, compatibility risk and favourites; remembered.
- **Clone crash reports** in Diagnostics, **home-screen shortcuts** to a clone's exported screens, a **Quick Settings tile** for clone updates, a **home-screen widget** with recent clones, and dismissible first-run hints.
- Settings reorganised into 9 category pages; new About page.

### Network use
Mi Cloner has the INTERNET permission **only** for its own update check (`api.github.com/repos/Miladx75/MiCloner/releases/latest`) and the APK download from github.com. Nothing about you or your apps is sent. Turn "Check for updates" off and it never goes online.

### New in 1.9.0
- **Remove PairIP / Play license lock** (Compatibility & sign-in, off by default): some apps protected by Google Play's Automatic Integrity Protection (PairIP) in its **license tier** keep redirecting to Google Play ("this app wasn't installed from Play"). This strips the Play licensing / stamp manifest entries (`com.pairip.licensecheck.*` components, the `com.android.vending.CHECK_LICENSE` permission, the `com.android.stamp.*` / `com.android.vending.derived.apk.id` meta-data) so the clone runs — the same manifest edit done by hand, built into the engine.
  - **Tier-aware:** an app whose code is protected by the PairIP **VM tier** (ships `libpairipcore.so`, encrypted `assets/`, or declares `android:name="com.pairip.application.Application"`) is detected and left untouched, because deleting its PairIP entries crashes the app (its own code is never decrypted). That tier can only be beaten with root + a Frida runtime dump, not by any no-root repackaging. Diagnostics shows the classification and what was removed/skipped.
  - **What it does NOT do:** it does not defeat server-side licensing or Google Play Integrity (verified on Google's / the app's servers), nor the PairIP VM / native tiers.

### New in 1.8.1
- Fix: "Bypass signature check" was silently skipped ("could not read the original certificate") on apps signed with the v2/v3 scheme only — the engine now reads the original certificate from the app's own minSdk range (and across the split set), so the feature actually applies.

### New in 1.8.0
- **Bypass signature check** (Compatibility & sign-in, off by default, needs the helper / Android 9+): some apps read their own signing certificate (`getPackageInfo` `GET_SIGNATURES` / `GET_SIGNING_CERTIFICATES`, `signatures`, `signingInfo`) and refuse to run once a clone is re-signed with a different key. With this on, the engine reads the **original** certificate from the source APK and bakes it into the clone's helper; a small runtime (`com.milad.micloner.stub.SigKill`) installs before any app code and makes the platform report that original certificate **for the clone's own package only** — through the `PackageInfo.CREATOR` path (no hidden APIs) and, best-effort, an `IPackageManager` proxy. Everything is wrapped so it can never crash the app. Turn it on only when an app crashes or shows a "tampered / use the original app" message.
  - **What it does NOT do:** it does not defeat **Google Play Integrity** or online licensing (verified on Google's / the app's servers), nor **native or VM anti-tamper** such as Google **PairIP** (`libpairipcore.so`), DexGuard/Promon/freeRASP, or dex-checksum checks done in native code. Those cannot be bypassed by any on-device, no-root repackaging tool.

### Known limits of repackaged clones
Google Play Services sign-in, FCM push, in-app purchases, Play Integrity, native/VM anti-tamper (e.g. PairIP) and online license checks do not work in a repackaged clone. Apps that check their **own** signing certificate can be handled with **Bypass signature check** (above). For sign-in, apps that offer a browser or email login can use it with the "Sign in through the browser" option.

---

## Requirements
- Android 8.0 (API 26) or newer. Some helper features (clone data export/import, the Loader runtime) need Android 9+.
- Optional: [Shizuku](https://shizuku.rikka.app/) for silent install/uninstall, freeze and test launch.

## Install notes
- On Xiaomi / HyperOS (and other OEMs), allow "Install unknown apps" for your file manager or browser.
- Coming from 1.3.1: existing clones need a **one-time rebuild** to move to the fixed key (the app guides you: export data → rebuild → import).

## Shizuku notes
- Install and start Shizuku (wireless debugging or root), then grant Mi Cloner access from its settings.
- Every Shizuku path falls back to the normal system installer when Shizuku is not available.
- On HyperOS, an alternative approval path is used; the in-app guide explains the steps.

---

## Building

Requirements: JDK 17, Android SDK (platform `android-37.2` for compile, `android-35` + build-tools `35.0.0` for the stub helper).

```bash
git clone https://github.com/Miladx75/MiCloner.git
cd MiCloner
echo "sdk.dir=$ANDROID_HOME" > local.properties   # or export ANDROID_HOME
./gradlew :engine:test           # JVM tests of the cloning engine
./gradlew :app:assembleRelease   # app/build/outputs/apk/release/
```

### Signing
The release build picks its key in this order:
1. Environment variables (used by CI): `MC_KEYSTORE_PATH`, `MC_KEYSTORE_PASSWORD`, `MC_KEY_ALIAS`, `MC_KEY_PASSWORD`.
2. `keystore/release.properties` (local only, git-ignored) with `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.
3. Neither present: the release APK is signed with the **debug key** and a warning is printed. It builds and runs, but will not install over official releases.

### Notes
- `-Pmicloner.minify=false` turns R8 off.
- On aarch64 Linux hosts, Google's aapt2 is x86_64-only: set `android.aapt2FromMavenOverride=/path/to/arm64/aapt2` in `~/.gradle/gradle.properties`.

### CI
`.github/workflows/build.yml` runs the engine tests and `assembleRelease` on every push and on `v*` tags, signs with the repository secrets when they exist, uploads the APK as an artifact, and attaches it to the GitHub Release on tags.

## Project layout
| Module | What it is |
|---|---|
| `engine/` | Pure-JVM Kotlin cloning engine (manifest/resources/dex patching, signing, bundles, recovery), unit-tested on desktop |
| `clonestub/` | Plain-Java data helper compiled with d8 and injected into clones |
| `cloneloader/` | Plain-Java loader-mode runtime (binder-boundary name mapping) bundled as a dex asset |
| `installer/` | PackageInstaller sessions and Shizuku installer |
| `sandbox/` | Removes a work profile created by Mi Cloner 1.4–1.7.1, on request |
| `data/` | DataStore repositories |
| `app/` | Compose UI and glue |
| `idprobe/` | Tiny "ID Probe" app bundled as an asset |
| `docs/` | Developer notes, changelog and test guides |
| `research/` | Design research behind the features |

Full architecture, test list and changelog: [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md). Roadmap: [`ROADMAP.md`](ROADMAP.md).

Third-party: REAndroid ARSCLib 1.4.0 (Apache-2.0, repacked in `engine/libs/`), REAndroid APKEditor (Apache-2.0), LSPosed AndroidHiddenApiBypass (Apache-2.0), apksig, libsu (Apache-2.0), zstd-jni (BSD-2-Clause), Bouncy Castle Argon2/BLAKE2b (MIT-style), AOSP ExactCalculator (Apache-2.0), AOSP LockPatternView (Apache-2.0), AOSP Launcher3 folder icon layout (Apache-2.0), java-diff-utils (Apache-2.0), Material Color Utilities (Apache-2.0), Jetpack Compose, Haze, Accompanist, Vazirmatn font (OFL). See [`NOTICE`](NOTICE).

## Data attribution
Huawei and Honor model names in the device-profile database come from [KHwang9883/MobileModels](https://github.com/KHwang9883/MobileModels), licensed under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/).

## License
All rights reserved © Milad.
