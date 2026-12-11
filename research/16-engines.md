# 16 — Clone engines in Mi Cloner 1.7.0

Mi Cloner 1.7.0 offers five ways to make a second copy of an app. The editor shows them as one picker (Auto on top,
then a 2×2 grid) for every new clone; an existing clone keeps the engine it was built with.

| Engine | What is produced | App code | Clone options | Needs | Best for |
|---|---|---|---|---|---|
| **Auto** | whichever engine the pre-scan picks | — | — | — | default; the reason is shown |
| **Repackage** | separately installed APK, new package | renamed (dex, res/xml, resource strings) | all | Android 8+ | regular Java/Kotlin apps |
| **Loader** | separately installed APK, new package | byte-for-byte original | all except deep rewrite | Android 9+ (helper) | Flutter, React Native, Unity, Xamarin, native-heavy apps |
| **Virtual** | nothing installed; the original APK runs inside Mi Cloner | original | label + icon + shortcut | Android 9–15, ARM | apps that must stay unmodified |
| **Container** | the original app in the Android work profile | original | none | work-profile setup | one extra copy with OS-level isolation |

## 1. Repackage (engine v5 → v6)

Unchanged pipeline from 1.6.0 (research/14): manifest rename, same-length package names, classified rewrite of package
strings in dex / res-xml / resource strings, resources.arsc package + library chunk rename, cross-split permission
renames, helper dex stored like the app's dex, per-clone fixed signing key, apksig verification after signing.

1.7.0 changes:
- bundletool split sets with several **SDK variants** (`splits/base-master.apk`, `base-master_2.apk`,
  `base-master_3.apk`, …) used to fail with "bundle has two base APKs". `BundleToc` reads `toc.pb`
  (BuildApksResult: variant → sdk targeting → apk paths) and `BundleReader` takes the variant for the phone's SDK
  (highest minimum SDK not above the device). Without a readable toc the highest-numbered variant is used.
- corpus-driven hardening and parser fuzzing (research/15).

## 2. Loader ("Repackage – loader")

Idea: keep every dex file untouched and move the renaming from build time to run time.

Build side (`CloneEngine`, `LoaderProps`):
- the manifest is renamed exactly as in Repackage (package, authorities, own permissions, task affinities);
- no dex / res-xml / string-pool rewrite (`deepRewrite`, `patchDexAuthorities`, `patchNativeLibs` are forced off);
- `assets/micloner/loader.dex` is added and the helper's `stub.properties` gets `loader=1`, `loader.orig`,
  `loader.auth` (old→new authorities) and `loader.perm` (old→new permissions).

Run side:
- the helper's component factory (`StubFactory`, already in every clone) calls `LoaderBridge.maybeInstall` on
  Android 9+; it opens the loader dex in its own class loader (parent = boot class path) and starts `Redirect`;
- `Redirect` wraps the process's activity-manager, activity-task-manager and package-manager binder proxies and maps
  only names that belong to the app: `content://old.authority/…` → new authority, intents with the old package or
  component package → clone package, the app's own permission names → renamed ones, and string arguments that name the original package (for
  example package-manager queries) → the clone package. Results come back unchanged from the system;
- any failure leaves the clone running exactly like a manifest-only clone (best effort, fully wrapped).

Why: Flutter's `libapp.so`, React Native bundles, Unity/IL2CPP metadata and many native libraries carry the package
name or authorities in places a same-length dex rewrite cannot reach; leaving the code alone and mapping at the binder
boundary keeps those apps intact.

## 3. Virtual

Port of **NewBlackbox** (github.com/ALEX5402/NewBlackbox, Apache-2.0, based on BlackBox by niunaijun) in three
modules: `virtual` (runtime, AIDL services, stub components, native `libblackbox.so` for arm64-v8a and armeabi-v7a,
built with NDK r29 by `virtual/tools/build-native.sh` and checked in), `virtual-reflection` and
`virtual-compiler` (the BlackReflection annotation processor). Hidden-API access uses LSPosed AndroidHiddenApiBypass
(Apache-2.0). Modules kept from upstream: package/activity/service/provider/broadcast/job/account/notification/
location/storage managers, stub activities and processes (`:black`, `:p0…:p49`).

App side:
- `MiClonerApp` detects the engine processes (`VirtualEngine.isEngineProcess`) and starts only the runtime there;
- `VirtualPrep` merges a split set into one APK (ARSCLib `ApkBundle.mergeModules` + the manifest clean-up of
  REAndroid APKEditor's merge command) and signs it, because the runtime installs one APK per app;
- `VirtualClones` installs it into a free virtual user, stores label + icon, pins a launcher shortcut
  (`VirtualLaunchActivity`), and offers open / clear data / remove in the Clones tab (`VirtualClonesSection`);
- runtime permissions are declared by Mi Cloner and requested by Android only when the app inside asks for them;
- `VirtualEngine.unsupportedReason()` limits it to Android 9–15 on ARM; elsewhere the editor shows the tile as
  unavailable and a Virtual or Auto→Virtual choice is built with Repackage.

## 4. Auto (`EngineAdvisor`)

A read-only pre-scan of the APKs (zip directory + small native-library reads + the existing `CompatScanner`):

1. **Protected** (anti-tamper / integrity / licensing / banking evidence from `CompatScanner`) → **Virtual** (the app
   runs unmodified); if Virtual is unavailable → **Container** when it is set up, else **Repackage**.
2. **Framework or native signals** → **Loader**: Flutter (`libflutter.so`/`libapp.so`), React Native
   (`libreactnativejni.so`, `libhermes.so`, `index.android.bundle`), Unity (`libunity.so`/`libil2cpp.so`), Xamarin
   (`libmonodroid.so`…), a native library that names the package, ≥ 60 % native code (and ≥ 8 MB), or dex ≥ 041.
   On Android 8 → Repackage with the reason "Loader needs Android 9+".
3. Otherwise → **Repackage** ("a regular app — full repackage with every option").

The editor shows the decision on the Auto tile ("→ Loader") with the reasons and evidence (e.g. "Flutter app
(libflutter.so)"), marks the chosen engine in the grid with an "Auto" badge, and the user can pick any engine instead.

## 5. Container

Unchanged from 1.6.0: the original app (or the APKs of an imported file) is sent to the work profile managed by
`:sandbox`; a guided one-time setup when the profile is missing.

## 6. Verification

- JVM: engine unit tests incl. `V170Test` (toc.pb variants, name fallback, real Nekogram bundletool set) and `FuzzTest`
  (truncated / corrupt / duplicate-entry / odd-name / huge-entry inputs for every parser).
- Corpus: research/15 — real apps × option mixes, including a `loader` mix (original dex byte-identical, loader dex
  present, manifest renamed, signatures/alignment valid).
- Phone test plan per engine: `micloner/docs/TEST-1.7.0-fa.md`.
