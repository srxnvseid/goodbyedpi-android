# GoodbyeDPI Android: Design Guide

**Direction: one switch, nothing around it.** The app has one job, so the home
screen is one disc, one status line and one quiet footer. Everything else is
plain text on a flat dark canvas. If an element does not help the user turn
protection on or fix a problem, leave it out.

## Palette (`res/values/colors.xml`)

Neutral ink with one accent.

| Token | Hex | Use |
|---|---|---|
| `surface_base` | `#0D0D11` | Canvas on every screen, always flat |
| `surface_1` | `#17171D` | Dialogs, hint box |
| `surface_2` | `#23232B` | Power disc when off, secondary buttons, progress track |
| `text_primary` | `#F4F4F6` | Titles, values |
| `text_secondary` | `#A9A9B6` | Body, status details, icons |
| `text_muted` | `#8A8A98` | Section labels, footer, metadata (at least 4.5:1) |
| `accent` / `accent_on` | `#34D399` / `#04221A` | Protection on, primary button, update ready |
| `accent_surface` | `#12271F` | Update banner and callout |
| `warning*` | see file | Private DNS notice, offline and pre-release text |
| `danger*` | see file | Errors |

Rules:

- **No outlines, no cards around lists, no gradients.** Space and type size make
  the groups. A filled surface means "this needs you": an update, a warning, a
  dialog.
- Emerald means on, ready or do this. Never decoration.
- Status is coloured text, not a chip.
- Say a thing once. The footer shows the version; it shows the update only after
  the banner has been put away.

## Logo

A single-line **G** with one dot leaving it: the packet that got out. Same tile and
colours as Saygac and Seyf: `#1d1b2e` background, `#a99bff` main stroke, `#f3f0ff`
detail; no gradients, shields or bolts. These colours belong to the logo only, the
app itself uses emerald only. Sources: `drawable/ic_launcher_*.xml`,
`drawable/ic_logo.xml` (header), `drawable/ic_mark.xml` (notification, tile; one
colour) and `docs/images/logo.svg`.

## Typography

System sans (Roboto), `sans-serif-medium` for emphasis, sentence case everywhere.

| Style | Size | Use |
|---|---|---|
| `Text.Headline` | 26sp | Protection status, installed version |
| `Text.Title` | 20sp | Screen title |
| `Text.RowTitle` | 16sp | Row titles, release tags |
| `Text.Body` | 14sp | Details, notes |
| `Text.Meta` | 12sp | Metadata |
| `Text.Section` | 12sp | Section labels |

Changing numbers use `tnum`. Setting titles wrap; they are never cut off. Copy is
plain: technical details live in **Settings → Advanced → Current technical setup**.

## Spacing, shape, touch

- Gutters: 20dp on home, 16dp in lists.
- Filled surfaces have 16dp corners, dialogs 28dp, buttons are full pills.
- Everything tappable is at least 48 x 48dp.
- Edge-to-edge on all screens (`applyEdgeToEdge` in `UiKit.kt`).
- Home sizes come from `dimens.xml`: a smaller disc by default for low screens
  (landscape, split screen) and the full one from `values-h480dp`. The middle
  scrolls when banners or large text need the room.

## Motion

- On/off: the disc and icon cross-fade colour in 220ms.
- Tap: 80ms press to 0.96, 140ms release.
- Starting: a 2dp ring runs around the disc until the state is on or off.
- Banner: fades in 200ms, out 160ms. Nothing else moves.

## Screens

### Home
Logo and name, settings icon. Then the disc (`bg_disc`, tinted in code), the
status headline and one line of detail; while on, that line has a live timer.
State comes from `DpiVpnService.currentState` (`OFF` / `STARTING` / `ON`). The
footer (version and `@srxnvseid`) opens Updates. Without internet the detail line
says so in `warning_text`. Below the status, two quiet text buttons: **Report a
problem** (GitHub issues) and **Share the app**.

### Update banner
Above the disc when a release is ready: title, one-line summary, **Update** and
**Later**. "Later" hides it for that version and moves the update to the footer.

### Settings
Flat rows with section labels in this order: Connection, Updates, Advanced,
About. The expert options (split position, fake packet and so on) are shown only
when **Bypass mode** is **Custom**.

### Updates & Versions
Installed version and status as text, the update callout, download progress with
**Cancel**, then a flat list of releases: tag, date, size, three useful lines of
notes and one action. Loading, empty and error states have **Retry** and **Open
GitHub Releases**.
