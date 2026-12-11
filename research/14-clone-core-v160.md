# 14 — Clone core review and a second engine (v1.6.0)

Date: 2026-12-08 · Scope: make cloning work on more apps and more reliably, without changing how the target app behaves.
Sources: Mi Cloner engine (`micloner/engine`, `micloner/clonestub`), ARSCLib (work/src/ARSCLib, Apache-2.0), APKEditor
(Apache-2.0), LSPatch (GPL-3, read only), Shelter (GPL-3, read only), TwinnDroid (GPL-3, read only), AOSP
`LoadedArsc.cpp` / `AssetManager2.cpp` / `LockPatternView.java`, bundletool output layout, research/01, 06, 07.

## 1. Findings in the repackaging engine and what changed

| # | Weakness found | Evidence | v1.6.0 change |
|---|---|---|---|
| E1 | The helper dex was always written compressed. | Play delivers uncompressed dex on Android 10+; an app with `android:useEmbeddedDex="true"` fails to install when any dex is compressed. | Helper dex takes the compression of the app's own `classes.dex` (read from the source zip). Test `stubDexStoredLikeTheAppsDex`. |
| E2 | Cloning a clone (or an APK exported from one) left the older helper dex in place next to the new one. ART takes a class from the first dex that defines it, so the old helper shadowed the new one. | Our own clones carry `classesN.dex` with only `com.milad.micloner.stub.*`. | `StubInjector.staleStubDexes`/`isStubDex` (class_defs scan) remove it first; dex names stay contiguous. Test `cloneOfACloneReplacesTheOldHelper`. |
| E3 | Resource strings were never renamed. `android:authorities="@string/x"` was replaced by a literal in the manifest, but code reading `getString(R.string.x)` (FileProvider, sync adapters) still used the old authority; `accountType="@string/…"` collided with the original app. | AssetManager2 resolves the value from the table's global pool; `ResXmlRewriter` only touched literal attributes. | `ArscPatcher.rewriteGlobalStrings`: same-length, in-place rewrite of the global value pool (table stays byte-exact apart from the changed characters). Rule: manifest authority renames of equal length, plus package-derived values when the dex rewrite is coupled (same classifier as dex/res-xml). Test `globalStringsRewrittenInPlace`. |
| E4 | `RES_TABLE_LIBRARY_TYPE` entries (dynamic reference table: shared libraries / feature splits) kept the old package name. | AOSP `AssetManager2::BuildDynamicRefTable` matches these entries by package name. | `ArscPatcher.renameLibraryEntries` in `renamePackage`. Test `libraryChunkFollowsTheRename`. |
| E5 | bundletool `.apks` (`splits/` + `standalones/` + `universal.apk`, `toc.pb`) gave "two base APKs"; feature-module ABI splits (`camera.config.x86`) were never filtered; a duplicated split made the session fail. | bundletool build-apks layout. | `BundleReader.pickEntries` (split set first, else universal, else the best standalone for the phone's ABI), ABI regex accepts module prefixes, duplicate split names skipped. Test `bundletoolLayoutAndFeatureAbiSplits`. |
| E6 | Permission renames were computed per APK: a feature split using a permission declared by the base kept the old name. | `ManifestPatcher.renamePermissions` only saw its own `<permission>` elements. | Declared permissions of all APKs are collected; each manifest also renames references to its siblings' permissions. Test `permissionDeclaredInAnotherSplitFollows`. |
| E7 | A broken signature only showed up as an install failure. | — | Every signed APK is re-checked with apksig `ApkVerifier` for the targeted platform range and the expected signer before install (`PatchReport.signaturesVerified`). Test `signedOutputIsVerifiedAndStubDexIsRecognised`. |
| E9 | **Compression set by us was ignored.** ARSCLib decides STORED/DEFLATED at write time from the list of paths that were stored when the APK was loaded (`ApkModule.updateUncompressedFiles`), not from each entry's own method. New or replaced entries marked STORED were written compressed: `resources.arsc` of apps whose table was compressed (Android 11+ refuses a compressed table for targetSdk ≥ 30, so raising the target SDK of an older app failed), the clone icon PNGs, the helper dex. | ARSCLib `UncompressedFiles.apply`, `OutputSource.writeBuffer`. | `ZipMethods.sync(module)` before every `writeApk` (engine + repack). Test `compressedTableIsStoredInTheClone`. |

Checked and already correct: byte-exact table edits (research/06), icon id above every split's ids, app component factory chaining (own factory delegates to the app's, isolated / app-zygote processes untouched), v1 only below API 24, v2+v3 always, 16 KB library alignment through apksig, OBB copy path (v1.4.1), ABI drop never removes an ABI the phone supports. v4 signatures are only used for incremental (ADB) installs and are not needed for PackageInstaller sessions.

Engine version 4 → 5 (no rebuild is asked of existing clones; `ENGINE_REBUILD_BELOW` stays 2).

## 2. A second engine

### Options compared
| Route | Runs the original APK unmodified | Copies | Fits Mi Cloner (targetSdk 35, no native code) | Maintenance |
|---|---|---|---|---|
| In-app virtual container (NewBlackbox-style, Apache-2.0) | yes | many | No: needs targetSdk 28 for hidden-API and dynamic-code leniency, ~150 stub activities / 100 services / 50 providers in 50 processes, binder proxies for ~90 system services, native IO / ART hooks (Dobby, xDL) built with the NDK, a second APK for the other ABI. It cannot live inside a targetSdk 35 app. | breaks with each Android release (ART offsets, hidden API changes in 14–17, see research/01 §1b) |
| Companion container APK (same code, shipped separately, targetSdk 28) | yes | many | Possible as a separate app; Play Protect flags targetSdk 28 apps; needs an NDK toolchain and on-device testing for every Android version. | high |
| **OS container: Android work profile (Mi Cloner's Sandbox, since v1.0)** | **yes — installed as is, correct signature** | one per app | yes, already built (profile owner, install existing package / install APKs, freeze, file shuttle) | low (public DevicePolicyManager API) |

### Verdict
The work profile is the strongest "no repackaging" engine available to Mi Cloner: the original app with its own signature
runs untouched with separate data, so apps that do not run as a rebuilt copy (certificate-bound sign-in, push, apps that
do not start when repackaged) get a working second copy. v1.6.0 therefore adds a per-clone **engine choice** in the editor:

- **Repackage** (default) — separate install, all clone options.
- **Container** — no repackaging; the original app (installed app, or the APKs of an imported file) is placed in the
  container. Guides through the one-time setup when the container is not set up yet.

An in-process virtual engine is a separate, much larger project (companion APK with native hooks and targetSdk 28). The
mode selector and `EngineMode` are the extension point for it: a third mode would route `addToContainer` to the companion
app instead of the work profile.

## 3. Lock / gate rework (v1.6.0)
- Calculator code is its own secret (`gate.code`), independent of the lock (`lock.pin` / `lock.pattern`). Launcher →
  calculator → code + "=" → the app's own PIN / pattern when one is set → app. 1.5.0 props still read (one code).
- PIN 4–16 digits with ✓; calculator code 4–16 digits.
- Pattern lock: 3 × 3 grid logic and touch handling adapted from AOSP `LockPatternView` (Apache-2.0): circular hit
  areas, historical touch points, the straight-line gap rule; stored as PBKDF2-HMAC-SHA256 (20 000 rounds, 16-byte salt)
  of `"pattern:" + cells`. Framework-view version in the clone (`PatternLockView`), Compose version in the editor.
- Everything is per clone (in each clone's options and baked into its helper).
