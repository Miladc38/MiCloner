# 05 — Export / Import App Data for Mi Cloner clones

_Compiled 2026-12-05. Every source below marked **[opened]** was fetched and read; **[excerpt]** means only a search snippet was seen, and claims resting on it are weaker. **[verified]** means I checked it myself in the sandbox (code read, APK inspected, or experiment run). Inferences are labeled **(inferred)**._

---

## 0. TL;DR

1. **How App Cloner does it.** App Cloner (AppListo) runs injected code **inside every clone**: a `com.applisto.appcloner.classes.DefaultProvider` with `$DefaultReceiver` and `$DefaultActivity`, plus other services. The host app drives export and import and gets results back by broadcast. The documented behaviour: it terminates the app, writes an encrypted, unmodifiable `.data` file, can import into any clone of the same original app, and leaves out Android accounts, SD-card files and cloud settings. Since 3.0 there is also an ADB broadcast API (`com.applisto.appcloner.api.action.EXPORT_APP_DATA` / `IMPORT_APP_DATA`). The actual code is protected by DexProtector, so it can't be read; details are in §1.
2. **Recommended design for Mi Cloner.** Inject a small helper written in Java with no dependencies, compiled with d8 and added as the next `classesN.dex`. It contains:
   - an **exported `ContentProvider` in its own process `:micloner_data`**;
   - an **`android:appComponentFactory` wrapper**. In the data process it stops the app's own `Application` from running. In every other process it acts as a "restore fence", so the app can't start halfway through an import.

   Mi Cloner reaches the helper with `call()` and `openFile()` pipes. The helper only **streams a plain TAR out** (export) or **reads one in into a staging area, checks each file's SHA-256, swaps it into place atomically with a journal, and kills the app's processes** (import). Mi Cloner does all compression (zstd), encryption (chunked AES-256-GCM, the "STREAM" construction) and validation. Caller check: a `signature` permission on the provider, plus a runtime check of `Binder.getCallingUid()` and `PackageManager.hasSigningCertificate()` against Mi Cloner's certificate SHA-256, which is baked into the clone's manifest at build time.
3. **Hard limits that cannot be fixed.** Anything encrypted with an **Android Keystore** key won't decrypt on another phone, or after the clone is reinstalled. Affected: Signal's database secret, EncryptedSharedPreferences / Tink keysets, firebase-auth's persisted keyset, the Stripe SDK. Restore points on the **same** phone into the **same installed** clone work fully. The helper should **list the clone's Keystore aliases and spot EncryptedSharedPreferences files**, so Mi Cloner can warn before the user relies on a cross-device backup.
4. **Telegram should survive a cross-device move.** Its session lives in `files/tgnet.dat` (plus `files/accountN/` for extra accounts), with `shared_prefs/userconfing.xml` and `files/cache4.db` (WAL mode). Telegram uses the Keystore only for the optional fingerprint-passcode key. CloudSEK reports that Telegram (and WhatsApp) sessions keep working after a full data copy to another phone. I found **no direct user report of App Cloner + Telegram**; treat this as very likely, not proven, until tested on two phones.
5. **No-injection fallback.** Shizuku + `run-as`, for clones built as `debuggable`. It works (AOSP `run-as` allows the shell uid on debuggable packages, and someone already ships it: `timschneeb/debuggable-app-data-backup`). Costs: significant runtime slowdown, apps that detect debuggable builds break, and any ADB/Shizuku client can read the clone's data. Offer it as an **advanced, opt-in mode** only. Root mode (libsu, tar, chown/chcon as Neo Backup does) is for **original** apps.
6. **Shizuku silent install.** Library `dev.rikka.shizuku:api:13.1.5` + `provider:13.1.5` (latest on Maven Central). Standard approach: wrap `IPackageInstaller` with `ShizukuBinderWrapper`, use installer name `"com.android.shell"`, add `INSTALL_ALLOW_TEST | INSTALL_REPLACE_EXISTING` (+ `INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK` on 14+). On **HyperOS** a shell install needs **"Install via USB"** and **"USB debugging (Security settings)"** turned on, or it fails with `INSTALL_FAILED_USER_RESTRICTED`. Alternative: create the session under Mi Cloner's own uid and auto-approve through Shizuku (`IPackageInstaller.setPermissionsResult(id, true)`), which is the vvb2060 / InstallerX "non-ADB" approach. Without Shizuku, keep the current flow: `setRequireUserAction(USER_ACTION_NOT_REQUIRED)` already gives silent **updates** of clones Mi Cloner installed itself, when the target-SDK floor is met.

---

## 1. How App Cloner implements Export / Import app data

### 1.1 What the official docs say [opened]
- **Add-ons page** (https://appcloner.blog/2018/07/31/app-cloner-add-ons): "back up and restore internal app settings and files … move clones to other devices and keep different versions of the app state as restore points. The exported app data cannot be viewed or modified and you can only use the app data for clones of the same original app. **Android accounts, app files from internal or external SD-cards or cloud-based app settings are NOT included.** The export and import process **terminates the app to avoid files being locked**. When importing app data, any existing files are replaced and cannot be recovered afterwards."
- **Overview** (https://appcloner.blog/2020/04/19/app-cloner-overview) [excerpt]: covers "settings, preferences, and any login tokens or cookies"; "Exported data is **encrypted**, cannot be modified, and is only compatible with clones of the same original app (**though it can be re-imported to clones with a different clone number**)". In other words, App Cloner restores into a **different package name**.
- **3.0** (https://appcloner.blog/2025/01/17/whats-new-in-appcloner-3-0) [excerpt]: batch export/import to a chosen directory, with file names that include the clone number.
- **ADB API** (https://appcloner.blog/2025/05/09/export-import-app-data-api) [opened]:
  ```
  adb shell am broadcast -p com.applisto.appcloner -a com.applisto.appcloner.api.action.EXPORT_APP_DATA \
      --es package_name <pkg> --es path <path> [--ez include_runtime_settings true|false] [--es password <pw>]
  adb shell am broadcast -p com.applisto.appcloner -a com.applisto.appcloner.api.action.IMPORT_APP_DATA \
      --es package_name <pkg> --es path <path> [--ez include_runtime_settings ..] [--ez include_identity_values ..] [--es password <pw>]
  ```
  Files are `.data`. Password protection is optional. Requests are queued and finish with a notification. **Runtime clone settings** and **identity values** (the spoofed Android ID and other IDs) can travel with the data. That matters because the real `ANDROID_ID` is "unique to each combination of app-signing key, user, and device" (https://developer.android.com/reference/android/provider/Settings.Secure [opened]), so it changes on a new phone unless it's spoofed and carried along.
- **Bundle app data** (https://appcloner.blog/2018/09/11/bundle-app-data) [opened excerpt]: a previously exported data file can be baked into a clone APK as its initial data, optionally restored at every start. "You can only export and bundle app data from cloned apps; you cannot export app data of original apps." So the mechanism only exists **inside clones**.
- **Device locking** (https://appcloner.blog/2019/08/18/device-locking/) [excerpt]: clones are locked to the device. To move one, install App Cloner on the new phone, make a new clone, then import the data.
- Other in-clone runtime features confirm the injected-runtime design: "Accessible data directory", "Data directory FTP server", "Documents provider" (https://appcloner.blog/2022/05/31/accessible-data-directory/ [opened]). There is also an **App info service** reachable with `adb shell dumpsys activity service <pkg>/com.applisto.appcloner.classes.AppInfoService` (https://appcloner.blog/2025/09/01/app-info-service/ [excerpt]).

### 1.2 What I found in the APK [verified]
I downloaded `AppCloner-4.0.15-26112313.apk` (86.8 MB) from the official link on https://appcloner.app/ [opened] and decoded its manifest with androguard:
- Host-side API receiver: `com.applisto.appcloner.api.ExportImportAppDataReceiver` (exported), with actions `…api.action.EXPORT_APP_DATA` / `IMPORT_APP_DATA`.
- Exported providers: `AppProvider`, `ApkProvider`, `util.MultiProcessPreferences` (authority `…provider.PublicPreferences`), `PurchaseInfoProvider`. These are how clones talk back to the host. Permission `com.applisto.appcloner.permission.DEFAULT` is declared.
- Bundled: `lib/*/libzstd-jni.so`, which points to **zstd** compression for data files **(inferred)**; `assets/libAliuHook.zip` and `assets/libAndHook.zip` (hook engines injected into clones); a repackaged `com.android.dx` in `classes4.dex` (builds dex on the device); `lib/*/libdexprotector.so`.
- The clone runtime (`assets/bc/classes.dex.xz`, `assets/libAppCloner.zip`) is **encrypted**. Its headers are not xz or zip; DexProtector is in use. **The export code can't be read statically.** Everything else here comes from docs and third-party scans.

### 1.3 Clone-side components (third-party scans)
- VirusTotal manifests of clones list `com.applisto.appcloner.classes.DefaultProvider`, `DefaultProvider$DefaultReceiver`, `DefaultProvider$DefaultActivity` / `$MyActivity`, and many `com.applisto.appcloner.classes.secondary.*` classes (https://www.virustotal.com/gui/file/0e7f3d55344e949ceffbff068f19864a330988a723b112988af010737d669b48 , …/81808b8f…, …/21a1ba82… [excerpt]).
- A Hybrid-Analysis static report of **App Cloner 2.6.0** shows the strings `com.applisto.appcloner.GET_APP_DATA_DONE`, `exportAppData; resultCode:` and `exporting_files,(\d+)/(\d+)` (https://hybrid-analysis.com/sample/2b7a7b2f…/67e7560f… [excerpt; the page is rendered with JS so I couldn't open the full report]).

### 1.4 Likely trigger flow (inferred from 1.1–1.3)
1. The host sends an explicit broadcast or provider call to the clone's injected `DefaultProvider` / `DefaultReceiver`. That starts the clone's process with the runtime.
2. The runtime terminates the app's other processes ("terminates the app to avoid files being locked"), archives the internal dirs as files are counted (`exporting_files,N/M` progress), and sends the data back to the host. The host receives it through its own exported provider or file path and sends `GET_APP_DATA_DONE` with a result code.
3. The host encrypts and saves the file (the `.data` format "cannot be viewed or modified"). Import runs the same channel in reverse and replaces existing files with no rollback.

Note what App Cloner **does not** offer: an automatic pre-import rollback point ("cannot be recovered afterwards") and external SD files. Mi Cloner can do better on both.

---

## 2. Recommended design for Mi Cloner

### 2.1 Why in-process injection is the primary route
- The **shell uid can't read `/data/data/<pkg>`**. The Shizuku README says so directly (https://raw.githubusercontent.com/RikkaApps/Shizuku-API/master/README.md [opened]), and the appback project confirmed it on a device (https://github.com/Rishu-s08/appback/blob/main/docs/ARCHITECTURE.md [opened]).
- `adb backup` / `bu` returns **no app data** for apps targeting API 31+ unless they are debuggable (https://developer.android.com/about/versions/12/behavior-changes-12#adb-backup-restrictions [opened]; appback measured "only a 47-byte header").
- `bmgr` + LocalTransport works through Shizuku, but the blob is system-owned, there is **one slot per app**, and it **can't be exported** (appback [opened]). That rules it out for portable backups.
- Code running **as the clone's own uid** can read and write every byte of its CE and DE storage and its `Android/data/<pkg>`. **Files it creates get the correct owner and SELinux MCS label automatically**, with no `chown` or `chcon`. Root tools have to repair both after a restore (see Neo Backup's `RestoreAppAction` in §4.4). This is also exactly what App Cloner does.

### 2.2 What gets injected at clone-build time (engine changes)
The engine already loads the APK with ARSCLib `ApkModule` and can `module.add(ByteInputSource(bytes, path))` (see `ManifestPatcher.setIcon` in `micloner/engine/.../ManifestPatcher.kt`). Steps:

1. **Dex.** Build a separate Gradle/Java module `:clonestub`: plain Java, **no Kotlin stdlib, no AndroidX**, roughly 30–60 KB. Compile it with `d8 --min-api 21`; d8 ships in the sandbox at `build-tools/35.0.0/d8` and `lib/d8.jar`. Ship the result as `assets/stub/micloner-stub.dex` with a `STUB_VERSION` int. At clone time, count the base APK's `classes*.dex` and add the stub as `classes{N+1}.dex`. **The numbering has to stay contiguous**, because the runtime loads `classes.dex, classes2.dex, …` in order. Put everything in the `com.milad.micloner.stub.*` package to avoid name clashes. No dexlib2 or smali rewriting is needed, because configuration goes in manifest `<meta-data>`.
2. **Manifest** (ARSCLib):
   ```xml
   <application android:appComponentFactory="com.milad.micloner.stub.StubFactory" ...>
     <meta-data android:name="micloner.origFactory" android:value="androidx.core.app.CoreComponentFactory"/> <!-- only if the app had one -->
     <meta-data android:name="micloner.hostPkg"   android:value="com.milad.micloner"/>
     <meta-data android:name="micloner.hostCert"  android:value="<SHA-256 of Mi Cloner signing cert, hex>"/>
     <meta-data android:name="micloner.stubVer"   android:value="1"/>
     <provider android:name="com.milad.micloner.stub.DataProvider"
               android:authorities="${clonePkg}.micloner.data"
               android:exported="true"
               android:permission="com.milad.micloner.permission.CLONE_DATA"
               android:process=":micloner_data"/>
   </application>
   ```
   Mi Cloner itself declares `<permission android:name="com.milad.micloner.permission.CLONE_DATA" android:protectionLevel="signature"/>` and `<uses-permission>` for it. If Mi Cloner isn't installed, the provider stays unreachable, so it fails closed. The engine already handles `appComponentFactory` when it absolutizes class names (`ManifestPatcher.kt` line 66 comment), so the original value is easy to capture into `micloner.origFactory`.
3. **Why `appComponentFactory`** (API 28+, "Allows application to override the creation of the application object", https://developer.android.com/reference/android/app/AppComponentFactory [opened]). Every process of a package instantiates the app's `Application` subclass, and that subclass can open databases. Telegram's `ApplicationLoader` initialises a lot of state, for example. In `:micloner_data` the factory returns a bare `android.app.Application`, so **no app code runs in the helper process**. In every other process it checks the **restore fence** (§2.5). All other `instantiate*` calls are forwarded to the original factory, or to the default. (The app's other providers aren't installed in our process, because providers only load in the process they are declared for.)
   - API 26–27: there is no `appComponentFactory`. Fallback options: not supported there (Milad's HyperOS phone is far above that), or the Shizuku `run-as` mode in §4.1.

### 2.3 IPC protocol (Mi Cloner ↔ clone helper)
Everything goes through `content://<clonePkg>.micloner.data/…`:

| Call | Direction | What it does |
|---|---|---|
| `call("info")` | → Bundle | stub version, package, `versionCode`/`versionName`, `targetSdk`, `Build.VERSION.SDK_INT`, per-root sizes and file counts (CE, DE, ext, ext-media, obb, cache), **AndroidKeyStore aliases** (`KeyStore.getInstance("AndroidKeyStore").aliases()`, which runs as the app's uid, so it sees the app's keys), whether EncryptedSharedPreferences/EncryptedFile were found (shared_prefs files containing `__androidx_security_crypto_encrypted_prefs_key_keyset__` / `__androidx_security_crypto_encrypted_file_keyset__`, names checked in AndroidX source [opened]), running process list. |
| `call("begin", {op, opts})` | → token | Kills the app's other processes and writes the fence. Returns a one-time session token and a warning list. |
| `openFile("/export/<token>?opts", "r")` | → PFD read end | Helper writes a **plain POSIX/pax TAR** into a `ParcelFileDescriptor.createReliablePipe()`. On failure it calls `closeWithError(msg)`, so Mi Cloner sees the error instead of a short but "valid" stream. |
| `openFile("/import/<token>", "w")` | → PFD write end | Helper reads the TAR into **staging** and hashes each file as it is written. |
| `call("commit", token)` | → result | Checks the staged hashes against the archive index, then does a journaled swap (§2.6). |
| `call("abort", token)` | → | Deletes staging and clears the fence. |
| `call("end", token)` | → | Clears the fence and schedules `System.exit(0)` for the helper process. |

Notes:
- Transfer uses **`openFile` pipes**, not Bundles, because Bundles have a ~1 MB binder limit.
- Mi Cloner has `QUERY_ALL_PACKAGES`, so it can resolve the provider. The clone can always see Mi Cloner, because "any app that accesses a content provider in your app" and "the app that installed your app" are automatically visible (https://developer.android.com/training/package-visibility/automatic [opened]).

### 2.4 Caller verification (security)
Check this at the top of `call()` and `openFile()`, **on the binder thread before handing work off**:
```java
int uid = Binder.getCallingUid();
String[] pkgs = getContext().getPackageManager().getPackagesForUid(uid);
boolean ok = pkgs != null && Arrays.asList(pkgs).contains(HOST_PKG)
    && getContext().getPackageManager().hasSigningCertificate(   // API 28
           HOST_PKG, hex(HOST_CERT_SHA256), PackageManager.CERT_INPUT_SHA256);
if (!ok) throw new SecurityException("not Mi Cloner");
```
Layers:
1. The `signature` permission on the provider. The OS refuses other callers.
2. uid → package → certificate digest, baked in at build time. This survives a permission-squatting app, because Android refuses a second app that defines the same permission name with a different signer (`INSTALL_FAILED_DUPLICATE_PERMISSION`). The runtime check is still the backstop.
3. A one-time session token from `begin`, needed for `openFile` and `commit`.
4. The plain TAR only ever goes down a pipe to the verified Mi Cloner process. **Encryption happens in Mi Cloner before anything touches shared storage.**
5. Give the helper **no** "export to path" function, so it can never write outside its own sandbox.

### 2.5 Process control and the restore fence
- `begin`: `ActivityManager.getRunningAppProcesses()` returns only the caller's own processes (since L). For every `pid != myPid`, call `Process.killProcess(pid)`, which is allowed for the same uid. Then poll `/proc/<pid>` until it's gone (timeout about 5 s). Telegram's current manifest has a main process plus `:widgets` [verified: only two `android:process` entries, both `:widgets`, in `TMessagesProj/src/main/AndroidManifest.xml`]. Your brief mentioned `:push`; it doesn't exist in today's source. Kill everything generically anyway.
- **Fence**: write `files/../.micloner_fence` (in the CE data dir) containing `{token, op, startedAt, ttl=15min}`. In every non-helper process, `StubFactory.instantiateApplication()` checks it. If it's present and fresh, it calls `Process.killProcess(Process.myPid())` right away, so the app can't restart mid-operation (FCM, JobScheduler, sticky services, a user tapping the icon). The TTL means a crashed helper can never brick the clone.
- When Shizuku is available, Mi Cloner can also run `am force-stop <clonePkg>` **before** calling `begin`. That cancels alarms and jobs. Do it before `begin`, because force-stop would also kill the helper process.
- After commit: clear the fence, send the result, `System.exit(0)` the helper, then Mi Cloner launches the clone (`getLaunchIntentForPackage`).

### 2.6 Import: staging, verification, journaled atomic swap
1. **Free-space check** with `StatFs` on each root's filesystem: need ≥ uncompressed size + 10% + 50 MB. If there isn't enough, offer **low-space mode** (wipe, then extract). It's allowed only after the automatic pre-import backup (§6.4) has been verified.
2. **Extract into staging** on the *same filesystem* as each root, so `rename(2)` is atomic:
   `CE: <dataDir>/.micloner_stage/`, `DE: <deDataDir>/.micloner_stage/`, `EXT: Android/data/<pkg>/.micloner_stage/`.
   - Path safety (zip-slip): reject absolute paths, `..`, NUL, unknown root prefixes, and symlink entries whose resolved target leaves the root. Never follow an existing symlink while writing (`Os.lstat` each parent).
   - Write with `FileOutputStream` and `fd.sync()` per file. Apply mode bits through `Os.chmod(path, mode & 0770)`, skipping world bits. Set mtime with `File.setLastModified`.
   - **Hash while writing** (SHA-256). Keep `(path, size, sha256)` in memory or in a temp file.
3. `commit`: compare against `MICLONER/index.json` (the last TAR entry, §6.2). Any mismatch, missing file or extra file → **abort, delete staging, existing data untouched**.
4. **Swap with a journal** at `.micloner_txn.json`, written with `fsync` before every step:
   ```
   state=SWAPPING, stageVerified=true
   for each top-level name X in current root (except lib, code_cache, .micloner_*):  rename(X -> .micloner_old/X)
   for each top-level name Y in stage:                                               rename(.micloner_stage/Y -> Y)
   state=COMMITTED; rm -rf .micloner_old; rm journal
   ```
   Moving **every** old top-level entry aside, including ones the archive doesn't have, makes the restored state exact. Stale `-wal`/`-shm` files can't mix with a restored database. SQLite says "Overwriting a database file with another without also deleting any hot journal" leads to corruption (https://www.sqlite.org/howtocorrupt.html [opened]).
5. **Crash recovery**: at every helper start, and in `StubFactory` for the main process, if a journal says SWAPPING with `stageVerified=true`, **roll forward**. Otherwise roll back from `.micloner_old`.

### 2.7 Export details
- **Roots**:
  - `ce/` = `context.getDataDir()`
  - `de/` = `createDeviceProtectedStorageContext().getDataDir()`
  - `ext/` = parent of `getExternalFilesDir(null)`, i.e. `Android/data/<pkg>` on the primary volume
  - optional `media/` = `getExternalMediaDirs()`
  - optional `obb/` = `getObbDir()`
- **Default excludes**, adapted from Neo Backup's `AssetHandler` (https://github.com/NeoApplications/Neo-Backup/blob/main/src/main/java/com/machiav3lli/backup/manager/handler/AssetHandler.kt [opened]):
  - `lib` (a symlink to the APK's native libs; differs per device/ABI)
  - `code_cache`
  - `cache` and `Android/data/<pkg>/cache` (user toggle, default **off**)
  - `shared_prefs/com.google.android.gms.appid.xml` ("appid needs to be recreated")
  - our own `.micloner_*`
  - WebView caches under `app_webview/**/{Cache,Code Cache,GPUCache}`
  - sockets and FIFOs (they can't go in TAR)
  - **Keep** `no_backup/` by default: some apps keep session state there, and Neo Backup makes it a toggle. **Keep** `app_webview/**/Cookies` and Local Storage, because those hold web logins.
- **Symlinks**: store as symlink entries only if the target is relative and inside the root. Skip and log anything else.
- **SQLite**: copy `*.db`, `*-wal`, `*-shm` and `*-journal` **raw, as a set, with every app process dead**. Don't try to checkpoint: many apps use SQLCipher or private VFSs that we can't open. **[verified]** In the sandbox I wrote 1,000 rows into a WAL-mode database with autocheckpoint off and copied the files. `db+wal+shm` reopened with **1000 rows**; `db` alone opened with **"no such table"**. Telegram's `cache4.db` is WAL (`cache4.db-wal` / `-shm` in `MessagesStorage.java` [opened]).
- **Large files**: stream at 256 KB per read. TAR needs the exact size up front, so record `size` from `lstat`, stream exactly that many bytes, and **abort the export if the file grew or shrank**. The fence makes that practically impossible. Use pax headers for sizes ≥ 8 GiB and paths > 100 chars (commons-compress `LONGFILE_POSIX`/`BIGNUMBER_POSIX`, or a hand-written ustar+pax writer in the stub to keep it dependency-free).
- **Index**: hash every file (SHA-256) while streaming. Emit `MICLONER/index.json` as the **final** TAR entry, so a single read pass is enough.

---

## 3. Known failure modes (what the user must be told)

### 3.1 Android Keystore keys (hardware-bound, can't be exported)
- "key material remaining non-exportable … Key material can be bound to the secure hardware … TEE … Secure Element" (https://developer.android.com/privacy-and-security/keystore [opened]). Keys belong to the **uid on that device**. Moving data to another phone, or **uninstalling and reinstalling the clone on the same phone**, leaves ciphertext with no key. The Mika app's docs put it as "uninstall invalidates those keys" (https://github.com/wangzan101/Mika/blob/main/docs/backup-export-import.md [excerpt]).
- Concrete victims:
  - **Signal**: `DatabaseSecretProvider` seals the SQLCipher database secret with `KeyStoreHelper.seal()` using an AndroidKeyStore AES-GCM key aliased `"SignalSecret"` [verified in `core/util/.../KeyStoreHelper.java` and `lib/storage/.../DatabaseSecretProvider.kt`]. A cross-device import means an unreadable database. App Manager's docs warn that apps "such as Signal or Element may crash if restored" (https://muntashir.dev/AppManager/en [excerpt]).
  - **EncryptedSharedPreferences / EncryptedFile (Jetpack Security, Tink)**: the docs say "The preference file should not be backed up … the key used to encrypt it will no longer be present" (https://developer.android.com/reference/androidx/security/crypto/EncryptedSharedPreferences [excerpt]). Tink maintainers: "The keys stored in keystore are not backed up" (https://github.com/tink-crypto/tink-java/issues/23 [excerpt]).
  - **firebase-auth** persisted keyset becomes undecryptable after a restore (https://github.com/firebase/firebase-android-sdk/issues/8392 [excerpt]). **Stripe Terminal** fails with `AEADBadTagException` after data transfer (https://github.com/stripe/stripe-terminal-android/issues/513 [excerpt]). Also flutter_secure_storage, MAUI SecureStorage and banking SDKs.
- **What we can do**: (a) detect and warn (alias list plus EncryptedSharedPreferences markers from `info`). (b) Same-phone restore points into the same installed clone still work fully, because the keys are still there. (c) There is no non-root way to move the keys. Even App Manager's root "back up Keystore" only worked with legacy keystore files, and it's off by default.

### 3.2 Device-bound sessions and attestation
- `ANDROID_ID` changes on a new device for the same signing key (Settings.Secure doc [opened]). Apps that tie a session to it may log out. Later, when Mi Cloner adds identity spoofing, carry the spoofed values in the archive, as App Cloner's `include_identity_values` does.
- Play Integrity / key attestation / SafetyNet challenges at login are already broken in repackaged clones (02-features research). Some apps re-check on resume: banking apps, Instagram. CloudSEK: "Instagram logged out all accounts and requested a new login" after a full transfer (https://www.cloudsek.com/blog/users-of-popular-android-applications-risk-getting-compromised-via-highly-privileged-device-migration-tools [opened]).
- **FCM/GCM tokens** are tied to the device; exclude `com.google.android.gms.appid.xml`. They don't work in re-signed clones anyway.

### 3.3 Telegram specifics [opened source]
- Session and auth keys: native `Config(instanceNum, "tgnet.dat")` in `jni/tgnet/ConnectionsManager.cpp`. The config path is `getFilesDirFixed()` = `files/`, or `files/account<N>/` for extra accounts (`ConnectionsManager.java`).
- Current user: `getSharedPreferences("userconfing")` for account 0, `"userconfig"+N` for the others (`UserConfig.java`; the "userconfing" misspelling is real).
- Messages cache: `files/cache4.db` + `-wal` + `-shm` (`MessagesStorage.java`).
- Keystore: used **only** by `FingerprintController` (RSA key `"tmessages_passcode"`, user-auth-bound) to unlock the passcode with a fingerprint. On a new device the key is missing and gets regenerated (`checkKeyReady`). The PIN passcode itself isn't Keystore-bound.
- `init(...)` passes `AndroidUtilities.getCertificateSHA256Fingerprint()` and the installer package to the server (`ConnectionsManager.java`). Whether the server binds sessions to the APK certificate is **unknown**. **Rebuild the clone on the new phone with the same per-install signing key** (Mi Cloner's `.micloner` backup already carries it) to remove that variable.
- Evidence a copied session works: CloudSEK lists **Telegram** (and WhatsApp, Discord, Snapchat, LinkedIn…) among apps that "failed to invalidate session cookies" after OEM Clone Phone transfers that copy app data (link above). That's strong evidence that copying `tgnet.dat` and the prefs keeps the login. I found **no explicit App Cloner + Telegram user report**. One Japanese report says LINE clones can't use LINE's own backup (https://detail.chiebukuro.yahoo.co.jp/qa/question_detail/q10321620295 [excerpt]); it's unrelated to file-level export.
- Media: Telegram keeps downloaded media in `Android/data/<pkg>/files/Telegram/...` (external) plus internal `cache/`. Make "include media" a separate size-labelled toggle, default **on** for ext/files and **off** for cache.

### 3.4 Package name, version and Android version
- **Package**: default to the **same clone package**. App Cloner allows a different clone number. That works for apps that don't store absolute paths (`/data/user/0/<pkg>/…`) in prefs or databases. Offer it as "Import into another clone (advanced)", warn about absolute paths, and refuse across different **original** packages.
- **versionCode downgrade**: `SQLiteOpenHelper.onDowngrade` "If not overridden, default implementation will reject downgrade and throws SQLiteException" (https://developer.android.com/reference/android/database/sqlite/SQLiteOpenHelper [opened]), and Room behaves the same. **Block an import when target `versionCode` < source** unless the user overrides in advanced mode. The fix is to update the clone first (Mi Cloner's update-clone flow). Also, on Android 14+ an APK downgrade only works for debuggable/test apps or with root (https://github.com/zacharee/InstallWithOptions [opened]).
- **Android version / OEM**: data from newer Android to older can hit WebView profile format changes, or `no_backup`/DE layout differences on API < 24. Warn when target SDK < source SDK. HyperOS "Second space" or a work profile means a different `userId`, and paths contain `/data/user/<id>`; treat that like the different-package case.
- **ABI**: excluding `lib/` covers native libraries. Apps that unpack their own `.so` files into `files/` (some games) may break across ABIs; warn if the source ABI list doesn't match.
- **Accounts** (`AccountManager`) and runtime permissions aren't in the data dir. Report them as "not included" (App Cloner does too). Re-grant permissions through Shizuku (`pm grant`) or with a prompt.

---

## 4. Alternatives and complements

### 4.1 Shizuku + `run-as` on debuggable clones (no-injection fallback)
- AOSP `run-as.cpp` [opened, `system/core/run-as/run-as.cpp`]: allows only `AID_SHELL` or root callers, "Reject any non-debuggable package", sets the SELinux context `seinfo + ":fromRunAs"`, and `chdir`s into the data dir. A Shizuku UserService runs as uid 2000 (shell), so `run-as <clonePkg> tar -cf - .` works for clones built with `android:debuggable="true"`. The process runs as the app's uid, so it can also reach `/data/user_de/0/<pkg>`. A shipping example: **timschneeb/debuggable-app-data-backup** "can backup and restore private app data of debuggable apps using Shizuku without root … includes `/data/data/{pkg}` and `/data/user_de/0/{pkg}`" (https://github.com/timschneeb/debuggable-app-data-backup [excerpt]). Debuggable also brings `adb backup` data back (Android 12 doc [opened]).
- **Cons**:
  - "Debuggable apps incur significant and varied performance degradation" (https://developer.android.com/guide/topics/manifest/profileable-element [opened]).
  - Apps that check `FLAG_DEBUGGABLE` (anti-tamper, banking) refuse to run.
  - **Any app with ADB/Shizuku access can then read the clone's private data** (session theft risk).
  - Needs Shizuku running.
  - Restored files need the right uid. `run-as` gives that, but extracting **as the app** through `run-as … tar -x` is required.
- **Verdict**: offer "Debug data-access mode" per clone, **off by default**, with a red warning. It's useful for clones of apps where stub injection breaks (DexProtector-protected apps that check their dex count) or on API 26–27.

### 4.2 Root mode for *original* (non-clone) apps
- libsu **6.0.0** (latest GitHub release, 2024-06-28 [verified via GitHub API]).
- Use Neo Backup's approach (`RestoreAppAction.kt` [opened]):
  - Archive with `tar` (toybox), using `--exclude` files for `lib`, `cache`, `code_cache`, `no_backup` (toggle) and `com.google.android.gms.appid.xml`.
  - Restore: install the APK, wipe the target except the excluded dirs, extract to a temp dir, move it in, then `chown -R uid:gid` (cache dirs get the **cache gid**, `appGidToCacheGid`) and `chcon -R -h <context of the data dir>`. The code notes that "restorecon does not work, because it sets storage_file instead of media_rw_data_file" for external data.
- App Manager keeps per-backup `info_v5.am.json` (plain) + `meta_v5.am.json` (encrypted), a sha256sum-style `checksums.txt`, tar.gz/bz2/zst split at 1 GB, AES/RSA/ECC/OpenPGP encryption, and **UID placeholder replacement for Keystore files** (https://deepwiki.com/MuntashirAkon/AppManager/2.3-backup-and-restore-system [opened]). Neo Backup 8.4.0-1 (2026-11-27), App Manager v4.1.1 (2026-09-04) and DataBackup 2.0.12 (2025-09-20) are current releases [verified via GitHub API].
- **Seedvault** must be built into the ROM ("can not be installed as a regular app") and uses `android.permission.BACKUP` / `INSTALL_PACKAGES` (https://raw.githubusercontent.com/seedvault-app/seedvault/android16/README.md [opened]). It isn't usable by Mi Cloner; it's only a reference for the BIP39 recovery-phrase UX.
- **Swift Backup** is closed source; data backup needs root. Not studied further.

### 4.3 Non-root in-process libraries
None is suitable as-is. `pranavpandey/dynamic-backup` and Room-backup libraries back up the *host app's own* data and need app cooperation. `Sui9x/PrivateDataManagerLibrary` (LSPosed "DataManager", https://modules.lsposed.org/module/com.sui.datamanager/ [excerpt]) is the closest analogue, an in-process file manager injected into apps; it also warns that databases "may require the application to be stopped". **Write our own tiny stub**: TAR writer/reader + SHA-256 + journal, about 800–1,200 lines of Java.

### 4.4 Comparison table

| Path | Needs | Reads `/data/data` | Correct uid/SELinux on restore | Portable file | Verdict |
|---|---|---|---|---|---|
| **Injected stub (in-process)** | nothing (API 28+) | ✅ | ✅ automatic | ✅ | **Primary** |
| Shizuku + `run-as` | debuggable clone + Shizuku | ✅ | ✅ (runs as app) | ✅ | Opt-in fallback |
| Shizuku `bmgr` LocalTransport | allowBackup + Shizuku | via system | ✅ | ❌ (system-owned, 1 slot) | No |
| `adb backup`/`bu` | debuggable or target < 31 + on-screen confirmation | partly | ✅ | ✅ (.ab) | No |
| Root (libsu) | root | ✅ | needs chown + chcon | ✅ | For originals |

---

## 5. Shizuku integration: silent install and uninstall

### 5.1 Versions
- API library: `dev.rikka.shizuku:api:13.1.5` and `dev.rikka.shizuku:provider:13.1.5`. Maven Central `<release>13.1.5`, last updated 2023-09-21 [verified]. 13.1.5 fixed the `requestBinderForNonProviderProcess` crash for apps targeting 14.
- Shizuku manager app: official **v13.6.0** (2025-05-25) [verified]. On **Android 17 / HyperOS 4**, 13.6.0 "doesn't work properly"; use the community **thedjchi v13.7.0** (2026-07-02) [verified release; behaviour claim from https://xiaomifirmware.com/downloads/installerx-revived-download-hyperos/ (opened)]. InstallWithOptions also notes 13.6.0 doesn't work on MediaTek (https://github.com/zacharee/InstallWithOptions [opened]).
- `Shizuku.newProcess` is being removed ("developers should have to use UserService instead", Shizuku-API README [opened]). Use **binder wrapping** for PackageInstaller and a **UserService** for shell commands such as `am force-stop` and `pm grant`.

### 5.2 Standard silent install (shell identity)
Taken from the official demo (`demo/.../DemoActivity.java`, `PackageInstallerUtils.java` [opened]):
```kotlin
val ipm = IPackageManager.Stub.asInterface(ShizukuBinderWrapper(SystemServiceHelper.getSystemService("package")))
val ipi = IPackageInstaller.Stub.asInterface(ShizukuBinderWrapper(ipm.packageInstaller.asBinder()))
val isRoot = Shizuku.getUid() == 0
val installerPkg = if (isRoot) packageName else "com.android.shell"   // getMySessions checks installer owner
val pi: PackageInstaller = when {           // reflection: hidden constructors
  SDK_INT >= 31 -> PackageInstaller::class.java.getConstructor(IPackageInstaller::class.java, String::class.java, String::class.java, Int::class.java)
                     .newInstance(ipi, installerPkg, attributionTag, userId)
  else          -> PackageInstaller::class.java.getConstructor(IPackageInstaller::class.java, String::class.java, Int::class.java)
                     .newInstance(ipi, installerPkg, userId)
}
val params = SessionParams(MODE_FULL_INSTALL).apply {
  val f = SessionParams::class.java.getDeclaredField("installFlags")
  f.setInt(this, f.getInt(this) or 0x4 /*INSTALL_ALLOW_TEST*/ or 0x2 /*INSTALL_REPLACE_EXISTING*/
          /* + INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK on 34+, as vvb2060 does */)
}
val id = pi.createSession(params)
// open the session, wrap its IPackageInstallerSession binder with ShizukuBinderWrapper (vvb2060 BinderWrapper.wrap),
// write base+splits, commit(IntentSender from an IIntentSender.Stub adaptor) -> status
```
Droid-ify's simpler version shells out `pm install-create -i <pkg> -S <size>`, `pm install-write`, `pm install-commit` through `Shizuku.newProcess` (https://raw.githubusercontent.com/Droid-ify/client/main/app/src/main/kotlin/com/looker/droidify/installer/installers/shizuku/ShizukuInstaller.kt [opened]). That's fine as a quick path, but `newProcess` is deprecated.

Uninstall: `IPackageInstaller.uninstall(VersionedPackage(pkg, VERSION_CODE_HIGHEST), installerPkg, flags, intentSender, userId)` through the wrapper, or `pm uninstall <pkg>` through a UserService.

### 5.3 HyperOS / MIUI quirks
- Shell installs fail with **`INSTALL_FAILED_USER_RESTRICTED`** unless **Developer options → "Install via USB"** is on (Mi account sign-in, often a SIM, needed). Starting Shizuku also needs **"USB debugging (Security settings)"** on, otherwise "the permission of adb is limited" (https://shizuku.rikka.app/guide/setup/ [opened]; https://github.com/Droid-ify/client/issues/781 [excerpt]; https://adbhandbook.com/blog/fixing-install-failed-user-restricted-when-adb-installing-on-xiaomi-and-redmi-ph [excerpt]). HyperOS may still pop up its own "install via USB?" confirmation, and denying it can reset the default installer (xiaomifirmware InstallerX article [opened]).
- **Non-ADB alternative**: create the session with **Mi Cloner's own `PackageInstaller`** (own uid, so not flagged as an ADB install; source `PACKAGE_SOURCE_LOCAL_FILE`). When the commit returns `STATUS_PENDING_USER_ACTION`, call **`IPackageInstaller.setPermissionsResult(sessionId, true)` through `ShizukuBinderWrapper`** (shell holds `INSTALL_PACKAGES`), as `vvb2060/PackageInstaller` does in `InstallRepository.onReceive` → `BinderWrapper.setPermissionsResult` [opened, https://github.com/vvb2060/PackageInstaller]. InstallerX 26.11's "Shizuku non-ADB installation backend … creates the install session as InstallerX itself instead of the shell, so ROM limits on ADB installs don't apply" and is based on vvb2060's installer (xiaomifirmware article [opened]). On Android 14+ vvb2060 also calls `disableVerificationForUid` to skip the verification delay. **This needs testing on Milad's HyperOS before Mi Cloner relies on it.**
- MIUI notification-style and battery tips for keeping Shizuku alive are in the Shizuku manual (link above).

### 5.4 Fallback when Shizuku isn't running
1. The normal `PackageInstaller` session (already in `installer/SessionInstaller.kt`) with `setRequireUserAction(USER_ACTION_NOT_REQUIRED)`. That's **already set** [verified line 85]. Updates are silent when Mi Cloner is the installer of record or update owner and the clone targets ≥ API 31 on Android 14, ≥ 33 on 15, ≥ 34 on 16, ≥ 35 on 17 (https://developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams [opened]). First installs always need one tap.
2. Detect Shizuku with `Shizuku.pingBinder()`, `isPreV11()` and `checkSelfPermission()`. Offer "Start Shizuku" deep-link help. Never block a feature on Shizuku.
3. Data export/import **doesn't need Shizuku at all**. It only uses Shizuku for the optional `force-stop` and `pm grant`.

---

## 6. Final recommended architecture

### 6.1 Components
```
Mi Cloner (host, com.milad.micloner)                    Clone (e.g. org.telegram.messenger.clone1)
┌───────────────────────────────────────┐              ┌─────────────────────────────────────────────┐
│ :data  AppDataService (FG service)     │  call/openFile│ :micloner_data  DataProvider (stub dex)      │
│   ArchiveWriter/Reader  (MCDATA v1)    │◄────────────►│   Exporter (TAR out, SHA-256 index)          │
│   zstd-jni (or gzip) + STREAM AES-GCM  │   pipes       │   Importer (stage, verify, journal swap)    │
│   PBKDF2 key slots, SAF I/O            │              │   ProcessKiller + Fence                      │
│   SafetyBackups (pre-import, last 2)   │              │ StubFactory (appComponentFactory): skips the │
│ :engine  StubInjector (dex+manifest)   │              │   app Application in :micloner_data, fences  │
│ :installer ShizukuInstaller (optional) │              │   other processes during an operation        │
└───────────────────────────────────────┘              └─────────────────────────────────────────────┘
```
Libraries on the Mi Cloner side only:
- `com.github.luben:zstd-jni:1.6.0-1@aar` (latest on Maven [verified]; adds about 0.5–0.7 MB of `.so` per ABI, judging by App Cloner's bundled copy). `aircompressor-v3` (3.17) needs Java 22 / `MemorySegment` and **won't run on Android** (README [opened]). Gzip (`java.util.zip`) is the zero-dependency fallback.
- Optionally `org.apache.commons:commons-compress:1.28.0` for TAR on the host.

The stub uses **only** the framework.

### 6.2 Archive format: `MCDATA` v1 (extension `.mcdata`)
```
offset  field
0       magic            "MCDATA\0\1"  (8 bytes)
8       u16 formatVersion = 1
10      u16 flags         bit0=compressed, bit1=has device-key slot
12      u8  compression   0=none 1=gzip 2=zstd
13      u8  aead          1 = AES-256-GCM STREAM, 1 MiB segments
14      u32 segmentSize   = 1_048_576
18      u8[7] noncePrefix (random)
25      u8  slotCount
26      slots[]           each: u8 type (1=password PBKDF2-HMAC-SHA256, 2=AndroidKeyStore device key),
                                u32 iterations (≥600_000 per OWASP), u8[16] salt, u8[12] iv,
                                u8[48] wrappedDEK  (AES-GCM(KEK, DEK 32B) incl. 16B tag)
..      u32 headerLen ; header = all bytes above   → used as AAD for every segment
..      segments: AES-256-GCM(DEK, nonce = noncePrefix || BE32(i) || lastFlag, AAD = header)
             each segment = ≤1 MiB plaintext + 16-byte tag; final segment has lastFlag=1
```
Why:
- A **random DEK wrapped by key slots** means the password can change without re-encrypting, and **local restore points** can use a Keystore-bound device slot (no password prompt) while exported files always carry a password slot.
- **Segmented GCM ("STREAM", as in age and Tink streaming AEAD)**, because Android's Conscrypt `AES/GCM` **buffers the entire message until `doFinal()`**. `updateInternal` just appends to a buffer (https://github.com/google/conscrypt/issues/657 , https://github.com/google/conscrypt/blob/master/common/src/main/java/org/conscrypt/OpenSSLAeadCipher.java [excerpts]), and Signal had to ship its own provider for it (https://github.com/signalapp/AES-GCM-Provider [excerpt]). The current `.micloner` backup does single-shot GCM; that's fine for a small JSON file but would run out of memory on gigabytes of Telegram data. Per-segment `doFinal` keeps memory flat. The counter in the nonce stops reordering, and `lastFlag` stops truncation.
- PBKDF2-HMAC-SHA256: OWASP recommends **600,000** iterations (https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html [opened]). The existing `.micloner` backup uses 120,000 (`app/.../core/BackupManager.kt`); raise it for both and store the count in the header, as it already does.

**Plaintext stream** = compression( TAR ), with entries in this order:
1. `MICLONER/manifest.json`, **first**, so import can validate before any data:
```json
{
  "format": "micloner-appdata", "formatVersion": 1,
  "createdAt": "2026-12-05T18:52:11Z",
  "creator": {"pkg": "com.milad.micloner", "versionName": "1.2.0", "versionCode": 4, "stubVersion": 1},
  "device": {"manufacturer": "Xiaomi", "model": "…", "sdkInt": 35, "release": "15", "abis": ["arm64-v8a"]},
  "source": {"packageName": "org.telegram.messenger.clone1", "originalPackage": "org.telegram.messenger",
             "cloneIndex": 1, "label": "Telegram 2", "versionCode": 61234, "versionName": "12.2.1",
             "targetSdk": 35, "signingCertSha256": "…", "userId": 0},
  "contents": {"roots": ["ce","de","ext"], "includesCache": false, "includesNoBackup": true,
               "excludes": ["ce/lib","ce/code_cache","ce/cache","ce/shared_prefs/com.google.android.gms.appid.xml"]},
  "stats": {"files": 1834, "bytes": 734003200},
  "keystore": {"aliases": ["tmessages_passcode"], "encryptedPrefs": [], "risk": "low"},
  "notIncluded": ["accounts", "runtimePermissions", "sdcard files outside Android/data"],
  "identity": null
}
```
2. Data entries `ce/…`, `de/…`, `ext/…` (`media/…`, `obb/…` optional). POSIX pax: mode, mtime, uid/gid recorded but ignored on restore, symlinks as described in §2.7.
3. `MICLONER/index.json`, **last**: `[{ "p": "ce/files/tgnet.dat", "t": "f", "s": 3121, "m": 384, "mt": 1764960000, "h": "<sha256>" }, …]` plus `{"count": N, "bytes": B}`.

File name: `<Label>-<cloneN>-<yyyyMMdd-HHmm>.mcdata`, saved through SAF `ACTION_CREATE_DOCUMENT`. Batch export goes to a chosen folder (`ACTION_OPEN_DOCUMENT_TREE`). The full Mi Cloner `.micloner` backup can optionally **embed** the `.mcdata` files for a one-file phone migration.

### 6.3 Export flow
1. UI: the user picks the clone, the toggles (cache off, media on with its size, no_backup on) and a password (with strength meter and confirmation). It shows any Keystore warning from `info`.
2. `call("info")` checks the stub version and shows sizes. If the stub is missing (clone built before this feature), offer "Rebuild clone to enable data export"; rebuilding keeps data.
3. (Optional) Shizuku `am force-stop <pkg>`.
4. `call("begin", export)`: the helper kills processes and sets the fence.
5. `openFile(export, "r")` → Mi Cloner pipeline: `pipe → CountingInputStream → (peek manifest) → zstd → STREAM-AES-GCM → SAF OutputStream`. A foreground service shows progress from bytes vs `stats.bytes`.
6. On EOF: confirm the TAR ended with `index.json`, and that file count and bytes match.
7. **Self-check**: re-open the written file, decrypt, decompress and re-hash every entry against the index (a read-only pass). Only then report "Export verified ✓".
8. `call("end")` clears the fence and the helper exits. Offer to relaunch the clone.

### 6.4 Import flow
1. The user picks a `.mcdata` file and the target clone, or "create clone from this backup", which builds a clone of `originalPackage` with the same index and the saved signing key.
2. Parse the header, ask for the password, unwrap the DEK. A wrong password fails right away on the GCM tag of the wrapped DEK.
3. Read `manifest.json` (the first entry). Gates:
   - Different original package → **refuse**.
   - Different clone package → advanced confirmation.
   - Target `versionCode` < source → **block** and offer "Update clone first".
   - Target SDK < source SDK, or ABI mismatch → warning.
   - `keystore.risk = high` and the source device ≠ this device → a red "data encrypted with phone-bound keys won't open here" warning.
4. **Verification pass**: decrypt, decompress and hash every entry, compare with `index.json`. **Nothing is written.** Any error → stop, with an exact message (wrong password / corrupted segment N / truncated).
5. **Automatic safety backup**: export the target clone's *current* data (§6.3 steps 3–7) into Mi Cloner's private storage, encrypted with the device-key slot. Keep the last 2 per clone, and check free space first. This is the "Undo import" button.
6. Shizuku `force-stop` (optional), then `call("begin", import)`.
7. Stream into `openFile(import, "w")` (decrypt → decompress → TAR bytes). The helper stages and hashes.
8. `call("commit")`: the helper compares hashes, runs the journaled swap and clears the fence. Mi Cloner then calls `call("info")` and checks the counts against the manifest.
9. Re-grant runtime permissions if Shizuku is available (`pm grant` for the manifest's permission list), relaunch the clone, and show "Restored. Not included: Android accounts …". If it's a cross-device import, add a reminder that a Keystore-protected app may ask you to sign in again.
10. On any failure after step 7: `call("abort")`. Existing data is untouched because staging was never swapped. If failure happens after the swap, which only a crash could cause, the journal recovery from §2.6 finishes it. If the app misbehaves, the user taps "Undo import", which runs the step 5 backup through the same flow.

### 6.5 Verification checklist built into the code
- Every segment's AEAD tag; the final-segment flag; header used as AAD.
- TAR well-formed; first entry is the manifest, last is the index; count, bytes and every SHA-256 match.
- Staged files re-hashed by the helper (protects against flash or write errors), then an atomic swap.
- A post-commit `info` cross-check.
- A safety backup exists **before** the first destructive byte.

### 6.6 Engine and code work items
1. `:clonestub` Java module → d8 → `assets/stub/micloner-stub.dex`. Classes: `StubFactory`, `DataProvider`, `CallerGuard`, `Fence`, `ProcessKiller`, `TarWriter`/`TarReader` (ustar+pax), `Exporter`, `Importer`, `Journal`, `Excludes`.
2. `engine/StubInjector.kt`: add the dex at the next free index; add the provider, meta-data and `appComponentFactory` (save the original in meta-data); option `injectDataStub=true` by default for minSdk ≥ 28 devices.
3. `app/data/AppDataRepository.kt` + `ArchiveFormat.kt` (MCDATA v1) + `AppDataService` (foreground, `dataSync` type) + UI on the clone detail screen (Export, Import, Undo import, restore-point list).
4. `installer/ShizukuInstaller.kt` + a `UserService` for `force-stop` / `pm grant`.

---

## 7. Test plan we can run in the sandbox (no device)

The sandbox is aarch64 Linux with no KVM, so no emulator. These are JVM-level and build-level tests. A short on-device checklist follows for Milad.

| # | Test | How | Pass criteria |
|---|---|---|---|
| T1 | MCDATA round trip | JUnit: random trees (0 B, 1 B, 1 MiB±1, 300 MB sparse, 10k small files, unicode names, 150-char paths) → write → read | Byte-identical tree; index matches |
| T2 | Tamper detection | flip one bit in segment k / header / wrapped DEK; swap two segments; drop the last segment; append junk | Each fails with a specific error **before any output file is written** |
| T3 | Wrong password / slot rotation | wrong password; change password (rewrap DEK only) | Fast fail; old data still decrypts with the new password |
| T4 | Memory bound | stream a 4 GB synthetic archive with `-Xmx128m` | Completes; no OOM (proves the STREAM design avoids the Conscrypt-style buffering) |
| T5 | Path safety | malicious TARs: `../x`, `/abs`, `ce/../../x`, symlink `ce/a -> /etc` then `ce/a/b` | Importer rejects; nothing written outside the temp root |
| T6 | SQLite WAL pairing | Python/JDBC sqlite: WAL database with uncheckpointed rows → export the fake `ce/` → import into a new dir → open | Rows present (I already reproduced the failure mode: db without `-wal` → "no such table") |
| T7 | Journal crash injection | Importer with a fault hook that throws after each rename step; rerun recovery | Final state is always all-old or all-new, never mixed; `.micloner_*` cleaned up |
| T8 | Exclusions | tree containing `lib` symlink, `code_cache`, `cache`, gms appid prefs, socket | Excluded per options; manifest lists the excludes |
| T9 | Stub compiles & is small | `javac --release 8 -cp android.jar` + `d8 --min-api 21` | dex < 80 KB; no references outside `android.*`/`java.*` (`dexdump`) |
| T10 | Injection | run `StubInjector` on the sample APK, on Mi Cloner's own release APK, and on the official Telegram APK from telegram.org | `classes*.dex` contiguous; `aapt2 dump xmltree` shows the provider, process, permission, factory and meta-data; apksig v2/v3 verify passes |
| T11 | Factory delegation | JVM test with a fake `origFactory` class | All `instantiate*` forwarded; data process returns a plain `Application` |
| T12 | Caller guard | Robolectric `ShadowBinder.setCallingUid` + `ShadowPackageManager` signatures | Mi Cloner uid + correct cert → OK; other uid / same package name but wrong cert → `SecurityException` |
| T13 | Pipe error propagation | host reader vs helper writer through `createReliablePipe` (Robolectric or an abstracted pipe) | A helper exception shows up as an IOException with its message on the host |
| T14 | Version gates | manifest pairs (target < source vc, other original package, other clone) | Correct block/warn decisions |

Shapes and APIs are pinned to the versions above. T1–T8, T11 and T14 are pure JVM. T9 and T10 use the sandbox's build-tools 35 (d8, dexdump) and the arm64 `aapt2`. T12 and T13 use Robolectric, downloaded through the existing local proxy.

**On-device checklist (Milad, HyperOS)**:
1. Telegram clone: log in → export → import on the same phone (restore point) → chats and login intact.
2. Uninstall the clone → rebuild with the same key → import → still logged in (no Keystore use apart from the fingerprint key).
3. **Second phone**: restore the Mi Cloner backup (keys) → rebuild the clone → import → expect login kept. Note whether Telegram asks for 2FA or shows a "new login" session.
4. Same with a Signal clone, if one exists → expect database failure, and confirm the warning appeared beforehand.
5. Kill switch during import (airplane mode + force-close Mi Cloner mid-stream) → clone data unchanged.
6. Low-space mode with nearly full storage.
7. Shizuku install with "Install via USB" off and on, and the non-ADB approval path.

---

## 8. Sources

App Cloner:
- https://appcloner.app/ [opened]
- https://appcloner.blog/2018/07/31/app-cloner-add-ons [opened]
- https://appcloner.blog/2025/05/09/export-import-app-data-api [opened]
- https://appcloner.blog/2022/05/31/accessible-data-directory/ [opened]
- https://appcloner.blog/2020/04/19/app-cloner-overview [excerpt]
- https://appcloner.blog/2025/01/17/whats-new-in-appcloner-3-0 [excerpt]
- https://appcloner.blog/2018/09/11/bundle-app-data [excerpt]
- https://appcloner.blog/2019/08/18/device-locking/ [excerpt]
- https://appcloner.blog/2025/09/01/app-info-service/ [excerpt]
- APK `AppCloner-4.0.15-26112313.apk` [verified]
- VirusTotal clone manifests [excerpt]
- Hybrid-Analysis App Cloner 2.6.0 [excerpt]

Session portability: https://www.cloudsek.com/blog/users-of-popular-android-applications-risk-getting-compromised-via-highly-privileged-device-migration-tools [opened]

Telegram source [opened]: `TMessagesProj/src/main/java/org/telegram/tgnet/ConnectionsManager.java`, `messenger/FingerprintController.java`, `messenger/UserConfig.java`, `messenger/MessagesStorage.java`, `messenger/ApplicationLoader.java`, `jni/tgnet/ConnectionsManager.cpp`, `src/main/AndroidManifest.xml` (github.com/DrKLO/Telegram, master)

Signal source [opened]: `core/util/src/main/java/org/signal/core/util/crypto/KeyStoreHelper.java`, `lib/storage/src/main/java/org/signal/storage/database/DatabaseSecretProvider.kt`

Android docs [opened]:
- https://developer.android.com/privacy-and-security/keystore
- https://developer.android.com/about/versions/12/behavior-changes-12
- https://developer.android.com/reference/android/app/AppComponentFactory
- https://developer.android.com/training/package-visibility/automatic
- https://developer.android.com/reference/android/provider/Settings.Secure
- https://developer.android.com/reference/android/database/sqlite/SQLiteOpenHelper
- https://developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams
- https://developer.android.com/guide/topics/manifest/profileable-element
- AOSP `system/core/run-as/run-as.cpp`
- AndroidX security-crypto sources (`EncryptedSharedPreferences.java`, `EncryptedFile.java`, `MasterKey.java`)

Keystore restore failures [excerpt]:
- https://github.com/tink-crypto/tink-java/issues/23
- https://developer.android.com/reference/androidx/security/crypto/EncryptedSharedPreferences
- https://github.com/firebase/firebase-android-sdk/issues/8392
- https://github.com/stripe/stripe-terminal-android/issues/513
- https://github.com/wangzan101/Mika/blob/main/docs/backup-export-import.md

SQLite: https://www.sqlite.org/howtocorrupt.html [opened]

Crypto:
- https://github.com/google/conscrypt/issues/657 [excerpt]
- https://github.com/signalapp/AES-GCM-Provider [excerpt]
- https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html [opened]

Backup tools:
- Neo Backup `RestoreAppAction.kt`, `BackupAppAction.kt`, `AssetHandler.kt` [opened]
- https://deepwiki.com/MuntashirAkon/AppManager/2.3-backup-and-restore-system [opened]
- https://muntashir.dev/AppManager/en [excerpt]
- Seedvault README (android16) [opened]
- https://github.com/Rishu-s08/appback/blob/main/docs/ARCHITECTURE.md [opened]
- https://github.com/timschneeb/debuggable-app-data-backup [excerpt]
- https://modules.lsposed.org/module/com.sui.datamanager/ [excerpt]

Shizuku and installers:
- https://raw.githubusercontent.com/RikkaApps/Shizuku-API/master/README.md [opened]
- Shizuku-API demo `PackageInstallerUtils.java`, `DemoActivity.java` [opened]
- https://shizuku.rikka.app/guide/setup/ [opened]
- Droid-ify `ShizukuInstaller.kt` [opened]
- https://github.com/vvb2060/PackageInstaller (`BinderWrapper.java`, `InstallRepository.java`) [opened]
- https://github.com/zacharee/InstallWithOptions [opened]
- https://xiaomifirmware.com/downloads/installerx-revived-download-hyperos/ [opened]
- https://github.com/Droid-ify/client/issues/781 [excerpt]
- Maven Central metadata for shizuku api, zstd-jni, commons-compress, tink-android and aircompressor [verified]
- GitHub releases API for Shizuku, thedjchi/Shizuku, libsu, Neo Backup, App Manager and DataBackup [verified]

## 9. Gaps and judgment calls
- I couldn't read App Cloner's actual export code (DexProtector). §1.4 is inferred from docs, component names and old strings.
- "Telegram stays logged in after a cross-device import" is supported by CloudSEK's transfer test and the source analysis, but **not yet tested with a re-signed clone**. Whether Telegram's server binds anything to the certificate fingerprint it receives is unknown, so the design keeps the signing key the same.
- The HyperOS non-ADB install path (own session + `setPermissionsResult` via Shizuku) is taken from vvb2060/InstallerX code and a third-party article. Test it on device.
- API 26–27 has no `appComponentFactory`. The design treats those versions as unsupported for in-process export (or uses the debuggable fallback).
- The zstd-jni `.so` size estimate is approximate, based on App Cloner's bundled copies (551–674 KB per ABI).
