# Railway live-dashboard adaptation (v0.6.0 → v0.7.0)

Clean-room: Arif signed in to his own Railway account in the browser
and authorized a read-only study. Patterns below are behavior and
layout observations only. No Railway code, assets, copy, branding, or
secret values are used. Craft Anything CLI 0.7.0 (clean-room mode)
frames the study; implementation is original DroidHost code.

## Patterns observed

- Near-black blue background, lighter panels, 1px borders, purple
  primary, green online, amber warning, red danger; status is a dot
  plus a word, never color alone.
- 8px spacing rhythm; cards radius 12–16, controls radius 8; meta
  text 12–13, body 14; monospace for domains, logs, variables.
- Shell: inset panel, icon rail, top bar with project/environment
  switcher; dotted canvas with node cards, zoom/undo, Add palette,
  empty-state create palette.
- Service detail as right sheet / fullscreen on mobile; underline
  tabs Deployments / Variables / Metrics / Console / Settings.
- Deployment active card green, history removed; log explorer with
  filter, time range, histogram, wrap, sort, copy, download.
- Variables: shared, new, raw editor, system group.
- Metrics: time range, pause-live, stacked CPU/Memory/Network/Disk,
  Sum/Replicas toggle.
- Settings: filterable long form, inline editors, Cancel/Update
  disabled until changed; sections General, Source, Networking,
  Edge, Scale, Build, Deploy, Config, Observability, Feature flags,
  Danger.
- Observability: query bar, chips, block grid, add-block drawer,
  preview.
- Project settings subnav: General, Usage, Environments, Shared
  Variables, Webhooks, Feature Flags, Observability, Members,
  Tokens, Danger.
- Command palette grouped by kind; responsive bottom floating pill,
  canvas list fallback, horizontally scrolling tabs.

## Offline-honest equivalents in DroidHost

| Railway pattern | DroidHost equivalent |
|---|---|
| Purple primary on near-black blue | Same token family, DroidHost name/logo kept |
| Project/environment switcher | "This phone · production" switcher (one project, one environment, stated) |
| Canvas zoom/undo/Add | Zoom density toggle, list fallback, grouped Add palette; undo = Discard staged changes |
| Console tab | Ubuntu terminal shortcut + service process info |
| Log explorer | Filter, wrap toggle, sort, copy; histogram from line timestamps when present, else labelled unavailable |
| Metrics Network/Disk, Replicas | CPU/Memory/Volume stacked; Network labelled not measurable in proot; Sum = this phone (no replicas) |
| Edge / Scale / Members / Tokens / billing | Not faked: local access rules, per-service limits, danger zone only |
| Observability blocks | Local blocks: usage, errors, deployments, activity; add-block toggles real local blocks |
| Project settings subnav | General/Usage/Environments/Shared Variables/Observability/Danger; Webhooks/Members/Tokens omitted honestly |

## Left out, not faked

Regions, replicas/scaling, billing, members/teams, API tokens for a
cloud control plane, managed public domains/TLS, edge CDN, cloud
builds from git push, private networking between machines.
