# Changelog

## 0.18.0 (in development)

**Diagnostics**
- Settings → This phone → **Copy diagnostics**: a plain-text snapshot of what the system reports about the home-app role (whether `ROLE_HOME` is available, whether Valence is listed as a home candidate, the current default home) and about Cosmos providers (the Link services installed, their provider meta-data and signing certificates, and whether Engram is installed/trusted). It helps diagnose skins that won't list Valence as a launcher or won't surface Engram, without needing adb. It reads only what any app may read about itself and apps it can already see, and sends nothing anywhere (Valence has no internet permission).

## 0.17.0

**Icons**
- App icons no longer collapse to a single generic placeholder on skins that hand a non-default-launcher app nothing from `LauncherActivityInfo.getIcon` (e.g. MagicOS). Valence now falls back to the badged launcher icon and then to PackageManager's activity/application icon, using the platform default only when every source genuinely draws nothing.

**Discover / Engram**
- Engram is named explicitly in the manifest's `<queries>` as well as by the Cosmos Link action, so `queryIntentServices` still finds it on skins that don't honour intent-based query visibility reliably — which previously left the Now page saying no provider was there even with Engram installed. The signing certificate is still checked before Valence binds.

## 0.16.0

**Home app**
- Valence now appears in the system's "Default home app" picker on skins that only recognise a launcher when a single intent-filter carries both HOME and LAUNCHER (e.g. MagicOS). Previously these were split across two filters, so Valence was missing from the list on those phones even though AOSP accepted it.

**Discover / Engram**
- The Discover page now tells apart "no memory app installed" from "an Engram-like app is installed but Valence does not trust its signature" (typically a debug or side-loaded build next to a signed release). The second case now says so plainly instead of looking identical to having no memory app, so it is clear the fix is to install the signed Engram release rather than that nothing is connected.

## 0.15.0

**Icons**
- Themed (monochrome) icons now behave like Pixel's: an app is only given the themed look when it actually ships a real monochrome glyph. On skins that fake a monochrome layer for every app (e.g. MagicOS), those apps kept their full-colour icons instead of turning into blank tinted circles. This replaces the 0.14.0 attempt, which only caught empty fake layers, not solid full-tile ones.

## 0.14.0

**Icons**
- Themed (monochrome) icons no longer come out as plain coloured circles on phones whose skin reports a themed layer for every app but leaves it blank (seen on MagicOS). When an app has no real monochrome icon, Valence now draws the app's own icon instead of an empty tinted tile.

**Home app**
- The "Make Valence your home app" button no longer does nothing on skins that refuse Android's home-app request (e.g. MagicOS): it now falls back to opening the system's own default-home screen so you can pick Valence there.

## 0.13.0

**Discover**
- The Discover page now slides in over the whole home as a single full-height page — the way Google's Discover feed does — instead of appearing as a boxed panel in the middle of the screen during the swipe. The solid surface runs edge to edge, over the date and dock, the moment it starts coming in.

## 0.12.0

**Discover**
- On the Discover page the home screen's controls underneath (dock, search bar, page dots, date) are no longer just faded out — they stop responding to touch too, so a tap on an empty part of Discover can't fire a hidden dock icon or open search. Swiping back to home makes them live again.

## 0.11.0

**Discover**
- The Discover page is now its own full page, the way Google's Discover feed is: as it comes in from the left edge, an opaque surface rises over the wallpaper and the home screen's date, dock, search bar and page dots fade away, so it reads as a separate page rather than a panel boxed onto a home screen. Swiping back to home brings them straight back.

## 0.10.0

**Discover**
- When Discover has nothing to show yet — Engram not installed, locked, or still to grant access — the page now shows a composed, centred message with a soft sparkle mark and its action, rather than a paragraph tucked against the top of a blank panel. The empty page reads as finished, not broken. Unfolded, it fills the whole panel instead of splitting at the hinge and leaving one side blank.

## 0.9.0

**App icons**
- Plain (non-adaptive) app icons are now sized to match the rest, the way a Pixel does: a small glyph — a mic, a SIM badge — is scaled up to a steady footprint instead of sitting tiny on its tile, so the drawer and home screen look even.

## 0.8.0

**Discover**
- The Discover page (left of the first home screen) now sits on its own solid surface, the way the Google Discover page and the BlackBerry Hub do, instead of showing its cards as separate boxes floating on the wallpaper. The feed reads as one built-in page rather than a set of widgets.

## 0.7.0

**Home screen**
- The dock no longer spreads its icons across the whole width on wide and unfolded screens: it keeps a natural spacing and sits centred, the way a phone dock does.
- On the unfolded inner screen the two halves of the dock now meet at the fold, so together they read as one centred dock instead of two clusters far apart.
- The dock and the app drawer stay clear of the system taskbar on large screens, so nothing is drawn underneath it.

**At a Glance**
- The date on the home screen is a little smaller and carries a stronger shadow, so it stays clear over a busy or mixed wallpaper.

**App drawer**
- Drawer icons now **glide into place** as the list narrows while you type, or when you change the sort or switch between the personal and work tabs — the way a Pixel does, instead of the list jumping. Valence's added motion stands down when you have turned animations off system-wide.

## 0.6.0

**Home screen**
- **Widget stacks**: drop one home widget onto another to stack them in a single spot, then swipe between them — a row of dots shows which is up — the way a Pixel does. Hold the stack to move or resize it as one, to open the showing widget's own settings, or to take that widget back out ("Remove this widget"); an emptied stack leaves the home screen and a stack left with one widget becomes that widget again. Both screens of a foldable share a stack.

## 0.5.0

**Home screen**
- **Infinite scroll**: turn it on and swiping past the last home page wraps around to the first, and the other way too (Settings, "Infinite scroll"). Off by default; needs at least two pages, and stands down while the page left of home is on. With it on, drag an app to the screen edge to wrap; to add a brand-new page, turn it off.
- Empty dock slots can show **predicted apps** — the ones you open most often lately — the way a Pixel does (Settings, turn on "Predicted apps in the dock"). Off by default. A tap opens the app; its long-press menu can add it to the home screen for good. As with the drawer's suggested row, the count is kept on this phone only and never leaves it.

**App drawer**
- Group the drawer by category — Games, Social, Productivity and so on — with a new **By category** order (Settings, App drawer, Order). Each app is placed by the category it gives itself; apps that give none fall under **Other**, shown last. Within each heading the apps stay A to Z.

## 0.4.0

**Theme**
- Choose the launcher's colours: follow the system, or force light, dark, or a true-black dark for OLED screens (Settings, Theme).
- Choose the font: Valence's own (DM Sans) or your phone's (Settings, Theme).
- Choose an accent colour from a set of swatches, or leave it on **From wallpaper** (the default) to follow Material You (Settings, Theme). The chosen hue recolours the accents while the surfaces stay from your wallpaper.

**Folders**
- Choose how an open folder previews on the home screen: a small grid of the first apps, or a stack (Settings, Folders).
- Tint a folder's background: the theme's own tone, or a primary, secondary or tertiary accent (Settings, Folders).
- Choose how many columns an open folder shows, or leave it on Auto (four unfolded, three folded) (Settings, Folders).
- Set the open folder's background opacity (Settings, Folders).

**Notifications**
- A notification dot can show the count — how many notifications the app has — as a small number (Settings, Notifications). Off by default.
- A notification dot can take the colour the app set on its notification, instead of the theme's accent (Settings, Notifications). Off by default. As before, Valence learns only which apps have notifications, how many, and that colour — never a title or text, and nothing leaves the phone.
- An app's long-press menu can show its notifications' title and a short line of text at the top (Settings, Notifications). Off by default; turning it on shows the notifications already there straight away. The previews are kept in memory only while this is on — never written to a file, never logged, and, as Valence has no internet permission, never sent anywhere.

**Home screen**
- Turn the home search bar off if you prefer (Settings, Layout); the drawer keeps its own search.
- Choose the search bar's style: a filled pill, a filled rounded rectangle, or a thin transparent outline (Settings, Layout).
- Hide the status bar to give the home screen the whole display (Settings, Layout); a swipe down slides it back.
- Add a rounded background panel behind the dock, at an opacity you choose (Settings, Layout). Off by default.

**Labels**
- Turn labels on or off for the home screen, the dock and the app drawer separately (Settings). The dock starts without labels, as on Pixel.
- A **Label size** slider and a **Two-line labels** switch (Settings), so a long name can wrap instead of being cut off. Label size applies on the home screen, the dock and the drawer.

**App drawer**
- Choose how the drawer lists apps: A to Z, most used, or newest first (Settings, App drawer). "Most used" counts opens on this phone only, while suggested apps are on; "newest" goes by when each app was installed. The A–Z letter rail shows only under A to Z.
- Set the drawer's background opacity, from solid down to partly see-through (Settings, App drawer). It defaults to solid.
- Choose how many columns the drawer shows, or leave it on Auto, which fits more on a wide or unfolded screen and fewer when folded (Settings, App drawer).

**Gestures**
- Give any home screen gesture any action. Double-tap, swipe up, swipe down and the home button can each open the app drawer, search, the notifications or quick settings, the Engram page, lock the phone, open recent apps, take a screenshot, show the power menu, open an app you pick, or do nothing (Settings, Gestures).
- Locking, recent apps, screenshot and the power menu use one accessibility service that does only those four things and reads nothing on screen. Android asks you to allow it once, only when a gesture needs it, and it turns off when none does. The old "Double-tap to lock" switch becomes the double-tap's action, kept as it was.

## 0.3.0

**Look**
- A cleaner, more modern look. Where Android would leave icons square (on MagicOS and other phones whose own launcher draws its shapes), Valence draws its own rounded shape. Folders match the icons around them, and an open folder is a tonal card with its name as the heading, which grows out of the folder's icon and shrinks back into it. In a dark theme folders are a shade lighter than the rest, so they and the icons in them stand out on a dark wallpaper.
- The app drawer no longer lets the home screen show through.
- A new typeface (DM Sans), and a larger date at the top of the home screen.
- A taller search bar; with Atom installed, its sparkle at the end opens Atom.
- An icon you drop glides into place with a light tap, instead of appearing there.
- Predictive back (Android 14 and newer): the back swipe draws the drawer, or an open folder, toward closed as you swipe.
- Settings: groups on cards, and icon shapes chosen from a picture of each.
- The app drawer's search field matches the search bar on the home screen.
- Discover: crisper cards on any wallpaper, a larger greeting in line with the date, clearer section titles, and the feed fades out at the edges instead of being cut off. Unfolded, the filter chips sit beside the greeting, so both sides start level.

**Search**
- Valence opens Atom, or hands it what you typed ("Ask Atom" in search), only if it is the real Atom: it checks Atom's signing certificate first, as it does for Engram. An Atom signed by anyone else is not offered.

**Accessibility**
- An open folder is announced as a pane named after the folder, with its name as a heading. Ask Atom on the search bar is a named button with a full-size touch target.

## 0.2.0

**App drawer**
- Pause work apps from the drawer's Work tab, as on Pixel phones. While they are paused their icons and shortcuts are grey and the tab says so, with a button to turn them on. Apps Android cannot pause (an OEM's app twins) are left as they are, and Valence says so.
- A row of suggested apps at the top: the ones you open most lately, counted on this phone only. Turn it off in Settings, and the count is forgotten.
- A letter rail down the side of a long list: touch or slide to jump.
- Search also finds your memories in Engram ("From Engram"), when Engram allows it. This is on by default; turn it off in Settings.
- Type a sum ("12*7", "15% of 80") to see the result first; tap it to copy.
- Turn on "Contacts in search" to find people too. Valence asks for contacts access only then.

**Home screen**
- With TalkBack, every app, folder and shortcut on the home pages has actions to move it: left, right, up, down, or to the previous or next page. TalkBack also says where each one is (page, row and column).
- Tap an open folder's name to rename it.
- Apps you install get an icon on the home screen, after the first page (the first two side by side, unfolded) once there are more. Not during a phone restore, when dozens arrive at once. Turn it off in Settings, Layout.
- On a light wallpaper, home screen text, At a Glance and the status bar icons turn dark, as on Pixel phones.
- Choose an icon for any app from an installed icon pack: long-press it and choose Change icon. The pack's icons that look like the app come first; search for the rest. "Use app's own" goes back.
- Rename any app: long-press it and choose Rename. The new name shows everywhere in Valence; search still finds the app by its old name too. Clear the name, or tap Reset, to go back.
- Drag an app out of an open folder onto the home screen or the dock.
- "Lock home screen" (Settings, Layout) keeps everything where it is: nothing can be moved, removed or added by accident.
- The wallpaper moves a little as you swipe between home pages. Turn it off in Settings, Layout.
- Choose the grid of each screen, folded and unfolded, and how many apps fit in the dock (Settings, Layout). Nothing is removed when the grid gets smaller.
- Apps can offer to add their widgets to the home screen ("Add widget" in a weather or music app). Valence shows the widget first and adds it only if you tap Add.
- Turn on "Double-tap to lock" (Settings, Gestures) to lock the phone by double-tapping empty space on the home screen. Android asks you to allow it once; the service only locks the screen and reads nothing.

**Gestures**
- Choose what a swipe down on the home screen does: notifications, quick settings, search, or nothing (Settings, Gestures).

**At a Glance**
- Under the date, at the top of the home screen and the Now page: your next alarm (within 12 hours) and the battery while charging. Each opens its app when tapped.
- Turn on "Next calendar event" in Settings to see the event under way or coming up next. Only then does Valence ask for calendar access; the calendar is read on this phone only.

**Now page: Engram's Discover**
- The page left of the home screen is now a feed from Engram: a greeting under At a Glance, the cards that need you, then your memories (saved pages, screenshots, photos, notes, voice notes, events) by day, with what is coming up first.
- Chips above the feed show one kind of memory at a time: notes, photos, saved pages, events and so on.
- Share a memory from its menu (⋮): its title and text go to the app you pick. Sensitive memories cannot be shared.
- Pictures from your memories show in the feed. They are read from Engram only while the page is on screen and kept in memory only, never written to storage; when the screen goes off they are dropped from that memory, and the ones on screen are read again when the page is next shown.
- More memories are read as you scroll, and the feed ends ("You're all caught up") instead of going on forever. Pull down to read it again (or use TalkBack's Refresh action); if Engram does not answer, the page offers to try again. Hide a memory from the feed with its ⋮ menu; tap one to open Engram.
- Unfolded, the cards sit on one side of the hinge and the feed on the other.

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
