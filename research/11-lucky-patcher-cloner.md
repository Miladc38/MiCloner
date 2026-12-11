# 11 — Lucky Patcher's cloner vs. Mi Cloner (v1.4.0 input)

Date: 2026-12-07 (Asia/Tehran). Inputs: Milad's screenshots of LP's "Clone application (Does not always work)" →
"Rebuild The App" dialog (files/uploads/Screenshot_2026-12-07-02-06-05/16/22-*), web sources below, and our engine.

## خلاصهٔ فارسی
- Lucky Patcher دو روش ساخت کلون دارد: «تغییر مانیفست، منابع و classes.dex» و «فقط مانیفست». هر دو نام بسته را **هم‌طول** نگه می‌دارند و فقط
  آخرین حرف را یکی جلو می‌برند (مثلاً screentwoauto → screentwoautp). این همان «نام سازگار» ماست که از ۱.۳.۰ داریم.
- حالت کامل LP چند رشتهٔ مشتق از نام بسته را در dex با همان روش «یک حرف جلوتر» عوض می‌کند؛ موتور ما همین کار را دسته‌بندی‌شده و با بررسی انجام
  می‌دهد (research/07).
- **اضافه شد در ۱.۴.۰:** حالت «فقط مانیفست» (روش جایگزین وقتی کلون کامل باز نمی‌شود)، گزینهٔ sharedUserId (حذف / تغییر / نگه‌داشتن)،
  ویرایشگر اجزا و اسکن ردیاب‌ها.

## 1. What LP's clone dialog offers (from the screenshots)

| LP option | What it does (evidence) | Mi Cloner before 1.4 | 1.4.0 decision |
|---|---|---|---|
| **Modify AndroidManifest.xml, resources and classes.dex** — "creates a clone that is more isolated from the original" | Renames the package in the manifest, `resources.arsc` and package-derived strings in dex. A user diff of an LP clone shows it **shifting single letters forward in a few dex strings, the same way it shifts the package name** [O1]. | Superset: same-length compatible name + byte-exact arsc package field + classified dex/res-xml rewrite with in-place → verified full rewrite → fallback (research/06, 07). | Keep ours as **"Full rebuild (recommended)"**. |
| **Modify only AndroidManifest.xml** — "If the clone is not installed, you need to remove the original. If this method does not work, try another way" | Package renamed in the manifest only; code and resources untouched. A Fennec user got a working clone with *only* this + Change sharedUserId + Change application name [O1]. | Not available (always full pipeline). | **Added: "Manifest only" mode** (`CloneRequest.manifestOnly`, `CloneOptions.manifestOnly`): manifest rename (+ the byte-exact arsc package field, which keeps `getIdentifier(…, packageName)` working), no dex/res-xml rewrite, no helper stub, no device profile, no in-clone options. The clone marker (meta-data + assets/micloner/clone.json) is still written so recovery works. Test: `CloneModesTest.manifestOnlyModeTouchesNothingButTheManifest` (dex entries byte-identical, no stub, apksig v2+v3 OK). |
| **Change application name** | Sets the label; a user reports it only changed one `android:label` and some launchers still showed the old name [O1]. | Done better: app + every launcher activity label (since 1.0) + icon. | Keep. Multi-locale names (#13) tracked in research/12. |
| **Change sharedUserId** | Rewrites `android:sharedUserId` to a new value so the clone does not try to join the original's shared-UID group (which fails with `INSTALL_FAILED_SHARED_USER_INCOMPATIBLE`, different signer). | Always **removed** the attribute (since 1.0). | **Added choice** (`CloneRequest.sharedUserMode`): *Remove* (default, unchanged) / *Change* (clone-specific id: `old→new` package substitution, else `<value>.<clonePackage>`; lets clones of one vendor's suite share a UID when built with the shared key) / *Keep*. sharedUserId is deprecated since API 29 [O2]. Test: `CloneModesTest.sharedUserIdModes`. |
| Clone naming "Does not always work"; clone #2 needs cloning clone #1 [O1] | LP derives the name from the input APK, so clone N+1 = clone of clone N. | We generate any number of same-length candidates directly (and `.cloneN`). | Nothing to adopt. |

LP's other clone-adjacent features (from its menu in the screenshot): Backup, Share this App, Open in Google Play — we already have
APK share/export (1.3.1) and `.mcdata` data backup (1.2.0). LP's "Rebuild & Install" from a file = our "From APK" (+ bundles since 1.3.1).

## 2. Other techniques checked

- **Same-length "next letter" naming** (LP): already our compatible-name default; our candidates also avoid names the app queries and keep
  dex string tables sorted (research/07 A.4).
- **Component editor / disabling components** (LP's root "Disable components", App Manager): added as #26 at build time
  (`ManifestTweaks.disabledComponents`, `android:enabled=false`).
- **Permission removal** (LP "Remove permissions and activities"): our 1.4.0 permission remover adds grouping, risk labels, uses-feature
  relaxation and a Shizuku runtime-revoke alternative.

## Sources
- [O1] octospacc, "volpi infinite." (2024-05-19) — LP clone of Fennec with Manifest-only + Change sharedUserId + Change application name;
  label/icon limits; LP shifts letters in dex strings; clone-of-clone naming — https://octospacc.altervista.org/2024/05/19/volpi-infinite/
- [O2] Android `<manifest>` element: `android:sharedUserId` deprecated in API 29 — https://developer.android.com/guide/topics/manifest/manifest-element
- [E1] XDA (Screen2Auto thread): LP clone renamed `ru.inceptive.screentwoauto` → `…screentwoautp` — https://xdaforums.com/t/screen2auto-new-app-for-aa-smartphone-mirroring-only-for-root-devices.4062787/page-90 (excerpt only)
- Screenshots: files/uploads/Screenshot_2026-12-07-02-06-05/16/22-*.webp (LP 11.x dialog text).
