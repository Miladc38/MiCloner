# v1.8.0 — Bypass app self-protection in clones (research + plan)

Goal: a repackaged/cloned app, re-signed with the clone's key, keeps working even when it
checks its own signing certificate or carries a PairIP (Google 加固) *license* gate — the two
client-side walls that today make a clone crash or refuse to run. Everything server-side
(Play Integrity verdict, online licensing) is out of reach of any on-device tool and is NOT
promised.

## What protections exist and which are beatable on-device (no root)

| Protection | Where it runs | Beatable in a clone? | How |
|---|---|---|---|
| **Signature self-check** `getPackageInfo(GET_SIGNATURES / GET_SIGNING_CERTIFICATES)`, `signatures[]`, `signingInfo`, reflection on `Signature.mSignature` | app process (Java) | **YES** | Spoof the package manager so the clone's own package reports the *original* signing cert. MT-Manager technique: PMS proxy + `PackageInfo.CREATOR` swap, installed before any app code via `appComponentFactory`. |
| **PairIP license tier-1** `LicenseClientV3.checkLicense` ("Get this app from Play") | app process (Java) | **YES** | Dex no-op: make `connectToLicensingService` / `initializeLicenseCheck` / `checkLicense` `return-void`. |
| **Root / emulator / debugger detection** | app process | partial / best-effort | app-specific; risky to auto-patch. Deferred — document, not auto-applied. |
| **PairIP VM tier** (`libpairipcore.so` + `VMRunner.executeVM`, encrypted assets) | native VM | NO (static) | needs runtime dump (root+Frida) — out of scope for a no-root on-device patcher. |
| **Hash/DEX self-integrity (RASP, freeRASP, Promon…)** | native | mostly NO | per-vendor native; out of scope. |
| **Play Integrity API / SafetyNet** | Google servers | NO | server-side verdict. |
| **Online licensing / account attestation** | app servers | NO | server-side. |

## Architecture fit (why this is clean in MiCloner)

- `StubFactory` (android:appComponentFactory, API28+) already runs **before any app code** in
  the clone, chaining to the app's own factory. Perfect install point for the signature spoof.
- Engine already reads the **original signer certificate** (`ApkInspector.inspect` →
  apksig `signerCertificates`). We bake its DER bytes into `micloner/stub.properties`.
- `StubConfig` is read as a resource before a Context exists — carries the new flags.
- `DexPatcher` already does two-phase plan/patch with dexlib2 — the PairIP license no-op is a
  small addition to it (make named methods `return-void`).

## Deliverable shape (v1.8.0)

1. `clonestub` new class `com.milad.micloner.stub.SigKill` — PMS proxy + CREATOR swap, self pkg only,
   covers GET_SIGNATURES and GET_SIGNING_CERTIFICATES, fully defensive (never crashes the app).
2. `StubConfig`: `+ bypassSig`, `+ origSig` (base64 DER, ';'-joined for multi-signer).
3. `StubFactory.instantiateApplication`: if `bypassSig`, `SigKill.install(cl)` before app Application.
4. `StubInjector`: write `sig.bypass` / `sig.orig` into stub.properties (via extraProps).
5. `CloneOptions`: `+ bypassSignatureCheck`; `CompatScanner` already flags the risk → recipe suggests it.
6. Engine wiring: when on and not manifest-only, force the helper stub in, read orig cert DER, add props.
7. PairIP license no-op: `DexPatcher` learns `pairipLicense` patch (LicenseClientV3 methods → return-void),
   gated by a `CloneOptions.pairipLicenseBypass` flag; `CompatScanner` LICENSING/ANTI_TAMPER evidence drives the suggestion.
8. Tests in `engine/src/test` (JVM): stub props plumbing, PairIP no-op on a smali fixture.
9. README feature section + version bump to 1.8.0 + release notes; CI builds + tags release.

## Honesty line for the user
Signature self-check and PairIP *license* nag: handled. PairIP *VM*, native RASP, Play Integrity,
online licensing: not handled by any no-root on-device patcher. Stated plainly in README + release notes.
