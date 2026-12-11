# 10 — Clone recovery: fixed keys, self-describing clones (v1.3.2)

**Problem (Milad, 2026-12-06):** after *Clear data* the Clones tab was empty; after an uninstall/reinstall too. Worse, 1.3.x kept each clone's random signing key only in Mi Cloner's private files, so clearing data also lost the keys — Android then refuses any update of those clones.

**Rejected design (first 1.3.2 draft):** keys derived from Mi Cloner's ANDROID_ID + an encrypted key vault and state file in `Documents/MiCloner`, an optional vault password and a "choose backup folder" card after reinstall. Milad rejected it as over-complicated. It is removed; nothing of it shipped.

## Design (what shipped)

1. **Fixed keys, zero stored state** (like App Cloner / MT Manager).
   `seed = HKDF-SHA256(ikm = MASTER, salt = "MiCloner/fixed-key/v1", info = "pkg:<clone package>")`.
   `MASTER` is a 32-byte constant compiled into Mi Cloner — the same in every install and on every phone.
   The seed gives an EC P-256 private scalar `d = (HKDF(seed,"ec-d",48 B) mod (n−1)) + 1`, and from it a self-signed X.509 certificate. The subject is `CN=Mi Cloner Clone, O=Mi Cloner`, the validity dates are fixed (2026-01-01 → 2056-01-01), the serial comes from the seed, the ECDSA nonce is deterministic, and the SPKI/DER is encoded by hand. So the **certificate bytes are identical every time**.
   - Each package gets its own key, so **every clone keeps its own ANDROID_ID** (Android 8+ SSAID is per signing key).
   - "Shared key" mode = the same idea with `info = "shared"`.
   - `engine/KeyDerivation.kt` (`FixedKeys`, `P256`). The engine signs with the key of the *final* package name, since compatible-name clones may change the name during the build (`CloneRequest.signingKeyFor`).
   - EC signing: apksig v2+v3, plus v1 only when minSdk < 24. v1 with ECDSA needs API 18+, so the signing minSdk is raised to 18. Mi Cloner itself needs Android 8 (API 26).
2. **The clone is the record.** Every clone build writes two things into the clone itself:
   - `<meta-data com.milad.micloner.CLONE = cloneId>`;
   - `assets/micloner/clone.json`: the full CloneRecord (options, label, icon style, group, notes, device profile), plus the key fingerprint and the edited icon. It holds no secrets.
3. **Scan on every start and every package change** (`core/recovery/Recovery.kt`). It reads `getInstalledPackages(GET_META_DATA | signing certs)`, takes marked clones from clone.json, and merges them by the pure rules in `engine/CloneRecovery.kt`: create, refresh if newer, adopt, keep, not-installed. A record whose app is gone is shown as **Not installed** (Reinstall / Remove from list) and is never auto-deleted. On a start with an empty database, a one-time **"Your clones are back"** dialog says how many returned.
4. **Legacy clones (1.0–1.3.1).** These are detected by the certificate (`O=Mi Cloner`, `CN=Mi Cloner Clone…`, self-signed) or by stub traces. They are shown with their label and icon and marked **"Old key — rebuild once"**. The guided sheet goes: export data (.mcdata, needs the 1.2.0+ helper) → rebuild (uninstall, install with the fixed key, same package) → import data. After that the clone is permanent. An upgrade from 1.3.1 *without* clear data still holds the old key files, so those clones keep updating normally until rebuilt. They show the same chip.
5. **Old .micloner backups** (format 1/2) are still read. Their keys are kept read-only so the matching old clones stay updatable. New backups (format 3) contain no keys.

## Threat model (honest)

| Concern | Reality |
|---|---|
| Someone extracts `MASTER` from the Mi Cloner APK | They can compute the signing key of **any** Mi Cloner clone and build an "update" for it. Android still shows the install prompt (or needs Shizuku/ADB), and the package name must match. This is the same trade-off App Cloner and MT Manager make with their fixed keys. Mi Cloner is not open-sourced with the constant, but obscurity is not protection. **Do not treat a clone as more trusted than its original.** |
| Fake "update" stealing a clone's data | It would have to be installed by the user over the clone. Same exposure as a sideloaded update of any app signed with a known key. |
| Data at rest | Unchanged. Clone data stays in Android's per-app sandbox. clone.json is world-readable inside the APK (as is every APK) and holds no secrets: no keys, no PIN, no passwords. |
| `MASTER` ever changes | Every clone ever made would stop accepting updates. It is frozen. A golden test (`5fd1c1a37a3a3383…` for `com.example.hello.clone1`) fails if the derivation changes, and Diagnostics runs the same self-test on the phone. |
| ANDROID_ID privacy | Each clone keeps its own ANDROID_ID, but it is stable per (key, user, device). It does not change on rebuild, by design. |
| What is NOT recovered without a .micloner backup | Presets, templates and app settings. Groups do come back via clone.json. |

A clone that verifies its own signature still fails; the Test-launch hint points to the Sandbox.

## Tests (engine, JVM)
`RecoveryTest` covers these:
- **Fixed-key determinism:** two fresh child JVMs derive identical cert SHA-256 for three names, and the three names give three different keys. The golden value is pinned, the certificate verifies with JCA, and ECDSA sign/verify works.
- **APK signing:** apksig v2+v3 verify, and the final-package key is used.
- **Clone metadata:** the marker and clone.json are written and read back.
- **Legacy and merge logic:** legacy detection, the merge plan, and rollback repack.
