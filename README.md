<p align="center"><img src="docs/brand/banner.svg" alt="MetroGram" width="100%"></p>

<p align="center"><b>English</b> · <a href="#italiano">Italiano</a></p>

An unofficial Telegram client for Android that looks and moves like Windows Phone: light type, lower case pivot titles, one flat accent colour, pages that turn like a turnstile.
It talks to Telegram through TDLib, the official library, built from source. Free software, GPL-3.0.

> MetroGram uses the Telegram API and is not made or endorsed by Telegram. It is not affiliated with Microsoft; Windows Phone is a trademark of Microsoft.

<p align="center"><img src="docs/blog/02-conversation.png" width="200" alt="A conversation"> <img src="docs/blog/03-emoji-panel.png" width="200" alt="Emoji panel"> <img src="docs/blog/07-safety.png" width="200" alt="Safety and fraud"> <img src="docs/blog/08-settings.png" width="200" alt="Settings and accent colours"></p>

## What it does

| | |
|---|---|
| **chats** | Chats, groups, channels, forums, secret chats, folders, scheduled messages, several accounts |
| **media** | Voice and round video messages, gallery, photo editor, streaming video, transfer queue |
| **calls** | One-to-one voice and video (not yet tried with a real call) |
| **safety** | App lock, fraud and look-alike warnings, link cleaning, privacy screen, all on the phone |
| **look** | 21 accent colours, dark and light, backgrounds, widget, launcher tile |
| **no trackers** | No analytics, no Firebase, no Google Play services: only Telegram's servers |

Everything in detail: [features and security](docs/features.md) · [privacy](PRIVACY.md).

**Status:** version 0.2.0, work in progress. The login has not been tried on a real account by the tests, and animated stickers show as emoji.

**Ghost mode** (off by default) stops read marks. Telegram's API terms may not allow it: turn it on at your own risk.

## Build

You need the Android SDK (platform 36, NDK 27.2.12479018, CMake 3.22.1), JDK 21, `git curl perl make gperf ninja` and the OpenSSL headers of your computer (for the generator of the bindings only).

1. **api_id and api_hash.** Every Telegram app needs its own. Sign in at <https://my.telegram.org>, open "API development tools", make an application, and write the two values in `local.properties` (it is not in git):

   ```
   telegram.api_id=123456
   telegram.api_hash=0123456789abcdef0123456789abcdef
   ```

   Without them the app builds and starts, and the screen says that the keys are missing.

2. **TDLib.** `scripts/tdlib/build.sh` builds TDLib and OpenSSL from source and puts the libraries in `app/src/main/jniLibs/` and the Java binding in `app/src/main/java/org/drinkless/tdlib/`. Both are generated and not in git. The first run takes tens of minutes, the next ones seconds. Versions and checksums are pinned in the script; see [`scripts/tdlib/README.md`](scripts/tdlib/README.md).

   ```
   scripts/tdlib/build.sh
   ```

3. **The calls.** `scripts/calls/build.sh` builds tgcalls and WebRTC (needs TDLib built first: OpenSSL comes from there). Without it the app does not compile: the Java classes of WebRTC come from this step. See [`scripts/calls/README.md`](scripts/calls/README.md).

   ```
   scripts/calls/build.sh
   ```

4. **The app.**

   ```
   JAVA_HOME=/path/to/jdk21 ./gradlew testDebugUnitTest assembleDebug
   ```

   The test of the TDLib library on a device or an emulator: `./gradlew connectedDebugAndroidTest`.
   A release build is signed with the key named in `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; not in git); without that file it stays unsigned. `scripts/release.sh` does the whole release (checks, signature, `release/MetroGram-<version>.apk` plus one smaller APK per processor, each with its `.sha256`, and prints the fingerprint of the signing certificate); a `v*` tag does the same on GitHub (`.github/workflows/release.yml`). How to make the key and the four secrets: [`docs/rilascio.md`](docs/rilascio.md).

## Contributing

[How to contribute](CONTRIBUTING.md) · [report a security problem](SECURITY.md)

## Licence

GNU General Public License v3.0, see [`LICENSE`](LICENSE). Third party code and fonts: [`THIRD_PARTY.md`](THIRD_PARTY.md).

---

## Italiano

Un client Telegram non ufficiale per Android che si presenta e si muove come Windows Phone: carattere leggero, titoli del pivot in minuscolo, un colore d'accento piatto, pagine che girano come un tornello.
Parla con Telegram tramite TDLib, la libreria ufficiale, compilata dai sorgenti. Software libero, GPL-3.0.

> MetroGram usa le API di Telegram e non è fatto né approvato da Telegram. Non è affiliato a Microsoft; Windows Phone è un marchio di Microsoft.

| | |
|---|---|
| **chat** | Chat, gruppi, canali, forum, chat segrete, cartelle, messaggi programmati, più account |
| **media** | Vocali e video tondi, galleria, editor di foto, video in streaming, coda dei trasferimenti |
| **chiamate** | Voce e video 1 a 1 (non ancora provate con una chiamata vera) |
| **sicurezza** | Blocco dell'app, avvisi antifrode, pulizia dei link, schermo di riservatezza, tutto sul telefono |
| **aspetto** | 21 colori d'accento, scuro e chiaro, sfondi, widget, tile del launcher |
| **niente tracker** | Nessuna analisi, niente Firebase né Google Play services: solo i server di Telegram |

Tutto nel dettaglio: [funzioni e sicurezza](docs/features.md#italiano) · [privacy](PRIVACY.md#italiano).

**Stato:** versione 0.2.0, in lavorazione. I test non hanno provato l'accesso con un account vero; gli adesivi animati si vedono come emoji.

**Modalità fantasma** (spenta di default): ferma le conferme di lettura. I termini delle API di Telegram potrebbero non permetterla: la accendi a tuo rischio.

### Come compilare

Servono Android SDK (piattaforma 36, NDK 27.2.12479018, CMake 3.22.1), JDK 21, `git curl perl make gperf ninja` e gli header OpenSSL del computer (solo per il generatore dei binding).

1. **api_id e api_hash.** Ogni app Telegram ha i suoi. Entra su <https://my.telegram.org>, apri «API development tools», crea un'applicazione e scrivi i due valori in `local.properties` (fuori da git):

   ```
   telegram.api_id=123456
   telegram.api_hash=0123456789abcdef0123456789abcdef
   ```

   Senza, l'app compila e parte, e la schermata dice che le chiavi mancano.

2. **TDLib.** `scripts/tdlib/build.sh` compila TDLib e OpenSSL dai sorgenti e mette le librerie in `app/src/main/jniLibs/` e il binding Java in `app/src/main/java/org/drinkless/tdlib/`. Entrambi sono generati e fuori da git. La prima volta servono decine di minuti, le successive pochi secondi. Versioni e checksum sono fissati nello script; vedi [`scripts/tdlib/README.md`](scripts/tdlib/README.md).

3. **Le chiamate.** `scripts/calls/build.sh` compila tgcalls e WebRTC (prima serve TDLib: OpenSSL viene da lì). Senza, l'app non compila: le classi Java di WebRTC arrivano da questo passo. Vedi [`scripts/calls/README.md`](scripts/calls/README.md).

   ```
   scripts/calls/build.sh
   ```

4. **L'app.**

   ```
   JAVA_HOME=/percorso/jdk21 ./gradlew testDebugUnitTest assembleDebug
   ```

   La prova della libreria TDLib su dispositivo o emulatore: `./gradlew connectedDebugAndroidTest`.
   La build release si firma con la chiave indicata in `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; fuori da git); senza quel file resta non firmata. `scripts/release.sh` fa tutta la release (controlli, firma, `release/MetroGram-<versione>.apk` più un APK più piccolo per processore, ognuno con il suo `.sha256`, e stampa l'impronta del certificato di firma); un tag `v*` fa lo stesso su GitHub (`.github/workflows/release.yml`). Come creare la chiave e i quattro segreti: [`docs/rilascio.md`](docs/rilascio.md).

### Licenza

GNU General Public License v3.0, vedi [`LICENSE`](LICENSE). Codice e font di terzi: [`THIRD_PARTY.md`](THIRD_PARTY.md).
