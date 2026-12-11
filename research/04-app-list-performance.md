# 04 — App-list performance (2026-12-05, for v1.0.1)

Problem seen on the user's phone (Xiaomi/HyperOS, 253 user apps): ~1 s white window at cold start, then ~5 s of
skeleton before the grid appears.

## Why v1.0.0 was slow (code audit)
`InstalledApps.load()` did, **sequentially, for every package**:
- `getLaunchIntentForPackage()` for every system app (hundreds of binder calls) just to filter system apps;
- `getPackageInfo(pkg, 0)` per app (one binder call each, only for versionCode/name);
- `loadLabel()` per app (opens each APK's resources — the classic slow call, 0–250 ms each on cold caches);
- `File.length()` for every base + split APK;
- sort, then emit everything at once. Nothing cached between launches; icons via `DrawablePainter` on full-size drawables.
Theme had no splash → plain window background shown until Compose's first frame.

## What other apps do
| Source | Technique |
|---|---|
| AOSP Launcher3 / Lawnchair ([IconCache](https://android.googlesource.com/platform/packages/apps/Launcher3/+/master/src/com/android/launcher3/icons/IconCache.java), [AOSP internals ch.49](https://aospbooks.github.io/aosp-internal-book/49-launcher3)) | One `LauncherApps.getActivityList(null, user)` call; label **and** icon cached in a SQLite DB (`app_icons.db`) keyed by component + lastUpdateTime; memory cache in front; only changed packages re-read; bulk DB queries ([commit "Improve all apps loading times"](https://android.googlesource.com/platform/packages/apps/Launcher3/+/dccfe04a3ab89c3417d7a32938e4ae598bdbae42%5E%21/)). |
| App Manager ([DeepWiki](https://deepwiki.com/MuntashirAkon/AppManager/2.1-package-management-system)) | Caches app metadata in a Room DB, shows it immediately, refreshes in background. |
| Hail ([issues #97/#101/#102](https://github.com/rahaaatul/Hail/issues/102)) | Cache-first `AppMetaCache` + disk `AppIconCache`; their bug reports warn against unbounded per-app coroutines and against re-querying everything on every resume. |
| Shelter ([ShelterService](https://github.com/PeterCxy/Shelter/blob/master/app/src/main/java/net/typeblog/shelter/services/ShelterService.java)) | Plain `getInstalledApplications` + per-app `getLaunchIntentForPackage` + `loadLabel` on one thread — the slow pattern we had. |
| Attic, MaterialFiles, [zhanghai/AppIconLoader](https://github.com/zhanghai/appiconloader/) | Icons never loaded in the data layer; a Coil/Glide fetcher loads them per visible row, cached by package (+version). |
| [Stack Overflow: loadLabel slow](https://stackoverflow.com/questions/31188658/why-is-resolveinfo-loadlabel-so-ridiculously-slow) | `loadLabel` is the bottleneck; cache labels and correct them in background. |
| Android docs ([Compose perf](https://developer.android.com/develop/ui/compose/performance), [best practices](https://developer.android.com/develop/ui/compose/performance/bestpractices), [lists](https://developer.android.com/develop/ui/compose/lists), [splash](https://developer.android.com/develop/ui/views/launch/splash-screen), [baseline profiles](https://developer.android.com/develop/ui/compose/performance/baseline-profiles)) | Release + R8 (full mode is default since AGP 8), stable `key` + `contentType` in lazy layouts, keep item lambdas cheap, `installSplashScreen()` + `setKeepOnScreenCondition` for small data, baseline profiles ≈30 % faster from first launch. |

## Options compared
| Option | Verdict |
|---|---|
| Disk cache of the list (labels + flags), show instantly, refresh in background | **Yes** — biggest win for every launch after the first. JSON file (≈250 rows, tiny) instead of Room/SQLite: no new dependency, one read. |
| Bulk `getInstalledPackages(0)` instead of `getInstalledApplications` + per-app `getPackageInfo` | **Yes** — one binder call returns versionCode/versionName/lastUpdateTime + ApplicationInfo for all apps. |
| Launcher set from one `queryIntentActivities(MAIN/LAUNCHER)` (≈ `LauncherApps.getActivityList`) | **Yes** — replaces hundreds of `getLaunchIntentForPackage` calls. |
| Labels: reuse cached label when lastUpdateTime + locale unchanged; otherwise `loadLabel` in parallel (bounded, 4 workers) | **Yes**. Chunked emission on true first launch so rows appear progressively. |
| Icons: per-visible-item, rendered once to a bitmap at display size, memory `LruCache` (byte-sized) + disk WebP cache keyed by pkg + lastUpdateTime, bounded IO parallelism | **Yes** (Launcher3 model). Coil 3 + custom Fetcher would also work, but adds a dependency for what is ~100 lines here. |
| Paging 3 | **No** — 250–500 items fit in memory; `LazyVerticalGrid` already virtualises. Paging adds complexity for no gain. |
| Lazy grid hygiene: stable keys, `contentType`, `@Immutable` item model, filtering off the item lambdas | **Yes**. |
| Package add/remove/replace broadcast → incremental refresh | **Yes** (dynamic receiver while the app process lives). |
| core-splashscreen with themed background, keep until cached list is ready (≤ 500 ms cap) | **Yes** — removes the white flash. |
| R8 full mode | Already on (AGP 9 default, `proguard-android-optimize.txt`). Resource shrinking stays **off** (arm64 aapt2 bug). |
| Baseline profile | Real Macrobenchmark generation needs a device/emulator → not possible here. Shipped a hand-written `baseline-prof.txt` covering the app's own package (wildcard rules) on top of Compose's bundled profile; profileinstaller applies it on install. Replace with a generated one when a device is available. |

## Expected result
- 2nd+ launch: splash → grid with labels from disk cache in the first frame(s) (cache read ≈ 10–30 ms for 250 rows);
  icons from disk WebP (≈1–2 ms each, only visible ones). Background refresh only re-reads labels of updated apps.
- 1st launch after install/update: one bulk PM call (~50–150 ms) + parallel labels; first chunk visible after ~40 apps.
  Expect ≈ 0.7–1.5 s total instead of ~5 s (estimate, not measured on device). Timing is logged under tag `MiClonerPerf`
  (`adb logcat -s MiClonerPerf`).
