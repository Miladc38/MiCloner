# 07 — Clone robustness methods and per-clone device identity (research + design, v1.3 input)

Date: 2026-12-06 · Inputs read first: `micloner/README.md`, `ROADMAP.md`, `research/01-cloning-engines.md`, `research/05-app-data-export.md`, `research/06-clone-quality-root-cause.md`, engine sources (`DexStrings.kt`, `CloneEngine.kt`, `StubInjector.kt`, `clonestub/*`).

Evidence marks used below: **[opened]** = page/file fetched and read (or source code downloaded and grepped); **[excerpt]** = only a search-result excerpt was seen; **[local]** = measured here on real APKs in this workspace; **[r01]/[r06]** = established (opened) in research/01 or research/06; **[inferred]** = my reasoning, not verified on a device.

---

## 0. Executive summary

**Robustness.** Our engine already does what MT Manager calls its "new scheme" (manifest + `resources.arsc` only) plus a narrow, safe dex fix (authorities). The remaining failure classes for *a wide variety of apps* are all one root cause: **strings derived from the package name that live outside the manifest** — in dex (bare package constant used for `pkg + ".provider"`, `getProcessName().equals(pkg)`, `"package:" + pkg`, `pkg + "_preferences"`, `/data/data/pkg/...`, account type), in `res/xml` (account authenticator `accountType`, sync-adapter, preference/shortcut `targetPackage`, searchable authority), in manifest intent-filter actions, and rarely in `.so`/assets. The fix is a **consistent, classified rename of package-derived strings in every place at once**, with a **same-length package name for new clones** so in-place patching works (fast, low memory) and a **full dex string-pool rewrite with ARSCLib** as the fallback. I prototyped the latter on Plus Messenger: it works (d8 re-dexes the output) but costs ~30–45 s and ~400–500 MB heap per 10–13 MB dex on the desktop JVM, so it must be the fallback, not the default.

**Device identity — feasibility verdict: PARTIAL with the current engine; full spoofing needs a hook runtime.**
- A repackaged clone cannot change what the framework returns for `Settings.Secure.ANDROID_ID`, `TelephonyManager.*`, `SystemProperties`/native properties, MediaDrm or Play-services IDs — those values come from system services or the system property area, outside the app's code. Only a hooking layer can (LSPosed module = root; LSPatch-style embedded hook engine = no root but heavy; virtual container = not recommended).
- **But three real, no-hook wins exist**, because our clones already inject an `appComponentFactory` that runs before any app code:
  1. **Per-clone signing key ⇒ a unique, OS-generated ANDROID_ID per clone.** AOSP computes SSAID = first 64 bits of HMAC-SHA256(per-user key, app signing certificate) [opened AOSP `SettingsProvider.generateSsaidLocked`]. Today *all Mi Cloner clones share one key, so they all see the same ANDROID_ID* — a cross-clone linking leak for multi-account users. A per-clone key fixes it natively (value is random-looking but not chosen by us; stable across clone/Mi Cloner reinstall as long as the key is kept).
  2. **`Build.*` brand/model/fingerprint for Java readers** can be set by our stub via reflection before the app's `Application` is created (the same technique custom ROMs use for GMS processes) [excerpt: ProtonAOSP/CalyxOS commits]. Works on Android 9–16 and on Android 17+ only if the clone's targetSdk < 37 — Android 17 forbids changing `static final` fields for apps targeting API 37 [opened]. It does **not** cover native `__system_property_get`, `SystemProperties.get`, or `/proc` reads.
  3. **IMEI, MEID, serial, ICCID, MAC are already unreadable** by normal apps on Android 10+/11+ [opened], so a fake IMEI/serial is cosmetic except under a hook runtime. Removing `com.google.android.gms.permission.AD_ID` (we already support permission removal) makes the advertising ID read as zeros for apps targeting 33+ [excerpt: Google reference].
- Recommended v1.3: ship the **brand/model picker + deterministic, unique identity generator** (stored inside the clone, mirrored in Mi Cloner), **apply what is honestly applicable** (per-clone key, Build.* via stub, AD_ID/READ_PHONE_STATE removal), and label every other field "needs LSPosed (root)". Add an **optional LSPosed companion module** in v1.4 that reads the same per-clone profile; keep an embedded (LSPatch-style) engine as a later experiment.

Deliverables in this change: this file; `research/data/devices.json` (155 models, 13 brands, from Google's supported-devices list); `research/data/identity_generator_reference.py` (runnable reference algorithm); prototypes `work/proto07/{DexRename.java,classify.py,build_devices.py}`; source CSV copy `web/downloads/devices/play_supported_devices_2026-12-06.csv`.

---

## A. Clone robustness

### A.1 What we do today (baseline)

| Area | Mi Cloner 1.2.1 |
|---|---|
| Manifest | package rename; relative→absolute class names vs *original* pkg; authorities (+`@string`); declared permissions + all refs; taskAffinity; sharedUserId/instrumentation/testOnly strip; label/icon; tweaks |
| resources.arsc | byte-exact; only the 128-char package-name field + appended icon entry above every split's ids [r06] |
| dex | same-length, order-preserving in-place rewrite of **authority strings and `content://authority/…` URIs only**; bare package constants counted, not rewritten (Plus: `barePackageRefs`) [r06] |
| FileProvider | dual authority `old-derived;newpkg.provider` when androidx ≥ core 1.7 detected [r06] |
| res/xml, assets, .so | untouched |
| injected | data-helper dex + `appComponentFactory` wrapper (API 28+) [r05/r06] |
| signing | one RSA key per Mi Cloner install, shared by all clones |

### A.2 How other tools do it

| Tool | (a) arsc pkg | (b) dex refs incl. bare pkg / concatenation | (c) FileProvider | (d) deep links / filters | (e) .so | (f) accounts/sync | (g) widgets | Evidence |
|---|---|---|---|---|---|---|---|---|
| **MT Manager "APK 共存", new scheme** | renames table package | **no dex/so changes**; manual fix "search for getPackageName" | manifest only | untouched | untouched | untouched | untouched | [excerpt] MT manual (kancloud/bookstack mirror of mt2.cn guide) |
| **MT Manager, old scheme** | renames | **replaces every occurrence of the package in arsc, dex, xml and so** ("全部替换") | via global replace | via global replace | yes (global replace) | via global replace | via global replace | [excerpt] same manual; it advises re-signing first to test for anti-modification, and to try the other scheme when one fails |
| **NP Manager "APK共存"** | renames | package rename in manifest; separate "Dex文件换包名" tool; 2026 builds add "random package name" option (v3.2.8) and "inject FileProvider" (v3.2.9) | user forum: older versions did **not** rename providers → `INSTALL_FAILED_CONFLICTING_PROVIDER` | — | — | — | — | [excerpt] GitHub README/releases (githubXiaowangzi/NP-Manager), 52pojie thread 1411158 |
| **APKEditor / ARSCLib (REAndroid)** | ARSCLib renames `PackageBlock` (but re-encodes: sparse-spec truncation, see r06) | discussion #26 lists the failure classes: relative class names, authorities/permissions without the package pattern, hard-coded strings in dex, strings in resources/assets; proposes "increment the last character" (`com.example`→`com.examplf`). ARSCLib ≥1.3 ships a full dex model (`com.reandroid.dex.*`, `StringId.setString`, `refactor.Rename*`) | — | — | — | — | — | [r06] + [local] jar inspection of `arsclib-1.4.0` (765 dex classes incl. `dex/refactor/RenameTypes`) |
| **apk-editor-studio (kefir500)** | — | replaces `old.package.name` in manifest/res/smali **and** `Lold/package/name` type descriptors + renames smali dirs (i.e. renames the *classes* too — expensive, breaks JNI/reflection) | — | — | not touched (`unknown/`) | — | — | [excerpt] discussion #39 |
| **App Cloner (AppListo)** | yes | default mode injects its runtime + rewrites strings; "Manifest cloning mode"; "Skip native libraries" ⇒ it patches .so; "Change app references" option; workarounds incl. "Process name workaround" | handled | — | yes (skippable) | 4.0: "New identity removes the clone's Android accounts when data is cleared" | — | [r01]/[r06] overview; [excerpt] appcloner.com option list, 4.0 notes |
| **SavedByLight/AppCloner, TwinnDroid** | yes | "patches some self-package string constants" (SavedByLight); TwinnDroid manifest/arsc only | manifest | — | — | — | — | [excerpt] SavedByLight README; [r01] TwinnDroid source |
| **Shelter / Island (work profile)** | n/a — installs the **original** APK in a managed profile | n/a | n/a | n/a | n/a | works (own user) | works | [r01] |
| **Shizuku clone profile ("Spaces", TwinnDroid)** | n/a — original APK in an Android 14+ clone/extra user created with shell rights | n/a | n/a | n/a | n/a | works | works | [r01] |
| **VirtualApp / NewBlackbox** | n/a — runs the unmodified APK inside the host via ~88 binder proxies + native IO hooks | n/a (hooks `getPackageName` paths at runtime) | proxied | proxied | n/a | proxied | partly | [r01] (source inspected); targetSdk 28, breaks per Android release, not recommended |

Takeaways: (1) every serious repackager eventually needs to touch package-derived strings outside the manifest; (2) the "replace everything" approach (MT old scheme, apk-editor-studio) is the main cause of crashes because it also hits class names, JNI paths and sibling-package names; (3) the robust middle ground is **classified** replacement of package-*derived* strings only, done consistently across manifest, res/xml, dex and (optionally) .so.

### A.3 Evidence from our own targets [local]

`work/proto07/classify.py` over Plus Messenger 13.4.3.0 and official Telegram (web build) dex:

| Category (string contains the package) | Plus (`org.telegram.plus`) | Telegram (`org.telegram.messenger`) |
|---|---|---|
| bare package | 2 dex (9 call sites, see below) | 2 dex |
| `pkg.<suffix>` not a class (authority, action, beta pkg, prefix `pkg.`) | 8 (`.provider`, `.notification_image_provider`, `.plus_provider`, `.OPEN_ACCOUNT`, `.OPEN_CATEGORY`, `.OPEN_CATEGORY.`, `.beta`) | 12 (incl. prefix string `"org.telegram.messenger."`, `.web`, `.web.provider`, actions) |
| `content://pkg…` | 4 | 0 |
| other (`package:pkg`, `vnd.android.cursor.item/vnd.pkg.android.call…`, `/data/data/pkg/files`) | 6 | 6 (incl. hard-coded `/data/data/org.telegram.messenger/files`) |
| Play-store link `details?id=pkg` | 2 | 1 |
| dotted names of existing classes | 0 | 0 |

Bare-constant call sites found with ARSCLib's dex model (`DexRename.java`): `e09.X(...Notification)`, `e09.Z`, `gz.onComplete(Task)` (a Play-services Task callback — push registration), `rmd.Q0`, `l62.Rc`, `mi8.run`, `nn1.f0(String,String)`, `t.b`, `tg.onClick`. These are exactly the "concatenation" paths r06 reported.

`res/xml` of Plus (not touched by our engine today):
- `auth.xml`: `<account-authenticator accountType="org.telegram.plus">`
- `sync_contacts.xml`: `<sync-adapter accountType="org.telegram.plus" contentAuthority="com.android.contacts">`
- `auth_menu.xml`: intent `targetPackage="org.telegram.plus"` + action `org.telegram.plus.OPEN_ACCOUNT`
- `contacts.xml`: MIME kinds `vnd.android.cursor.item/vnd.org.telegram.plus.android.call(.video)/.profile`

Native libs (`config.arm64_v8a`): **no** package string; only JNI class paths `org/telegram/messenger/...` (which must never be renamed — classes are not renamed).

Consequences in a clone today [inferred from the framework rules; to confirm on device]: the clone declares an authenticator for an account type the original already owns → its `AccountManager.addAccountExplicitly("org.telegram.plus")` is rejected (caller uid ≠ authenticator uid), contact sync silently fails or attaches to the original; "account settings" opens the original app; `package:`/process-name/`_preferences` comparisons use the original name.

### A.4 The bare-package / concatenation gap: options and trade-offs

| Option | What it does | Fixes | Risks / cost | Verdict |
|---|---|---|---|---|
| **A. Do nothing (status quo)** | report count only | — | 6–9 Plus paths still reach the original app | not enough |
| **B. Same-length new package + in-place patch** | new clones get a package of the original's length (`org.telegram.plus` → `org.telegram.plu7`), so every package-derived string can be overwritten byte-for-byte | dex (when order is preserved), `.so` `.rodata`, assets, res/xml, arsc strings — no re-layout | name looks odd; must avoid collisions with real packages; dex string order must still hold (see A.5) | **primary path for new clones** |
| **C. Full dex string-pool rewrite (ARSCLib dex model)** | `StringId.setString()` + `refreshFull()`; pool re-sorted, all indices remapped | any length, any order; works for existing `.cloneN` clones too | [local] Plus `classes2.dex` 10.3 MB: 29 s, ~407 MB heap; `classes3.dex` 13.4 MB: 44 s, ~496 MB heap (desktop JVM, ARM64 sandbox); output re-encoded (−137 KB / −164 KB) but `d8` re-dexes both outputs and no other string changed; jumbo-string edge cases | **fallback per dex**, in a separate `:engine` process with `largeHeap`, only for dex files that contain a target and whose in-place patch would break order |
| **D. Hook `getPackageName()` to return the original** | App Cloner's "Return original package name" | package-name self-checks | breaks every legitimate `getPackageName()` user (providers, notifications, prefs) | no |
| **E. Runtime shim of only our concatenations** | impossible without method hooking (ART) | — | needs a hook engine (see B.3) | no |

**Why "same length" matters most for `.so` and binary assets:** a NUL-terminated string in `.rodata` can only be replaced in place; there is no "re-sort" escape like option C. Dex can use either B or C.

**Choosing the same-length name** [design]:
1. Keep all segments, replace the **last 1–2 characters of the last segment** (APKEditor #26 proposes the same idea) with characters from `[a-z0-9]`; segment must still start with a letter; deterministic order from the clone index, so clone 1..N of the same app get distinct names (`plu1`, `plu2`, … then 2-char tails).
2. Reject candidates that are installed (`PackageManager.getPackageInfo`, we hold `QUERY_ALL_PACKAGES`), equal to any package named in the app's `<queries>`/string table, or equal to `<orig>.<suffix>` forms used by the app.
3. For dex in-place patching, prefer a candidate that keeps **every** affected string between its neighbours (reuse `DexStrings.ok()`), i.e. try `tail` candidates until order holds in all dex files; if none, use option C for the offending dex only.
4. Existing clones keep `.cloneN` (changing the package = new app, data lost unless moved with `.mcdata`). Offer "Rebuild with compatible package name" only through export → install new → import.
5. Very short packages (`a.b`) or non-ASCII → fall back to `.cloneN` + option C.

### A.5 Classified rename rules (what to rewrite, what never to touch)

Rewrite **consistently in manifest, res/xml, arsc string pool (values), dex, and optionally .so/assets** — a string is rewritten everywhere or nowhere:

| Pattern (old pkg = P) | Rewrite? | Notes |
|---|---|---|
| exact `P` | yes | push/registration package, `setPackage(P)`, `getProcessName().equals(P)`, account type |
| `P.` (prefix used for concatenation) | yes | Telegram has it |
| `P.<x>` where `P.<x>` is **not** a class/type in any dex and **not** an existing/queried package | yes | authorities, actions, categories, permission names, `P.beta` (harmless) |
| `P:<proc>` | yes | process-name comparisons; also rename absolute `android:process` values starting with `P:` |
| `P_preferences`, `P_` prefixes | yes | default SharedPreferences file name compared literally |
| `package:P`, `/data/data/P/`, `/data/user/0/P/`, `content://P…`, `vnd.…P…` MIME | yes | MIME only together with `res/xml/contacts.xml` |
| `https://play.google.com/store/apps/details?id=P`, `market://details?id=P` | **no** | links to the real app in the store are correct as they are |
| dotted names of classes that exist (`P.MainActivity`, `P.Foo$Bar`) | **never** | classes are not renamed; `setClassName(newPkg, "P.MainActivity")` is correct |
| type descriptors `LP/…;`, JNI paths `P/…` in `.so` | **never** | |
| `P.<x>` equal to another installed / `<queries>` package (e.g. `com.whatsapp.w4b`) | **never** | sibling app |
| anything in an app flagged by `CompatScanner` as anti-tamper/banking | no | route to Sandbox |

`res/xml` attributes to rewrite when their value is P-derived: `account-authenticator@accountType`, `sync-adapter@accountType` (and `@contentAuthority` only if it is one of the app's own renamed authorities), `searchable@searchSuggestAuthority`, `intent@targetPackage` in preference/shortcut XML, `@android:authorities` in any XML. **Coupling rule:** `accountType` is only rewritten when the dex bare-`P` rewrite is also applied (otherwise code calls `AccountManager` with the old type and the authenticator declares the new one → still broken). Manifest intent-filter `action`/`category` names that start with `P.` follow the same coupling.

### A.6 Other failure modes and their fixes

| Area | Failure in a clone | Fix (who does what) |
|---|---|---|
| Deep links / App Links | clone duplicates `VIEW`+`BROWSABLE` filters; verified links (`autoVerify`) can't verify for our key → links open the original or a chooser | user option per clone: *Keep links / Strip web links / Strip all link handling* (already on the roadmap); default "strip verified https links, keep custom schemes" [inferred] |
| Implicit broadcasts with app-specific actions (`P.OPEN_ACCOUNT`) | original and clone both receive | coupled action rename (A.5) |
| FileProvider | covered for androidx ≥1.7 (dual authority); older androidx or custom subclasses building `getPackageName()+".provider"` | with same-length rename the hard-coded and runtime-built names coincide; keep dual authority for `.cloneN` clones |
| Accounts / sync adapters | authenticator conflict (A.3) | res/xml + dex coupled rename; App Cloner also removes the clone's accounts on "new identity" [excerpt] |
| Widgets | normally fine (configure activity = class name; `RemoteViews` use runtime package); Plus widgets run in an app-zygote process (already excluded from the stub) [r06] | no change; verify widget picker on device |
| Native libs | package strings rare (none in Plus/Telegram); JNI paths must stay | scan + report; patch only same-length exact `P`, `/data/data/P/` and `P:` occurrences under an "aggressive" toggle (App Cloner's "Skip native libraries" exists because this can crash [r01]) |
| Process-name checks (multi-process apps) | app compares `getProcessName()` to literal `P` / `P:push` and skips init | bare + `P:` rewrite |
| `sharedUserId` apps | stripped → sibling data sharing lost | keep current behaviour + warning |
| Google sign-in, FCM, Play billing, Integrity | certificate-bound — cannot be fixed by repackaging | unchanged: compat warning → Sandbox / Shizuku clone profile |

### A.7 Prioritised improvement list (engine)

| # | Change | Failure modes fixed | Effort | Risk |
|---|---|---|---|---|
| 1 | **Per-clone diagnostics categories** (A.3 classes, res/xml hits, `.so` hits) in the build report | makes every next device report actionable | S | none |
| 2 | **Same-length package name for new clones** (A.4 rules, collision checks) | enables 3–5 everywhere incl. `.so` | S | low (naming only) |
| 3 | **Classified dex rewrite, hybrid**: in-place when order holds, ARSCLib full rewrite of that dex otherwise (separate process, `largeHeap`, only affected dex) | bare `P`, `P.`-concatenation, `P:`, `P_`, `package:P`, `/data/data/P` paths (Plus: 9 call sites; Telegram: `/data/data/org.telegram.messenger/files`) | M | medium — gate by tests + d8/dexdump verification in CI |
| 4 | **res/xml rewriter** (A.5 attribute list) coupled with 3 | account authenticator / sync adapter conflicts, account-settings intents, searchable authorities | S–M | low |
| 5 | **Manifest: P-prefixed actions/categories and absolute process names** coupled with 3 | cross-talk between original and clone broadcasts; process checks | S | low |
| 6 | **Link-handling options** (keep / strip https / strip all) | links opening the wrong copy, chooser spam | S | low |
| 7 | **Optional `.so` same-length patch** (aggressive mode, off by default) | native code that hard-codes the package or data path | S | medium |
| 8 | **Per-clone signing key** (also a privacy feature, B.2) | cross-clone ANDROID_ID linking | M (key management, backup v2) | low technically; key-loss risk ×N |
| 9 | **Shizuku clone-profile route** ("Spaces") next to the work-profile Sandbox | apps that are certificate-bound (Google sign-in, FCM, Integrity) get a *real* second copy | M | device-dependent count of profiles [r01] |

Test plan additions: JVM tests for every A.5 row (synthetic dex built with d8 from tiny Java sources containing each pattern), real-APK probe on Plus + Telegram + 3 more popular open-source apps (e.g. Signal FOSS build, Element, NewPipe), `d8`/`dexdump` validation of every rewritten dex, and on-device checks: account creation, contact sync, share-sheet, notification images, process-specific init.

---

## B. Device identity / privacy

### B.1 What a normal app can read (API 26–36)

All rows are for a third-party app (not system, not device/profile owner, no carrier privileges).

| Identifier | API 26–28 | API 29 | API 30–36 | Notes / sources |
|---|---|---|---|---|
| `Build.MANUFACTURER/BRAND/MODEL/DEVICE/PRODUCT/BOARD/HARDWARE/ID/DISPLAY/FINGERPRINT/TYPE/TAGS` | yes | yes | yes | `public static final String X = getString("ro.…")`, `FINGERPRINT = deriveFingerprint()` [opened AOSP Build.java]. `SOC_MODEL/SOC_MANUFACTURER` API 31+ |
| `Build.SERIAL` | `"unknown"` for targetSdk ≥ 26 | same | same | [opened Build.java: "always set to UNKNOWN"; excerpt Android 8 docs] |
| `Build.getSerial()` | needs `READ_PHONE_STATE` | **SecurityException** (target ≥29) / null (target ≤28) | same | needs `READ_PRIVILEGED_PHONE_STATE` from Android 10 [opened Android 10 privacy changes] |
| `TelephonyManager.getImei/getDeviceId/getMeid/getSimSerialNumber/getSubscriberId` | needs `READ_PHONE_STATE` | **SecurityException** (target ≥29) / null or placeholder (target ≤28 with `READ_PHONE_STATE`) | same | [opened Android 10 privacy changes; AOSP device-identifiers excerpt] |
| `SubscriptionInfo.getIccId()` | `READ_PHONE_STATE` | privileged | restricted regardless of target (Android 11) | [opened user-data-ids] |
| `Settings.Secure.ANDROID_ID` | yes, **per (signing key, user, device)** | same | same | [opened Settings.Secure ref + AOSP SettingsProvider]; survives app reinstall if key unchanged [excerpt Android O blog] |
| Wi-Fi/Bluetooth MAC via `WifiInfo`/`BluetoothAdapter` | constant `02:00:00:00:00:00` since Android 6 | randomized per network by default | `NetworkInterface.getHardwareAddress()` → null; no `RTM_GETLINK` (target ≥30) | [opened user-data-ids; Android 10 privacy changes] |
| SSID/BSSID, scan results, cell info | need location permission | `ACCESS_FINE_LOCATION` | same | [opened Android 10 privacy changes] |
| Advertising ID (Play services) | yes, resettable | yes | target ≥33 needs `AD_ID` permission, else zeros; zeros when user deleted/limited it | [excerpt Google AdvertisingIdClient.Info reference, Android 13 behaviour changes] |
| App Set ID / Firebase installation ID / own GUID | per developer / per install | same | same | [opened user-data-ids] — a clone is a fresh install, so these are already unique per clone |
| Widevine device unique id (`MediaDrm`) | "per-APK identifier" | same | same | [opened user-data-ids, DRM section] |
| `/proc/net` | yes | **blocked** | blocked | [opened Android 10 privacy changes] |
| GSF ID (`content://com.google.android.gsf.gservices`) | readable with GSF `READ_GSERVICES` permission | ? | ? | **not verified** here; App Cloner randomizes it [excerpt] — treat as readable |
| Native props (`__system_property_get("ro.product.model")`) | yes for public `ro.product.*`; `ro.serialno` blocked by SELinux | same | same | [inferred; common knowledge] |

**Conclusion:** on Android 10+ the *hardware* identifiers (IMEI/MEID/serial/ICCID/MAC) are already hidden from normal apps. What remains for fingerprinting are **Build/property values, ANDROID_ID, advertising/GSF/DRM IDs**, plus everything not on this table (screen, sensors, GPU, fonts, IP).

### B.2 Can a purely repackaged clone change what the app reads?

The values come from: the system property area (Build fields are copied into `android.os.Build` static fields when the class initialises in the zygote), the Settings provider (ANDROID_ID, generated in `system_server` from the clone's certificate), telephony/Wi-Fi/MediaDrm system services, and Google Play services (Ad ID, GSF). A repackaged APK changes only the app's own files, so **it cannot intercept those calls** unless it brings a hooking layer. What it *can* do without hooks:

| Lever (no root, no Xposed, no container) | Effect | Status / limits |
|---|---|---|
| **Per-clone signing key** | each clone gets its own ANDROID_ID, generated by Android (HMAC of the cert); stable across clone reinstall and Mi Cloner reinstall *if the key is kept* | [opened AOSP]. Not a value we choose. Existing clones keep the shared key unless rebuilt via export→reinstall→import. Data helper is unaffected (it checks **Mi Cloner's** cert, `Guard.java`) |
| **Stub sets `Build.*` via reflection** in `StubFactory.instantiateClassLoader/instantiateApplication` | Java code that reads `Build.MODEL` etc. sees the profile; also `System.setProperty("http.agent", …)` | Android 9–16; Android 17+ only if clone targetSdk < 37 [opened Android 17 change: `IllegalAccessException`]. ROMs use exactly `getDeclaredField` + `setAccessible(true)` + `set(null, v)` [excerpt ProtonAOSP/CalyxOS]. Fields are not inlined into app code (initialised via function call [opened Build.java]). **Does not cover** `SystemProperties.get`, native props, `/system/build.prop` reads, WebView's own UA (unverified), GMS processes. Must be verified on device |
| Remove `AD_ID` permission | Ad ID = zeros (target ≥33) | [excerpt]; existing permission-removal UI |
| Remove `READ_PHONE_STATE`, location, `ACCESS_WIFI_STATE` | less telephony/network surface | may break features; user choice |
| Fresh install per clone | FID / App Set ID / app GUIDs differ automatically | inherent |
| Shizuku | can grant/revoke permissions and set appops for clones (e.g. deny phone state) | **cannot** change `ro.*` props or per-app SSAID; no per-app Build spoofing [inferred: `ro.*` props are write-once by init; SSAID is in system_server] |

What **needs a hook layer** (chosen ANDROID_ID value, GSF ID, Ad ID value, DRM id, IMEI/serial for legacy apps, `SystemProperties`, native `__system_property_get`, WebView UA, MediaDrm):

| Option | How | Pros | Cons |
|---|---|---|---|
| **(a) LSPosed/Vector module** (root: Magisk/KernelSU + Zygisk) | per-package scope; hooks `Settings.Secure.getString*`, `TelephonyManager`, `Build` fields, `SystemProperties`, `MediaDrm`, app-side `AdvertisingIdClient` | mature ecosystem: Privacy Kit (Java layer via LSPosed + optional Zygisk native companion for props, /proc, /sys), SpoofMyDevice, Guise Reborn, Doppel (XPrivacyLua successor), Android Faker [excerpt modules.lsposed.org / GitHub]; no change to the clone | needs root; Vector ≥2.1 dropped legacy API 100 modules [excerpt] |
| **(b) Embedded hook engine (LSPatch/NPatch style)** | ship LSPlant (ART hooks, LGPL-3.0) + our hook dex inside each clone, loaded by our `appComponentFactory` (LSPatch replaces the factory the same way) [opened LSPatch README; excerpt DeepWiki] | no root; per-clone | native .so per ABI, 16 KB alignment, breaks with ART changes, AV/Play-Protect flags, much larger crash surface; native props need PLT hooks (bhook) as well; LSPatch itself is GPL-3 (use as reference only) |
| **(c) Virtual container** (VirtualApp/NewBlackbox) | guest runs inside Mi Cloner with proxied system services | "device spoofing cloners" use this; can fake almost anything in Java | targetSdk 28, per-release breakage, Play policy on containers, VirtualApp commercial licence [r01] — **not recommended** |
| **(d) Shizuku** | — | — | not applicable (above) |

**Verdict:** *Partial.* With our current engine + small additions we can deliver: unique per-clone ANDROID_ID (OS-generated), chosen brand/model/fingerprint **for Java `Build` readers** (Android 9–16 / target < 37), zeroed Ad ID, and hardware IDs that Android already hides. We **cannot** deliver chosen ANDROID_ID/GSF/Ad ID/DRM values or native-property spoofing without LSPosed (root) or an embedded hook engine.

Ethical framing for the UI: the profile protects the user's real device identity from apps they install and keeps multi-account clones from being linked by device IDs. The stub does not run in GMS processes, and apps flagged by `CompatScanner` keep the Sandbox route. Consistency warning: a fake Build profile combined with the real screen/GPU/SoC is itself a fingerprint signal; default stays "Real device".

### B.3 Field-by-field delivery matrix (what the picker can promise)

| Field | Without hooks (v1.3) | With LSPosed module (v1.4 plan) | With embedded engine (later) |
|---|---|---|---|
| MANUFACTURER, BRAND, MODEL, DEVICE, PRODUCT, FINGERPRINT, BOARD, HARDWARE | **Applied** for Java readers (Android 9–16; 17+ if target < 37) | + `SystemProperties.get` (+ native props with Zygisk companion) | + native via PLT hook |
| VERSION.*, Build.ID | keep **real** (consistency) | real | real |
| ANDROID_ID | **Unique per clone** (per-clone key; OS value, not the generated one) | generated value | generated value |
| IMEI / MEID / serial / ICCID | **Hidden by Android 10+** (show "hidden by Android") | generated (matters for target ≤28 apps on old devices) | generated |
| Wi-Fi / BT MAC | **Hidden by Android** | generated | generated |
| Advertising ID | **Zeros** if user enables "Remove AD_ID" | generated | generated |
| GSF ID, MediaDrm id, App Set ID | real / per-APK / per-install | generated | generated |
| WebView/system User-Agent | `http.agent` via stub; WebView UA unverified | hooked | hooked |

### B.4 Device data set (`research/data/devices.json`)

- **Source of models:** Google Play's public supported-devices list `https://storage.googleapis.com/play_public/supported_devices.csv` [opened; downloaded 2026-12-06, 54 976 rows; copy in `web/downloads/devices/`]. Columns used: Retail Branding, Marketing Name, `Device` (= `Build.DEVICE`), `Model` (= `Build.MODEL`). Cross-check with real fingerprints seen in search results matches (Pixel 8 `shiba`, Galaxy S23 `dm1q`/`SM-S911B`, S24 `e1s`, OnePlus 12R `OP5D35L1`/`CPH2585`) [excerpt dumps/LineageOS/android_dumps].
- **Coverage:** 155 models — Samsung 16 (S26/S26+/S26 Ultra … A16, Z Flip7/Fold7), Google 12 (Pixel 8–10 incl. 10a/Fold), Xiaomi 20 (Xiaomi 13–15T, Redmi, POCO with `buildBrand` Redmi/POCO), Huawei 10, Nokia/HMD 13, Honor 11, OnePlus 11, OPPO 11, vivo 12, realme 10, Motorola 10, Sony 10, Asus 9. Each model has a preferred global variant plus every variant from the CSV.
- **Huawei caveat:** post-2019 Huawei phones ship without Google Play, so Google's list stops at P30/Mate 20/nova 5T; newer Huawei models would need GSMArena (not fetched).
- **Brand meta** (`MANUFACTURER`, `BRAND`, product/incremental templates, IMEI reporting-body prefix) is per brand with an `evidence` field: Samsung, Google, Xiaomi, OnePlus, OPPO templates are **seen** in real fingerprints; the rest are **inferred** and must be checked against one real device dump each before release.
- **Fingerprint rule:** `{brand}/{product}/{device}:{release}/{buildId}/{incremental}:user/release-keys` [excerpt AOSP makefile], with `release` and `buildId` taken from the **real** device so `Build.VERSION.*` stays consistent.
- **TAC (IMEI prefix):** the open Osmocom TAC DB (CC-BY-SA 3.0) [opened, 22 529 rows] has essentially **no** current models (0 hits for Galaxy S2x, Xiaomi 1x, OnePlus 1x; Pixel only up to 4a) → model-matched TACs are not available from open data; we use the brand's reporting-body prefix (`35` BABT, `86` TAF China) + random digits. Cosmetic anyway (B.1).
- Regenerate with `python3 work/proto07/build_devices.py web/downloads/devices/play_supported_devices_2026-12-06.csv research/data/devices.json` (edit the `SEL` lists to add models).

### B.5 Identity generator (reference: `research/data/identity_generator_reference.py`)

Algorithm (runnable; tested: Luhn verified against the known IMEI `490154203237518`; 5 "Galaxy S26" clones → 5 distinct profiles; same seed → identical profile):
1. **Seed:** 32 bytes from `SecureRandom`, created once when the profile is first assigned to a clone. Never derived from clone number/time (non-sequential by construction).
2. **Per-field streams:** `HMAC-SHA256(seed, "micloner/identity/v1/" + field + counter)`; digits/characters by rejection sampling (no modulo bias). Fields are independent, so regenerating one field doesn't move the others.
3. **Fields:** `ANDROID_ID` 16 lowercase hex (reject all-zero and the well-known duplicate `9774d56d682e549c`); IMEI×2 = TAC(8: brand RBI + random, or a model TAC pool if ever available) + SNR(6) + Luhn digit; serial in a brand-shaped format (approximate, inferred); MACs = random unicast, locally-administered (`x2:`), like Android's own randomisation; GSF ID 16 hex; Ad ID = UUIDv4; MediaDrm id 64 hex; Build fields from `devices.json` + brand templates (product, incremental).
4. **Uniqueness across clones of the same model:** 256-bit seeds make collisions negligible (64-bit ANDROID_ID: ~n²/2⁶⁵); Mi Cloner additionally checks a new profile against every known profile (its registry **and** `identity.json` read from each installed clone's APK) and re-rolls the seed on any field clash. 5 clones all "Galaxy S26" share model/device/product but differ in every ID and in the build incremental.
5. **Persistence (survives Mi Cloner reinstall):**
   - Canonical copy **inside the clone**: `assets/micloner/identity.json` (written at build time, next to `micloner/stub.properties`); the stub reads it at startup.
   - Mirror in Mi Cloner's `CloneRecord` (DataStore) and in the encrypted `.micloner` backup.
   - Recovery after Mi Cloner reinstall: read `identity.json` from the installed clone's `ApplicationInfo.sourceDir` (any app can read installed APKs [r01]); rebuilds/updates reuse it, so identity is stable across clone updates.
   - Privacy note: other apps that can list packages can also read this asset; it reveals only the fake profile (acceptable; we don't hide that it is a clone).
6. **"New identity"** = new seed. Offer it together with "clear clone data" (apps keep their own install IDs, so a new device identity without clearing data does not unlink anything) and, where ANDROID_ID matters, explain that the OS value changes only with a new signing key (reinstall via export→import).

---

## C. v1.3 plan

### C.1 Ship first (pure wins, no new risk class)
1. **Diagnostics categories** (A.7 #1).
2. **Same-length package name for new clones** — user choice in the clone editor: "Compatible package name (recommended)" vs ".cloneN"; default ON for new clones.
3. **res/xml rewriter + coupled dex/manifest rename** (A.7 #3–#5) — hybrid in-place / ARSCLib full rewrite; ARSCLib path only in a `:engine` process with `largeHeap`, only for affected dex; abort to "manifest-only" if verification fails.
4. **Link-handling options** (A.7 #6).
5. **Per-clone signing key** for new clones (default ON, user can choose "shared key") with backup format v2 (all keys); explain "unique Android ID per clone".
6. **Privacy preset** (permission removal already exists): Remove `AD_ID`, `READ_PHONE_STATE`, optional location/Wi-Fi state — each a visible toggle.

### C.2 Device profile (honest presentation)
7. **Picker:** brand → model (from `devices.json`), "Real device" default, "Random model of this brand", "New identity".
8. **Generator + storage** (B.5) in `:engine` (Kotlin port of the reference script) + `identity.json` asset + record mirror + backup.
9. **Stub applies `Build.*`** (B.2) when a profile is set; skips itself on Android 8.x (no factory) and on Android 17+ when the clone targets ≥37; never in isolated/app-zygote/`:micloner_data` processes.
10. **Per-field status chips** from the B.3 matrix: *Applied* · *Unique per clone (by Android)* · *Hidden by Android* · *Needs LSPosed (root)*. No field is shown as spoofed unless it is.
11. **Debug "ID probe" screen** (or tiny test APK cloned like any app) that prints what a clone actually sees: Build fields, ANDROID_ID, Ad ID, `http.agent`, WebView UA, `getprop ro.product.model` via `Runtime.exec`. Needed to verify B.2 on HyperOS before claiming anything.

### C.3 Later
- v1.4: **Mi Cloner LSPosed companion module** (opt-in, root users) that reads each clone's `identity.json` and hooks Settings/Telephony/SystemProperties/MediaDrm/Ad ID in scoped clones — lowest-risk way to deliver the full profile.
- v1.4: **Shizuku clone-profile route** for certificate-bound apps.
- Experiment only: embedded LSPlant engine (b); not before the LSPosed route has proven the hook set.
- Not planned: virtual container.

### C.4 User choices to expose
Package-name style (compatible vs `.cloneN`); per-clone vs shared signing key; link handling; aggressive `.so` patching; each privacy permission removal; device profile (real / chosen / random) and "new identity (+ clear data)"; LSPosed integration on/off.

---

## D. Prototypes and files

| Path | What |
|---|---|
| `research/data/devices.json` | 155-model data set (B.4) |
| `research/data/identity_generator_reference.py` | reference generator; `python3 … [Brand "Marketing name"]` prints 5 unique profiles + self-checks |
| `work/proto07/build_devices.py` | builds `devices.json` from the CSV |
| `work/proto07/classify.py` | categorises package-derived dex strings (A.3) — `python3 classify.py <pkg> classes*.dex` |
| `work/proto07/DexRename.java` | ARSCLib full string-pool rename prototype + call-site finder (A.4 option C). `javac -cp micloner/engine/libs/arsclib-1.4.0-nostubs.jar DexRename.java; java -Xmx512m -cp <jar>:. DexRename in.dex out.dex old.pkg new.pkg` |
| `web/downloads/devices/play_supported_devices_2026-12-06.csv` | UTF-8 copy of Google's list |

Extracted dex/res/so copies used for the measurements were deleted after the runs (inputs remain in `work/probe/in_plus`, `work/probe/in_tg`).

## E. Sources

Opened:
- Settings.Secure `ANDROID_ID` — https://developer.android.com/reference/android/provider/Settings.Secure#ANDROID_ID
- Privacy changes in Android 10 — https://developer.android.com/about/versions/10/privacy/changes
- Best practices for unique identifiers — https://developer.android.com/identity/user-data-ids
- Behavior changes: apps targeting Android 17 (static final fields) — https://developer.android.com/about/versions/17/behavior-changes-17
- AOSP `SettingsProvider.java` (`getSsaidSettingLocked`, `generateSsaidLocked`) — https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SettingsProvider/src/com/android/providers/settings/SettingsProvider.java
- AOSP `Build.java` — https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/os/Build.java
- JingMatrix/LSPatch README — https://github.com/JingMatrix/LSPatch
- Google Play supported devices CSV — https://storage.googleapis.com/play_public/supported_devices.csv
- Osmocom TAC database — https://tacdb.osmocom.org/export/tacdb.csv
- research/01 and research/06 sources (TwinnDroid, NewBlackbox, Shelter, App Cloner overview, APKEditor discussion #26)

Excerpt only:
- Android 8.0 behavior changes — https://developer.android.com/about/versions/oreo/android-8.0-changes ; Android O identifiers blog — https://android-developers.googleblog.com/2017/04/changes-to-device-identifiers-in.html ; AOSP device identifiers — https://source.android.com/docs/core/connect/device-identifiers
- AdvertisingIdClient.Info — https://developers.google.com/android/reference/com/google/android/gms/ads/identifier/AdvertisingIdClient.Info ; Android 13 behavior changes — https://developer.android.com/about/versions/13/behavior-changes-13
- MT Manager manual, APK 共存 — https://www.kancloud.cn/jouyo/mtdoc/959667 , https://www.bookstack.cn/read/mt-manual/939622ad9877bdce.md
- NP Manager — https://github.com/githubXiaowangzi/NP-Manager (+ /releases) ; 52pojie provider-conflict thread — https://www.52pojie.cn/thread-1411158-1-1.html
- apk-editor-studio discussion #39 — https://github.com/kefir500/apk-editor-studio/discussions/39 ; SavedByLight/AppCloner — https://github.com/SavedByLight/AppCloner
- App Cloner: options list https://appcloner.com/ ; New identity https://appcloner.blog/2020/08/29/new-identity ; 4.0 device profiles https://appcloner.blog/2026/08/28/whats-new-in-app-cloner-4-0 ; packages summary https://appcloner.blog/2020/01/28/app-cloner-packages-summary
- Build field reflection in ROMs — https://github.com/ProtonAOSP/android_frameworks_base/commit/5a54bfd846c7a26ba4820a361a6fec779edf8c5a , https://gitlab.com/CalyxOS/platform_frameworks_base/-/commit/be0576451edecc0bcc7436ac8449c26f0ee6650e
- Fingerprint examples — https://github.com/leddaz-dump-stash/samsung_dm1q_dump , https://t.me/s/android_dumps , https://github.com/LineageOS/android_device_samsung_dm1q/blob/lineage-24.0/lineage_dm1q.mk , https://buildbench.dev/xiaomi-build-string-incremental-vs-fingerprint
- LSPosed modules — https://modules.lsposed.org/module/com.sal.privacykit/ , https://github.com/BuSung-dev/SpoofMyDevice , https://github.com/daxiaamu/Guise_Reborn/ , https://github.com/akano12/Doppel ; Vector/LSPosed variants — https://flashouselab.net/en/2026/11/lsposed-variants-functions-and-drawbacks ; LSPatch v1.2 notes — https://github.com/JingMatrix/LSPatch/releases/tag/v1.2

## F. Open questions / not verified
- `Build.*` reflection inside a clone process on HyperOS/Android 15–16: needs the C.2 #11 probe on the user's phone (ART could in theory constant-fold; ROM practice says it works).
- Whether WebView's default UA follows a runtime-changed `Build.MODEL`.
- GSF ID readability rules on current GMS.
- Exact AccountManager behaviour for two packages declaring the same account type (inferred from framework rules; confirm on device with Plus).
- Brand templates marked *inferred* in `devices.json`.
- ARSCLib full rewrite cost on a phone (desktop numbers only); jumbo-string edge cases.
