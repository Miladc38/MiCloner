# Clones without Mi Cloner (v1.7.1 audit)

An installed clone (Repackage or Loader) is a normal, separately installed app. Everything it needs at run time is
inside its own APK. Uninstalling Mi Cloner leaves every installed clone, its data, its lock and its options working.

| Runtime path (inside the clone) | Where it lives | Needs Mi Cloner? |
|---|---|---|
| Component factory, start-up guard, crash recorder (`StubFactory`, `CrashRecorder`) | `classesN.dex` of the clone | no |
| Lock: PIN, pattern, biometric shortcut, calculator disguise (`Gate`, `GateActivity`, `PinCheck`, `PatternLockView`, `CalcEngine`) | clone dex + `micloner/stub.properties` | no (hashes are stored in the clone) |
| Runtime options: screenshots, Recents, keep screen on, locale, incognito, autofill, exit on screen off (`StubUi`, `StubRuntime`) | clone dex | no |
| Device profile (`IdentityApplier`) | `assets/micloner/identity.json` | no |
| Loader name redirect (`LoaderBridge` → `assets/micloner/loader.dex`) | clone APK | no |
| Lock settings changed after install (v1.7.1, `lock.json` in the clone's `no_backup/micloner/`) | clone data | no (written once by Mi Cloner, read by the clone) |
| Data helper provider (`DataProvider`, `:micloner_data`) | clone | only Mi Cloner may **call** it (export / import / health log); the clone itself never calls Mi Cloner |
| Launcher icon | the clone's own manifest | no |

Checks:
- `engine/src/test/.../V171Test.kt` → `CloneIndependenceTest.noRuntimePathNeedsMiCloner`: every mention of the host
  package in `clonestub` / `cloneloader` is one of: the helper's own class names, the lock's intent category inside the
  clone, or the caller check of the data helper (`Guard`). No `content://` URI, explicit intent, bind or query targets Mi Cloner.
- `CloneIndependenceTest.injectedManifestAsksNothingOfMiCloner`: a built clone declares no `uses-permission` or
  `<queries>` entry for Mi Cloner; only the helper provider is guarded by Mi Cloner's permission (an undefined
  permission blocks callers, it never blocks installing or starting the clone).

Since 1.7.2 every clone is a separately installed app (Repackage, or Loader for apps whose code stays untouched),
so every clone keeps working on its own.
