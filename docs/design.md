# Valence design

Valence is a home app for Android, written from scratch, foldables first. Its benchmarks are Nova Launcher and Lawnchair (a
clean, fast, stable home screen with deep settings) and Pixel Launcher (the "-1" page). Valence must match them on the
basics and beat them where they are weak: two designed layouts for folded and unfolded screens, never fighting the system
taskbar or gestures, and a Now screen that prepares the day instead of interrupting it. No code is taken from any of them.

Priorities, in order: **privacy, design, battery**, then features.

## Principles

- **Nothing leaves the phone.** No INTERNET permission; CI checks every APK for permissions, network classes and tracker SDKs
  (`tools/privacy_check.py`).
- **Nothing runs in the background unless notification dots are on.** No jobs, alarms, wake locks or boot receivers. The only service is the notification
  dots listener, off until the person turns dots on (and later the optional dock, also off by default). Work happens while
  the home screen is visible. Package changes are listened for only while the home screen is started; on start the app list is diffed instead.
  Widget hosts listen only while started. Cosmos Link binds on demand and unbinds after 60 s idle.
- **Ask late.** A permission or special access is requested only when the user turns on the feature that needs it, on a screen
  that says why. Where Android may restrict a setting for an app installed from a file (notification access), Valence
  explains how to allow it.
- **Quiet by default.** No badges, streaks or feeds Valence invents. Notification dots are off by default.
- **One activity, never restarted.** The home activity handles every configuration change Android lets it declare (fold, unfold, rotation, density,
  theme, wallpaper colours), so its state lives in memory across a fold: page, open folder, drawer scroll and search text stay as they are.

## Modules

| Module | Kind | Holds |
| --- | --- | --- |
| `:core` | pure Kotlin | layout model and grid engine, linked-layout reflow, fold and posture policy, search ranking, icon-pack parsing, compatibility rules |
| `:cosmos` | pure Kotlin | Cosmos Link v1: JSON-RPC messages, cards and items, trust (certificate pinning) rules, client over an abstract transport |
| `:app` | Android | activity, Compose UI, LauncherApps, icons, widgets host, persistence, Link binding (AIDL), notification dots listener (later an optional dock service) |

Pure modules have unit tests that run in seconds; Android behaviour is checked on emulators (`e2e.yml`).

## Screens and fold model

A **screen class** is either `COVER` (compact: a phone or a folded foldable) or `INNER` (medium or expanded width: an unfolded
foldable or a tablet). Each class has its own home layout: grid size, dock size, pages, widgets and widget sizes. The class
comes from the window size (Jetpack WindowManager), so it also works on phones and tablets.

**Linking.** By default the two layouts are separate. "Link layouts" makes the inner screen follow the cover screen: the cover
layout's items are reflowed in reading order into the inner grid (widgets keep a size per screen). In linked mode the layout
is packed (no holes); an edit on either screen changes the shared order. Turning linking off keeps what is on screen as the
inner screen's own layout, with its own copies of the items, so a folder changed on one screen stays as it was on the other.

**Postures** (from `FoldingFeature`): flat, book (vertical hinge, half open) and tabletop (horizontal hinge, half open). The
inner screen shows two panes (two home pages side by side, the drawer as search on one side and apps on the other) with the
hinge's width as the gutter when the hinge separates the display. In tabletop the top half shows the home pages and the
bottom half holds search and the dock.

**Continuity.** The view model keeps the UI state by identity, not by index: the current page by its id, the open folder by
its id, the drawer's scroll position by the first visible app's key, and the search text. When the screen class changes, the
same state is laid out again on the other layout. Icons are cached by key in memory, so nothing is reloaded and nothing
flickers.

## Taskbar and gestures

- Content is laid out inside the system's insets (`systemBars`, `displayCutout`, `tappableElement`), so nothing sits under a
  system taskbar or the gesture handle. Page swipes start outside the system gesture zones, so the back gesture always wins.
- Valence detects whether a system taskbar is shown (tappable bottom inset on a large screen) and reports it on the
  compatibility screen.
- Planned (not in 0.1.0): where the system shows no taskbar for third-party home apps, Valence offers its own **dock**
  (off by default): an accessibility overlay with pinned apps, recent apps and app pairs, hidden for full-screen apps and
  while the keyboard is up.
  Recent apps come from the window changes the accessibility service already sees: no usage-access permission.
- The first-run **compatibility check** says honestly what works on this phone: navigation mode, whether recents and gestures
  are served by the system, taskbar, and the fallbacks. Restricted settings for apps installed from a file are explained where
  they matter (notification dots); a line in the check itself is planned.

## Now screen

The left-most page, Engram's Discover (D19): a greeting under At a Glance, then at most five cards (replies owed, follow-ups, travel; later meetings, bills, parcels), each with the reason
it appeared, dismiss and snooze, sensitive cards blurred until tapped, then Engram's memories by day with their pictures, read page
by page as you scroll until the feed ends; the cards and the feed sit either side of the hinge on the inner screen. Data
comes only through Cosmos Link from Engram (`cards.list`, `cards.act`, `memory.search`, `open`); Valence reads no notifications for it. Without Engram the page explains
what it would show; test builds have clearly labelled sample cards for trying it out. Drawer search also asks
Engram (`memory.search`) and shows a few memories under "From Engram" (D21). A long press on the search bar opens Atom as the assistant; "Ask Atom about…" in the results
hands the typed words to Atom's composer with a plain intent.

## Performance budgets

Measured in CI on emulators (and to be checked on the owner's phone):

- cold start (process killed, `am start -W` TotalTime, launches reporting `COLD` only): median within
  the budget in `tools/ci/budgets.env` for that emulator (software rendering: one budget per emulator image, about
  twice what was first measured there; 420 ms was measured on the API 34 phone), target 300 ms on a phone;
- fold or unfold to the new layout's first frame: no activity restart, one recomposition, target under 100 ms;
- no work while the home screen is not visible (notification dots, when turned on, are the one exception).
