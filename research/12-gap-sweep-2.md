# 12 — Gap sweep 2 (2026-12-07, for Mi Cloner after v1.4.0)

Short sweep of what comparable tools added in 2025–2026 and what Mi Cloner still lacks. Sources are release pages and
changelogs (links below); details were read from the release notes/search excerpts, not from installing the apps.

## What the others added

| Tool | New in 2025–2026 (relevant to cloning) | Source |
|---|---|---|
| App Cloner (AppListo) 3.0 → 4.0.16 | 3.0 bottom-nav redesign with pending-updates badge; 3.3 "Randomize app installation paths", "Hide system apps"; 3.4 own WebView build for clones; 3.6 Tunnel Manager; Remote control (+ MCP server); 4.0 Home dashboard, settings regrouped into categories, App Cloner VPN (per-clone SOCKS for several clones at once); 4.0.6 logcat dump per clone; 4.0.14 "Randomize sensors" matching the device profile, forward clone notifications to Telegram, smaller clones with device profiles | https://appcloner.app/ · https://appcloner.blog/2026/08/28/whats-new-in-app-cloner-4-0 · https://appcloner.blog/2025/01/17/whats-new-in-appcloner-3-0 |
| TwinnDroid 2.0 → 2.3 (GPL-3, ARSCLib + apksig, like us) | Work-profile Sandbox tab; launcher shortcuts for sandboxed apps; "Block sharing in" rule; clone updates, backups, Shizuku install; 16 KB page-aligned signing | https://github.com/starlightjulie/TwinnDroid · https://github.com/starlightjulie/TwinnDroid/releases/tag/v2.3.0 |
| App Manager 4.0.4 → 4.1.1 | ADB data backup (.ab, encrypted); filter-based profiles; installer "request update ownership"; revoke INTERNET per app via eBPF (root/ADB); Finder with editable filter conditions | https://github.com/MuntashirAkon/AppManager/releases |
| Hail 1.10 / 1.11 | Multiple tags per app; Uri-scheme API; Auto-freeze switch in the QS tile; launch as digital assistant | https://github.com/aistra0528/Hail/releases/tag/v1.10.0 |
| Island / Insular / Shelter | Auto-freeze on screen-off, "unfreeze & launch" shortcuts, File Shuttle, per-group VPN | https://secure-system.gitlab.io/Insular/faq.html · https://github.com/jonaharagon/work-profiles/blob/main/COMPARISON.md |
| NP Manager 3.2.x | "Modify APK without breaking data reuse", Dhizuku as a fallback privilege channel, APK diff (manifest/arsc/dex) | https://github.com/githubXiaowangzi/NP-Manager/releases |

## Still missing in Mi Cloner (after v1.4.0), ranked

1. **Clone tags** (several per clone) + filter by tag (Hail 1.10). Groups exist; tags are lighter. S.
2. **Pending-updates badge on the Clones tab** (App Cloner 3.0). S — UpdateMonitor already has the count.
3. **Per-clone logcat dump** without Shizuku (App Cloner 4.0.6): the stub could keep a ring buffer of its own `Log` output. M.
4. **Sensor randomisation matched to the device profile** (App Cloner 4.0.14) — extends our identity spoof. M; stays within the clone.
5. **Sandbox auto-freeze on screen lock + "unfreeze & launch" shortcut + Block sharing in** (Insular/Shelter/TwinnDroid) = still open #28. M.
6. **Dhizuku as a second privileged channel** (NP Manager) next to Shizuku for silent install. M.
7. **Request update ownership** on install (Android 14+, App Manager 4.1) so stores don't overwrite clones. S.
8. **Hide-from-other-apps list inside the clone** ("Hide system apps", App Cloner 3.3) — package-visibility filter in the stub. M.
9. Not planned for now: proxy/VPN per clone, remote control, MCP server, own WebView build (network features conflict with
   Mi Cloner's offline-only rule; INTERNET is approved only for self-update), dex obfuscation/virtualisation (NP Manager).

## Still open from research/09 after v1.4.0
S8 icon-pack picker, S17 accessibility + first-run hints, #24 clone from `.mcdata`, #31 OBB via Shizuku, #28 Sandbox extras,
#13 multi-locale rename, #30 antisplit, #39 tablet two-pane — see CHECKLIST-2026-12-07-v140.md for status.
