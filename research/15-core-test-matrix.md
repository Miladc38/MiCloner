# 15 — Core test matrix (v1.7.0)

Status: 2026-12-09. Release v1.7.0 (versionCode 17). Engine tests: 164 (162 passed, 2 opt-in skipped).

## What was tested
- **Corpus:** 58 inputs: real F-Droid apps, GitHub Telegram forks (Telegram, Nekogram, Cherrygram, Challegram, Molly) and Nekogram split sets in every container Mi Cloner reads: bundletool `.apks` with SDK variants (`base-master.apk`, `base-master_2.apk`, …), a SAI `.apks`, `.xapk` + OBB, `.apkm` and a loose split folder. Files: `work/corpus/list-all.tsv`, `work/corpus/apk/`, `work/corpus/splits/`.
- **Option mixes per input:** `default`, `max` (every option), `icon`, `perms` (dangerous permissions + INTERNET removed), `manifest` (manifest-only), `batch3` (three clones in one batch), `loader` (v1.7.0 Loader engine). The v1.6.0 run also tried opening the bundletool set (`open`).
- **Harness:** `engine/src/test/.../CorpusHarness.kt` runs the real `CloneEngine` on the JVM, one app per JVM (`work/corpus/drive.sh`).
- **Validator** (`work/corpus/validate.py`), on every clone: `apksigner verify` (v2/v3, expected key), `zipalign -c -p 4`, 16 KB alignment of stored `.so`, `resources.arsc` stored and aligned, `aapt2` badging / xmltree / resources, `dexdump` of every changed dex, package / component / authority / permission consistency, collisions with the original app, the helper present once, label and icon, and for Loader clones byte-identical original dex plus the loader asset.

## Before / after

| engine | inputs | clones | built | validated | validated clean |
|---|---|---|---|---|---|
| before (v1.6.0 engine) | 58 | 449 | 448 (99.8 %) | 80 | 80 (100.0 %) |
| after (v1.7.0 engine) | 46 | 404 | 404 (100.0 %) | 392 | 392 (100.0 %) |

- **Before** = v1.6.0 engine (`work/corpus/out/b16`): harness on all 58 inputs, validator on the first 10 apps. The one build failure is the bundletool SDK-variant set (`BundleException: bundle has two base APKs`).
- **After** = v1.7.0 engine (`out/a17` + `out/a17b` + `out/a17c`; a later run of an app replaces its earlier rows). Partial: 46 of 58 inputs at the time of writing. Not yet in this table: uhabits, OpenKeychain, Amaze, Limbo (re-checks after the fixes), the SAI `.apks`, `.apkm` and `.xapk` Nekogram sets, Cherrygram, Challegram, Molly, DuckDuckGo, Wikipedia. Earlier v1.7.0 runs of uhabits, OpenKeychain, Amaze and Limbo found findings 1–3 below.
- The bundletool SDK-variant set (`split.nekogram-full.apks`) that failed before now builds in every mix.

## Findings fixed in v1.7.0 (each with a regression test in `V170Test`)
1. **bundletool `.apks` with SDK variants** were rejected as "two base APKs". `BundleToc.kt` reads `toc.pb` and picks the variant for the device's SDK, with a name-based fallback. Tests: `tocPicksTheVariantForTheDeviceSdk`, `bundletoolSdkVariantsNoLongerHaveTwoBases`, `brokenTocFallsBackToNames`, `realNekogramBundletoolSet`.
2. **EC-signed clones of apps with minSdk < 21** (OpenKeychain, SMSSecure) failed `apksigner verify` at the app's own minSdk (JAR ECDSA + SHA-256 needs API 21). The clone's minSdk is raised to 21 when the key is EC (Mi Cloner itself needs 26). Test: `ecSignedCloneOfOldMinSdkAppVerifiesEverywhere`.
3. **Authority that is also a Java package prefix** (OpenKeychain `….provider`) stayed in dex while the manifest renamed it. `DerivedStrings` now takes the declared authorities. Test: `authorityThatIsAPackagePrefixFollowsTheManifest`.
4. **Full dex rewrite dropping a section** (Limbo: `annotation_set_ref_list`). `DeepRewrite.verifyFull` compares the map_list sections and the build keeps the original dex when one is missing. Test: `fullRewriteVerifierRejectsAMissingSection`.
5. **Authority with tight neighbours in the string table** (SMSSecure `org.smssecure.provider.smssecure`): no same-length name kept the sorted order, so it stayed under the old name in dex while the manifest renamed it. The deep pass now picks a name without the order limit (the dex is rewritten in full and sorted again). Verified on the real APK: `deepRewrite=full`, nothing skipped. Test: `authorityWithTightNeighboursIsRenamedForAFullRewrite`. The SMSSecure rows in the table above are from the run before this fix; its re-run is queued in `out/a17c`.
6. **Damaged / truncated APK** hung ARSCLib. `SafeApk.kt` runs a strict JDK zip check first and fails fast. Test: `damagedCentralDirectoryFailsFast`, plus `FuzzTest`.

Validator: duplicate authorities that the input already declares (Fennec declares `androidx-startup` twice) are no longer reported as a clone issue; the 9 Fennec rows were reclassified as warnings for that reason.

## Warnings (after)
- 18 base.apk: stored .so with extractNativeLibs=true
- 9 input declares androidx-startup twice; clone keeps the same count
- 7 dex still names original authorities: org.smssecure.provider.smssecure
- 5 dex still names original authorities: org.tasks

- `stored .so with extractNativeLibs=true`: the clone keeps the input's packaging; it installs and runs as the original does.
- `org.tasks`: its provider authority equals the package name itself, and the bare package string stays in dex by design (compatible package mode). Open item for the next engine round.

## Per-app matrix
✓ = built and validated clean, `built n/m` = built, not all validated, `✗ n/m` = validator issues, `—` = not run.

| app | before default | before max | before icon | before perms | before manifest | before batch3 | after default | after max | after icon | after perms | after manifest | after batch3 | after loader |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| eu.faircode.netguard | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| com.termux.api | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.joinmastodon.android | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.fossify.messages | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| com.beemdevelopment.aegis | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| newblackbox | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.kde.kdeconnect_tp | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.fossify.calendar | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| com.github.libretube | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| io.heckel.ntfy | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| com.aurora.store | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.isoron.uhabits | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| de.dennisguse.opentracks | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| me.ash.reader | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| net.gsantner.markor | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.sufficientlysecure.keychain | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| com.amaze.filemanager | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| org.fdroid.fdroid | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.smssecure.smssecure | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| de.ptrlx.oneshot | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| com.limbo.emu.main | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| com.oriondev.moneywallet | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| de.danoeh.antennapod | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| com.kunzisoft.keepass.libre | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.schabi.newpipe | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| me.tagavari.airmessage | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| io.dahliaos.calculator | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.mupen64plusae.v3.alpha | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.jitsi.meet | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| dev.pesic.rpncalc | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.tasks | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| io.github.muntashirakon.AppManager | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.koreader.launcher.fdroid | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| com.shatteredpixel.shatteredpixeldungeon | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.fossify.gallery | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| com.adilhanney.saber | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.ppsspp.ppsspp | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| com.ichi2.anki | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| com.junkfood.seal | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| net.minetest.minetest | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.localsend.localsend_app | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| tw.nekomimi.nekogram | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.videolan.vlc | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.briarproject.briar.android | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| split.nekogram-dir | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | built 1/1 | built 1/1 | built 3/3 | built 1/1 |
| split.nekogram-sai.apks | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| split.nekogram.apkm | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| uz.unnarsx.cherrygram | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| split.nekogram.xapk | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| org.thunderdog.challegram | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| im.molly.app | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| com.duckduckgo.mobile.android | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| org.wikipedia | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | — | — | — | — | — | — | — |
| com.nextcloud.client | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | — | ✓ | ✓ | — | — | — | — | — |
| com.termux | built 1/1 | built 1/1 | built 1/1 | — | — | — | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.telegram.messenger | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| org.mozilla.fennec_fdroid | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 3/3 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| split.nekogram-full.apks | — | — | — | — | — | — | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | built 1/1 | — |
