# MetroGram

**English** · [Italiano](#italiano)

An unofficial Telegram client for Android in the look of Windows Phone: Selawik light type, lower case pivot titles, flat accent colour, turnstile page turns, the application bar with round buttons.
It talks to Telegram through TDLib, the official library, built from source. It is free software (GPL-3.0).

> MetroGram uses the Telegram API and is not made or endorsed by Telegram.

## Status

Version 0.1.0, work in progress. Done: TDLib built from source, login (phone number, code, two-step password, QR code), the chat list, contacts, conversations (send, reply, edit, delete, forward, read marks, "is typing", search), the look (theme and accent colour).
Not done yet: photos, video, files, voice messages and stickers (shown only as a description), groups and channels in full, notifications and live tile, the app lock, secret chats, F-Droid recipe. See [`docs/telegram.md`](docs/telegram.md).
The real login has not been tried on a real account yet: the screens are tried with a fake TDLib in the tests and with a demo mode in the debug build.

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

3. **The app.**

   ```
   JAVA_HOME=/path/to/jdk21 ./gradlew testDebugUnitTest assembleDebug
   ```

   The test of the TDLib library on a device or an emulator: `./gradlew connectedDebugAndroidTest`.
   A release build is signed with the key named in `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; not in git); without that file it stays unsigned.

## Security

- The database of TDLib is encrypted with a random 32 byte key that is kept only encrypted by the Android Keystore, never in the clear on disk. If the Keystore cannot hold it, TDLib does not start.
- Everything lives in the private folder that is not backed up; backup and device transfer are switched off.
- The window is `FLAG_SECURE`: no screenshots, no preview in the recent apps.
- No clear text traffic (`usesCleartextTraffic=false`), one permission only (`INTERNET`), no analytics, no network except the servers of Telegram.
- No text of a message, name or number is written to the log; the text of the messages is not copied out of the database of TDLib.
- Links open only if they are http, https, mailto or tel, after a question that shows the real address.
- Read marks and "is typing" are the ones Telegram's rules allow: no "ghost mode".

## Licence

GNU General Public License v3.0, see [`LICENSE`](LICENSE). Third party code and fonts: [`THIRD_PARTY.md`](THIRD_PARTY.md).

---

## Italiano

Un client Telegram non ufficiale per Android nello stile di Windows Phone: carattere Selawik leggero, titoli del pivot in minuscolo, colore d'accento piatto, pagine che girano come un tornello, barra dell'applicazione coi pulsanti tondi.
Parla con Telegram tramite TDLib, la libreria ufficiale, compilata dai sorgenti. È software libero (GPL-3.0).

> MetroGram usa le API di Telegram e non è fatto né approvato da Telegram.

### Stato

Versione 0.1.0, in lavorazione. Fatto: TDLib dai sorgenti, accesso (numero, codice, password a due passaggi, codice QR), elenco chat, contatti, conversazioni (invio, risposta, modifica, elimina, inoltra, letti, «sta scrivendo», ricerca), aspetto (tema e colore d'accento).
Da fare: foto, video, file, messaggi vocali e adesivi (per ora solo descritti), gruppi e canali completi, notifiche e tile dal vivo, blocco dell'app, chat segrete, ricetta F-Droid. Vedi [`docs/telegram.md`](docs/telegram.md).
L'accesso vero non è ancora stato provato con un account reale: le schermate si provano con un finto TDLib nei test e con una modalità dimostrativa nella build debug.

### Come compilare

Servono Android SDK (piattaforma 36, NDK 27.2.12479018, CMake 3.22.1), JDK 21, `git curl perl make gperf ninja` e gli header OpenSSL del computer (solo per il generatore dei binding).

1. **api_id e api_hash.** Ogni app Telegram ha i suoi. Entra su <https://my.telegram.org>, apri «API development tools», crea un'applicazione e scrivi i due valori in `local.properties` (fuori da git):

   ```
   telegram.api_id=123456
   telegram.api_hash=0123456789abcdef0123456789abcdef
   ```

   Senza, l'app compila e parte, e la schermata dice che le chiavi mancano.

2. **TDLib.** `scripts/tdlib/build.sh` compila TDLib e OpenSSL dai sorgenti e mette le librerie in `app/src/main/jniLibs/` e il binding Java in `app/src/main/java/org/drinkless/tdlib/`. Entrambi sono generati e fuori da git. La prima volta servono decine di minuti, le successive pochi secondi. Versioni e checksum sono fissati nello script; vedi [`scripts/tdlib/README.md`](scripts/tdlib/README.md).

3. **L'app.**

   ```
   JAVA_HOME=/percorso/jdk21 ./gradlew testDebugUnitTest assembleDebug
   ```

   La prova della libreria TDLib su dispositivo o emulatore: `./gradlew connectedDebugAndroidTest`.
   La build release si firma con la chiave indicata in `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; fuori da git); senza quel file resta non firmata.

### Sicurezza

- Il database di TDLib è cifrato con una chiave casuale di 32 byte, tenuta solo cifrata dal Keystore di Android, mai in chiaro su disco. Se il Keystore non può tenerla, TDLib non parte.
- Tutto sta nella cartella privata esclusa dai backup; backup e trasferimento tra telefoni sono spenti.
- La finestra è `FLAG_SECURE`: niente schermate, niente anteprima negli ultimi usati.
- Nessun traffico in chiaro (`usesCleartextTraffic=false`), un solo permesso (`INTERNET`), nessuna analisi, nessuna rete oltre ai server di Telegram.
- Nessun testo di messaggio, nome o numero finisce nei log; il testo dei messaggi non viene copiato fuori dal database di TDLib.
- I link si aprono solo se sono http, https, mailto o tel, dopo una domanda che mostra l'indirizzo vero.
- Conferme di lettura e «sta scrivendo» seguono le regole di Telegram: niente «modalità fantasma».

### Licenza

GNU General Public License v3.0, vedi [`LICENSE`](LICENSE). Codice e font di terzi: [`THIRD_PARTY.md`](THIRD_PARTY.md).
