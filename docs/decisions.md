# Decisions

Decisions taken while building Valence, newest last. Each says what was chosen and why.

## D1. Written from scratch, not a fork (owner's decision)

Valence is a new launcher, not a fork of Lawnchair or Launcher3. Lawnchair 16 (based on Android 16's Launcher3) was evaluated
first and was the planned base, but the owner decided on 2026-12-12 that Valence should be its own code, with Nova Launcher and
Lawnchair as the inspiration and the benchmark to beat, and privacy, design and battery as the top priorities. A fork brings a
very large legacy code base (Launcher3, its hidden-API stubs, network features, many install-time permissions) that would have
to be cut down before it met Valence's rules. No code from Lawnchair, Launcher3 or any other launcher is used.

## D2. Kotlin, Jetpack Compose, Material You; Android 12 minimum

All UI is Compose with Material 3 and the wallpaper's dynamic colours, which need Android 12 (API 31). Android 12 is also where
the large-screen and foldable APIs Valence relies on are mature. Phones older than that are not supported.

## D3. One activity that handles every configuration change

The home activity declares every configuration change Android lets an app handle (fold, rotation, density, theme, font size and
weight, locale, SIM, and `assetsPaths`, which a wallpaper or dynamic-colour change sends on Android 12 and later). The UI
re-lays itself out in place, so
fold transitions keep their state without saving and restoring it, and there is no activity restart to wait for.

## D4. Module split

`:core` and `:cosmos` are pure Kotlin so their logic (grid engine, reflow, fold policy, search, trust rules, protocol) is unit
tested on the JVM in seconds; `:app` holds everything Android.

## D5. Build stack as in the other Cosmos apps

Gradle 9.7.1, AGP 9.5.1, Kotlin 2.4.21, Compose BOM 2026.11.01, compile SDK 37.2, target SDK 37, Java 17 bytecode, built with
JDK 21: the same stack as Atom, so the suite moves forward together.

One difference in where artifacts come from: Maven Central rate-limits the shared addresses of CI runners (HTTP 429), and
Gradle then turns the repository off for the rest of the build, so the next lookup (often the Kotlin plugin) fails as "not
found". Valence reads Maven Central's artifacts from Google's public mirror of it first, and from Maven Central itself only
for what the mirror lacks; Google's own repository is asked only for Android and Google groups. The same artifacts, from
fewer, less contended places. A failed download is retried after a wait, never with `--refresh-dependencies`, which would
only send more requests.

## D6. Releases

Every push to `main` builds the minified release APK, signs it with the repository's release key (secrets
`VALENCE_RELEASE_*`), checks the signing certificate against the repository variable `VALENCE_CERT_SHA256` and publishes
`valence-<version>.apk` on GitHub Releases when that version has no release yet (Obtainium follows them). Versions ending in
`-dev` are built and verified but not published. The key is never generated or substituted: while the secrets are missing, a
debug test build is uploaded as a workflow artifact instead, labelled as such. The run fails when the key does not load,
when its certificate does not match, or when only some of the secrets are set. Only `main` is signed: a manual run on another branch makes a test build.
The release job runs the repository guard, unit tests and lint itself before signing. One universal APK: no native code.

The release job runs in the GitHub Environment `release`, and the step that reads the secrets runs only on `main`. Still to
do (needs the owner, in the repository settings): move the signing secrets from the repository into that environment and
limit it to `main`, so no other workflow or branch can read them at all.

## D7. Privacy check in CI

`tools/privacy_check.py` fails the build when an APK declares a permission outside its short allowed list (never INTERNET,
network state, wake lock, foreground service, boot receiver, exact alarms or QUERY_ALL_PACKAGES), sets `allowBackup`, declares
a foreground-service type, references network classes, or contains an analytics, crash-reporting or ad SDK. For debug APKs
(which carry unused library code) the network check covers Valence's own classes; minified APKs are checked whole.

## D8. Repository guard

`tools/ci/repo_guard.sh` (shared with Engram) checks every pull request: no tool or assistant names in files, paths, branch
names or commits, no co-author or "generated with" trailers, and every commit authored and committed by the owner.

A merge commit that GitHub makes itself (committer `GitHub <noreply@github.com>`, two parents), when the owner merges a pull
request on the website, passes the author check: GitHub writes the merger's account email there, not the noreply address.
Its message is still checked. Pull requests made during development are merged by fast-forwarding `main` to the reviewed
branch, so every commit on `main` keeps the owner's noreply identity; the first one (#1) was merged through the API and is
such a GitHub merge commit, which is why its release run stopped at the guard.

## D9. Home screen behaviour (first version)

- Apps come from LauncherApps, read again each time the home screen starts and on package changes while it is started;
  nothing listens while it is stopped. No QUERY_ALL_PACKAGES.
- Icons are drawn off the main thread (two worker threads at most) into a memory cache sized to the device, never to disk.
  An icon is cached under its app and the installed build (the APK's path, new with every update), so an app updated
  while the home screen was stopped draws its new icon once the apps are read again.
- The layout is one JSON file in the app's private storage, written half a second after the last change and when the home
  screen stops. It is not part of Android backups (backup is off); backups are made by hand (D12).
- Uninstall opens the system's own confirmation (normal permission REQUEST_DELETE_PACKAGES); Valence never removes an app.
- A swipe down pulls the notification shade with the status bar service's `expandNotificationsPanel`, the method home apps
  have used since Android 4.2 (normal permission EXPAND_STATUS_BAR), or quick settings with `expandSettingsPanel` (D29).
  If a phone blocks it, the swipe does nothing.
- The first home screen puts the phone's default dialer, messages, browser, camera, gallery and mail in the dock, found by
  intent (so the `<queries>` for those intents), and leaves the pages empty: the person chooses what goes there.
- Home pressed on the home screen closes the folder, then the drawer, then goes to the first page; pressed from another app
  it closes the drawer and folder but keeps the page.

## D10. Now page and Cosmos Link

- The Now page is on by default and sits left of the first home page. Without a trusted Engram it shows one quiet sentence,
  nothing else: no filler, no feed, no prompt to install.
- Cards come only from a Cosmos provider over Cosmos Link. Valence reads no notifications or messages itself (the one exception, the next calendar event in At a Glance, is off until turned on: D20).
- Trust: Valence binds only to a service that answers the Link action, declares the provider meta-data, and is signed by a
  certificate pinned at build time. Engram's release fingerprint comes from the repository variable `ENGRAM_CERT_SHA256`. A
  debug build may also pin a debug Engram (`ENGRAM_DEBUG_CERT_SHA256`, from the developer's own environment). A release build
  never contains that entry: it is left out when the config is generated, and the parser drops debug entries in release too.
- Battery: the provider is asked when the page comes into view; a list of cards is kept for a minute, any other answer
  (locked, not allowed, no answer) is not kept. There is at most one binding: it is dropped 60 seconds after the last call,
  when the home screen stops, and when the provider dies (it is not restarted behind Valence's back); nothing binds while the
  home screen is stopped, and a call with no answer after 10 seconds is given up. Every new binding starts its own Link
  session with `initialize`. Nothing is polled. When another provider is chosen, or the home screen goes away, the old
  connection is closed for good: a bind of it already under way does not complete. Drawer search (D21) asks only after
  typing pauses, one search at a time, and uses the same binding.
- Logs never carry the provider's package, its error text or anything from a card.
- At most five cards. Sensitive cards, the reason they are there included, are blurred until tapped (TalkBack reads only
  "Sensitive card, tap to show"), and blurred again when the page is left, by a swipe, Home or the screen going off. Each
  card shows why it is there. Dismiss hides a card for 30 days, snooze until a chosen time, on this phone only.
- An action that may send, pay, book or delete asks first in Valence, and Engram asks again before it happens.
- Test builds can show made-up sample cards (a setting), so the page can be tried before Engram has its provider.

## D11. Search and hand-offs

The drawer's search ranks apps with the core `AppSearch` (prefix, word starts, initials, in-order letters, one typo), shows
the matched letters in bold, and also matches the words of an app's package name. Hidden apps stay out of search. From three
characters on it also offers pages of the phone's own Settings (a fixed list of public Settings actions with the words
people type for them: "brightness" finds Display); opening one is a plain intent, and a page the phone lacks opens the main
Settings screen. App shortcuts were added later (D17), Engram's `memory.search` in D21. Contacts come later, behind their own switch, since
they need a permission.

Under the results, two hand-offs, only on a tap: "Ask Atom about …" opens Atom with the words in its composer, not sent
(Atom's existing share target, `ACTION_SEND` text/plain), and "Search the web for …" hands them to the phone's web search
(`ACTION_WEB_SEARCH`, offered only when something on the phone takes it). Go on the keyboard opens the best app, else the
best settings page; when nothing matches it does nothing, since the words leave the phone only on a tap that says where they
go (owner's decision: privacy first). Atom is looked for as `io.github.namanwtf.atom`; debug builds also look for its debug
build, `io.github.namanwtf.atom.debug`, which release and qa builds can neither see nor start.
A long press on the home screen's search pill opens Atom as the assistant (`ACTION_ASSIST` to Atom's package). Atom is
found by its package name and, since 0.3.0, its signing certificate too (D35).

## D12. Icon packs, and backups made by hand

**Icon packs.** Packs are found by the intents Nova, ADW and Apex packs answer (`org.adw.launcher.THEMES`,
`com.novalauncher.THEME`, `com.anddoes.launcher.THEME`, already in the manifest's `<queries>`), so no QUERY_ALL_PACKAGES.
A pack is read through its own resources (`createPackageContext`): the compiled `res/xml/appfilter.xml`, else the plain
`assets/appfilter.xml`, both into the core `AppFilter`. The choice per app is pure core logic (`PackIcons.resolve`): the
day's calendar icon, then the app's entry, skipping any drawable the pack does not actually have; then the pack's
iconback/iconmask/iconupon/scale rules (the same background for an app every time); then the app's normal icon, themed or
plain. A pack's own image is drawn edge to edge, since the pack chose its shape; an adaptive one is cut to the chosen shape.
The pack is read once, off the main thread, when the first icon needs it, and the results go into the same memory cache as
every icon; choosing another pack empties it. A pack that is uninstalled or cannot be read sets the choice back to None
without a message; the log line says what happened but never names the pack or an app.

**Backups.** Settings → Backup writes one JSON file (`"v":1`) to a place the person picks with the Storage Access
Framework (`ACTION_CREATE_DOCUMENT`, named like `valence-backup-2026-12-12.json`) and reads one back with
`ACTION_OPEN_DOCUMENT`: no storage permission. It holds the home document exactly as saved (`encodeHomeDoc`) and the
settings that describe the home screen: icon shape, size, themed icons, labels, icon pack, hidden apps, gestures, the Now
page and the search bar's place. Test-build switches and the first-run report flag stay out. Restoring reads at most 1 MB,
repairs the layout with `loadHomeDoc`, ignores fields it does not know, refuses a file of a newer version rather than half
read it, and asks before it replaces anything; a file it cannot use changes nothing and says so. A setting the file lacks
keeps its current value. Apps the phone does not have keep their place in the layout: the home screen skips an item whose
app is missing (as it already did) and shows it once the app is installed. An icon pack the phone does not have becomes
None. The restored layout and settings go through `HomeRepository` and `Prefs`, so an open home screen changes at once.
There is still no automatic or cloud backup: `allowBackup` stays false, and the file goes only where the person puts it.

## D13. Moving icons (edit mode)

There is no separate edit mode to enter. A long press on an icon opens its menu, as before; moving the finger from there
closes the menu and picks the icon up, on the home screen, in the dock and in the drawer. A move before the long press still
belongs to the page swipe, the drawer's list or the swipe that opens the drawer, so nothing is picked up by accident.

- Once picked up, the home screen's root follows the finger, before any child sees it. The drag goes on when the page it
  came from scrolls away, or when the drawer closes under an app carried out of it.
- Let go on an empty cell, the icon moves there. On an app it makes a folder; on a folder it joins it. Anything else trades
  places, or the drop changes nothing when there is no room. In the dock it is the same, slot by slot.
- An item from the home screen can be let go on "Remove" along the top: it leaves the home screen, and the app stays
  installed. An app from the drawer is added where it lands.
- Resting against a side edge for 0.65 s turns the page. While an icon is carried there is one empty page past the last;
  dropped there, the icon starts a new page.
- What a drop does is pure code (`home/Drops.kt`) with unit tests. The emulator test carries a dock icon to Remove and an
  app out of the drawer.

- A touch the system cancels (a call, the screen turning off, palm rejection, a fold) never opens an app and never drops:
  the icon goes back where it was. The home screen stopping ends a drag the same way.
- Tiles take focus from a keyboard or a D-pad: Enter opens, the menu key opens the menu. TalkBack has the same open and
  menu actions, and a long-press action on each page opens the home screen's menu (Widgets, Wallpaper, Home settings).

An app in an open folder can be dragged out (D25); "Take out of folder" in its menu does the same without dragging. A
"Move" action for other items, for people who cannot drag, comes later.

Turning on "Same layout on both screens" makes one screen follow the other. When the two differ, Valence first says how
many items each choice would take off the other screen, and the user picks which layout to keep (or cancels).

## D14. Widgets

Valence hosts widgets itself, through one widget host that listens for updates only while the home screen is started: a
widget's app is not woken for a screen nobody sees. Widgets go on pages only, never in the dock.

- Adding one: a long press on an empty cell opens the home screen's menu, and "Widgets" lists what the apps offer, grouped
  by app, with a preview and the size in cells on this screen. The widget goes where the menu was opened if it fits there,
  else on the first free place. The first time, Android asks the user to let Valence add widgets (its own dialog); a widget
  with a setup screen shows it next. A widget whose setup was cancelled is not added and its id is given back.
- A long press on a widget opens its menu: Resize, its own settings (for widgets that offer them again) and Remove. Moving
  the finger after the long press carries it like an icon; it lands where its top left cell is shown.
- Resizing uses handles on the right edge, the bottom edge and the corner, snapped to whole cells within the widget's own
  smallest and largest sizes. The size is kept for each screen class: folded and unfolded each keep their own, and a fold
  never resizes a widget on the other screen. The widget is told the size it is drawn at.
- A widget is drawn 4 dp in from the edges of its cells and told that inner size, the size it is really drawn at. The
  smallest size it may be resized to follows the platform: a minimum resize size larger than the widget's minimum size is
  ignored. The list leaves out widgets their app hides from widget lists, and groups widgets by app and profile, so two
  apps with the same name stay apart.
- What the widget's provider says about it is read again when the installed providers change and each time the home screen
  starts, so a widget whose app was updated or came back shows its content again. Its view is not kept between
  compositions: the host updates the latest view made for each widget.
- Ids no widget uses any more (removed, uninstalled, a setup left half way) are freed. A widget restored from a backup made
  on another phone cannot be bound again there: it shows that, and can be removed. An item this version cannot read (a
  widget from a newer version) keeps its id: every `appWidgetId` number inside it counts as used.
- Android can stop Valence's process while the widget's setup screen or the system's dialog is open. Unused ids are
  therefore freed only when the home screen is resumed, after the results of those screens have come back, and what is in
  use is read on the main thread, where widgets are placed. A result that comes back to a home screen that no longer
  knows of the widget names it (or, when it names none, the one bound but unused id is it): a widget bound here carries on
  and goes to the first free place from the current page; a refused one is freed. The system's dialog uses a fixed request
  code for the same reason: the home activity keeps no saved state, so a generated one would be forgotten.
- A rare device without app widgets gets a home screen without them: "Widgets" is not offered, nothing crashes.

Widget previews are read only while the list is open and drawn at most 320 px wide.

## D15. App pairs

An app pair is a folder of exactly two apps: its menu has "Open side by side", which opens the first app and then the
second next to it in split screen. No new kind of item, so a pair moves, is backed up and follows the fold like any
folder. Where the phone does not split the screen for a launcher, the second app opens over the first; that is the honest
fallback, as Android gives other launchers no way to ask for split screen directly. Work apps cannot be paired yet: they
are started through the system's launcher service, which has no way to ask for the side.

Only a folder that itself holds two apps is a pair: a folder of three where one app is gone is not. The second app is
opened without `FLAG_ACTIVITY_MULTIPLE_TASK`, so an app already open is brought beside the first instead of piling up
another task. It is not opened at all when the first did not start, or when the home screen came back to the front in the
moment between the two (the home button, or the first app closing at once).

## D16. Notification dots
Dots are off until the user turns them on in Valence's settings; Android then asks the user to allow notification
access. The listener is disabled in the manifest, so with dots off Android never starts it, and turning them off disables
it again. It keeps only which app and which profile have a notification, in memory: never a title or text, nothing
written to disk, nothing logged. It skips ongoing notifications, foreground services, group summaries and any the app
or the user says should not show a dot. There is no count, only a dot, and no work happens between notifications: a
quiet default in line with the attention budget. A folder shows a dot when any app in it has one.

Whether a notification may show a dot is read again each time Android re-ranks notifications, so a dot the user turns off
for an app in Android goes at once. The dots are cleared when the listener stops, and from the moment dots are turned off
in Valence nothing the listener still hears is shown. Turning dots off does not take back Android's notification access
(only Android can): the setting says so plainly, and links to Android's page to remove it. TalkBack reads "new
notifications" after the name of an app or folder with a dot. Only the icons whose dot came or went are drawn again.
On Android 13 and newer, an app installed from a file (a browser download, a file manager) cannot get notification access
until the person allows restricted settings in its App info, and that stays so after an update from elsewhere (Obtainium).
No public API says whether it holds now, so on those versions the steps are always shown under the switch, as an "if".

## D17. App shortcuts
An app's long-press menu, on the home screen, in the drawer and in folders, lists up to four of its shortcuts (the app's
own first, then its dynamic ones, by the app's rank), read from Android when the menu opens and never before. Each opens
with a tap; its plus puts it on the home screen. A pinned shortcut shows its own icon with its app's icon small at the
corner, so two apps' "New message" are told apart. When its app disables or removes it, it stays where it is, faded, and
says why when tapped, until the person removes it: nothing on the home screen moves by itself.

The pins Valence holds with Android always match the layout: each change of an app's shortcuts on the home screen sets
that app's pins to exactly what the layout has (an empty set when the last one goes), one change after the other. Another
app's "Add to home screen" request opens a small dialog with the shortcut's icon, name and app; it is added only on Add.
Android deletes a shortcut no launcher pins if the app made it only to be pinned (a browser's site shortcut), so pins
follow strict rules (core `PinBook`): only an edit removes a pin, and only the pins that edit took off the home screen;
everything else only adds. A new process checks once that Android holds every pin its layout has (so a file that could
not be read unpins nothing), a change Android refused (a paused work profile, Valence not the home app yet) is tried again
when the home screen starts, once that profile runs, and an app named in an item this version cannot read never loses a
pin. What is still to tell lives in memory only: a refused removal followed by a restart leaves that pin held, the safe
way round. A change recorded while Android is being told is kept for the next try. When nothing is left to tell Android,
a start does no shortcut work at all. An add-to-home request is accepted, and then added unless that screen shows it
already, while no pins are being set (so a sync cannot undo the new pin); once Add is tapped the add finishes even if the
dialog goes or is made again on a fold or a turn. Pinned shortcuts are read again when the home screen starts (if it has
any), as they can change while it is in the background; one that read as gone is still tried when tapped.
Search also finds shortcuts (three letters or more, four at most, under the apps): the shortcuts of the apps the
drawer shows are read once when a search starts and let go when it ends; a hidden app's shortcuts stay hidden.
Only the home app may read shortcuts: on a phone where Valence is not the home app, menus simply have none.

## D18. 0.1.0 is released before contacts search and the Valence dock

The signing key and both certificate fingerprints are in place, and main passes CI and the emulator tests. 0.1.0 is
released now, so it can be tried on a real foldable. These come in a later version, each behind its own switch:
- contacts in search (asks for READ_CONTACTS only when turned on);
- Engram's `memory.search` in search (needs Engram's Link service; added in D21);
- the optional Valence dock (overlay or accessibility, off by default);
- dragging an app out of a folder (added in D25), and a "Move" action for people who cannot drag;
- widget requests from other apps (added in D23);
- renaming folders, and choosing the grid and dock sizes;
- a note in the compatibility check about Android's restricted settings for apps installed from a file (the notification
  dots setting already explains it).
Until Engram ships its Link service, a release's Now page shows its one quiet sentence. Versions after 0.1.0 are named
`x.y.z-dev` while in development; the release workflow publishes only versions without `-dev`, and never one whose tag
already exists. Each release also raises `valenceVersionCode`, or Android and Obtainium will not update.

## D19. The Now page becomes Engram's Discover (owner's request)

The owner asked for a page like Google Discover, filled by Engram. It keeps the brief's attention rules:
- The cards that need you stay at most five, first, as in D10.
- Below them, Engram's memories (`memory.search` with an empty query: its newest items, the same reads Engram already
  grants Valence) in sections: Coming up (due in the next 14 days), Today, Yesterday, This week, Earlier. Sensitive items
  are left out (Valence is not granted them, and a feed shows nothing that would need blurring).
- The feed has an end: pages of 20 are read only when the end of what is shown comes into view, up to 200 items, then
  "You're all caught up". More pages and pictures are read only while the page is on screen (it can be composed beside
  the home page, so reads wait until it is shown); pulling down, or TalkBack's Refresh action, reads it again.
- One request goes to Engram at a time: a refresh gives up on a page still being read and waits for it, since Engram
  answers one search or card list per app at once; a `busy` answer is asked again twice, half a second apart. A page that
  fails leaves what is shown and offers "Try again"; a cursor Engram forgot (it restarted) starts the feed again.
- Pictures come over Cosmos Link `open(uri)`, at most two at a time (Engram serves four), 8 MB at most each, read wholly
  into memory and decoded scaled down to fill their box, at most twice its pixels. A read given up on (scrolled away, or
  too slow) closes its pipe at once, so it does not hold one of Engram's file slots. Engram sends them decrypted, so they
  are never written to disk. When the screen goes off the cache is emptied (the cards drawn on screen keep theirs until the
  page is next drawn, when they are read again), and so is everything when Engram is locked, not allowed or gone. A
  refresh, and the next page, wait for any request still running in Engram, including one given up on when the screen
  went off.
- A tap opens Engram (it has no link to one memory yet). "Hide from Now" hides a memory on this phone for 30 days, like
  dismissing a card; it stays in Engram.
- Unfolded, the cards are on one side of the hinge and the feed on the other.

## D20. At a Glance

The date line at the top of the home screen (it stays there on the Now page, above its greeting) also says what is coming, like Pixel's:
the next alarm if it rings within 12 hours (`AlarmManager.getNextAlarmClock`, no permission; a tap opens the clock app's
own screen for it, which needs no permission, unlike the "show alarms" action), the battery level while plugged in (the
sticky battery broadcast, no permission) and, only when "Next calendar event" is turned on, a short event under way or
else the next one starting within 12 hours (`CalendarContract.Instances`, visible calendars, not all-day, not declined;
an event longer than four hours in all, a work block or a trip, is not shown while under way, so it cannot hide a
meeting; it is shown before it starts). Calendar access
(READ_CALENDAR) is asked for only when that setting is turned on; refused, the setting stays off and says how to allow it.
Everything is read only while the home screen is started: broadcasts and the calendar observer are registered on start and
removed on stop, and the time tick that moves "in 20 min" on is one of them. Nothing is listened for in the background, and
no weather is shown (it would need the network). Each part opens its app: calendar, the event (that occurrence), the
alarm, battery settings. The calendar setting is not carried in backups: it needs a permission given on the phone.

## D21. The drawer: suggested apps, a letter rail, and memories in search

Lawnchair and Pixel open the drawer on a row of suggested apps and let a long list be crossed with a letter rail. Valence
does both its own way:
- Suggested apps come only from Valence's own count of what you open from it: one score per app, plus one per launch,
  halving every five days, kept in Valence's private storage. No usage-access permission, no times of day, no history, and
  it never leaves the phone. An app needs a score of 1.5 (opened about twice lately) to be suggested, so a new phone shows
  no row rather than a random one. The row is worked out when the drawer opens and does not change under a finger.
  "Suggested apps" in Settings turns it off, and turning it off forgets the count.
- The letter rail shows for a list longer than eight rows. Letters are the first letter of each label without accents,
  "#" for digits and signs, in the list's own order (so scripts other than Latin get their own letters). Touch or slide
  along it to jump, with a tick and the letter shown large. TalkBack users scroll the list itself; the rail is not read out.
- A drawer search of three letters or more also asks Engram (`memory.search`), once typing pauses for 350 ms, for at most
  three memories, shown under "From Engram". The words go only to Engram, on the phone, and only while the home screen is
  started; sensitive memories and ones hidden from Now are left out. Engram must allow Valence its memories, as for the
  Now page. "Search your memories" in Settings turns it off; it is on by default, since the words go nowhere
  unless Engram is installed. If Engram refuses (Valence not allowed yet), search stops asking until the home screen
  next starts.
- Both settings are carried in backups; the count itself is not.

## D22. Folder names, grid sizes, sums and people in search

- An open folder's name can be tapped and edited in place (up to 40 characters); Done or leaving the field keeps it, and an
  empty name shows as "Folder".
- Settings, Layout: the grid of each screen (folded and unfolded) can be 3 to 7 columns by 3 to 9 rows, with 0 to 7
  places in the dock. Shrinking never removes anything: what no longer fits moves to the next free place, on a new page if
  need be (`HomeEdits.resizeGrid`). Grid sizes are part of the home layout, so backups carry them.
- A sum typed into drawer search ("12*7", "1,200 / 3", "15% of 80", "(4+5)^2") is worked out on the phone and shown first;
  a tap copies the result. Only plain arithmetic, with whole powers, and only when the words are clearly a sum (an
  operator between two numbers), so an app's name never shows one. A comma counts only as a thousands separator ("1,200");
  any other comma ("1,5", a decimal comma) gives no result rather than a wrong one, and a phone number or a date
  ("555-1234", "2024-12-12") is not taken for a sum. "-2^2" is -4, as on a calculator.
- "Contacts in search" (off until turned on) also finds up to four people whose name matches, from the phone's contacts
  (READ_CONTACTS, asked for only when the setting is turned on; refused, it stays off and says how to allow it). A tap
  opens the person in the contacts app. People are listed after the other results, with Engram's memories, since they
  arrive a moment after typing stops and must not push the rows above them away. Nothing is kept or logged, and the setting is not carried in backups, since it
  needs a permission given on the phone.

## D23. Widgets other apps ask to add

An app can ask the launcher to add one of its widgets (`requestPinAppWidget`, the "Add widget" button many apps have).
Valence answers with a small dialog showing the widget's preview, its name and its app; nothing is added until the person
taps Add. Then:
- If Valence may already add widgets, the widget is bound at once; otherwise Android's own dialog asks first, and a "no"
  frees the id again. This is why the dialog is its own activity and not a no-history one: Android's dialog covers it and
  answers to it, also after a fold or a turn.
- The request is accepted only once the widget is bound, then the widget goes to the first place with room on the screen in
  use (folded or unfolded), at the size it asks for, measured in the cells the home screen last laid out. The other screen
  gets it as any new widget does.
- Like Launcher3, Valence does not open the widget's setup screen for a pinned widget: the app that asked has already set it
  up. The widget's own settings stay one long press away.
- A widget Android does not let Valence keep (the request was withdrawn) is freed. While Android's dialog is open the
  dialog here cannot be left, and an id whose request cannot be read again (Valence was stopped under the dialog) is
  freed, so no unused id is left bound. As in Launcher3, the app is told its widget was added once Android has it; if
  placing it then fails, the widget is freed.
- The screen it goes to is worked out from the whole display, not the dialog's window, so a request over an app in split
  screen on the inner screen adds to the inner layout (shortcut requests too).

## D24. Double-tap to lock

Android lets an app other than the system lock the screen in two ways: as a device administrator (`lockNow`, which then
asks for the PIN instead of a fingerprint or face on the next unlock, and makes the app hard to uninstall), or as an
accessibility service (`GLOBAL_ACTION_LOCK_SCREEN`). Valence uses the second, kept as small as such a service can be:
- It is off, its component disabled, until "Double-tap to lock" is turned on in Valence's settings; Android then asks the
  person to allow it once in its accessibility settings, where it is listed as "Valence: double-tap to lock". Turning it
  off in Valence disables the component again, so Android stops it.
- It asks for no events, cannot read windows or text, takes no gestures and no keys (`res/xml/lock_service.xml`). Its only
  action is locking the screen, when the person double-taps empty space on a home screen page.
- TalkBack's own double tap opens things, so with TalkBack the page offers a "Lock screen" action instead.
- On Android 13 and later a sideloaded app's accessibility setting can be "restricted"; Settings says how to allow it.
- What it costs: while any accessibility service runs, Android keeps its app's process bound, and apps do their
  accessibility work (Android drops the events, since Valence's asks for none). Some banking apps refuse to run while a
  service that is not an accessibility tool is on. Android's own prompt lists everything a service could do, and Android
  13 and later remind the person now and then that it is on; Settings says both. That is why it is off by default.
- Turning it off in Valence disables the service, so Android stops it and no longer lists it; Android keeps the "allowed"
  answer, so turning it on again in Valence needs nothing more in Android.

## D25. Dragging an app out of a folder

Long-press an app in an open folder and move the finger: the folder closes and the app follows the finger over the home
screen, as an app from the drawer does. Let go on a cell or a dock slot and it lands there (on an app it makes a folder,
on a folder it joins it; back on its own folder nothing changes, its name and order included); on Remove it only leaves
the folder; let go over nothing (the status bar, the drawer's edge) it stays in the folder; where it cannot go (no room)
it goes to the first free place, so it is never lost. A folder left with one app becomes that app, in the folder's place.
The rules are in `Drops` (FromFolder) and unit tested; a drop from a folder that is no longer on the screen changes
nothing.

## D26. Lock the home screen, and the wallpaper moving with the pages

- "Lock home screen" (Settings, Layout; off by default): nothing on the home screens is picked up, removed, resized or
  added while it is on. Apps, folders, shortcuts and widgets still open, their menus keep App info, shortcuts and
  Uninstall, and folders can still be renamed; the drawer offers no Add to home and nothing is carried out of it; the home
  screen's menu offers no Widgets. A request from another app to add a shortcut or a widget is still shown, since the
  person answers it. Carried in backups.
- The view model refuses the person's own changes as well (add, pin a shortcut, remove, drop, resize, open the widget
  list), and the lock going on closes a resize frame or widget list left open, so nothing left on screen gets round it.
- What the lock does not cover, on purpose: Settings can still change the grids, the linked layout and restore a backup.
  Those are deliberate choices made in Settings, not slips of a finger on the home screen.
- "Wallpaper scrolls with pages" (Settings, Layout; on by default): as the home pages are swiped, Valence tells Android
  where the page is (`WallpaperManager.setWallpaperOffsets`), from the first home page at the left to the last at the
  right; the Now page keeps it at the left. Android moves the wallpaper; Valence draws nothing and nothing runs while the
  pages are still. Off, it stays centred. Carried in backups. The empty page shown while an icon is carried is not
  counted, so picking an icon up does not move the wallpaper, and in right-to-left languages the direction is mirrored.

## D27. Renaming apps

Long-press an app (home screen, folder or drawer) and choose Rename. The name is the person's, kept in settings and in
backups, and keyed by the app and its profile, so a work app and its personal twin can have different names.

- One name everywhere: the catalog puts the names on its list, so the home screen, folders, the drawer (sorted by the
  new name) and the suggested row all agree. Nothing else stores a copy.
- Search still finds an app by Android's name, as a keyword (three letters or more, no initials or typos): someone who
  renames "Chrome" to "Web" can still type "chrome", and Chrome's shortcuts are found by either name.
- The one place Android's name stays: the widget list, which names the apps that offer widgets as Android does.
- An empty name, Reset, or typing Android's own name back removes the entry, so the list holds only real renames.
- Names are at most 40 characters, the same as folder names, without control characters (a pasted line break is left
  out). Backups always carry the names, an empty list too, so restoring a backup made without renames clears the
  phone's; a backup from before this version keeps them. A restored backup drops entries that are blank, too long a key
  or hold the separator character; it never fails because of them.
- The dialog closes when Home is pressed and when the app is uninstalled while it is open.
- Not offered while the home screen is locked (D26): a locked phone handed to someone stays as it was.
- An uninstalled app's name stays in settings (a few bytes) and comes back if the app is reinstalled.

## D28. New apps on the home screen

"Add new apps to home screen" (Settings, Layout; on by default, as on Pixel and Lawnchair): an app installed from now on
gets an icon on each screen, folded and unfolded (once, when the layouts are linked).

- Where: the first free cell after the first view (the first page folded, the first two side by side unfolded), or in
  it when there is nothing after it, and a new page when all are full. The first view is the one the person arranged to
  see first, so new apps leave it alone when there is room elsewhere. Each screen gets
  its own item, as separate layouts never share one.
- How a new app is found: Valence keeps the set of apps (package and profile) it has seen, on this phone only. Each time
  the app list is read (when the home screen comes back, and on Android's package callbacks while it is on screen), a
  package not in the set is new; one icon per package, for its first launcher activity. The first read after Valence is
  installed, or updated to this version, only fills the set. Nothing runs in the background, and nothing is asked of
  Android per app (an install-time lookup would need package visibility Valence does not have).
- Apps missing for a while (a paused work profile, an unmounted card) stay in the set, so they are not new when they come
  back. An app uninstalled while the home screen is on screen leaves the set, so installing it again adds it again; one
  uninstalled while Valence was away stays in it, and gets no new icon when reinstalled (it is in the drawer).
- Not added: hidden apps, apps already shown on that screen (also inside a folder or the dock), anything while the home
  screen is locked (D26), an app uninstalled while its icon was being placed (the uninstall waits for the read and takes the icon off), and anything once more than 8 new apps
  were found within half an hour. That is a phone being restored or a work profile being set up; the count goes on while
  it runs, so a long restore places at most its first few, and an install after a quiet half hour is placed again.
- Work apps count like any other, so installing one work app adds its icon.

## D29. What a swipe down does

The home screen's swipe down was on (the notification shade) or off. It is now a choice: notifications (the default, as
before), quick settings, search (the drawer opens with the keyboard up, as on Lawnchair and Nova), or nothing.

- Quick settings uses the same status bar call as notifications (`expandSettingsPanel`, allowed by the normal
  EXPAND_STATUS_BAR permission Valence already has). A phone that refuses it does nothing and logs one line.
- Settings from before keep their meaning: off reads as nothing. Backups carry the choice and still write the old switch
  (on for notifications and quick settings, both of which pull the shade down), so an older Valence restoring a newer backup keeps the closest meaning; a choice this
  version does not know falls back to the old switch.
- Swipe up stays the drawer and double-tap stays the lock (D24): those are what people expect, and one choice is enough
  to keep the settings short.

## D30. Filtering the Discover feed, and sharing a memory

- Chips above the memories ("All", then each kind the feed holds, in a fixed order so they do not move as pages arrive;
  the chosen one has a tick) show one kind at a time. They
  appear once the feed holds two kinds or more. The filter is applied to what was read already; when the end of the
  filtered list comes into view the next page is asked for as before, so a rare kind still fills in, and the feed's
  limit (`FeedRules.MAX_ITEMS`) still ends it, as does a cap of 30 pages for a provider that keeps sending empty ones.
  The choice is kept across a fold and cleared as soon as no memory of that kind is left (after a hide or a refresh), so
  it never comes back by itself.
- "Share" in a memory's menu hands its title and whole text (at most 2,000 characters, so more than the card's three
  lines) to Android's share sheet; the person
  picks the app. Pictures are not shared: they are Engram's files, read through Cosmos Link for showing only. Sensitive
  memories have no Share (the feed shows none, but a provider could mark one later). Valence still sends nothing itself.
- Not done, on purpose: a separate search box on the Now page. The search pill under the pages is on screen there
  already, and it searches memories too (D21).

## D31. Choosing one app's icon

Long-press an app (home screen, folder or drawer) and choose Change icon: a sheet lists the installed icon packs and
the chosen pack's icons, the ones that look like the app first (its name and package words in the icon's name), with a
search over the rest. Tapping one uses it for that app everywhere; "Use app's own" goes back.

- What is kept: app key to `pack/drawable`, in settings and in backups. Both parts are checked as they are read back
  (package and resource-name characters only), so a hand-edited backup cannot point at anything else.
- A choice wins over the home screen's icon pack and over themed icons for that app. It is drawn like a pack icon, in
  the chosen shape. A pack that is uninstalled, or a drawable it no longer has, falls back to the normal icon quietly; the
  choice stays and comes back if the pack does.
- Which icons a pack offers: its `drawable.xml` list, where packs keep alternatives, else every icon its appfilter names
  (at most 20,000, only names a choice can be stored by). They are ranked off the main thread. Icons are drawn as they
  come into view, two at a time off the main thread, and the last few screens of them are kept in a small cache of their
  own (6 MB) so the home screen's icons are not pushed out. Names the pack lists but does not have are left out.
- A pack only looked at in the picker is not kept in memory; a pack icons were chosen from is, like the home screen's
  pack. Installing, updating or uninstalling such a pack draws those icons again (or the apps' own icons): at once while
  the home screen is shown, else when it comes back (the pack's install time is compared, as apps' builds are, D9).
- Packs are found as before (D9), through the intents in the manifest's `<queries>`: no new permission.
- Not offered while the home screen is locked (D26).

## D32. Pausing work apps

With a work profile, the drawer's Work tab has a "Pause work apps" button, as on Pixel phones. While the apps are
paused, the tab starts with a line saying so and a "Turn on work apps" button (above the list, so it is always in view),
and work apps' icons and shortcuts are drawn grey wherever they are. Opening a paused app is left to Android, which asks
whether to turn work apps on.

- It is Android's quiet mode (`UserManager.requestQuietModeEnabled`), called off the main thread. Android allows it for
  the default home app while it is in front, without a permission. If it refuses (Valence is not the home app), a short
  message says so; if Android has no work profile it can pause (only app twins), it says that instead. Turning the apps on may first ask for the work profile's lock.
- Android announces each change (`ACTION_MANAGED_PROFILE_AVAILABLE` and the like) to a receiver registered while Valence
  runs. Nothing is polled, and nothing wakes Valence for it.
- Only work profiles are paused, and only their apps are greyed. From Android 15 a profile's type is known
  (`LauncherUserInfo.userType`) and clone profiles are left alone (a private space is not shown to Valence at all).
  Before 15 every other profile is taken for a work profile; one Android cannot pause (an OEM's app twins) is skipped.

## D33. Dark text on light wallpapers

Text and small icons drawn straight on the wallpaper are light with a soft dark shadow. On a wallpaper that Android says
suits dark text (`WallpaperColors.HINT_SUPPORTS_DARK_TEXT`), they turn dark with a faint light shadow. The status bar and
navigation bar icons follow, as on Pixel phones. This covers app labels, At a Glance, the Now page's headings, the page
dots and the drop highlight.

- Android works out the hint from the wallpaper and tells listeners when it changes. Valence reads no pixels of the
  wallpaper, needs no permission, and polls nothing; the listener is held only while the home screen is composed.
- Once the drawer all but covers the wallpaper (90% open, as Launcher3's scrim switches), the bar icons follow the light
  or dark theme instead; an app carried out of the drawer is over the wallpaper again. Until the hint is first read, the
  bars are left as Android set them, so they do not flip twice on a cold start.
- Three-button navigation gets no contrast scrim: its icons follow the wallpaper as the status bar's do.

## D34. Moving home screen items without dragging

Dragging is how icons are arranged, and TalkBack cannot drag. So each app, folder and shortcut on a home page has
TalkBack actions: Move left, right, up and down by one cell, and Move to the previous or next page (its first free cell;
past the last page a new page is made, unless the item is alone on its spread; a full page is not passed). An app,
folder or shortcut one cell over swaps places with it, as a drop does; a widget in the way stops the move. Each item also
tells TalkBack where it is (page, row, column). A move within a page keeps TalkBack's focus on the item; a move to
another page brings that page into view, and TalkBack starts again from there. Only the moves that can be made are offered, and on
a right-to-left screen left and right are as seen. None are offered while the home screen is locked (D26).

- Widgets and the dock have no such actions yet: a widget can still be moved after a long press, and the dock's apps
  through Remove and Add to home.

## D35. Atom is checked by its certificate

Words typed into search go to Atom only on a tap, but an app can take any package name when it is installed from outside a
store, so a name alone could hand them to a look-alike. Atom is therefore pinned like Engram (D10): the release
fingerprint comes from the repository variable `ATOM_CERT_SHA256` at build time (`ATOM_TRUST` in BuildConfig, the same
`TrustConfig` shape), and an app is taken for Atom only when its package is Atom's and its current signers (at least one) are
all pinned.

- Checked when Atom is looked for (off the main thread) and again on the tap, since the app may have been replaced since.
- A release or qa build without the fingerprint offers no Atom hand-off at all, and the release workflow refuses to publish
  without it, as it does without Engram's. A debug build also trusts an unpinned Atom by name: a developer's own build.

## D36. A modern look, checked in pictures

Valence had been checked only by tests and emulators, never looked at. `tools/design-shots.sh` now draws the real screens
on a staged phone (a wallpaper, twenty-one apps with adaptive icons, the sample Discover feed), folded and unfolded, light
and dark, on the JVM with Robolectric, and CI attaches the pictures to every run ("design-shots"). The test is left out of
ordinary test runs. The first pictures showed what read as an old phone, and these changed:

- **Icon shape.** "Phone's" shape used Android's mask as it is. Android's own default is a square with barely rounded
  corners, and phones whose launcher draws its own shapes (MagicOS among them) never set another, so icons came out
  square. When the mask fills over 99% of its square (Android's default, about 99.5%, or a plain square), Valence draws
  its squircle instead. Any other shape the phone sets (a circle, a squircle, a system style's rounded square at about
  98.8%) is kept. It is worked out once while Valence runs.
- **Folders** take the icons' shape, filled with a tonal surface, their previews a little closer together.
- **The drawer** is an opaque tonal surface (it was 94% opaque, so the home screen showed through as ghosts).
- **The search bar** is taller, with the search icon in the accent colour, and Atom's sparkle at its end when Atom is
  installed (a tap asks Atom; a long press anywhere still does).
- **Type.** DM Sans (SIL Open Font License, its licence in `assets/licences`), one 240 KB variable font, with its optical
  size set for headings and for reading text; the date in At a Glance is larger. Labels keep their shadow, softer at
  the edge. Material's wide letter spacing is narrowed for DM Sans, and the drawer's labels are Medium rather than
  SemiBold, so the letters a search matched still stand out in Bold.

- **Discover.** Cards are near white in light and a raised grey in dark (`surfaceBright`), so they read on any
  wallpaper; the cards for you have less padding above their label, and "Why" leads their reason in the accent colour.
  The filter chips match the cards. The greeting is larger, in the display face, and starts level with the date (on the
  phone and side by side unfolded; half open, the date sits a little further out); section titles are bolder. The list
  fades out above the page dots (and at the top, growing as it scrolls) instead of being cut off; the fade is one
  offscreen layer. Unfolded, the filter chips stand in the greeting's row, so the first cards on both sides of the hinge
  line up. The greeting's row grows with large text rather than cutting it off.

- **Open folders** are a tonal card (`surfaceContainerHigh`, a step above the folder tiles) with the folder's name as
  its heading, in the display face at the card's start, and a little more room between rows. Unfolded, the card is
  wider for its four columns.
- **Motion, first step.** An open folder grows out of its own icon and shrinks back into it when closed: the card
  starts at the icon's size and place and springs to its own (overshooting just past full size), while the home screen
  dims behind it. The icon's place is noted as it is laid out (`FolderOrigins`), never as state, and the animation is
  read only while drawing, so nothing recomposes frame by frame. While it shrinks away the home screen around it takes
  touches again, the card takes none, a name being typed is kept and the keyboard goes, and TalkBack no longer sees
  it. Another folder opened meanwhile is a sheet of its own. The name is a heading for TalkBack, and the card is a
  pane named after the folder. A carried icon is drawn over it. In a dark theme the folder, on the home screen and
  open, is a step lighter than the other surfaces, so it does not sink into a dark wallpaper and dark icons in it
  stand out. Android's animation speed setting governs it, so with animations off it simply appears.
- **Dropping an icon** no longer makes it appear in place: the icon glides from where its floating copy was let go and
  shrinks back to its size, on a spring that overshoots a little and settles in place, with a light tap (a firmer one
  when it is removed). It goes back the same way when let go over nothing. Its tile and dock slot do not clip it
  meanwhile. A landing names the item, or for an app from the drawer or out of a folder the app, leaving out icons of
  that app already on the home screen; an icon that first sees it more than 0.6 s late does not play it (it went into a
  folder, or is on a page not shown). A widget is not carried this way.

- **Predictive back.** A back swipe draws the drawer down a little, or an open folder part of the way back into its
  icon, following the finger; let go, it closes, and given up, it comes back. The status bar keeps the drawer's
  colours while it is pulled, and while it comes back up. The swipe is followed on Android 14 and newer (on 12 and 13
  back simply closes); on 14 and 15 this needs `enableOnBackInvokedCallback`, now set (Valence has no back handling
  outside these callbacks).

- **Settings** are grouped on cards over a tinted page, each card with its group's name (a heading for TalkBack) at
  its top, in place of dividers. The icon shapes are chosen by a picture of each shape, with its name under it.
- **The drawer's search field** has the home bar's height (56dp), full rounding, accent-coloured search icon and gap
  after it, so the two read as one control.

More motion (pages, the drawer's icons, widgets) comes later.

## D37. Any gesture, any action

The swipe-down choice (D29) and "double-tap to lock" (the lock service) become one idea: each home screen gesture
— double-tap on empty space, swipe up, swipe down, and the home button pressed while already on the first page — is given
an action. The actions: nothing, open the drawer, search, notifications, quick settings, the Engram page, lock the phone,
recent apps, a screenshot, the power menu, or open a chosen app. Defaults match Pixel: swipe up opens the drawer, swipe
down the notifications, the rest nothing.

- The model is in `core` (`Gesture`, `GestureAction`), so it is plain to test and the same words serve the UI, the store
  and backups. An action is stored as one string (`SEARCH`, or `APP:<key>`); unknown gestures or actions are dropped on
  read, so an older phone or a newer backup never crashes.
- Swipe up still follows the finger only when it opens the drawer; given any other action it fires once the finger lifts,
  past the same short distance as swipe down. The home button fires only when pressing it would otherwise do nothing
  (already on the first home page, nothing open), so it never fights the usual "go home".
- Lock, recent apps, screenshot and the power menu are Android global actions, which a launcher may call only through an
  accessibility service. Valence's service does only those four and reads nothing (no events, no window content). It is
  enabled only while some gesture needs it and disabled when none does; Android still asks the person to allow it once.
- Migration: the old `swipeDown` setting (and, before it, the on/off switch) becomes the swipe-down action, and the lock
  service being on becomes the double-tap's Lock action. Backups still carry the old `swipeDown` field for older versions
  to read, alongside the full `gestures` map.

## D38. Drawer order and background opacity

- The drawer can list apps A to Z (the default), most used, or newest first. "Most used" reuses the on-phone decaying
  count already kept for suggested apps (`Usage`), so no new data is collected; it ranks by that score and leaves the
  order untouched (A to Z under it) when suggestions are off and nothing is counted. "Newest" goes by the package's
  first-install time, read from `LauncherActivityInfo`, needing no extra permission.
- The order is computed once in `drawerApps` from the current count, not live on each launch, matching how Lawnchair and
  Nova settle their drawer order; opening the drawer does not reshuffle under your finger.
- The A–Z letter rail only makes sense alphabetically, so it is hidden under "most used" and "newest".
- Background opacity multiplies the drawer's surface colour's alpha (default 100% = solid, as before). Below 100% the home
  screen shows through rather than the wallpaper, because the drawer is drawn over the home screen; it is the person's
  choice, bounded to 40–100% in Settings so the drawer stays legible.
- Drawer columns and private space (Android 15) are left for later: columns needs per-posture handling to stay right on a
  foldable, and private space is permission-heavy; neither should ride in on this change.

## D39. Drawer columns

- The drawer's column count is the person's own, or **Auto** (the default), which keeps the width breakpoints (4/5/6/8 by
  screen width) so a folded and an unfolded screen each fit well — important on a foldable, where one fixed number would
  waste space on the wide screen or crowd the narrow one. A fixed count (3–8) applies to both postures, as Lawnchair does;
  that is the person's choice, while the default stays posture-aware.
- Stored as an Int on `Look`: 0 (or anything outside 3–8) means Auto. `HomeRoot` resolves it over the width-based value,
  so the resolved count still flows to the suggested-apps row count and the letter rail unchanged. Backups keep it with
  the same leniency (an out-of-range value, 0 included, reads back as Auto).

## D40. Labels: per-area on/off, size, two lines

- Labels are shown or hidden per area: `showLabels` (home), `dockLabels` (default off, as on Pixel) and `drawerLabels`
  (default on). The dock Box keeps a min-height floor and grows to fit a label line when dock labels are on, so turning
  them on never clips. Folder-popup tiles keep their labels (a focused view where names help).
- `labelSizePercent` (80–120) scales whatever text style a tile was given — home, dock or drawer — inside `Tile`, guarded
  for an unspecified font size. `twoLineLabels` sets the label's `maxLines` to 2 (default 1), so a long name wraps rather
  than being cut off.
- Label colour is not a separate setting: Valence already adapts label colour to the wallpaper (D23), which beats a fixed
  colour, so that parity row is met by the better behaviour.
- All four carry in backups with the usual leniency (size clamped to 80–120; a missing field keeps the phone's value).

## D41. Home chrome: search bar off, status bar hidden, dock background

- The home search bar can be turned off (`searchBar`, default on); the drawer keeps its own search, so search is never lost.
  Alternate search-bar styles (Lawnchair's pill variants) are left as a minor gap; one well-made bar is enough for parity.
- Hiding the status bar (`hideStatusBar`, default off) is a window change made in `HomeActivity` from the look flow via
  `WindowInsetsControllerCompat`, with `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE` so a swipe slides it back. It affects only
  Valence's own window; other apps manage their own bars. The home layout already pads by the status-bar inset, which
  becomes zero when hidden, so content fills the space with no further change.
- The dock can have a rounded background panel (`dockBackground`, default off, as on Pixel) at a chosen opacity
  (`dockOpacity`, 0–100, default 60). In the split dock each half draws its own panel. All four settings carry in backups.

## D42. Theme: colours mode and font

- `themeMode` (SYSTEM default, LIGHT, DARK, BLACK) drives `ValenceTheme`: SYSTEM follows the OS, LIGHT and DARK force a
  scheme, and BLACK is DARK with background/surface/surfaceDim/surfaceContainerLowest forced to true black for OLED
  screens (onBackground kept legible). The blacked tokens are the ones that paint the large "empty" areas: background and
  surface, plus `surfaceContainer`, which is what the app drawer, the Settings page and the dock panel use — so Black
  actually looks black on the surfaces a user sees most, not only in theory. Cards (`surfaceBright`) keep their dark tone
  so they still stand out. Dynamic (wallpaper) colour still seeds the scheme on Android 12+, so BLACK only overrides those
  surfaces, not the accent — custom accent stays a separate, later gap (parity row 79).
- `appFont` (DM_SANS default, SYSTEM) chooses the typography: `ValenceTypography` (DM Sans) or `SystemTypography`, the
  same styles remapped to `FontFamily.Default` so sizes, weights and spacing are unchanged — only the family differs.
- `ValenceTheme` now takes a `Look` and is fed the live look in every activity that themes (Home, Settings, and the two
  transient pin dialogs via a snapshot); design-shot tests keep the default `Look()`.
- Both carry in backups with the usual leniency: an unknown mode or font name keeps the phone's current value.

## D43. Notification dots: count and colour

- The dots pipeline now carries, per app, a `DotInfo(count, color)`: how many badge-able notifications the app has, and
  the accent colour the app set on one of them (ARGB, or null). `Dots.apps` is a `Map<String, DotInfo>` instead of a set;
  `LocalDots` and the lookups (`hasDot`, new `dotInfo`, `anyHasDot`) follow.
- The listener reads the notification's `color` (a display hint the app chose, not its title or text) and counts keys per
  app. The privacy posture is unchanged in substance — no title, no text, nothing persisted or logged, nothing leaves the
  phone — and the listener's and `Dots`' doc comments now say colour and count are kept too.
- Two opt-in settings, both default off so the plain tertiary dot stays the default (as on Pixel): `dotCount` shows the
  number (the dot grows into a small pill, "9+" past nine, height matched to the plain dot so rows do not shift), and
  `dotColor` paints the dot in the app's colour when it set one. The count text colour flips black/white by the fill's
  luminance. A folder's aggregate dot stays a plain dot — it stands for no single app — by passing `DotInfo(1, null)`.
- Both settings carry in backups with the usual leniency. Notification previews in the long-press menu (parity row 23)
  are a separate, later PR: showing them means reading a notification's title and text, a larger privacy step.

## D44. Folder look: columns, preview style, tint and opacity

- `folderColumns` (0 = Auto, else 3..6) overrides the open folder's column count; Auto keeps the posture default (4
  unfolded, 3 folded). The card's max width still widens past three columns.
- `folderPreview` (GRID default, STACK) chooses the folder icon's preview: the first four in a 2×2 grid (as before), or
  the first three fanned as a stack.
- `folderTint` (THEME default, PRIMARY, SECONDARY, TERTIARY) and a matching content colour come from `folderColors`:
  THEME keeps the surface tone the folder had; the others use the accent container tones with their on-container colour,
  so the title and labels stay legible on any tint. The open folder and its icon preview share the background colour.
- `folderOpacity` (MIN_FOLDER_OPACITY=50..100, default 100) sets the open folder's background alpha; floored so the
  folder stays readable. The small icon preview keeps its own 0.9.
- No colour picker: the tints reuse the scheme's existing accent roles, so this needs no colour-math dependency (the
  build is offline). A free-form accent colour is the separate, later accent-colour change (parity row 79).
- All four carry in backups with the usual leniency (count Auto / opacity clamped / unknown tint or preview keeps current).

## D45. Notification previews in the long-press menu

- `notifPreviews` (off by default) is a second, deeper opt-in on top of dots: it lets `DotsListener` read a
  notification's title and a short line of text (`EXTRA_TEXT`, falling back to `EXTRA_BIG_TEXT`), each trimmed and
  capped at `MAX_PREVIEW_LEN=120`, kept only in memory on the `Dots.notes` flow. With it off, nothing of the content is
  ever touched — the listener stores `preview = null` — so the privacy-by-default stance of dots is unchanged.
- The listener reads the choice straight from SharedPreferences on connect, because Android can start the process for
  the service alone, before any UI (and so before the `Graph` exists). The Settings toggle calls `Dots.setPreviewsOn`
  directly so a change takes effect at once while the UI is up.
- Turning previews on re-reads the notifications already showing (via a `rescanForPreviews` hook the listener registers
  while connected), so an app's current notifications preview straight away, not only ones that arrive later. Turning it
  off forgets the kept content immediately — the same hook re-reads the listener's store so the title and text are
  dropped from `byKey` too, not just from the published flow — and stops the listener keeping more. Both the
  `setPreviewsOn` path and the listener callbacks run on the process's main thread, so they do not race.
- The menu renders the previews as non-clickable rows at the very top of the existing `DropdownMenu`, above shortcuts
  and actions, with a divider when anything follows. Title in `labelLarge`, text in `bodySmall`/`onSurfaceVariant`,
  merged for TalkBack. A folder tile shows none — it stands for no single app.
- `notifPreviews` carries in backups with the usual leniency (a backup from before it keeps the current choice).
- Nothing is ever written to disk, logged, or networked (Valence has no INTERNET permission). This closes parity row 23.

## D46. Search bar style

- `searchStyle` (`SearchBarStyle.PILL` default, `RECTANGLE`, `OUTLINE`) chooses the home search bar's look, closing the
  alternate-styles half of parity row 30 (hiding was already done). PILL keeps the filled, fully-round bar; RECTANGLE is
  the same fill with 16dp corners; OUTLINE is transparent with a 1dp `outline` border and the round shape.
- Only the container's shape and fill change — the icon, hint text and Atom sparkle, the tap-to-open and long-press-Ask-
  Atom behaviour, and the search itself are untouched. The choice shows in Settings → Layout only while the search bar is
  on.
- Carries in backups with the usual leniency (an older backup, or an unknown style name, keeps the current choice).

## D47. Custom accent colour

- `accentColor` (nullable ARGB; null by default = follow the wallpaper's Material You scheme) lets the user pick an
  accent hue, closing parity row 79. Offered in Settings → Theme as swatches (`ACCENT_PRESETS`) plus a "From wallpaper"
  choice; no free-form colour picker, so no new dependency and a bounded, testable set.
- `Accent.apply(base, seed, dark)` lays the seed over the wallpaper scheme, overriding only the accent roles (primary,
  secondary and tertiary families, and inversePrimary) — surfaces, neutrals and error stay from the wallpaper, so Black
  mode's surface blackening still applies afterwards. It is a single-hue (monochromatic) accent: secondary and tertiary
  take the same ramp as primary.
- Roles are built in HSL: the hue is the seed's, the lightness is set by the role's Material tone, and each on-colour is
  plain black or white, whichever reads on the role. Fixing lightness by tone (not by the seed's own lightness) is what
  guarantees contrast for any hue — a bright yellow and a deep blue land at the same lightness for the same tone.
  `AccentTest` checks every preset and a few awkward hues (pure yellow, green, cyan, black, white) against WCAG AA in
  both themes. No Material color-utilities / HCT dependency is used (the build is offline and does not have it); the HSL
  ramp is hand-rolled and dependency-free.
- One extra step for `primary` (and so secondary/tertiary, which share it): it is also used as a foreground *tint on the
  surface* (icons, emphasis), where fixing lightness by tone is not enough, because a bright hue (amber, lime) is far
  more luminous than a dark one at the same tone. So `foreground` steps the chosen colour darker (light theme) or lighter
  (dark theme) from its tone until it meets AA against the surface. `AccentTest` asserts primary/tertiary-on-surface too.
- Stored in SharedPreferences as an Int with 0 (transparent) meaning "no accent, follow the wallpaper". In backups it is
  a nullable Int; absent (an older backup, or "from wallpaper") keeps the current choice, like every other field.

## D48 — Drawer: group by category

- A fourth drawer order, **By category** (`DrawerSort.BY_CATEGORY`), groups the app list under headings — Games, Social
  & communication, Productivity, and so on — closing parity row 60 ("Drawer folders or categories"). Chosen in Settings →
  App drawer → Order, alongside A to Z / Most used / Newest.
- The category comes from each app's own `ApplicationInfo.category` (the developer sets it in the manifest); Valence reads
  it, never guesses. An app that declares none, or a value from a newer Android than we know, falls under **Other**, which
  is always shown last so a mostly-uncategorised drawer does not open on a wall of "Other".
- The grouping is a pure function, `AppCategories.group`, in `:core` (no Android), so it is unit-tested without a device
  (`AppCategoriesTest`): sections follow a fixed order, empty categories drop out, and apps keep their incoming order — the
  view model hands them over A to Z, so each heading reads A to Z. The Android `CATEGORY_*` codes are repeated as constants
  in `:core` to keep that module Android-free; they match Android's values, so `AppInfo.category` needs no translation.
- Under this order the A–Z letter rail is off (it means nothing across categories), the same as under Most used and Newest.
  Grouping sits only in the drawer's browse list; a search still shows the usual flat, ranked results. `drawerSort` already
  round-trips in backups by enum name, so the new value needs no backup change.

## D49 — Predicted apps in the dock

- An opt-in setting, **Predicted apps in the dock** (`Look.dockPredictions`, default off), fills the dock's empty slots
  with the apps opened most often lately — Pixel's hotseat predictions, closing parity row 35.
- Reuses the drawer's existing usage score (`Usage`): a launch adds one, the score halves every five days, and only apps
  above the suggestion threshold appear — so an empty slot shows a prediction only when there is a confident candidate, and
  stays empty otherwise. Predictions leave out hidden apps (as the drawer's suggested row does) as well as apps the dock
  already pins. Both gates on the score move together: launches are recorded while *either* suggested apps or dock
  predictions is on, and the score is forgotten only once *both* are off (clearing on suggestions alone would wipe the score
  a predictions-only user depends on). Nothing new is stored, nothing is timed, and the score never leaves the phone or goes
  into a backup.
- The slot-filling is a pure function, `DockPredictions.fill(dock, predicted)`, in `:core` (unit-tested without a device):
  it returns one entry per dock slot — the slot's own item left null, each empty slot taking the next predicted key in order,
  extras dropped, remaining empties left null. The view model supplies the candidate keys (`HomeViewModel.dockPredictions`),
  excluding apps already pinned in the dock so a prediction never doubles a pinned app.
- Predictions are not placed items: they open on a tap and their long-press menu offers Add to home / App info / Hide, but
  they are not dragged or removed, and they are hidden entirely while an icon is being carried (the slot is a drop target
  then). To keep one for good, drag the app in from the drawer as before, or use Add to home. Split docks (unfolded, side by
  side) slice the predictions the same way they slice the dock, so the two halves never show the same predicted app.
- `dockPredictions` round-trips in backups like the other booleans (covered by `BackupsTest`).

## D50 — Infinite (wrap-around) page scroll

- An opt-in setting, **Infinite scroll** (`Look.infiniteScroll`, default off), wraps the home pages Lawnchair-style: swipe
  past the last page and you land on the first, and the other way. Closes parity row 33. Default off means the finite pager
  is byte-for-byte unchanged for everyone who does not turn it on.
- It is active only when `infiniteScroll` is on, the page left of home (the Now page) is off, and there are two or more home
  page groups. The Now page is a distinct left-edge surface with no sensible place in a wrap, so the two don't combine; the
  setting's note says so. With fewer than two pages there is nothing to wrap.
- How the wrap is done without a visible seam: the pager is given many copies of the pages end to end and started in the
  middle band (`InfiniteScroll.count`/`base`/`initial`); a virtual slot maps back to its real page with `realPage` (modulo).
  The middle is `LOOPS`/2 bands from either end, so swiping one page at a time never reaches an end and no re-centring jump
  is ever needed. All of this index arithmetic is a pure object in `:core` (`InfiniteScroll`), unit-tested without a device;
  `HomeScreen` only wires it to the pager, the page content, the dots, the view-model page sync, and the wallpaper offset.
- While it is on, a carried icon does **not** add a trailing "new page" (that is how you make a page with it off): keeping the
  page count fixed under a carried icon is what lets the virtual pager stay valid mid-gesture without being rebuilt. Dragging
  an icon to the screen edge still turns pages, and now wraps. To add a page, turn infinite scroll off.
- The wallpaper offset folds the virtual slot back to a real position (`WallpaperScroll(wrapPages=…)`), running edge to edge
  across the real pages and snapping back at the seam between the last page and the first.
- `infiniteScroll` round-trips in backups like the other booleans (covered by `BackupsTest`). The look-and-feel (fling,
  wallpaper seam) is best confirmed on a device; the index correctness is covered by `InfiniteScrollTest`.

## D51 — Widget stacks: the data and layout layer

- Pixel's **widget stacks** (several widgets sharing one home-screen footprint, one shown at a time; parity row 26) are
  being built in two parts. This first part is the pure `:core` layer — model, persistence and the layout engine — with no
  app UI yet; the hosting and the swipe UI follow in a second change. The parity row is left open until that lands and the
  feature is usable.
- The ordered set of widgets and which one is shown is a pure value type, `WidgetStack` (holding `StackWidget`s), with all
  its operations — add (folding a repeated app widget id into the one already there), remove, reorder (following the shown
  widget), show, next/previous (wrapping) — and a `current` that readers always resolve in range. It is unit-tested on its
  own (`WidgetStackTest`).
- A new item type, `WidgetStackItem`, joins the home document. Widgets and stacks now share a sealed `SpannedItem` interface
  (a per-screen-class `spans` map and the forward-compatible `unknownSpans`), so the grid engine, resize, fold linking,
  continuity and repair treat a stack's footprint exactly as they treat a widget's — one code path, generalised from
  `WidgetItem` to `SpannedItem`, not duplicated.
- The app-widget-id invariant now spans both types: no screen shows one app widget id twice, counting a stack's members and
  plain widgets together; `widgetIds`/`removedWidgets` and the fold/relink/repair de-duplication all gather ids across both.
  A stack of one widget is repaired into a plain widget and an empty stack is dropped, the way a folder of one becomes its
  app. A dropped stack member's host id is freed by the same path as a removed widget's.
- Persisted as `{"type":"widgetstack", …}`, round-tripping exactly, with the same forward-compatibility as a widget: sizes
  for screen classes this version does not know are kept aside and written back, and a stack written by a newer version that
  this one cannot read is kept as an unknown item (its inner app widget ids are still seen, so the host never frees them).
  Covered by `SerializationTest`, `HomeEditsTest` and the damage cases in `RepairFuzzTest`.

## D52 — Widget stacks: hosting and the swipe UI

- The second and final part of D51: the `:app` side that makes stacks usable, closing parity row 26. A `WidgetStackItem` on a
  page is drawn by a new `WidgetStackCell` — a horizontal pager over the stack's widgets, each page hosting that member through
  the same `AppWidgetHost` as a plain widget, with a small row of dots marking which one is up (on a faint scrim so it reads on
  any wallpaper).
- **Making a stack is a drop, not a new menu**: letting one home widget go on top of another stacks them in the target's place,
  exactly as an app dropped on an app makes a folder. The pure drop logic (`Drops`) gains one rule — dragged and target both
  `SpannedItem` → `stackWidgets` — and `stackWidgets` itself declines when the target is not placed on this screen (a dock slot).
  Unit-tested in `DropsTest`.
- **One gesture vocabulary with plain widgets.** The long-press-to-open-menu / move-to-pick-up gesture is factored out of
  `WidgetCell` into a shared `Modifier.pickUpWidget`, used by both the cell and the stack, so a stack is carried and dropped like
  any widget. It is watched on the pointer input's initial pass, so an ordinary tap or scroll still reaches the hosted widget and
  a quick horizontal swipe still reaches the stack's pager; only a held press is Valence's.
- The stack's menu adds **"Remove this widget"** (takes the showing widget out — its host id is freed by the repository's normal
  cleanup, via `removedWidgets`) beside **"Remove stack"**; Resize and Widget settings act on the widget that is showing.
  **Resize bounds** come from the showing widget's provider while the whole stack's footprint is what changes — a stack is resized
  as one, so `ResizeFrame` was generalised from a `WidgetItem` to an item id plus the app widget id that governs the bounds.
- A swipe that settles is remembered (`showInStack`); because both screens of a foldable share a stack (widgets are not
  un-shared when the home is unlinked), the shown widget stays in step across the fold. The offscreen members of a stack are not
  hosted until swiped to, so a stack costs no more than a single widget at rest.
- **Feel to confirm on a device.** As with infinite scroll, the swipe/long-press hand-off and the pager's fling are logic-correct
  and build-verified here but want a real foldable to tune; the owner's rooted Magic V6 is the check.

## D53 — Drawer icon motion, and respecting "remove animations"

- Closes the last cloud-buildable launcher-motion gap (parity row under Look). The drawer's app tiles now carry
  `Modifier.animateItem()`, so they glide to their new places when the list narrows as you type, when the sort or
  personal/work tab changes, instead of the grid jumping — matching Pixel and Lawnchair. The home pages already slide with
  wallpaper parallax (Pixel's own page motion) and apps already open from their icon, so those parts of the row were met;
  this fills the drawer part.
- A new `reducedMotion()` reads the system animator duration scale (0 when the person has turned animations off in Developer
  options or via the accessibility "Remove animations" switch) and the tile animation stands down when it is set. This is the
  first place Valence honours that system switch for its own added motion; other animations can adopt the same helper as they
  are revisited.
- The remaining parity gaps are not cloud-buildable: At-a-Glance weather (needs internet, a deliberate non-goal until a Cosmos
  weather source exists), private space (needs the Android 15 private-profile APIs and the system lock/unlock flow, which need
  a device — and may not be exposed on every OEM), and importing a Lawnchair or Nova backup (needs that app's on-device
  database and real sample files to parse against). The left-of-home Engram hub is deliberately last. These are tracked for
  the owner's device rather than built blind.
- The Discover (Now) page reads as its own solid surface rather than cards floating on the wallpaper, matching the Google
  Discover page and the BlackBerry Hub the owner compared it to ("Engram embed still look like widget"). The page paints an
  opaque `surface` panel, cards move to a raised `surfaceContainerHigh` tone, and the page's own text (greeting, section
  titles, quiet lines) leaves the wallpaper-forward white-with-shadow style for on-surface colours. The page fills edge to
  edge: the 12dp side gutter moved from the shared pager onto the home pages, applied off the unfolded side-by-side posture so
  that posture's grid/dock/date panes stay aligned across the fold. The deeper, real Engram integration still waits on the
  Engram app existing — this is the look, not the data.
