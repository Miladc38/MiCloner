# Mi Cloner

**Clone Android apps and customize everything — name, icon, version, device profile, data export/import.**
Kotlin + Jetpack Compose (Material 3 Expressive). Current version: **2.6.0**.

Mi Cloner takes an installed app (or an APK / app bundle file), repackages it under a **new package name** and re-signs it on the phone itself, so a second copy installs next to the original with its own name, icon and data.

[Download the latest release](https://github.com/Miladc38/MiCloner/releases/latest)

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

### Network use
Mi Cloner has the INTERNET permission **only** for its own update check (`api.github.com/repos/Miladc38/MiCloner/releases/latest`) and the APK download from github.com. Nothing about you or your apps is sent. Turn "Check for updates" off and it never goes online.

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
git clone https://github.com/Miladc38/MiCloner.git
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
