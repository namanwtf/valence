# Changelog

## 0.1.0

The first release. Valence is a home app written from scratch for foldables first. Nothing is sent over the network, and nothing runs in the background unless you turn on notification dots.

**Folding**
- The cover and inner screens each have their own home screen: pages, dock, grid and widget sizes. Linking them is optional.
- Folding, unfolding and turning the phone never restart the home screen. The page, an open folder, the drawer's scroll and the search text all stay where they were.
- A wide screen shows two pages side by side, with a gap at the hinge when it divides the screen. Half folded like a laptop (tabletop), the pages sit on top, with search and the dock below.
- The home screen keeps clear of the system taskbar and gesture areas. A first-run check says what this phone allows and what falls back.

**Home screen**
- Pages, a dock and folders. Long press to move, remove or uninstall. Grid and dock sizes are fixed for now (4×6 with 4 dock places on the cover screen, 4×5 with 6 inside), and folders cannot be renamed yet.
- Widgets, which can be resized and keep their size through folds.
- App pairs: a folder of two apps can open both at once from its long-press menu, side by side where the phone allows it (elsewhere the second app opens over the first). Work apps cannot be paired yet.
- App shortcuts: long press an app for its shortcuts, put one on the home screen, or let another app add one.
- Notification dots, off until turned on. They show that an app has notifications, never what they say. If Android calls the setting restricted, open Valence's App info, tap ⋮, choose Allow restricted settings and try again.
- Icon packs (Nova, ADW and Apex formats), themed icons (Android 13 and newer), icon shape and size, hidden apps, and work profile apps.
- Backups that you save and restore yourself, to a file you choose. Widgets have to be added again after restoring on another phone, or after reinstalling Valence.

**Search**
- Fast app search that copes with initials and a typo, plus Settings pages and app shortcuts.
- Hand-offs only when you tap them: "Ask Atom about…" (when Atom is installed) and "Search the web for…" (when an app on the phone offers web search).
- Long press the search bar to open Atom, when it is installed.

**Now page**
- The page left of the home screen is ready for Engram, the Cosmos memory app: at most five cards, each with the reason it is there, sensitive ones blurred until tapped, dismiss and snooze, two columns when unfolded.
- Engram does not offer cards to Valence yet, so in this release the page shows a short note and nothing else.

**Privacy**
- No internet permission, no analytics, no crash reporting and no ads. Each permission is asked for only when you turn on the feature that needs it.
