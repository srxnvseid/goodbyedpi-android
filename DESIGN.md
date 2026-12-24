# GoodbyeDPI Android — Design Guide

**Direction: operate-mode precision instrument.** Restrained, dark, a
hardware-switch utility you can trust in a one-second glance. Never flashy,
never a generic "VPN template".

## Palette (`res/values/colors.xml`)

| Token | Hex | Use |
|---|---|---|
| `surface_base` | `#090E17` | Screen canvas (flat, or an ultra-subtle vertical shift from `surface_base_top #0C1320`; no radial glow) |
| `surface_1` | `#111827` | Grouped cards, header controls, banners |
| `surface_2` | `#172033` | Pressed / elevated pills, secondary buttons |
| `border_subtle` | `#1F2B3F` | 1dp hairlines and dividers |
| `border_active` | `#2A3B55` | Focused / interactive borders, power bezel (off) |
| `text_primary` | `#F1F5F9` | Titles, values (≥ 14:1 on `surface_base`) |
| `text_secondary` | `#9FB0C7` | Body, status (≥ 7:1) |
| `text_muted` | `#7C8EA6` | Captions, footer, metadata (≥ 4.5:1, WCAG AA) |
| `accent` | `#34D399` | Active protection, primary CTAs, "Latest" / "Update ready" only |
| `accent_surface` | `#142F28` | Tinted badge / banner fill |
| `accent_border` | `#235C4B` | Border for accent surfaces |
| `accent_on` | `#04221A` | Text / icons on filled emerald |
| `warning` / `warning_surface` / `warning_border` / `warning_text` | `#FBBF24` / `#261E10` / `#543E17` / `#FDE68A` | Private DNS card, pre-release and offline chips |
| `danger` / `danger_surface` | `#F87171` / `#2A1418` | Errors |

Rules:

- Elevation is declared **once**: a 1dp border **or** a shadow, never both.
  The app uses borders only.
- Emerald means "on / ready". Do not use it for decoration.
- Warnings use a full border (`warning_border`), never a one-sided accent bar.

## Logo

A single-line **G** with one dot leaving it: the packet that got out. Same tile and
colours as Saygac and Seyf: `#1d1b2e` background, `#a99bff` main stroke, `#f3f0ff`
detail; no gradients, shields or bolts. These colours belong to the logo only, the
app itself stays emerald. Sources: `drawable/ic_launcher_*.xml`,
`drawable/ic_logo.xml` (header), `drawable/ic_mark.xml` (notification, tile; one
colour) and `docs/images/logo.svg`.

## Typography

One family: system sans (Roboto). `sans-serif-medium` for emphasis.

| Style | Size | Use |
|---|---|---|
| `Text.Title` | 20sp | Screen title, installed version |
| `Text.RowTitle` | 16sp | Section / row titles, release tags |
| `Text.Body` | 14sp | Body, status, notes |
| `Text.Meta` | 12sp | Metadata, captions |
| `Text.Section` | 12sp caps, +0.08 tracking | List section labels |

Numbers that change or are compared (version tags, sizes, download
percentages, session timer) use `android:fontFeatureSettings="tnum"` so digits
do not jitter.

Copy is plain. Technical details (`split 2 · fake TTL 8 · DNS 77.88.8.8:1253`)
live in **Settings → Advanced → Current technical setup**, not on the home screen.

## Spacing, shape, touch

- Screen gutters 20dp (home) / 16dp (lists). Card padding 16dp.
- Cards: 16dp corners. Pills: full capsule (999dp). Compact buttons: 12dp.
- Every icon button, version pill and list action is at least **48 × 48dp**.
- Edge-to-edge on all screens (`applyEdgeToEdge` in `UiKit.kt`):
  `WindowCompat.setDecorFitsSystemWindows(window, false)` and system-bar /
  cutout insets applied as padding (top on the root, bottom on the scrolling
  content). Required look on Android 15 (API 35).

## Motion

160–220ms, purposeful only:

- ON/OFF: 180ms colour fade of icon + label, 200ms bezel settle (0.985 → 1).
- Tap: 80ms press to 0.96, 140ms release.
- STARTING: indeterminate 2dp ring sweep around the bezel while the engine
  binds its local port; hides as soon as the state becomes ON or OFF.
- Banners fade in/out in 160–200ms. No decorative pulses, no load choreography.

## Components

### Power control (home)
- 208dp outer bezel, 1.5dp stroke (`border_active` off, `accent_border` on).
- 176dp inner button: `surface_2` (off), `surface_2` + accent ring (starting),
  filled `accent` with `accent_on` icon (on).
- Status pill below + one plain subtitle; while ON it shows a live `tnum`
  timer (`Sites open without blocks · 12:34`).
- 3-state model from `DpiVpnService.currentState` (`OFF` / `STARTING` / `ON`);
  the UI shows `STARTING` immediately after a tap.

### Header
Logo tile + `GoodbyeDPI` + tappable `@srxnvseid` on the left; version pill
and settings button on the right. When an update is ready the pill turns
emerald with a dot and shows the new tag. Tapping it opens Updates.

### Update-ready banner
Non-blocking `accent_surface` card between header and power control, hidden by
default. Title `Update ready: vX.Y.Z`, one-line summary, **Update** (primary)
and **Later**. "Later" hides the banner for that tag only; the pill keeps its
dot. Never a modal on cold start.

### Settings
Preference rows are grouped into `surface_1` cards with hairline dividers
(`PreferenceCardDecoration`), emerald switches, consistent 16dp padding.

### Updates & Versions
Status card (installed version, device ABI, last check, status chip), update
callout with notes / size / **Download & Install**, inline progress with
percentage, MB and **Cancel**, SHA-256 result line. Below: up to 20 release
cards with tag, date, chip (`Current`, `Latest`, `Newer`, `Older`,
`Pre-release`), expandable notes and one contextual action (`Update`,
`Reinstall`, `Switch to vX.Y.Z`, or `View on GitHub`). Plain loading, empty
and error states with **Retry** and **Open GitHub Releases**.
