<p align="center"><img src="docs/brand/banner.svg" alt="MetroGram" width="100%"></p>

<p align="center">
  <b>Telegram, alla maniera di Windows Phone.</b><br>
  Un client Telegram non ufficiale per Android: carattere leggero, titoli in minuscolo, un colore d'accento piatto, pagine che girano come un tornello.<br>
  Software libero. Nessuna pubblicità propria, niente tracker, niente servizi Google.
</p>

<p align="center">
  <a href="https://github.com/developerkenshi-coder/MetroGram-Project/releases/latest"><img alt="versione" src="https://img.shields.io/github/v/release/developerkenshi-coder/MetroGram-Project?label=versione&color=1ba1e2"></a>
  <a href="https://github.com/developerkenshi-coder/MetroGram-Project/releases"><img alt="download totali" src="https://img.shields.io/github/downloads/developerkenshi-coder/MetroGram-Project/total?label=download%20totali&color=1ba1e2"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-1ba1e2">
  <a href="LICENSE"><img alt="GPL-3.0" src="https://img.shields.io/badge/licenza-GPL--3.0-1ba1e2"></a>
</p>

<p align="center"><a href="README.md">English</a> · <b>Italiano</b></p>

<p align="center">
<a href="#scarica"><img src="docs/readme/it/download.svg" width="48%" alt="scarica"></a><a href="#chat"><img src="docs/readme/it/chats.svg" width="24%" alt="chat"></a><a href="#chiamate"><img src="docs/readme/it/calls.svg" width="24%" alt="chiamate"></a><br>
<a href="#sicurezza"><img src="docs/readme/it/safety.svg" width="24%" alt="sicurezza"></a><a href="#aspetto"><img src="docs/readme/it/look.svg" width="24%" alt="aspetto"></a><a href="#privacy"><img src="docs/readme/it/privacy.svg" width="48%" alt="privacy"></a><br>
<a href="#segnala-un-bug"><img src="docs/readme/it/bug.svg" width="48%" alt="segnala un bug"></a><a href="#altri-progetti"><img src="docs/readme/it/projects.svg" width="24%" alt="altri progetti"></a><a href="https://ko-fi.com/kenshi1299"><img src="docs/readme/it/support.svg" width="24%" alt="ko-fi"></a><br>
<a href="docs/features.md#italiano"><img src="docs/readme/it/features.svg" width="24%" alt="tutte le funzioni"></a><a href="README.md"><img src="docs/readme/it/language.svg" width="24%" alt="english"></a><a href="#compila"><img src="docs/readme/it/build.svg" width="48%" alt="compila dai sorgenti"></a>
</p>

<p align="center"><img src="docs/blog/02-conversation.png" width="24%" alt="Una conversazione"> <img src="docs/blog/03-emoji-panel.png" width="24%" alt="Pannello delle emoji"> <img src="docs/blog/07-safety.png" width="24%" alt="Sicurezza e truffe"> <img src="docs/blog/08-settings.png" width="24%" alt="Impostazioni e colori d'accento"></p>

> MetroGram usa le API di Telegram e non è fatto né approvato da Telegram. Non è affiliato a Microsoft; Windows Phone è un marchio di Microsoft.

## in breve

| | |
|---|---|
| **versione attuale** | 27.1S, la prima pubblica: [le novità](CHANGELOG.md) |
| **funziona su** | Android 8.0 o successivo; processori arm64-v8a, armeabi-v7a e x86_64 |
| **lingue** | italiano, inglese, tedesco, spagnolo, francese, portoghese |
| **prezzo** | gratis, con tutto il codice qui |
| **parla con** | i server di Telegram, tramite TDLib, la libreria ufficiale, compilata dai sorgenti |

## scarica

Prendi il file dall'[ultima release](https://github.com/developerkenshi-coder/MetroGram-Project/releases/latest).

| file | per |
|---|---|
| `MetroGram-<versione>.apk` | tutti i telefoni: nel dubbio prendi questo |
| `MetroGram-<versione>-arm64-v8a.apk` | quasi tutti i telefoni degli ultimi anni, più piccolo |
| `MetroGram-<versione>-armeabi-v7a.apk` | vecchi telefoni a 32 bit, più piccolo |
| `MetroGram-<versione>-x86_64.apk` | emulatori e tablet Intel, più piccolo |

1. Scarica l'APK sul telefono.
2. Aprilo. Quando Android lo chiede, permetti al browser o al gestore di file di installare app sconosciute.
3. Apri MetroGram e inserisci le tue chiavi Telegram, `api_id` e `api_hash`. Sono gratuite: l'app ti porta su [my.telegram.org](https://my.telegram.org) e dice cosa fare. Nessuna release contiene le chiavi dell'autore.
4. Accedi con il numero di telefono o con il codice QR.

> [!WARNING]
> **Google Play Protect può bloccare l'installazione.** Google limita le app che non arrivano dal suo store: blocca da solo quelle che chiedono certi permessi, come l'accesso alle notifiche, che MetroGram usa solo per una modalità di notifica facoltativa. È una regola su da dove arriva l'app e cosa può chiedere, non un giudizio sul suo codice, che è tutto qui.
>
> Se ti consiglia di analizzare l'app, accetta l'analisi, oppure apri i dettagli e scegli di installare senza analisi: non serve spegnere nulla.
>
> Se non ti lascia andare avanti, spegni Play Protect per il tempo dell'installazione:
> 1. Play Store > la tua foto > **Play Protect** > **Impostazioni**.
> 2. Spegni **Analizza le app con Play Protect**.
> 3. Installa MetroGram, solo dal link qui sopra.
> 4. **Riaccendilo subito dopo**: ti protegge dalle altre app.

Una nuova versione si installa sopra la vecchia e mantiene il tuo account: cercala nell'app, in fondo alle impostazioni.

<details>
<summary><b>controlla il download</b></summary>

Ogni APK ha accanto un file `.sha256` ed è firmato con questo certificato (SHA-256):

```
2dd31d49786c875b3387f3d132494a57ff42ced6c47ec8622726f8d202d809ee
```

```sh
shasum -a 256 -c MetroGram-<versione>.apk.sha256
apksigner verify --print-certs MetroGram-<versione>.apk
```

</details>

## funzioni

### chat
Chat, gruppi, canali, forum e topic, chat segrete, cartelle, messaggi programmati, più account. Bot con pulsanti e tastiere, mini app, giochi e pagamenti.

### media
Vocali e video tondi, galleria, editor di foto, adesivi animati, video in streaming, coda dei trasferimenti.

### chiamate
Voce e video, a due e di gruppo.

### sicurezza
Blocco dell'app, avvisi su truffe e imitazioni, pulizia dei link, schermo di riservatezza, tutto sul telefono.

### aspetto
21 colori d'accento, scuro e chiaro, sfondi, widget e una tile per [MetroWin Launcher](https://github.com/developerkenshi-coder/MetroWinLauncher).

Tutto nel dettaglio: [funzioni e sicurezza](docs/features.md#italiano).

## privacy

Nessuna analisi, niente Firebase né Google Play services: solo i server di Telegram. Il database è cifrato con una chiave che resta nel Keystore del telefono. Tutta la storia: [privacy](PRIVACY.md#italiano).

## segnala un bug

- **Dall'app:** Impostazioni > Segnalazione bug. Scrivi cosa è successo; MetroGram prepara una mail con il suo log e l'ultimo crash allegati. La leggi e la invii tu.
- **Da qui:** [apri una issue](https://github.com/developerkenshi-coder/MetroGram-Project/issues/new/choose) con la versione, il telefono, la versione di Android e i passaggi. Le issue sono pubbliche: niente messaggi, numeri, codici o chiavi.
- **Un problema di sicurezza:** [come segnalarlo](SECURITY.md), non in una issue.

## altri progetti

| | | |
|---|---|---|
| **FOSS** | [MetroWin Launcher](https://github.com/developerkenshi-coder/MetroWinLauncher) | la schermata Start di Windows Phone su Android |
| **FOSS** | [MetroWin Keyboard](https://github.com/developerkenshi-coder/MetroWin-Keyboard) | la tastiera di Windows Phone su Android |
| **non FOSS** | [SpesaTracker](https://play.google.com/store/apps/details?id=com.spesatracker.app) | spese, budget e obiettivi di risparmio |

## sostieni

MetroGram è gratis e resta gratis. Se ti piace, puoi comprare un croccantino a Maty, la gatta dell'autore, e seguire le novità: [ko-fi.com/kenshi1299](https://ko-fi.com/kenshi1299).

<p align="center"><a href="https://ko-fi.com/kenshi1299"><img src="docs/readme/it/kofi.svg" width="480" alt="un croccantino per Maty su ko-fi"></a></p>

## compila

Servono Android SDK (piattaforma 37, NDK 27.2.12479018, CMake 3.22.1), JDK 21, `git curl perl make gperf ninja` e gli header OpenSSL del computer (solo per il generatore dei binding).

<details>
<summary><b>1. api_id e api_hash</b></summary>

Ogni app Telegram ha i suoi. Entra su <https://my.telegram.org>, apri «API development tools», crea un'applicazione e scrivi i due valori in `local.properties` (fuori da git):

```
telegram.api_id=123456
telegram.api_hash=0123456789abcdef0123456789abcdef
```

Senza, l'app compila e parte, e le chiede nella prima schermata. Non metterle in un APK che dai ad altri: si possono estrarre.

</details>

<details>
<summary><b>2. TDLib</b></summary>

`scripts/tdlib/build.sh` compila TDLib e OpenSSL dai sorgenti e mette le librerie in `app/src/main/jniLibs/` e il binding Java in `app/src/main/java/org/drinkless/tdlib/`. Entrambi sono generati e fuori da git. La prima volta servono decine di minuti, le successive pochi secondi. Versioni e checksum sono fissati nello script; vedi [`scripts/tdlib/README.md`](scripts/tdlib/README.md).

</details>

<details>
<summary><b>3. Le chiamate</b></summary>

`scripts/calls/build.sh` compila tgcalls e WebRTC (prima serve TDLib: OpenSSL viene da lì). Senza, l'app non compila: le classi Java di WebRTC arrivano da questo passo. Vedi [`scripts/calls/README.md`](scripts/calls/README.md).

```
scripts/calls/build.sh
```

</details>

<details>
<summary><b>4. L'app</b></summary>

```
JAVA_HOME=/percorso/jdk21 ./gradlew testDebugUnitTest assembleDebug
```

La prova della libreria TDLib su dispositivo o emulatore: `./gradlew connectedDebugAndroidTest`.
La build release si firma con la chiave indicata in `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; fuori da git); senza quel file resta non firmata. `scripts/release.sh` fa tutta la release (controlli, firma, `release/MetroGram-<versione>.apk` più un APK più piccolo per processore, ognuno con il suo `.sha256`, e stampa l'impronta del certificato di firma); un tag `v*` fa lo stesso su GitHub (`.github/workflows/release.yml`). Come creare la chiave e i due segreti: [`docs/rilascio.md`](docs/rilascio.md).

</details>

## contribuire

[Come contribuire](CONTRIBUTING.md) · [segnalare un problema di sicurezza](SECURITY.md)

## licenza

GNU General Public License v3.0, vedi [`LICENSE`](LICENSE). Codice e font di terzi: [`THIRD_PARTY.md`](THIRD_PARTY.md). I test automatici usano un Telegram finto, mai un account vero.
