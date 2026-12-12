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
- The layout is one JSON file in the app's private storage, written half a second after the last change and when the home
  screen stops. It is not part of Android backups (backup is off); export and import will be explicit.
- Uninstall opens the system's own confirmation (normal permission REQUEST_DELETE_PACKAGES); Valence never removes an app.
- A swipe down pulls the notification shade with the status bar service's `expandNotificationsPanel`, the method home apps
  have used since Android 4.2 (normal permission EXPAND_STATUS_BAR). If a phone blocks it, the swipe does nothing.
- The first home screen puts the phone's default dialer, messages, browser, camera, gallery and mail in the dock, found by
  intent (so the `<queries>` for those intents), and leaves the pages empty: the person chooses what goes there.
- Home pressed on the home screen closes the folder, then the drawer, then goes to the first page; pressed from another app
  it closes the drawer and folder but keeps the page.
