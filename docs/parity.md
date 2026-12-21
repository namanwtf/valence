# Parity with Lawnchair and Pixel Launcher

What Lawnchair 15 and Pixel Launcher do, and where Valence stands. Updated with each pull request that closes a gap.
"Done" means it is in `main`; the release it ships in is in the CHANGELOG.

Some things no third-party launcher can do without root, because Android gives them only to the launcher that is also the
phone's recents screen (Pixel Launcher on Pixels, MagicOS's launcher on Honor). They are listed last, with what Valence does
instead.

## Home screen

| Feature | Lawnchair | Pixel | Valence |
|---|---|---|---|
| Grid size, per screen (folded, unfolded) | yes | fixed | done |
| Dock size | yes | fixed | done |
| Icon size | yes | no | done (one size, applied on the home screen, the dock and the drawer) |
| Label size, two-line labels | yes | no | done |
| Label colour | yes | no | done: adapts to the wallpaper automatically (see "Dark text on light wallpapers") |
| Labels on or off (home, dock, drawer separately) | yes | no | done |
| Icon shape, themed icons, icon packs, per-app icon | yes | shape, themed | done |
| Notification dots | yes | yes | done |
| Dot with a count, dot colour | yes | no | done (both opt-in) |
| Notification previews in the long-press menu | no | yes | done (opt-in, in-memory only) |
| App shortcuts, pinned shortcuts | yes | yes | done |
| Widgets: picker with search, resize, survive folds | yes | yes | done |
| Widget stacks | no | yes (16) | done (drop to stack, swipe, dots; shared across the fold) |
| At a Glance: date, alarm, charging, calendar | yes | yes | done |
| At a Glance: weather | yes (online) | yes (online) | **gap**: no internet by design, needs a Cosmos source |
| Search bar, top or bottom | yes | bottom | done |
| Search bar hidden, or another style | yes | no | done (hide; pill, rectangle or outline style) |
| Dock background and its opacity | yes | no | done |
| Hide the status bar | yes | no | done |
| Infinite page scroll | yes | no | done (opt-in; wraps the home pages) |
| Page transition styles | no | no | n/a |
| Predicted apps in the dock | no | yes | done (opt-in; empty dock slots show most-used apps) |
| App pairs | no | yes | done (folder of two) |
| Lock the layout | yes | no | done |
| New installs on the home screen | yes | yes | done |
| Wallpaper scrolls with pages | yes | yes | done |
| Dark text on light wallpapers | yes | yes | done |

## Folders

| Feature | Lawnchair | Pixel | Valence |
|---|---|---|---|
| Folders, rename, open from icon | yes | yes | done |
| Folder background colour and opacity | yes | no | done (tint + opacity) |
| Folder columns and preview style | yes | no | done (columns + grid/stack) |

## App drawer

| Feature | Lawnchair | Pixel | Valence |
|---|---|---|---|
| Search: apps, contacts, settings, shortcuts, calculator | yes | yes | done |
| Suggested apps row | yes | yes | done |
| A to Z fast scroller | yes | yes | done |
| Work tab, pause work apps | yes | yes | done |
| Private space (Android 15) | yes | yes | **gap** |
| Hidden apps | yes | no | done |
| Drawer folders or categories | yes | no | done (group the drawer by app category) |
| Sort: A to Z, most used, newest | yes | no | done |
| Drawer columns | yes | no | done |
| Drawer background opacity | yes | no | done |

## Gestures

| Feature | Lawnchair | Pixel | Valence |
|---|---|---|---|
| Swipe up for the drawer | yes | yes | done |
| Swipe down: notifications, quick settings, search | yes | notifications | done |
| Double-tap to lock | yes | yes | done |
| Any gesture to any action (double-tap, swipe up, swipe down, home button) | yes | no | done |

## Look

| Feature | Lawnchair | Pixel | Valence |
|---|---|---|---|
| Theme: system, light, dark, black | yes | system | done |
| Accent colour: wallpaper, system, custom | yes | wallpaper | done (wallpaper, or a chosen accent from presets) |
| Font | yes | Google Sans | done (Valence or phone's) |
| Motion: folder open, drop, predictive back | partial | yes | done |
| Motion: pages, drawer icons, app open from its icon | partial | yes | done (pages slide with wallpaper parallax; drawer icons animate on filter/sort; app opens from its icon) |

## Data

| Feature | Lawnchair | Pixel | Valence |
|---|---|---|---|
| Backup and restore to a file | yes | cloud | done |
| Import a Lawnchair or Nova backup | partial | no | **gap** |
| Separate folded and unfolded layouts, linked or not | no | no | done |

## The page left of the home screen

| Feature | Lawnchair | Pixel | Valence |
|---|---|---|---|
| A full-screen feed that slides in from the left edge over the home screen | Google feed, with a bridge app | Discover | **gap**: today it is a page of cards on the wallpaper; it becomes Engram's hub, full screen, opened from the edge |

## Not possible for a third-party launcher without root

| Feature | Why | What Valence does |
|---|---|---|
| Recents screen and the taskbar on large screens | Only the system's recents provider can draw them | The system's own recents and taskbar stay, and Valence never draws over the taskbar |
| App closing back into its icon | Needs the recents provider's window animations | Apps open from their icon (clip reveal); closing uses the system animation |
| Swipe up from an app straight into the drawer | Same | Swipe up goes home, then up again for the drawer |
