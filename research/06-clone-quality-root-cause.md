# 06 — Why Plus Messenger clones were bad and why data import failed (root cause + fix, v1.2.1)

Date: 2026-12-06 · Device report: Xiaomi 22101320G, HyperOS, English UI · App: Plus Messenger 13.4.3.0 (`org.telegram.plus`, vc 22790)

## 0. Summary

| # | Root cause | Evidence | Fix in 1.2.1 |
|---|---|---|---|
| 1 | **resources.arsc was re-encoded by ARSCLib** whenever the package was renamed. For tables built with **sparse type encoding** (Plus Messenger) ARSCLib 1.4.0 rewrites each `ResTable_typeSpec` with entryCount = *number of present entries* instead of *highest index + 1*. | Plus base table 1 801 572 → 1 584 664 bytes. `string` spec 65 535 → 13 352 entries (12 961 of 13 352 strings now lie past the spec), `drawable` spec 2 600 → 556 (712 of 1 022 drawables past it). Type chunks were also reordered. `aapt2 dump resources` cannot show this (it prints the same entries), a chunk-level diff does (`work/probe/arsc.py`). | Table is **never re-encoded**: `ArscPatcher` writes the new package name into the 128-char name field in place; everything else stays byte-identical (verified: 7 bytes differ, all inside the name field). |
| 2 | **Icon entry id collided with split-only resources.** The new drawable got `base max id + 1`. Density splits define ids the base does not have. | Plus: icon got `0x7f080a28` = `drawable/widget_bg` in `config.*dpi` splits (11 split-only ids above the base max). The base also had a dangling style ref `TMessages.AppWidget.Background → @0x7f080a28`, which after cloning pointed at the clone icon. | Icon index = max spec count across base **and every split** (Plus: `0x7f080a33`). Entry appended byte-exactly (new pool strings at the end, spec extended, new dense type chunks after the type's last chunk). |
| 3 | **Every `android:icon`/`roundIcon` in the manifest was overwritten** (≥ 30 in Plus: alternate launcher icons, aliases, services). | Manifest diff of the 1.2.0 output. | Only the app icon, components that used the *same* icon, and launcher entries enabled by default are changed. |
| 4 | **Hard-coded authorities in dex** still pointed at the original app. 1.2.0 renamed providers only in the manifest. | Plus dex strings: `org.telegram.plus.provider` (FileProvider; ~25 call sites: camera, attach, share, open file, PhotoViewer, ProfileActivity…), `org.telegram.plus.notification_image_provider` (notification images), `org.telegram.plus.plus_provider` (PlusContentProvider), `content://org.telegram.plus.android.provider.content/{theme,uri,name,newname}`. Official Telegram has the same pattern (`org.telegram.messenger.web.provider`, `…notification_image_provider`). With the original installed, these calls resolve to the original app's provider (no access to the clone's files) or fail. | **Same-length, order-preserving dex string rewrite** (`DexStrings`): each such authority gets a replacement of identical length that still sorts between its neighbours in every dex (e.g. `org.telegram.plus.provider → org.telegram.plus.providwa`), written in place; string ids/indices/offsets untouched; Adler-32 + SHA-1 recomputed. Manifest uses the same name. For androidx FileProvider ≥ core 1.7 (detected by its `mAuthority is null…` message) the package-based name is kept as a second authority (`C;newpkg.provider`) so code using `getPackageName()+".provider"` also works. |
| 5 | **`helper_died: null` on import** = the 1.2.0 helper killed its own process 600 ms after `end`. The import runs right after the safety backup's `end`; on a small target clone the backup + verify finish in < 600 ms, Mi Cloner re-acquires the *still-alive* helper, starts streaming, then the delayed kill fires → `DeadObjectException` (message null). | `DataProvider.endSession(exitSoon=true)` → `postDelayed(killProcess, 600)` unconditionally; `AppDataManager.confirmImport` → `safetyBackup()` (export + `end`) → `importFrom()` immediately. The error text was `"helper_died: " + e.message` with `e.message == null`. | Helper: delayed exit after 5 s **only if no new session began** (generation counter). Mi Cloner: waits 1.5 s after the safety backup (fixes clones that still carry the 1.2.0 helper), re-acquires once on `DeadObjectException` for idempotent calls, and every error carries class + message + stack trace (helper's own trace included) into Diagnostics. |
| 6 | **Restore fence could lock a clone out for 15 min**: a helper that died mid-session left `.micloner_fence` with a 15-min TTL, and the injected factory kills every app process while it is active → the clone "opens and closes" (barely works). | `Fence.TTL_MS = 15 min`, refreshed every 10 s. | TTL 90 s (still refreshed every 10 s by a live helper). Factory does nothing in isolated / app-zygote processes (Plus has `:widgets` with `useAppZygote` + `zygotePreloadName`). |
| 7 | **False "another phone" warning** and wrong Keystore wording. installId lived in SharedPreferences (`apply()`), lost on reinstall/clear; keystore warning was tied to "other phone" only. | Screenshots: same phone, same model → "Exported on another phone or Mi Cloner install" + "phone-bound keys on the other phone". | installId in `noBackupFilesDir` written synchronously, plus `ANDROID_ID` + model match (new files). "Another phone" only when it surely is; Keystore warning shown for *another phone* or *another clone* (keys belong to one app uid) with correct wording; nothing for same clone/same phone. |

What we checked and is **not** a cause:
- **Renaming the table package name** itself is correct and must stay: AGP builds tables whose package = applicationId, and `Resources.getIdentifier(name, type, getPackageName())` (used by many apps/SDKs) only resolves when table package == manifest package (AssetManager2 compares the package name). The damage came from *how* it was renamed (full re-encode), not from renaming.
- **ARSCLib round trip without edits** is byte-identical (lazy; same SHA-256 for all three Plus APKs).
- **Manifest re-encoding by ARSCLib**: the 1.2.0 manifest diff (aapt2 `xmltree`) shows only the intended fields (package, permissions, authorities, taskAffinity, icons/label, factory/provider for the helper). Class names stay absolute against the original package; Plus has no relative names (`classNamesMadeAbsolute=0`).
- **Zip/signature**: arsc stored + aligned, `zipalign -c -P 16 4` OK, apksigner OK (v3; v2 omitted by apksig because minSdk 32), `.so` compressed exactly like the original (extractNativeLibs=true).

## 1. Method

Inputs (`web/downloads/apks/`): Plus Messenger 13.4.3.0 XAPK from APKPure (`org.telegram.plus.apk` + `config.arm64_v8a.apk` + `config.mdpi.apk`; the phone has `config.xxhdpi` instead of mdpi — same ids), official Telegram (`telegram.org/dl/android/apk`, `org.telegram.messenger.web`, 97 MB universal).

Harness (kept in the repo):
- `engine/src/test/.../RealApkProbe.kt` + Gradle task `:engine:probeRealApk` (`REAL_APK_DIR`, `OUT_DIR`): ARSCLib round trip with no edits, then the real engine twice (plain; label + icon + data helper, as the app calls it).
- `work/probe/arsc.py` (chunk-level resources.arsc diff: pools, specs, type chunks), `work/probe/verify.py` (byte diff of arsc, spec counts, `aapt2 dump resources` diff, dex byte diff, entries added/removed), `work/probe/dexstrings.py` (dex string table), ARSCLib smali dump for call sites, AOSP `LoadedArsc.cpp` / `AssetManager2.cpp` (main) for runtime semantics.

## 2. Resource table (cause 1, 2)

1.2.0 output vs original (Plus base):
```
('package', 1252084 → 1035176)
('spec', 8 drawable, 2600 → 556)      # 712 drawables past the spec
('spec', 15 string, 65535 → 13352)    # 12 961 strings past the spec
type chunks of types 5/6/7/8 reordered (same configs)
```
Runtime meaning (AOSP `LoadedArsc.h`): `TypeSpec::GetFlagsForEntryIndex()` returns **0** for an index ≥ spec entryCount. The value is still found (`AssetManager2::FindEntryInternal` does not bound-check against the spec), but its *configuration flags* are gone: `TypedValue.changingConfigurations` = 0, bag cache / drawable cache are not invalidated on configuration changes (night mode, density, locale, orientation), and the PUBLIC flag is lost. Sparse encoding is used by apps built with aapt2 `--enable-sparse-encoding`/resource optimisation (Plus: every type has FLAG_SPARSE). Official Telegram's table is dense, so this part does not reproduce there — it is app-dependent, which is why some clones looked fine and Plus did not.

1.2.1 output (Plus base, plain clone): same length, 7 differing bytes (all inside the package-name field), all spec counts equal, `aapt2 dump resources` differs only in `Package name=`. Splits: same. With icon: one entry appended at `0x7f080a33` (above split max 2611), drawable spec 2600 → 2612, all other specs identical.

## 3. Dex (cause 4)

Strings in Plus dex that equal an authority or a `content://authority/…` URI and their replacements (deterministic per clone package; checked against `PackageManager.resolveContentProvider` on the phone so two clones never share one):
```
org.telegram.plus.provider                  → org.telegram.plus.providwa          (classes2, classes3)
org.telegram.plus.notification_image_provider → …notification_image_providqc     (classes2)
org.telegram.plus.plus_provider             → org.telegram.plus.plus_providpd     (classes)
content://org.telegram.plus.android.provider.content/{name,newname,theme,uri}
                                            → …provider.conte0k/…                 (classes3)
```
Each patched dex: same size, only the replaced characters + header differ (2 / 4 / 10 bytes), checksum and SHA-1 valid, string table still strictly sorted, `d8` re-dexes each file without error.

Not rewritten (reported in Diagnostics): the bare package name as a code constant. Plus builds `"org.telegram.plus" + ".provider"` in 6 places and passes `"org.telegram.plus"` to its push registration; replacing a bare package string is unsafe in general (same string is used for `getPackageInfo`, Play links, reflection prefixes). Those 6 paths may still reach the original app. A full fix needs a same-length clone package name (App Cloner style) — not possible for existing `.cloneN` clones without losing data.

## 4. How mature tools do it (for the record)

- **App Cloner** (closed source): default mode injects its own dex and hooks; "Manifest cloning mode" = manifest only; "Skip native libraries" option implies it also rewrites package strings inside `.so`; developer options "Package name check workaround", "Return original package name" (2.17: hooks `getPackageName()` by stack trace). Always merges App Bundles into one APK. (appcloner.blog: App Cloner Overview, Hex patcher, infosec.exchange/@appcloner.)
- **REAndroid APKEditor** (ARSCLib author) discussion #26: lists exactly our failure classes — relative class names, authorities/permissions without package pattern, hard-coded strings in dex, strings in resources/assets.
- **aapt `--rename-manifest-package`** / Apktool: manifest-only rename, relative names made absolute against the old package (what 1.2.0 did for the manifest).
- **Virtual containers** (VirtualApp/NewBlackBox, Parallel Space) hook package name/paths at runtime instead of repackaging; Shelter/Island use a work profile (Mi Cloner's Sandbox) — the only route for apps that check their signature.

Decision for Mi Cloner: keep repackaging, but (a) never re-encode resources.arsc, (b) collision-free icon id, (c) narrow icon edits, (d) same-length in-place dex rewrite for hard-coded authorities only, (e) diagnostics so the next real-device failure comes with a log.

## 5. Data import (cause 5–7) — details

Timeline of the failed import (1.2.0): check file (OK) → confirm → `safetyBackup()` = `exportOne()` (helper begin/export/**end → kill in 600 ms**) → verify backup → `importFrom()` acquires provider (same, dying process) → `begin("import")` OK → stream → process killed → write EPIPE → `client.commit()` throws `DeadObjectException` (null message) → UI "helper_died: null", previous data kept (journal never committed — the safety design worked).

Same-phone warning: `installId` from `SharedPreferences("data_ops")` created lazily with `apply()`; a reinstall/clear-data between export and import (or a lost async write) makes the same phone look foreign; the Keystore warning was conditioned on that. In 1.2.1 Keystore warnings depend on *other phone or other clone* (Keystore keys belong to one uid; importing Plus 1 → Plus really does lose Plus 1's keys).

## 6. Verification status

Verified here (JVM, no device): all 27 engine tests pass (incl. new `CloneQualityTest`: arsc byte-exact except name; append keeps every existing value; icon above split-only ids; manifest diff only expected attributes; dex rewrite valid/ordered/checksummed; neighbour handling; fence TTL), real-APK probe on Plus 13.4.3.0 and official Telegram web build (telegram.org) (aapt2 dump, apksigner, zipalign, d8).

Not verified (no `/dev/kvm`, ARM64 host without emulator support; Cuttlefish/redroid need KVM/binder): launching original vs clone, UI comparison, export→import on Android. First on-device check list: open the rebuilt Plus clone, send a photo from camera + gallery, share a file out, receive a notification with avatar, rotate/toggle dark mode, then export Plus 1 → import into Plus 1 and into Plus.
