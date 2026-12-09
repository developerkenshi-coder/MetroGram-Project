# MetroGram

**English** · [Italiano](#italiano)

An unofficial Telegram client for Android in the look of Windows Phone: Selawik light type, lower case pivot titles, flat accent colour, turnstile page turns, the application bar with round buttons.
It talks to Telegram through TDLib, the official library, built from source. It is free software (GPL-3.0).

> MetroGram uses the Telegram API and is not made or endorsed by Telegram.

## Status

Version 0.1.0, work in progress. Done: TDLib built from source, login (phone number, code, two-step password, QR code), the chat list, contacts, conversations (send, reply, edit, delete, forward, read marks, "is typing", search), the look (theme and accent colour), media (photos, video, files, voice messages, music, static stickers, places, contacts, polls, link previews; full-screen viewer; send from gallery, files, camera, voice, location, contact), groups and channels (info page, members and roles, create group or channel, invitation links and `t.me` links, channels with views and comments, sponsored messages as Telegram requires, pinned messages, reactions, forward to many chats, topics of forums, silent send), notifications without Google services (three modes you choose, quick reply, mark as read, number of unread messages on the launcher tile, shortcuts).
Also done: the app lock (PIN or password, fingerprint or face), secret chats, active sessions, two-step verification, privacy settings, blocked users, proxy, storage, signed releases by script and by GitHub workflow, a privacy note ([`PRIVACY.md`](PRIVACY.md)). Also done: writing tools (bold, italic, underline, strike, mono, quote, link and spoiler by typed signs and buttons, quote only a part of a reply, answer a group message in private, link preview options, suggestions for @names, #tags, /commands and emoji, quick replies with {name} and {date} kept only on the phone), scheduled messages (list, change the time), picking many messages (forward, copy, save, delete), Saved messages, one list of drafts and one list of unsent messages. Also done: chat organization (folders of the account and their order, archive with a rule, read or unread by hand, swipe actions you choose, notification exceptions per chat, jump to a date, search by type and by person, copy or open the link of a message, many pinned messages, create and close forum topics, "read later" with a reminder, private notes and coloured labels kept only on the phone, a timeline of each chat with "on this day"). Also done: advanced media (voice messages that can be paused and kept as a draft, round video messages, transfer queue with pause and priority, video that plays while it downloads with speed, picture-in-picture and a remembered position, download rules by network and chat type with a data counter, smart download on Wi-Fi while charging for favorite chats, space management per chat, one gallery of all pictures and videos, photo editor before sending, replace the media or the caption of a sent message, view once pictures and videos, all metadata and the file name removed from what you send, a queue of voice messages that goes on with the screen off). Also done: rich contents (translate a message with Telegram's own translator, make polls and quizzes and close them, see who voted, sticker sets with search, favorites and recent ones, GIFs saved and searched, an emoji panel with search, bots with their buttons, keyboards, commands and `@bot` queries, bot mini apps in a window of their own process with strict limits, live location with a notification and a stop button, a reading mode for long posts, a queue of channel posts to read offline). Also done: group administration (messages that disappear after a day, a week or a month in any chat, slow mode, ban or restrict a member for a time and switch his permissions one by one, invitation links with an end time and a limit of people or with approval, the list of people who ask to join, the log of actions of the administrators, statistics of channels and groups as numbers and top lists, reports of chats, messages and people with the reasons Telegram gives, post as your channel or the group, the chats you share with a person). Also done: people and accounts (a hub of people that joins the contacts of Telegram with the phone book you allow it to read, only after you say yes and with the numbers sent to Telegram only if you confirm, invite by SMS, add by public name, the QR code of your profile, a grid of six favorites with write, voice and call through the phone app, profile photos, bio, birthday, public name and name changes, up to three accounts with a quick switch each with its own encrypted database, let another device in by its QR code after an explicit yes, share a proxy by QR with an automatic switch when one is blocked, birthday reminders with a greeting ready that you send yourself). Not done yet: animated stickers (only the emoji is shown), F-Droid (only a draft: [`docs/fdroid.md`](docs/fdroid.md)). See [`docs/telegram.md`](docs/telegram.md) and, for notifications, [`docs/notifiche.md`](docs/notifiche.md).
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
   A release build is signed with the key named in `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; not in git); without that file it stays unsigned. `scripts/release.sh` does the whole release (checks, signature, `release/MetroGram-<version>.apk` and its `.sha256`, and prints the fingerprint of the signing certificate); a `v*` tag does the same on GitHub (`.github/workflows/release.yml`). How to make the key and the four secrets: [`docs/rilascio.md`](docs/rilascio.md).

## Security

- The database of TDLib is encrypted with a random 32 byte key that is kept only encrypted by the Android Keystore, never in the clear on disk. If the Keystore cannot hold it, TDLib does not start.
- Everything lives in the private folder that is not backed up; backup and device transfer are switched off.
- The window is `FLAG_SECURE` by default (an option in Settings > Security): no screenshots, no preview in the recent apps. It is always on while the app is locked, and in secret chats.
- App lock (optional): a PIN (4 to 16 digits) or a password; kept only as a slow salted hash (PBKDF2-HMAC-SHA256, 120,000 rounds) inside a file sealed by an Android Keystore key. After 5 wrong tries the app makes you wait (30 s, 1 min, 5 min, 15 min, then 1 h) and it **never wipes your data**. Auto-lock after leaving the app: at once, 1 min, 5 min, 1 h. Fingerprint or face through the system prompt (an option). The lock protects the screen; it is not encryption: the database is encrypted by the Keystore key, with or without the lock. "Forgot the code" only offers to sign out and delete local data. With the lock on, notifications hide their content and have no quick reply unless you allow them.
- Secret chats (from a person's profile): lock icon in the list and the conversation, readable key to compare with the other person, self-destruct timer, no copy, forward or save, the window always secure, never shown in a notification. They exist only on this phone: the message says it.
- Account (Settings > Security): active sessions (end one or all others; say if a new one was you), two-step verification (hint, recovery e-mail), account self-deletion time, privacy settings, blocked users, proxy (MTProto, SOCKS5), storage and cache. Sign out can also delete local data.
- No clear text traffic (`usesCleartextTraffic=false`), no analytics, no network except the servers of Telegram. Permissions: `INTERNET`, `ACCESS_NETWORK_STATE` (only for the "Wi-Fi only" download choice), `USE_BIOMETRIC` (the fingerprint or face unlock), `RECORD_AUDIO` and location (asked at first use only, never at start; the camera needs none), `FOREGROUND_SERVICE_LOCATION` (only while a live location is shared). Full list and reasons: [`PRIVACY.md`](PRIVACY.md). Only when you ask for notifications: `POST_NOTIFICATIONS`; for the real-time mode `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_SPECIAL_USE`; `FOREGROUND_SERVICE_MEDIA_PLAYBACK` for the queue of voice messages with the screen off; for the periodic and real-time modes `RECEIVE_BOOT_COMPLETED`; `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` only behind a button you press; `com.metrowin.launcher.permission.PUBLISH_TILE` to give the launcher the number of unread messages. No Firebase, no Google Play services. No access to the whole storage: pictures and files come from the system pickers.
- Media: by default only a tiny preview downloads by itself; the file comes on tap (the user can choose Wi-Fi only or always). Nothing is copied to a public folder unless you press Save. Files open through a read-only `FileProvider` with a temporary grant, never `file://`. Photos you send are redrawn without EXIF (no position) and the app says so; temporary copies are deleted after sending.
- No text of a message, name or number is written to the log; the text of the messages is not copied out of the database of TDLib.
- Links open only if they are http, https, mailto or tel, after a question that shows the real address. `t.me` links that the app receives (no `autoVerify`) are only asked about: nothing is opened or joined until you say so.
- Destructive commands (delete for all, ban, leave a group, revoke a link, clear history) ask first; commands are shown only when Telegram's rights for you allow them; protected content cannot be copied or forwarded; a `FLOOD_WAIT` is shown as a visible wait.
- Sponsored messages of public channels are shown, marked, and never hidden or filtered (terms of the Telegram API): see [`docs/sponsorizzati.md`](docs/sponsorizzati.md).
- Notifications: by default the text is hidden on the lock screen, never shown for secret chats, and you can hide it always or hide names too; they are removed when you read elsewhere and on log out; nothing about them is kept by the app beyond the encrypted database of TDLib. The launcher tile gets only a number. Details in [`docs/notifiche.md`](docs/notifiche.md).
- Read marks and "is typing" are the ones Telegram's rules allow: no "ghost mode".
- Bot mini apps open only after a question that lists the risks, only for public `https` addresses, in an activity of a separate process (`:webapp`) with `FLAG_SECURE`, Safe Browsing, no JavaScript bridge to the data of the app, no file or content access, no geolocation, no downloads, no camera or microphone, and with cache, cookies and web storage cleared when it closes. What is left (same Android user, no protection against a public name that points to a private address) is in [`docs/telegram.md`](docs/telegram.md).
- Live location asks for the location permission only when you start it, runs in a foreground service with a notification (no chat name, a stop button), and stops at its end time, when you log out and with the panic wipe. Translations are made by Telegram and never for secret chats.

## Licence

GNU General Public License v3.0, see [`LICENSE`](LICENSE). Third party code and fonts: [`THIRD_PARTY.md`](THIRD_PARTY.md).

---

## Italiano

Un client Telegram non ufficiale per Android nello stile di Windows Phone: carattere Selawik leggero, titoli del pivot in minuscolo, colore d'accento piatto, pagine che girano come un tornello, barra dell'applicazione coi pulsanti tondi.
Parla con Telegram tramite TDLib, la libreria ufficiale, compilata dai sorgenti. È software libero (GPL-3.0).

> MetroGram usa le API di Telegram e non è fatto né approvato da Telegram.

### Stato

Versione 0.1.0, in lavorazione. Fatto: TDLib dai sorgenti, accesso (numero, codice, password a due passaggi, codice QR), elenco chat, contatti, conversazioni (invio, risposta, modifica, elimina, inoltra, letti, «sta scrivendo», ricerca), aspetto (tema e colore d'accento), media (foto, video, file, vocali, musica, adesivi fermi, posizioni, contatti, sondaggi, anteprime dei link; visore a schermo intero; invio da galleria, file, fotocamera, voce, posizione, contatto), gruppi e canali (pagina info, membri e ruoli, creazione, link di invito e link `t.me`, canali con visualizzazioni e commenti, messaggi sponsorizzati come chiede Telegram, fissati, reazioni, inoltro a più chat, argomenti dei forum, invio silenzioso), notifiche senza servizi Google (tre modi a scelta, risposta rapida, segna come letto, numero dei non letti sulla tile del launcher, scorciatoie).
Fatti anche: blocco dell'app (PIN o password, impronta o volto), chat segrete, sessioni attive, verifica in due passaggi, privacy, utenti bloccati, proxy, spazio, rilasci firmati con script e con workflow di GitHub, nota sulla privacy ([`PRIVACY.md`](PRIVACY.md)). Fatti anche: strumenti di scrittura (grassetto, corsivo, sottolineato, barrato, monospazio, citazione, link e spoiler con segni scritti e pulsanti, citare solo una parte nella risposta, rispondere in privato a un messaggio di gruppo, opzioni dell'anteprima dei link, suggerimenti per @nomi, #tag, /comandi ed emoji, risposte rapide con {nome} e {data} tenute solo sul telefono), messaggi programmati (elenco, cambio dell'ora), selezione di più messaggi (inoltra, copia, salva, elimina), Messaggi salvati, un elenco unico delle bozze e uno dei messaggi non inviati. Fatti anche i media avanzati: vocali con pausa e bozza, video messaggi tondi, coda dei trasferimenti con pausa e priorità, video che parte mentre scarica con velocità, picture-in-picture e posizione ricordata, regole di download per rete e tipo di chat con contatore dei dati, download intelligente solo su Wi-Fi e in carica per le chat preferite, gestione dello spazio per chat, una galleria di tutte le foto e i video, editor di foto prima dell'invio, sostituzione del media o della didascalia di un messaggio inviato, foto e video a visione unica, metadati e nome del file tolti da ciò che si invia, coda dei vocali che va avanti a schermo spento. Fatti anche i contenuti ricchi: traduzione di un messaggio con il traduttore di Telegram, sondaggi e quiz da creare e chiudere, chi ha votato, set di adesivi con ricerca, preferiti e recenti, GIF salvate e cercate, pannello delle emoji con ricerca, bot con pulsanti, tastiere, comandi e query `@bot`, mini app dei bot in una finestra di un processo a parte con limiti severi, posizione dal vivo con notifica e tasto per fermarla, modo lettura per i post lunghi, coda dei post dei canali da leggere offline. Fatta anche l'amministrazione dei gruppi: messaggi che spariscono dopo un giorno, una settimana o un mese in ogni chat, modalità lenta, ban o limite a tempo per un membro e permessi uno per uno, link di invito con scadenza e limite di persone o con approvazione, elenco di chi chiede di entrare, registro delle azioni degli amministratori, statistiche di canali e gruppi come numeri e classifiche, segnalazione di chat, messaggi e persone con i motivi di Telegram, scrivere come il proprio canale o il gruppo, le chat in comune con una persona. Da fare: adesivi animati (solo l'emoji), F-Droid (solo una bozza: [`docs/fdroid.md`](docs/fdroid.md)). Vedi [`docs/telegram.md`](docs/telegram.md) e, per le notifiche, [`docs/notifiche.md`](docs/notifiche.md).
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
   La build release si firma con la chiave indicata in `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; fuori da git); senza quel file resta non firmata. `scripts/release.sh` fa tutta la release (controlli, firma, `release/MetroGram-<versione>.apk` e il suo `.sha256`, e stampa l'impronta del certificato di firma); un tag `v*` fa lo stesso su GitHub (`.github/workflows/release.yml`). Come creare la chiave e i quattro segreti: [`docs/rilascio.md`](docs/rilascio.md).

### Sicurezza

- Il database di TDLib è cifrato con una chiave casuale di 32 byte, tenuta solo cifrata dal Keystore di Android, mai in chiaro su disco. Se il Keystore non può tenerla, TDLib non parte.
- Tutto sta nella cartella privata esclusa dai backup; backup e trasferimento tra telefoni sono spenti.
- La finestra è `FLAG_SECURE` di norma (un'opzione in Impostazioni > Sicurezza): niente schermate, niente anteprima negli ultimi usati. È sempre attiva con l'app bloccata e nelle chat segrete.
- Blocco dell'app (opzionale): un PIN (da 4 a 16 cifre) o una password; conservato solo come hash lento con sale (PBKDF2-HMAC-SHA256, 120.000 giri) in un file sigillato da una chiave del Keystore di Android. Dopo 5 tentativi sbagliati l'app fa aspettare (30 s, 1 min, 5 min, 15 min, poi 1 h) e **non cancella mai i dati**. Blocco automatico all'uscita: subito, 1 min, 5 min, 1 h. Impronta o volto con la finestra del sistema (opzione). Il blocco protegge lo schermo, non è cifratura: il database è cifrato dalla chiave del Keystore, con o senza blocco. «Codice dimenticato» offre solo di uscire e cancellare i dati locali. Con il blocco attivo le notifiche nascondono il contenuto e non hanno la risposta rapida, a meno che tu non lo permetta.
- Chat segrete (dal profilo di una persona): lucchetto nell'elenco e nella conversazione, chiave leggibile da confrontare con l'altra persona, timer di autodistruzione, niente copia, inoltro o salvataggio, finestra sempre protetta, mai in una notifica. Esistono solo su questo telefono: il messaggio lo dice.
- Account (Impostazioni > Sicurezza): sessioni attive (chiudine una o tutte le altre; di' se una nuova eri tu), verifica in due passaggi (suggerimento, e-mail di recupero), tempo di eliminazione dell'account, privacy, utenti bloccati, proxy (MTProto, SOCKS5), spazio e cache. Esci può anche cancellare i dati locali.
- Nessun traffico in chiaro (`usesCleartextTraffic=false`), nessuna analisi, nessuna rete oltre ai server di Telegram. Permessi: `INTERNET`, `ACCESS_NETWORK_STATE` (solo per la scelta «solo Wi-Fi»), `USE_BIOMETRIC` (sblocco con impronta o volto), `RECORD_AUDIO` e posizione (chiesti solo al primo uso; la fotocamera non ne chiede), `FOREGROUND_SERVICE_LOCATION` (solo mentre condividi la posizione dal vivo). Elenco completo e motivi: [`PRIVACY.md`](PRIVACY.md). Solo se chiedi le notifiche: `POST_NOTIFICATIONS`; per il modo in tempo reale `FOREGROUND_SERVICE` e `FOREGROUND_SERVICE_SPECIAL_USE`; `FOREGROUND_SERVICE_MEDIA_PLAYBACK` per la coda dei vocali a schermo spento; per il modo periodico e quello in tempo reale `RECEIVE_BOOT_COMPLETED`; `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` solo dietro un pulsante che premi tu; `com.metrowin.launcher.permission.PUBLISH_TILE` per dare al launcher il numero dei non letti. Niente Firebase, niente Google Play services. Niente accesso a tutta la memoria: foto e file arrivano dai selettori di sistema.
- Media: di norma si scarica da sola solo una piccola anteprima; il file arriva al tocco (si può scegliere solo Wi-Fi o sempre). Niente finisce in cartelle pubbliche senza premere Salva. I file si aprono con un `FileProvider` in sola lettura e permesso temporaneo, mai `file://`. Le foto inviate sono ridisegnate senza EXIF (niente posizione) e l'app lo dice; le copie temporanee si cancellano dopo l'invio.
- Nessun testo di messaggio, nome o numero finisce nei log; il testo dei messaggi non viene copiato fuori dal database di TDLib.
- I link si aprono solo se sono http, https, mailto o tel, dopo una domanda che mostra l'indirizzo vero. I link `t.me` che l'app riceve (niente `autoVerify`) sono solo chiesti: niente si apre né si entra finché non lo dici.
- I comandi distruttivi (elimina per tutti, blocca, esci da un gruppo, revoca un link, svuota la cronologia) chiedono prima; i comandi compaiono solo se i diritti di Telegram lo permettono; il contenuto protetto non si copia né si inoltra; un `FLOOD_WAIT` si vede come attesa.
- I messaggi sponsorizzati dei canali pubblici si mostrano, marcati, e non si nascondono né si filtrano mai (regole dell'API di Telegram): vedi [`docs/sponsorizzati.md`](docs/sponsorizzati.md).
- Notifiche: di norma il testo è nascosto sulla schermata di blocco, mai mostrato per le chat segrete, e si può nascondere sempre o nascondere anche i nomi; spariscono quando leggi altrove e all'uscita dall'account; l'app non tiene nulla oltre al database cifrato di TDLib. La tile del launcher riceve solo un numero. Dettagli in [`docs/notifiche.md`](docs/notifiche.md).
- Conferme di lettura e «sta scrivendo» seguono le regole di Telegram: niente «modalità fantasma».
- Le mini app dei bot si aprono solo dopo una domanda che elenca i rischi, solo per indirizzi `https` pubblici, in un'attività di un processo a parte (`:webapp`) con `FLAG_SECURE`, Safe Browsing, nessun ponte JavaScript verso i dati dell'app, nessun accesso a file e contenuti, niente geolocalizzazione, niente download, niente fotocamera e microfono, e con cache, cookie e archivio web cancellati alla chiusura. Quel che resta (stesso utente Android, nessuna difesa da un nome pubblico che punta a un indirizzo privato) è in [`docs/telegram.md`](docs/telegram.md).
- La posizione dal vivo chiede il permesso solo quando la avvii, gira in un servizio in primo piano con una notifica (senza il nome della chat, con il tasto «ferma») e si ferma alla scadenza, all'uscita e con la cancellazione di panico. Le traduzioni le fa Telegram e mai per le chat segrete.

### Licenza

GNU General Public License v3.0, vedi [`LICENSE`](LICENSE). Codice e font di terzi: [`THIRD_PARTY.md`](THIRD_PARTY.md).
