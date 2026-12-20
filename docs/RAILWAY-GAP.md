# Railway-quality gap analysis (v0.5.0 → v0.6.0)

Clean-room note: this document studies publicly described product
*behavior* (canvas, staged deploys, service tabs, variable
references) and reimplements it with original DroidHost code, text,
and branding. No Railway code, assets, copy, or account data is used.

## What Railway's experience does well (public behavior)

1. **Project canvas as mission control** — workspace → project →
   environment → service. Services are tiles on a dotted canvas with
   visible connection lines to databases; status is readable at a
   glance; a **New** menu creates services/databases/templates.
2. **Staged changes, then Deploy** — edits accumulate and apply in one
   explicit deploy, with Discard.
3. **Service detail tabs** — Deployments / Logs / Metrics / Variables /
   Domains / Settings, dense and consistent.
4. **Deployment history** — status, trigger, and time per deployment,
   newest first, with a clear active/failed/stopped state.
5. **Variables** — references like `${{Service.VAR}}`, shared
   variables, sealed (write-only, masked) values.
6. **Templates** — one tap creates several services + variables +
   domains wired together.
7. **Volumes, private networking** — persistent storage per service;
   services reach each other privately.
8. **Metrics graphs** — CPU / memory / network / volume over time.
9. **Command palette / search** — jump to any service or action by
   typing; keyboard-first on desktop.
10. **Guiding empty states** — first deploy is one obvious action.
11. **Status color system + dense typography** — one accent, status
    pills, tight spacing, monospace only for real code/addresses.

## DroidHost v0.5.0 state (honest audit)

Already present: five pages (Projects, Canvas, Terminal, Database,
Pengaturan), service detail tabs (Deployments/Logs/Metrics/Variables/
Domains/Settings), staged Deploy/Discard, variable references to
databases, shared variables, volumes (`/root/data/<service>`), cron,
activity/audit logs, config import/export (incl. encrypted), health-
check, restart policy, memory limit, ServerSaku-style ops center,
alerts, app store, architecture map (text), demo mode, themes.

Gaps, ranked by impact:

| # | Gap | v0.5.0 reality | Plan |
|---|-----|----------------|------|
| 1 | Canvas is text, not a canvas | Monospace lines in a card | Dotted-grid canvas, service tiles (icon, status dot+pill, domain/port, RAM sparkline), drawn connection lines service→database, tap tile opens detail |
| 2 | No search / command palette | Scroll five long pages | Top-bar search + palette dialog: services, databases, pages, actions; filters as you type; hardware-keyboard Ctrl/⌘+K and `/` |
| 3 | Metrics have no history | Instant RAM + total CPU time only | Local sampling store (per service, capped), line graphs for RAM and CPU rate, volume size; sampled only while app/service runs — labelled honestly |
| 4 | Deployment history is plain text | Lines + dividers | Timeline rows: status dot, action, trigger, relative+absolute time, detail, active marker |
| 5 | Variables editor is a raw textarea | No masking, no picker | Row editor: key/value rows, masked values with reveal, sealed toggle (value never shown again in UI, still applied at start), reference picker inserting `${{Db.DATABASE_URL}}` etc., raw view kept |
| 6 | Domains tab is a text block | Addresses not tappable/copyable | Address rows with Copy/Open, local domain editor inline, tunnel/port-forward guidance |
| 7 | Templates are bare buttons | No description, single service only | Template gallery cards (name, what you get, services+variables created); multi-service stacks (e.g. WordPress+MariaDB, PHP+SQLite) wired with variables |
| 8 | Empty states are text-only | No action inside | Empty state component with icon, explanation, and the action that fills it (canvas, projects, deployments, databases, variables) |
| 9 | Type/spacing/status drift | Ad-hoc sizes per card | Token pass: 4/8dp rhythm, one type scale, status colors (online/paused/stopped/failed/staged) used everywhere incl. canvas + timeline |
| 10 | No keyboard shortcuts | Touch only | Ctrl/⌘+K palette, `/` search focus, Esc closes palette (hardware keyboard / emulator) |

## Honestly not adaptable offline (left out, not faked)

- Regions, replicas/scaling, teams/workspaces with members, billing,
  usage-based pricing — one phone, one production environment.
- Cloud builds from Git pushes — runtime installs are the build step;
  labelled as such.
- Managed public domains/TLS — public access still needs the user's
  own tunnel or port forwarding; DroidHost shows the real addresses.
- Private networking between machines — services share localhost;
  `127.0.0.1:<port>` is the private address, stated plainly.
- Metrics while the app is dead — sampling happens while DroidHost
  runs; gaps in the graph are real gaps, never interpolated as data.
- Sealed variables are masked in the UI and excluded from config
  export; they are not HSM-backed secrets. Stated in the UI.
