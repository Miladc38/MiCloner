# 09 — Gap analysis: what Mi Cloner still lacks vs. other cloners, APK editors and app managers (v1.3.x → v1.4 input)

Date: 2026-12-06 (Asia/Tehran). Research only — no code in `micloner/` was touched (v1.3.1 is being built there in parallel).
Baseline read first: `micloner/README.md` (v1.3.0 changelog + "Not done yet"), `ROADMAP.md`, `CHECKLIST-overnight-2026-12-06.md`,
`research/02`, `research/07`, `research/08`, and the v1.3.1 scope given in the brief (compact compatibility warnings, version name/code,
min/target SDK, install location, debuggable / allowBackup / largeHeap and other manifest quick-edit fields). Nothing below repeats those.
A quick read-only look at the app source confirmed what is **absent today**: no sort/favourites in `AppsScreen.kt` (only search + 4 tabs),
no `TileService`/`AppWidget`/onboarding/changelog screen, no `WindowSizeClass`, only ~4 `contentDescription`s, manifest has **no
`INTERNET`** and only a `VIEW content:// application/vnd.android.package-archive` filter (no `SEND`, no bundles), `ShizukuShell` whitelist
= `pm grant|revoke`, `cmd appops set`, `cmd deviceidle whitelist` only, clone icons are flattened PNGs per density (no adaptive/monochrome).

---

## خلاصهٔ فارسی برای میلاد

- **کار تکراری نکردم:** همهٔ گزینه‌های ۱.۳.۰ (۲۶ گزینهٔ منو، پروفایل دستگاه، کلید جدا، خروجی داده، Shizuku، قفل، گروه، پشتیبان) و فیلدهای مانیفست ۱.۳.۱ کنار گذاشته شدند. فقط چیزهایی آمده که واقعاً نداریم.
- **مهم‌ترین کمبود کیفیتی:** وقتی کلون باز نمی‌شود، الان دلیلش را نمی‌فهمیم. پیشنهاد: «گزارش کرش از داخل خود کلون» (بدون هوک، با همان استاب فعلی) + دکمهٔ «اجرای آزمایشی / چرا باز نمی‌شود؟» با Shizuku (مثل TwinnDroid).
- **آیکون‌ها زیباتر و استانداردتر:** آیکون کلون الان یک عکس PNG ثابت است؛ پیشنهاد خروجی **آیکون تطبیقی (Adaptive) + لایهٔ تک‌رنگ (Themed icons اندروید ۱۳+)** و **انتخاب آیکون از آیکون‌پک‌های نصب‌شده** (کاری که App Cloner دارد).
- **دریافت APK راحت‌تر:** «اشتراک‌گذاری به Mi Cloner» از تلگرام/مرورگر، و پشتیبانی از ‎.apks / .xapk / .apkm‎ (از ROADMAP مانده). بدون اضافه کردن مجوز اینترنت.
- **خروجی و اشتراک APK کلون** (تک‌فایل یا بستهٔ ‎.apks‎) مستقیم از کلون نصب‌شده؛ با فایل ‎.mcdata‎ می‌شود کلون را به گوشی دیگر برد.
- **فریز کلون‌ها با Shizuku** (مثل Hail/Shelter) برای باتری، و میان‌بر «باز کردن و آزادسازی».
- **به‌روزرسانی خودکار کلون‌ها در پس‌زمینه با Shizuku** (اختیاری، خاموش به‌طور پیش‌فرض) + «این نسخه را رد کن / نسخه را ثابت نگه دار».
- **برگشت (Rollback):** نگه داشتن APK قبلی و برگرداندن کلون به نسخهٔ قبل اگر به‌روزرسانی خراب بود؛ و «کلون‌های حذف‌شدهٔ اخیر» برای برگرداندن با همان داده.
- **قالب کلون (Template):** ذخیرهٔ کل تنظیمات یک کلون و استفادهٔ دوباره، و یک قالب پیش‌فرض برای کلون‌های تازه.
- **رابط کاربری:** مرتب‌سازی و علاقه‌مندی‌ها در فهرست برنامه‌ها، یادداشت برای هر کلون، صفحهٔ «جزئیات برنامه / چه چیزی تغییر کرد»، «تازه‌ها» بعد از هر نسخه، میان‌برهای خود Mi Cloner، راهنمای اولین اجرا، و یک دور دسترس‌پذیری.
- **خبر مهم:** گوگل از ژانویهٔ ۲۰۲۷ تأیید هویت توسعه‌دهنده را جهانی می‌کند؛ کلون‌ها «ثبت‌نشده» حساب می‌شوند. طبق صفحهٔ رسمی گوگل این بررسی روی گوشی‌هایی که **در کشورهای تحریم‌شده** هستند اجرا نمی‌شود و نصب با ADB (یعنی Shizuku) هم معاف است؛ پس مسیر Shizuku باید محکم بماند.

---

## 0. Method and source legend

- **[O]** = page opened and read in this session. **[E]** = search excerpt only (weaker; site unreachable or not opened).
  **[L]** = earlier local research (`research/02/07/08`) or our own source tree.
- Columns: **Value** to Milad (H/M/L — weighted by what he asked for: beautiful UI, research-backed, Telegram/Plus clones, HyperOS phone, Iran);
  **Effort** S (≤1 day), M (2–4 days), L (week+); **Feasibility** in *our* architecture (manifest/arsc/dex patch at build time, injected
  plain-Java stub with `appComponentFactory`, Shizuku whitelisted shell, Compose host app); **Risk** = what can break.

---

## 1. Missing-feature table

### 1.1 Getting APKs in / out

| # | Feature | Who has it | Value | Effort | Feasibility in Mi Cloner | Risk | Src |
|---|---|---|---|---|---|---|---|
| 1 | Import `.apks` / `.xapk` / `.apkm` bundles (+ "Open with") | TwinnDroid, App Manager, Apktool M, APKEditor, AC | H | M | Unzip → existing split pipeline (all splits in one session). Already on ROADMAP "Not done". | Encrypted old `.apkm` (needs unapkm) → reject with message; XAPK OBB not copied (see #31). | O3, O4, O7, E1 |
| 2 | Receive APK/bundle from the share sheet (Telegram, browser, file manager) | (common; AC/TwinnDroid via picker) | H | S | Add `ACTION_SEND` + `VIEW` filters for apk/apks/xapk/apkm MIME + `*/*` with path check; reuse "From APK" flow. | Some senders give `application/octet-stream` → sniff zip + `AndroidManifest.xml`. | [L] manifest |
| 3 | Export / share a clone's APK (single `.apk`, or `.apks` = base+splits, original split signatures = ours) | TwinnDroid ("Extract"), App Manager ("Share APK", "Back up APK") | H | S | Read installed clone's `applicationInfo.publicSourceDir` + `splitPublicSourceDirs` (world-readable) → SAF `CreateDocument` or `FileProvider` share. No rebuild, no extra storage. | None for `.apk`/`.apks`. A *merged* single APK needs an arsc merge (the class of bug in research/06) → Later #30. | O3, O4 |
| 4 | Download APK from a URL | AC ("Add APK from … URL") | M | S–M | Needs `INTERNET` — Mi Cloner has none today (privacy posture). #2 covers the real use (Telegram/browser). | Adds first network permission. **Decision for Milad.** | O1, [L] 02 |
| 5 | Download from Google Play inside the app | AC 4.0 ("Add APK from Play Store") | L | L | Requires Google account tokens/device check-in; fragile, ToS issues. | High. → Not planned (§4). | O2 |
| 6 | APK info / details sheet: package, version, min/target SDK, signer SHA-256 + scheme, installer, splits, ABIs, sizes, permissions, component counts, `.so` list | App Manager, APK Editor Studio ("Signature Viewer"), Apktool M quick-edit info, APKEditor `info` | M | S–M | `PackageInfo` + `ApkReader` (engine) + apksig `ApkVerifier` for scheme v1/v2/v3. | None (read-only). | O4, O7, O8, E1 |
| 7 | "What changed" diff for a clone (manifest/arsc/dex/res-xml edits) | APK Editor Studio (manifest editor), MT (compare) | M | S | Render the existing per-clone `PatchReport`/Diagnostics "Clone builds" summary as a readable list in the clone sheet. | None. | O8, E2, [L] README |
| 8 | Tracker / library scan (read-only list) | App Manager ("Scan for trackers and libraries") | M | M | Class-prefix signatures over dex string ids (we already walk dex). Show only; feeds #26. | Signature DB licence — write our own small list (Firebase, Facebook, AppsFlyer, Adjust, …), don't copy Exodus data blindly. | O4 |
| 9 | Export clone list as CSV | AC 4.0 ("Export app details") | L | S | From `CloneRecord` list. | None. | O2 |

### 1.2 Icon, name, launcher

| # | Feature | Who has it | Value | Effort | Feasibility | Risk | Src |
|---|---|---|---|---|---|---|---|
| 10 | **Adaptive icon output** (foreground/background layers, OEM mask, launcher motion) + **monochrome layer** for Android 13+ themed icons | Android platform; Apktool M (replace adaptive/vector icons) | **H** | M | Engine: add `res/mipmap-anydpi-v26/mc_ic.xml` (binary `<adaptive-icon>` built with ARSCLib's XML encoder) + two/three new drawable entries via `ArscPatcher` append (already used for the PNG icon). Keep PNG configs for < 26. | Launcher icon cache (needs re-launch); arsc append must stay above split ids (rule from 1.2.1). Our 8 fixed shape masks become "Fixed shape" mode. | O13, E1, [L] README |
| 11 | Icon from installed **icon packs** (ADW `appfilter.xml`) | AC (since 1.4.13), every 3rd-party launcher | **H** | S–M | `queryIntentActivities` for `org.adw.launcher.THEMES`, `org.adw.ActivityStarter.THEMES`, `com.novalauncher.THEME`; parse `res/xml/appfilter.xml` (or `assets/`), map `ComponentInfo{pkg/act}` → drawable, render into existing `IconStyle` pipeline. `QUERY_ALL_PACKAGES` already held. | Packs without a match → offer full grid picker. | [L] 02, E3 |
| 12 | Extra launcher icons / shortcuts to inner activities | AC ("Add launcher icons", "Add launcher icon shortcuts"), App Manager ("Create shortcuts of activities") | M | M | Pinned shortcut to an **exported** activity of the clone via `ShortcutManager` (same mechanism as the lock gate). | Non-exported activities would need `exported=true` at build → only with a warning. | O1, O4 |
| 13 | Rename in every locale / edit other strings of the clone | MT ("Arsc translate mode"), Apktool M (translation), APK Editor Studio (title editor) | M | M–L | Append new string to the arsc global pool and re-point the entry (same technique ArscPatcher uses for the icon) — no full re-encode. | arsc corruption class from research/06 if done with ARSCLib re-encode → only via the append path; test on Plus. | E1, E2, O8 |
| 14 | Clone notes / description | AC ("Clone description"); left out of 1.3.0 checklist | M | S | `CloneRecord.note`, shown in sheet + search. | None. | O1, [L] checklist |

### 1.3 Clone lifecycle, quality, safety net

| # | Feature | Who has it | Value | Effort | Feasibility | Risk | Src |
|---|---|---|---|---|---|---|---|
| 15 | **Crash report from inside the clone** (uncaught exception → file → Mi Cloner) | AC ("Report app issue", Logcat viewer), TwinnDroid ("Why won't it start?") | **H** | M | Stub (`StubFactory`) installs a chained `Thread.setDefaultUncaughtExceptionHandler` (standard API, not a hook) writing to `noBackupFilesDir/micloner/crash/`. Mi Cloner pulls it through the existing signature-guarded helper provider; shows in Diagnostics + clone sheet. | Must always chain to the previous handler (keeps the app's own Crashlytics/system dialog). Native crashes not caught → #16. | O1, O3, [L] README |
| 16 | **Test launch / "Why won't it start?"** with Shizuku (start clone, read crash buffer, explain in words) | TwinnDroid | **H** | M | New fixed (non-free-form) Shizuku ops: `am start -W -n <clone>/<act>`, `pidof <clone>`, `logcat -d -b crash,main -v threadtime -t 2000` filtered in-app by pid/package; classifier maps to: signature check, anti-tamper lib, missing class/split, permission denied, `SecurityException` on provider, UnsatisfiedLinkError. | logcat volume; keep read-only and pkg-filtered. | O3 |
| 17 | **Freeze / unfreeze clones** (and "unfreeze & open" shortcut) | Hail, Shelter, Island, App Manager (root/ADB), TwinnDroid sandbox | H | S–M | Shizuku: `pm disable-user --user <u> <clone>` / `pm enable`, or `pm suspend`/`unsuspend` ("Pause": grey icon, notifications hidden). Hail's table: Shizuku(adb) can disable + suspend, not hide. Only for recorded clones. | Suspend does not stop background work (Hail note) → offer "Freeze (stops everything)" as default. | O5, O9, O4 |
| 18 | **Auto-update clones in background** (Shizuku) | TwinnDroid ("Auto-update in background") | H | S | `UpdateCheckWorker` (6 h) already detects; when Shizuku connected + setting on, enqueue to `CloneCoordinator` (silent install path exists). | Unattended rebuild of a broken new original → pair with #19 rollback + notify result. | O3, [L] README |
| 19 | **Keep previous APK + rollback** ("Safe update / revert") | AC (add-on), ROADMAP open item | H | M | Before an update, copy the installed clone's APK set (from `publicSourceDir`) to `files/rollback/<id>/` (keep 1). Rollback = re-sign the old set with versionCode = current+1 (v1.3.1 adds versionCode editing) and install as update — no downgrade flag needed. | App data written by the newer version may not open in the older one → strong warning + offer `.mcdata` safety export first. | [L] 02, [L] ROADMAP |
| 20 | Skip this version / pin a clone's version | AC ("clones don't auto-update" as a selling point) | M | S | `CloneRecord.skipVersionCode`; `UpdateMonitor` ignores it; badge "pinned". | None. | O1 |
| 21 | **Recently deleted → restore with data** | (pattern; Canta "detects previously uninstalled apps") | M | S | Keep the record + key 30 days after uninstall; rebuild from the original with the same key. Our default `hasFragileUserData` (keep data on uninstall) means the data re-attaches if the user chose "keep data". | Verify on HyperOS that kept data re-attaches for same signer; if the user didn't keep data → empty clone. | O6, [L] README |
| 22 | Activity history (built / updated / deleted / exported / imported, with result) | App Manager (op history in profiles/logs), AC usage | M | S | List view over `DiagnosticsLog` events (already persisted) grouped by day. | None. | O4 |
| 23 | Re-grant runtime permissions after a data import | README "Not implemented" | M | S | Call existing `PostInstall` "same permissions as original"/saved choices after import commit (Shizuku); otherwise list what to grant. | None. | [L] README |
| 24 | Create clone from a `.mcdata` backup (new clone + data in one go) | README "Not implemented"; AC "Bundle app data" | M | M | Rebuild from original with fresh package, then existing import path (warn "other clone"). | Keystore-bound data (already warned). | O1, [L] README |
| 25 | Clone **templates** (whole config: options, icon style, naming, profile mode, key mode) + default template | AC ("Save / backup clone settings", "default settings", "privacy presets") | H | S–M | We have icon `StylePreset` + 3 built-in switch presets; add `CloneTemplate` (JSON of `CloneOptions` + `IconStyle` + flags) in DataStore and backups. | Template made on another Android version may set options that show "no effect" → status chips already handle it. | O1, [L] README |
| 26 | Component editor for a clone (disable activities/services/receivers/providers at build time; pre-select trackers from #8) | App Manager (root "block components"), AC ("Disable … components") | M | M | We own the manifest: `enabled=false` at build (same path as widgets/QS tiles in 1.3.0); or Shizuku `pm disable <pkg>/<cls>` at runtime. | Breaking the app; never offer licence/integrity components (boundary). | O4, O1 |

### 1.4 Containers, profiles, sandbox

| # | Feature | Who has it | Value | Effort | Feasibility | Risk | Src |
|---|---|---|---|---|---|---|---|
| 27 | **Spaces** (Android clone profiles via Shizuku; unmodified apps, original signature) | TwinnDroid | M | L | research/07 C.3 already lists it. OEM limits (S25U 1, Moto 5, some 0). | Hidden-API; HyperOS support unknown. | O3, [L] 07 |
| 28 | Sandbox extras: auto-freeze on screen lock, "wake & open" shortcuts, block copy/paste & sharing-in, file shuttle, reset app data | TwinnDroid, Island/Insular, Shelter | M | M | DPM APIs inside the profile (we are profile owner): `setPackagesSuspended`/hidden, cross-profile clipboard policy, `clearApplicationUserData` (API 28 DPM). | Profile-owner API differences per OEM. | O3, O9 |
| 29 | Virtual container (run without installing; unlimited) | VirtualApp, NewBlackbox, TwinnDroid Lab | L | L | Not our architecture; Lab must target SDK 28 → Play Protect "unsafe app blocked"; apps share one identity. | High. → Not planned. | O11, O3 |

### 1.5 Host-app UX

| # | Feature | Who has it | Value | Effort | Feasibility | Risk | Src |
|---|---|---|---|---|---|---|---|
| 30 | Merged single-APK export of split apps ("antisplit") | Apktool M, TwinnDroid ("Merged"), APKEditor `merge` | L | M | Needs resources.arsc merge across splits → exactly the ARSCLib re-encode risk of research/06. | High for sparse tables → Later, behind "Experimental". | E1, O3, O7 |
| 31 | XAPK OBB copy | App Manager ("APKS, APKM and XAPK with OBB") | L | M | Writing `Android/obb/<clonePkg>` needs shell (Shizuku) on 11+. | Big files; few apps need it. | O4 |
| 32 | **Sort + filters + favourites** in Apps (name, recently installed/updated, size; has clones / split / compat risk; pin to top) | App Manager, Canta (search/filters), AC app lists | H | S | `InstalledApps` already has `lastUpdateTime`; add `firstInstallTime`, apk size (from `sourceDir` lengths, cached). Sort applied in the same once-per-change filter block in `AppsScreen.kt`. | None. | O4, O6 |
| 33 | Clones list: search, sort (name / created / updated / group), multi-select already exists | AC | M | S | Same pattern on `ClonesScreen.kt`. | None. | O1 |
| 34 | **"What's new" after update + changelog screen** | TwinnDroid ("See what's new"), AC (in-app release notes) | H | S | Bundle `assets/changelog/{fa,en}.md` (short), show bottom sheet once per versionCode; Settings → "What's new". | None. | O3, O1 |
| 35 | Onboarding / per-screen hints ("Got it", "Skip hints", "Show hints again") | TwinnDroid | M | M | Compose overlay with spotlight cut-out on 3 screens (Apps, Editor, Clones). | Must respect "remove animations". | O3 |
| 36 | Mi Cloner's own static app shortcuts (long-press icon: From APK, Update clones, Diagnostics) | Hail (API/schema), common | M | S | `res/xml/shortcuts.xml` on the `.Launcher` alias; deep links into `MainActivity`. | Alias hidden in Sandbox profile — fine. | O5 |
| 37 | Quick Settings tile | AC (per-clone "Quick settings tile" option), Hail | L | S | `TileService` "Update clones (N)" toggle-less action; Android guidance says don't use tiles just to launch apps; `requestAddTileService` on 13+. | Low value. | O14, O1 |
| 38 | Home-screen widget (clones grid / update count / locked-clone quick launch) | Super Clone/Parallel style switchers, AC "clone switcher" | L–M | M | Glance widget reading `CloneRecord`s; lock gate reused. | Maintenance. | O14 (widgets section), [L] 02 |
| 39 | Tablet / foldable two-pane | AC 4.0, TwinnDroid | L | M | `WindowSizeClass` → list-detail (Apps | Editor). | Milad uses a phone. | O2 |
| 40 | Accessibility pass (TalkBack labels, semantics, 48 dp targets, 200 % font) | App Manager (M3), platform guidance | M | S–M | Only ~4 `contentDescription`s today; icon-only buttons (From APK, tabs badges, selection bar) need labels; RTL traversal. | None. | [L] source |
| 41 | Progress-style notification (Android 16 progress-centric) for builds | Platform | L | S | `CloneService` notification → `ProgressStyle` on 36+, else current. | OEM rendering. | platform docs (progress-centric notifications; not opened) |
| 42 | Self-update checker for Mi Cloner | TwinnDroid (signed GitHub release check), AC | M | M | Needs a host (GitHub releases / own URL) **and** `INTERNET`. Today builds reach Milad by chat. | Same as #4. → Later. | O3 |
| 43 | Report an app issue / clone (pre-filled) | AC, TwinnDroid | L | S | Diagnostics "Share report" exists; add per-clone entry point. | None. | O1, O3 |

### 1.6 Signing / APK-tool features checked and found **not needed**

| Feature | Who has it | Verdict |
|---|---|---|
| v1–v3 signing, zipalign / 16 KB alignment | MT, Apktool M, APK Editor Studio | Already done (apksig v2+v3, v1 if minSdk<24, 16 KB). [L] README |
| v4 signing | apksig | Only useful for `adb install --incremental` (`.idsig` side file). Skip. |
| Custom keystore import per clone (.jks/.p12) | MT VIP, Apktool M, AC Red tier | Low value; per-clone keys + backup v2 already cover identity separation. Later at most. E2, E1 |
| Smali/dex editor, Java decompiler, hex editor, file manager, terminal | MT, Apktool M, App Manager | Out of scope (reverse-engineering toolkit, not a cloner). |
| Resource obfuscation ("protect") | APKEditor `p`, MT | Out of scope; would make clones *less* debuggable. O7 |
| Debloat / uninstall system apps | Canta, Hail | Out of scope (different product; dangerous). O6 |

---

## 2. "Ship now" (v1.3.2 / v1.4-early) — 17 items, S/M effort, no hooks

Order = suggested build order (cheap foundations first). Every item: what, where in our code, defaults, tests. None needs LSPosed, root
or any new permission except where noted (#2.17 none; #4 deliberately excluded).

### S1. Sort, filters and favourites on Apps (#32) — S
- `InstalledApps` model: add `firstInstallTime`, `apkBytes` (sum of `sourceDir`+`splitSourceDirs` lengths, computed in the existing
  parallel label pass, cached in the JSON disk cache with `lastUpdateTime` key).
- `AppsScreen.kt`: sort menu next to "From APK" (icon button, labelled): **Name (default)**, Recently installed, Recently updated, Size.
  Filter chips row inside a bottom sheet (not on the bar — the tab bar must still fit 360 dp): Has clones · Split apps · Compat warning ·
  Favourites. Apply sort in the same once-per-change `remember` block that already filters (never inside item lambdas).
- Favourites: long-press menu "Pin to top" → `AppSettings.pinnedPackages: Set<String>`; pinned shown first in every tab with a small
  saffron dot. Persist sort choice per tab in `AppSettings`.
- Tests: pure-Kotlin sort/filter function unit test (Persian collation via `Collator.getInstance(Locale("fa"))` for Name).

### S2. Clones list search/sort + clone notes (#33, #14) — S
- `CloneRecord.note: String?` (≤ 500 chars) — editor "Name & icon" section, multiline field; shown as one line in `ClonesSheet` and
  matched by search. Included in backups (format 2 tolerant reader: unknown keys ignored, missing = null).
- Clones screen: search field + sort (Name, Created, Updated, Group). Default **Group → Name** (current behaviour).

### S3. Clone templates (#25) — S–M
- New `CloneTemplate(id, name, optionsJson, iconStyleJson, flags{compatName, perCloneKey, addNumber, profileMode, deepRewrite})` in
  `data/` DataStore list; backups add `templates` array.
- Editor top: existing quick presets row gains "Templates ▾" → apply / "Save current as template" / manage. Settings → "Default
  template for new clones" (**default: none** = today's defaults). Batch clone and multi-select quick clone use the default template.
- Applying a template never touches name, package, key or device identity seed (those stay per clone). Status chips re-evaluate.

### S4. "What's new" + changelog (#34) — S
- `assets/changelog/fa.md` + `en.md` (5–8 bullets per version, written in plain words — Milad's tone). Show a bottom sheet once when
  `BuildConfig.VERSION_CODE > AppSettings.lastSeenChangelog`; Settings → About → "What's new" lists all versions.
- Respect app language (fa/en), Vazirmatn, RTL. No network.

### S5. Receive APKs from the share sheet + bundle import (#2, #1) — M
- Manifest `MainActivity`: add `ACTION_SEND` (single) and `VIEW` filters for `application/vnd.android.package-archive`,
  `application/vnd.apkm`, `application/xapk-package-archive`, `application/octet-stream` and `*/*` on `content` scheme; in code accept only
  if the stream is a zip containing `AndroidManifest.xml` (apk) or ≥1 `.apk` entry (bundle). Telegram usually sends `.apk` as
  `application/vnd.android.package-archive` and bundles as octet-stream — the sniffing makes both work.
- Bundle reader (engine, pure JVM): `.apks` (SAI: `base.apk` + `split_*.apk`, optional `info.json`), `.xapk` (`manifest.json` with
  `split_apks[]`, may contain `Android/obb/` → ignored with a note), `.apkm` (APKMirror; zip with `info.json`; **if not a plain zip →
  "encrypted APKM not supported"**). Pick base by `split` attribute absent in manifest; drop splits for ABIs/densities the phone can't use
  (same logic as the 1.3.0 ABI filter). Copy to app cache, feed the existing base+splits path; one PackageInstaller session.
- Tests: fabricate each container from `sample.apk` + the existing fabricated config split.

### S6. Export / share clone APK (#3) — S
- Clone sheet → "Share APK" and "Save APK…": read `pm.getApplicationInfo(clone).publicSourceDir` + `splitPublicSourceDirs`.
  Single file → `.apk`; with splits → `.apks` (zip, stored entries, `base.apk` + `split_*.apk`). Name: `"<label> <versionName>.apk(s)"`.
- Share via existing `FileProvider` (add a `cache/export/` path to `diag_paths.xml` or a new paths file); Save via SAF `CreateDocument`.
- Copy explains: "Installs on another phone as this clone; its data is not inside — use Data → Export (.mcdata) for that."
- Batch: selection mode "Export APKs" into a chosen folder (mirrors batch `.mcdata` export).

### S7. App details + "What changed" (#6, #7) — S–M
- Long-press original → "Details": package, label, versionName/Code, min/target/compile SDK, installer (`getInstallSourceInfo` 30+),
  first install/update times, sizes, splits list, ABIs (`lib/<abi>`), signer SHA-256 + schemes (apksig `ApkVerifier`), permission list
  (dangerous highlighted), component counts, `CompatScanner` findings (already computed). Copy-all button.
- Clone sheet → "What changed": human list from the stored build summary (package mode, authorities renamed, dex strings rewritten per
  category, permissions removed, options applied, icon, key, profile). Pure read of data we already save (v1.2.1/1.3.0 Diagnostics).

### S8. Icon-pack picker (#11) — S–M
- Editor icon sheet: new source chip "Icon pack". List packs via the three intent actions (ADW `org.adw.launcher.THEMES`,
  `org.adw.ActivityStarter.THEMES`, `com.novalauncher.THEME`), de-duplicated.
- Parse `appfilter.xml` (`res/xml` → `res/raw` → `assets`) with `XmlPullParser`; build map `ComponentName → drawable`; auto-suggest the
  match for the source app's launcher component; "Browse all" grid (lazy, paged by drawable names from `drawable.xml` if present, else
  appfilter values). Load with `pm.getResourcesForApplication(pack)` + `getIdentifier(name,"drawable",pack)`, render once to a 432 px
  bitmap → existing crop/tint/badge pipeline (`IconRenderer`). Remember last pack.
- Edge: `iconback/iconmask/iconupon/scale` tags ignored in v1 (we apply our own style).

### S9. Adaptive + themed icon output (#10) — M (highest visual payoff)
- Option in "Name & icon": **Icon format: Adaptive (follows the launcher's shape, supports themed icons)** / **Fixed shape (current)**.
  Default for new clones: **Adaptive** when the chosen shape is "Launcher default"; choosing one of our 8 shapes switches to Fixed.
- `IconRenderer`: when the source icon is an `AdaptiveIconDrawable`, render **background** (tinted/hue-shifted) and **foreground**
  (+ badge inside the 66/108 safe zone) as two 108 dp layers per density; **monochrome** = source monochrome layer if present (API 33
  `getMonochrome()`), else alpha mask of the foreground. Legacy (non-adaptive) source → foreground = icon scaled to 72/108 on a solid
  background picked by palette.
- Engine (`ManifestPatcher`/`ArscPatcher`): append drawable entries `mc_ic_fg`, `mc_ic_bg`, `mc_ic_mono` (PNG per density, ids above every
  split's ids — existing rule) and a mipmap entry with an **anydpi-v26** config whose value is `res/mipmap-anydpi-v26/mc_ic.xml`
  (binary XML: `<adaptive-icon><background/><foreground/><monochrome/></adaptive-icon>`; `<monochrome>` is ignored below 33). Keep the
  current PNG configs for API < 26 under the same entry. Point `icon`/`roundIcon` at it (same narrow re-pointing as 1.2.1).
- Why now: the platform doc says Android 16 QPR2 auto-themes icons that lack a monochrome layer, so flat PNG clones will be
  auto-tinted unpredictably when themed icons are on [O13].
- Tests: `aapt2 dump xmltree`/`badging` on output, re-parse with ARSCLib, apksig verify; JVM test that the arsc is byte-identical except
  appended entries (existing `CloneQualityTest` style).

### S10. Crash reporter inside the clone (#15) — M
- `clonestub` `StubFactory.instantiateClassLoader` (earliest hook point we already own): install a handler that records
  `thread, time, process name, exception chain (≤ 64 KB)` to `noBackupFilesDir/micloner/crash/<ts>.txt` (keep last 5), then **calls the
  previous default handler**. Skip in isolated/app-zygote processes (existing guard).
- Helper provider (`:micloner_data`, signature permission + cert check + token, unchanged security): new read-only method `crashes` →
  list + content; Mi Cloner shows a red dot on the clone, entry in Diagnostics "Clone crashes", included in "Share report".
- Classifier (shared with S11): `SecurityException` + package/signature words → "app checks its signature → use Sandbox";
  `ClassNotFoundException`/`Resources$NotFoundException` → "missing split / rebuild"; `UnsatisfiedLinkError` → "native libs left out —
  turn off ABI filter"; `IllegalArgumentException: Unknown authority` → "hard-coded authority → enable deep rewrite".
- Stub version bump; older clones: "Rebuild to enable crash reports" (one tap, keeps data).

### S11. Test launch / "Why won't it start?" (#16) — M (Shizuku)
- Extend `ShizukuShell` with **fixed** operations (not free-form, still requiring the clone package to be a recorded clone):
  `am start -W -n <clone>/<launcherActivity>`, `pidof <clone>`, `am force-stop <clone>`, and `logcat -d -b crash -b main -v threadtime -t
  3000` (output filtered in Mi Cloner by the clone's pid(s) and package; nothing else is shown or stored).
- Flow: after a build (button "Test launch") or from the clone menu: force-stop → start → wait 6 s → read crash file (S10) + logcat →
  classifier → plain-language card with the suggested next step (Sandbox / rebuild with option X / report). Without Shizuku: S10 data +
  `CompatScanner` findings only.

### S12. Freeze / unfreeze clones (#17) — S–M (Shizuku)
- `ShizukuShell` ops: `pm disable-user --user <id> <clone>`, `pm enable <clone>`, `pm suspend <clone>`, `pm unsuspend <clone>` (only for
  recorded clones; Mi Cloner itself and originals never).
- UI: clone sheet "Freeze" (default; stops everything, icon disappears) and "Pause" (suspend: grey icon, notifications hidden, background
  may still run — say so). Clones list shows a snowflake; selection mode "Freeze/Unfreeze". Pinned shortcut "Open <name>" for frozen
  clones = unfreeze via Shizuku then start (reuse `LockGateActivity` path; combine with lock).
- Track frozen state locally (like Sandbox) so they can always be unfrozen; on Mi Cloner start, reconcile with `ApplicationInfo.enabled`
  and `PackageManager.isPackageSuspended(pkg)` (API 29+); fall back to the locally tracked state.

### S13. Background auto-update + skip/pin version (#18, #20) — S
- Settings → Updates: "Update clones automatically (needs Shizuku)" **default off**; "Only on Wi-Fi/charging" (WorkManager constraints)
  default on. Worker: if Shizuku connected → enqueue updates (data-preserving, same key) → summary notification "3 clones updated, 1
  failed"; else keep today's notification.
- `CloneRecord.skipVersionCode`, `pinned: Boolean`: "Skip this version" on the update card; "Pin version" in clone sheet → excluded from
  auto and from the badge count until unpinned.
- Every auto-update first stores the rollback copy (S14).

### S14. Rollback + recently deleted (#19, #21, #22) — M
- Before any update/rebuild: copy installed APK set to `files/rollback/<cloneId>/` (keep 1; show size in Settings → Storage; switch "Keep
  previous version for rollback" **default on**).
- Rollback: take the saved set, patch `versionCode` to `currentInstalled + 1` (v1.3.1's version edit), re-sign with the clone's key,
  install as update. Warning sheet: "Data from the newer version may not open in the older one — export data first?" with one-tap
  `.mcdata` safety export (existing).
- Recently deleted: on uninstall keep `CloneRecord` (+ key, icon) with `deletedAt`; list in Clones → "Recently deleted (30 days)" →
  "Restore" = rebuild from the installed original with the same package + key (data comes back if the user kept it at uninstall). Purge
  after 30 days. Activity history (#22) is a read view over `DiagnosticsLog` events with filters.

### S15. Re-grant permissions after import (#23) — S
- After `AppDataManager` commit: if Shizuku → run the clone's saved post-install set (`PostInstall`); else show the list of runtime
  permissions the original had with "Open clone's permission page". Off if the user chose "deny silently" items (respect choices).

### S16. Mi Cloner's own shortcuts + nicer build notification (#36, #41) — S
- `res/xml/shortcuts.xml` on `.Launcher` alias: **From APK file**, **Update clones** (disabled when 0 — use dynamic shortcut so the label can
  show N), **Diagnostics**. Deep link extras handled in `MainActivity`.
- Android 16+: `CloneService` uses `Notification.ProgressStyle` segments per clone in a batch; older → unchanged.

### S17. Accessibility + onboarding hints (#40, #35) — S–M
- Labels for every icon-only control (From APK, sort, tabs + counts "Cloned, 4", selection bar actions, icon editor chips, colour swatches
  with colour names), `Modifier.semantics { heading() }` on section titles, `toggleableState` on option rows, 48 dp minimum targets,
  layouts checked at font scale 2.0 and with TalkBack in fa (RTL order).
- First-run hints: 3 coach marks (Apps: long-press to select / From APK; Editor: sections + presets; Clones: Data & Update). "Skip hints",
  Settings → "Show hints again". No hint when animations are off → static callouts.

---

## 3. Later (v1.4+)

**Requires the LSPosed companion (research/07 v1.4) or is otherwise hook-level — kept out of v1.3.x:** notification prefix/filter/icon,
location/sensor/camera mocks, IMEI/MAC/GSF/ad-ID *values*, WebView UA, clipboard block without Shizuku, storage redirection, view modding,
automation (AC).

**Host/engine items, ordered by value ÷ effort:**
1. Component editor + tracker scan (#26, #8) — build-time `enabled=false`.
2. String override via arsc append (#13) — "rename in every language", fix a wrong translation; append-only, never re-encode.
3. Sandbox extras (#28) — auto-freeze on lock, wake-and-open shortcuts, clipboard/sharing rules, file shuttle, reset data.
4. Spaces / clone profiles via Shizuku (#27, research/07 C.3).
5. Extra launcher icons / inner-activity shortcuts (#12).
6. Create clone from `.mcdata` (#24); batch import of `.mcdata`.
7. Self-update checker (#42) and URL download (#4) — **both need `INTERNET`; decide once** (host = GitHub releases, verify our cert like
   TwinnDroid's "Official build" check).
8. Home-screen widget (#38), QS tile (#37), tablet two-pane (#39), CSV export (#9), per-clone "Report" (#43).
9. Merged single-APK export (#30) behind "Experimental", only after an arsc-merge test suite on sparse tables (Plus Messenger);
   XAPK OBB copy via Shizuku (#31).
10. research/08 §2.3 Later list (close on screen off, auto-PiP, force dark, incognito wipe, font/DPI, Java-only proxy, …) — unchanged.

## 4. Not possible / not planned

- **Google Play download inside Mi Cloner** (#5): needs Google account auth/device check-in; ToS and breakage risk. Not planned.
- **Virtual container** (VirtualApp / NewBlackbox / TwinnDroid Lab) (#29): different architecture; Lab-style hosts must target SDK 28 →
  Play Protect blocks, shared identity, heavy maintenance [O3, O11]. Not planned (unchanged decision from ROADMAP).
- **App Manager root-only powers on other apps** (block components of originals, change SSAID, edit other apps' prefs) — needs root. No.
- **Debloat/uninstall system apps** (Canta, Hail) — different product, risky. No.
- **Reliable FCM push, Google sign-in, Play Games, IAP in repackaged clones** — inherent (research/02/08). Sandbox/Spaces is the answer.

---

## 5. Risks worth tracking (not features)

1. **Android developer verification.** Live since 2026-09-30 in 4 countries for 7 stores; Google's 2026-11-19 post says the global rollout
   starts January 2027 and expands to *all installation sources* on certified devices over months [E4]. Every clone is a new,
   unregistered package signed by a key nobody registered. Mitigations confirmed on the official FAQ [O12]: **ADB installs are not
   checked** (Shizuku installs use the shell → our Shizuku path should keep working; verify on device when it lands), the **advanced flow**
   (one-time, 24 h wait) allows unregistered installs *and updates*, and **checks don't run on certified devices physically located in
   comprehensively sanctioned countries** (Iran today). Action: keep Shizuku install robust; add an in-app explainer card when an install
   fails with the verification error (string to capture once it is seen on a device).
2. **Play Protect warnings** for custom-cert clones (AC docs [O1]). Keep target SDK current (we do), v2/v3 signing.
3. **Rollback data compatibility** (S14) and **auto-update** of a broken original (S13) — always keep the previous APK first.
4. **arsc changes** (S9, Later #2/#9) — only append-style edits; never ARSCLib re-encode of the whole table (research/06).

---

## 6. Sources

Opened [O]:
- O1 App Cloner home, 4.0.15 full premium option list + incompatibilities — https://appcloner.app/
- O2 What's new in App Cloner 4.0 (two-pane, export CSV, Play download, templates/AI, VPN) — https://appcloner.blog/2026/08/28/whats-new-in-app-cloner-4-0/
- O3 TwinnDroid README (bundles, extract formats incl. merged, auto-update, Why won't it start, hints, What's new, Spaces, Sandbox rules, Lab target 28) — https://github.com/starlightjulie/TwinnDroid
- O4 App Manager README (APKS/APKM/XAPK+OBB install, share/backup APK, trackers scan, activity shortcuts, freeze, app ops, profiles) — https://github.com/MuntashirAkon/AppManager
- O5 Hail README (disable/hide/suspend matrix per privilege; Shizuku adb: disable+suspend, not hide; API/URI scheme) — https://github.com/aistra0528/Hail
- O6 Canta README (Shizuku uninstall, remembers uninstalled apps) — https://github.com/samolego/Canta
- O7 REAndroid APKEditor README (merge/info/refactor/protect commands) — https://github.com/REAndroid/APKEditor
- O8 APK Editor Studio README (icon/title/manifest/permission editors, signature viewer, cloner, signer, optimizer) — https://github.com/kefir500/apk-editor-studio
- O9 Shelter README (freeze in work profile; maintenance mode) — https://gitea.angry.im/PeterCxy/Shelter
- O10 Island README (open DPC API; little feature detail) — https://github.com/oasisfeng/island
- O11 NewBlackbox README (virtual engine, device spoofing, fake location) — https://github.com/ALEX5402/NewBlackbox
- O12 Android developer verification FAQ (ADB exempt, advanced flow, sanctioned countries, updates need advanced flow/ADB) — https://developer.android.com/developer-verification/guides/faq
- O13 Adaptive icons doc (layers, 66/108 safe zone, monochrome, Android 16 QPR2 auto-theming) — https://developer.android.com/develop/ui/views/launch/icon_design_adaptive
- O14 Quick Settings tiles doc (don't use tiles to launch apps; `requestAddTileService` 13+) — https://developer.android.com/develop/ui/views/quicksettings-tiles

Search excerpts only [E]:
- E1 Apktool M site + FAQ (quick edit: name, package/clone, adaptive/vector icon replace, install location, min/target SDK, TV, remove
  debuggable/testOnly/isSplitRequired; antisplit; own signature; "sign with random key") — https://maximoff.su/apktool?lang=en ,
  https://maximoff.su/apktool/faq/faq_en.html (HTTP 522 when opening), https://github.com/Maximoff/Apktool-M-updates/releases
- E2 MT Manager (APK 共存 new/old scheme, ARSC editor/translate mode, signing V1–V3, custom key VIP) —
  https://www.kancloud.cn/jouyo/mtdoc/959667 , https://mt.cc/releases/ , https://mt2.cn/vip , https://4pda.to/forum/index.php?showtopic=548542
- E3 Icon-pack format (intent actions, `appfilter.xml` locations, `ComponentInfo{}` items) — https://kvaesitso.mm20.de/docs/developer-guide/integrations/icon-packs.html ,
  https://github.com/LawnchairLauncher/lawnchair/wiki/Icon-pack-support , https://github.com/teslacoil/Example_NovaTheme
- E4 Expanding Android developer verification in 2027 (global from January 2027) — https://developer.android.com/blog/posts/android-developer-verification-2027
- Insular project page opened but showed no feature text (https://gitlab.com/secure-system/Insular) — its features are taken from research/02 only.

Local [L]: `micloner/README.md`, `ROADMAP.md`, `CHECKLIST-overnight-2026-12-06.md`, `research/02-features.md`, `research/07-…`,
`research/08-clone-options.md`, read-only grep of `micloner/app/src/main` (manifest, `AppsScreen.kt`, strings) and
`micloner/installer/.../Shizuku.kt` (`ShizukuShell.ALLOWED`).

## 7. Not verified / open questions

- HyperOS behaviour of: `pm disable-user`/`suspend` through Shizuku for our clones; kept-data re-attach after "keep data" uninstall +
  same-signer reinstall (S14); adaptive icon + monochrome rendering on the HyperOS launcher (S9); Telegram's MIME for `.apks/.xapk` (S5).
- Whether Shizuku-shell installs are treated as "ADB installs" by developer verification once it reaches all sources (FAQ says ADB is
  exempt; Shizuku runs as the shell user — expected yes, unconfirmed).
- `logcat -b crash` availability to the shell user on HyperOS (normally yes).
- Apktool M and MT details are from excerpts (sites unreachable / Chinese manual), not opened pages.
