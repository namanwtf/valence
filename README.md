<h1 align="center">Valence</h1>

<p align="center"><b>A fold-native home screen for Android that prepares your day instead of interrupting it.</b><br>
Two designed layouts for folded and unfolded, a Now page that is your own Discover feed from Engram, nothing sent over the network, nothing running in the background unless you turn on notification dots or double-tap to lock.</p>

<p align="center">
  <a href="https://github.com/namanwtf/valence/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/namanwtf/valence/actions/workflows/ci.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="Licence: GPL-3.0" src="https://img.shields.io/badge/licence-GPL--3.0-blue"></a>
  <img alt="Network: none" src="https://img.shields.io/badge/network-none-brightgreen">
</p>

Valence is the launcher of the Cosmos suite (Atom, Orbit, Kaon, Engram, Valence). It is being built in public, in small
pull requests; see [docs/design.md](docs/design.md) for how it works and [docs/decisions.md](docs/decisions.md) for why.

## Status

0.2.0 is the latest release. Get it from [GitHub Releases](https://github.com/namanwtf/valence/releases), or add this
repository to Obtainium for updates. It runs on Android 12 or newer, without root. See [CHANGELOG.md](CHANGELOG.md) for
what it does.

## Privacy

No INTERNET permission, no analytics, no crash reporting, no ads. Each permission is asked for only when you turn on the
feature that needs it. CI checks every build for this ([tools/privacy_check.py](tools/privacy_check.py)).

## Building

Everything is built and released by GitHub Actions. Locally: JDK 21 and the Android SDK, then `./gradlew :app:assembleDebug`.
`tools/design-shots.sh` draws the real screens on a staged phone, without a device; CI attaches them to every run.

## Licence

GPL-3.0. See [LICENSE](LICENSE). The typeface, DM Sans, is under the SIL Open Font License
([app/src/main/assets/licences/dm-sans-OFL.txt](app/src/main/assets/licences/dm-sans-OFL.txt)).
