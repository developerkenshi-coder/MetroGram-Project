<p align="center"><img src="docs/brand/banner.svg" alt="MetroGram" width="100%"></p>

<p align="center">
  <b>Telegram, the Windows Phone way.</b><br>
  An unofficial Telegram client for Android: light type, lower case titles, one flat accent colour, pages that turn like a turnstile.<br>
  Free software. No ads of its own, no trackers, no Google services.
</p>

<p align="center">
  <a href="https://github.com/developerkenshi-coder/MetroGram-Project/releases/latest"><img alt="version" src="https://img.shields.io/github/v/release/developerkenshi-coder/MetroGram-Project?label=version&color=1ba1e2"></a>
  <a href="https://github.com/developerkenshi-coder/MetroGram-Project/releases"><img alt="total downloads" src="https://img.shields.io/github/downloads/developerkenshi-coder/MetroGram-Project/total?label=total%20downloads&color=1ba1e2"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-1ba1e2">
  <a href="LICENSE"><img alt="GPL-3.0" src="https://img.shields.io/badge/licence-GPL--3.0-1ba1e2"></a>
</p>

<p align="center"><b>English</b> · <a href="README.it.md">Italiano</a></p>

<p align="center">
<a href="#download"><img src="docs/readme/en/download.svg" width="48%" alt="download"></a><a href="#chats"><img src="docs/readme/en/chats.svg" width="24%" alt="chats"></a><a href="#calls"><img src="docs/readme/en/calls.svg" width="24%" alt="calls"></a><br>
<a href="#safety"><img src="docs/readme/en/safety.svg" width="24%" alt="safety"></a><a href="#look"><img src="docs/readme/en/look.svg" width="24%" alt="look"></a><a href="#privacy"><img src="docs/readme/en/privacy.svg" width="48%" alt="privacy"></a><br>
<a href="#report-a-bug"><img src="docs/readme/en/bug.svg" width="48%" alt="report a bug"></a><a href="#other-projects"><img src="docs/readme/en/projects.svg" width="24%" alt="other projects"></a><a href="https://ko-fi.com/kenshi1299"><img src="docs/readme/en/support.svg" width="24%" alt="ko-fi"></a><br>
<a href="docs/features.md"><img src="docs/readme/en/features.svg" width="24%" alt="all features"></a><a href="README.it.md"><img src="docs/readme/en/language.svg" width="24%" alt="italiano"></a><a href="#build"><img src="docs/readme/en/build.svg" width="48%" alt="build from source"></a>
</p>

<p align="center"><img src="docs/blog/02-conversation.png" width="24%" alt="A conversation"> <img src="docs/blog/03-emoji-panel.png" width="24%" alt="Emoji panel"> <img src="docs/blog/07-safety.png" width="24%" alt="Safety and fraud"> <img src="docs/blog/08-settings.png" width="24%" alt="Settings and accent colours"></p>

> MetroGram uses the Telegram API and is not made or endorsed by Telegram. It is not affiliated with Microsoft; Windows Phone is a trademark of Microsoft.

## at a glance

| | |
|---|---|
| **current version** | 27.1S, the first public one: [what is new](CHANGELOG.md) |
| **works on** | Android 8.0 or newer; arm64-v8a, armeabi-v7a and x86_64 processors |
| **languages** | English, German, Spanish, French, Italian, Portuguese |
| **price** | free, with the whole source here |
| **talks to** | Telegram's servers, through TDLib, the official library, built from source |

## download

Take the file from the [latest release](https://github.com/developerkenshi-coder/MetroGram-Project/releases/latest).

| file | for |
|---|---|
| `MetroGram-<version>.apk` | every phone: take this one if in doubt |
| `MetroGram-<version>-arm64-v8a.apk` | almost every phone of the last years, smaller |
| `MetroGram-<version>-armeabi-v7a.apk` | old 32 bit phones, smaller |
| `MetroGram-<version>-x86_64.apk` | emulators and Intel tablets, smaller |

1. Download the APK on your phone.
2. Open it. When Android asks, allow your browser or file manager to install unknown apps.
3. Open MetroGram and type your own Telegram keys, `api_id` and `api_hash`. They are free: the app takes you to [my.telegram.org](https://my.telegram.org) and says what to do. No release holds the keys of the author.
4. Sign in with your phone number or with the QR code.

> [!WARNING]
> **Google Play Protect may block the installation.** Google restricts apps that do not come from its store: it blocks on its own those that ask for certain permissions, such as the access to notifications, which MetroGram uses only for an optional notification mode. It is a rule about where the app comes from and what it can ask, not a finding about its code, which is all here.
>
> If it says **App scan recommended**, tap **Scan app**, or **More details** and then **Install without scanning**: nothing to switch off.
>
> If it leaves you no way on, switch Play Protect off for the time of the installation:
> 1. Play Store > your picture > **Play Protect** > the gear.
> 2. Turn off **Scan apps with Play Protect**.
> 3. Install MetroGram, from the link above only.
> 4. **Turn it on again right after**: it protects you from the other apps.

A new version installs over the old one and keeps your account: look for it in the app, at the bottom of the settings.

<details>
<summary><b>check the download</b></summary>

Each APK has a `.sha256` file next to it, and is signed with this certificate (SHA-256):

```
2dd31d49786c875b3387f3d132494a57ff42ced6c47ec8622726f8d202d809ee
```

```sh
shasum -a 256 -c MetroGram-<version>.apk.sha256
apksigner verify --print-certs MetroGram-<version>.apk
```

</details>

## features

### chats
Chats, groups, channels, forums and topics, secret chats, folders, scheduled messages, several accounts. Bots with buttons and keyboards, mini apps, games and payments.

### media
Voice and round video messages, gallery, photo editor, animated stickers, streaming video, transfer queue.

### calls
Voice and video, one-to-one and group.

### safety
App lock, fraud and look-alike warnings, link cleaning, privacy screen, all on the phone.

### look
21 accent colours, dark and light, backgrounds, widget, and a tile for [MetroWin Launcher](https://github.com/developerkenshi-coder/MetroWinLauncher).

Everything in detail: [features and security](docs/features.md).

## privacy

No analytics, no Firebase, no Google Play services: only Telegram's servers. The database is encrypted with a key that stays in the Keystore of the phone. The whole story: [privacy](PRIVACY.md).

## report a bug

- **From the app:** Settings > Bug ticket report. Write what happened; MetroGram prepares a mail with its log and the last crash attached. You read it and send it.
- **From here:** [open an issue](https://github.com/developerkenshi-coder/MetroGram-Project/issues/new/choose) with the version, the phone, the Android version and the steps. Issues are public: no messages, numbers, codes or keys.
- **A security problem:** [how to report it](SECURITY.md), not in an issue.

## other projects

| | | |
|---|---|---|
| **FOSS** | [MetroWin Launcher](https://github.com/developerkenshi-coder/MetroWinLauncher) | the Windows Phone Start screen on Android |
| **FOSS** | [MetroWin Keyboard](https://github.com/developerkenshi-coder/MetroWin-Keyboard) | the Windows Phone keyboard on Android |
| **not FOSS** | [SpesaTracker](https://play.google.com/store/apps/details?id=com.spesatracker.app) | spending, budget and savings goals |

## support

MetroGram is free and stays free. If you like it, you can buy a treat for Maty, the author's cat, and follow the news: [ko-fi.com/kenshi1299](https://ko-fi.com/kenshi1299).

<p align="center"><a href="https://ko-fi.com/kenshi1299"><img src="docs/readme/en/kofi.svg" width="480" alt="a treat for Maty on ko-fi"></a></p>

## build

You need the Android SDK (platform 37, NDK 27.2.12479018, CMake 3.22.1), JDK 21, `git curl perl make gperf ninja` and the OpenSSL headers of your computer (for the generator of the bindings only).

<details>
<summary><b>1. api_id and api_hash</b></summary>

Every Telegram app needs its own. Sign in at <https://my.telegram.org>, open "API development tools", make an application, and write the two values in `local.properties` (it is not in git):

```
telegram.api_id=123456
telegram.api_hash=0123456789abcdef0123456789abcdef
```

Without them the app builds and starts, and asks for them on its first screen. Do not put them in an APK you give to others: they can be taken out of it.

</details>

<details>
<summary><b>2. TDLib</b></summary>

`scripts/tdlib/build.sh` builds TDLib and OpenSSL from source and puts the libraries in `app/src/main/jniLibs/` and the Java binding in `app/src/main/java/org/drinkless/tdlib/`. Both are generated and not in git. The first run takes tens of minutes, the next ones seconds. Versions and checksums are pinned in the script; see [`scripts/tdlib/README.md`](scripts/tdlib/README.md).

```
scripts/tdlib/build.sh
```

</details>

<details>
<summary><b>3. The calls</b></summary>

`scripts/calls/build.sh` builds tgcalls and WebRTC (needs TDLib built first: OpenSSL comes from there). Without it the app does not compile: the Java classes of WebRTC come from this step. See [`scripts/calls/README.md`](scripts/calls/README.md).

```
scripts/calls/build.sh
```

</details>

<details>
<summary><b>4. The app</b></summary>

```
JAVA_HOME=/path/to/jdk21 ./gradlew testDebugUnitTest assembleDebug
```

The test of the TDLib library on a device or an emulator: `./gradlew connectedDebugAndroidTest`.
A release build is signed with the key named in `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; not in git); without that file it stays unsigned. `scripts/release.sh` does the whole release (checks, signature, `release/MetroGram-<version>.apk` plus one smaller APK per processor, each with its `.sha256`, and prints the fingerprint of the signing certificate); a `v*` tag does the same on GitHub (`.github/workflows/release.yml`). How to make the key and the two secrets: [`docs/rilascio.md`](docs/rilascio.md).

</details>

## contributing

[How to contribute](CONTRIBUTING.md) · [report a security problem](SECURITY.md)

## licence

GNU General Public License v3.0, see [`LICENSE`](LICENSE). Third party code and fonts: [`THIRD_PARTY.md`](THIRD_PARTY.md). The automatic tests use a made-up Telegram, never a real account.
