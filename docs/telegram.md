# MetroGram: client Telegram completo in stile Windows Phone

Idea (2026-12-08): un client Telegram completo in stile Windows Phone puro, con la sicurezza di Telegram. Prima tutte le funzioni di base, poi si migliora.
Nato come mini app del launcher MetroWinLauncher, dal 2026-12-08 è un'APK a sé, questo progetto (https://github.com/developerkenshi-coder/MetroGram-Project.git). Il launcher avrà soltanto una tile «MetroGram» con una pagina che spiega cos'è e un pulsante per scaricarlo dal repository (tappa 9, lato launcher).

## Da dove viene il codice (tappa 8, estrazione)

Le tappe 1-3 sono state fatte nel launcher (pacchetto `com.metrowin.launcher.telegram`) e portate qui in `com.metrowin.metrogram.telegram`. Cosa è stato copiato o riscritto:

- **Interfaccia** (`ui/`): copia ridotta della grafica della casa, senza Material, tutta nello stile «classico» di Windows Phone. `MetroActivity`/`MetroFrame` (era `MiniActivity`/`MiniFrame`), `MetroText`, `MetroType`, `MetroButton`, `MetroTextField`, `DialogFrame`, `PivotHeader`, `PageSwitch`, `AppBar`, `Mark`/`MarkIcon` (solo i 5 segni usati), `PageNote`, `metroPress`, `featherRow`, `scrollIndicator`, tema (`LocalAccent`, `LocalMetroColors`), `BubbleShape`, `whenText`.
- **Tagliato rispetto al launcher**: gli altri due aspetti (Glass e Droid), 20 font scelti dall'utente (resta Selawik, OFL), barra di stato Metro, suoni, impostazioni di movimento/tilt/parallasse, dimensione del testo, alto contrasto, menu «…» della barra e barre alternative, gesto di Indietro che segue il dito (ora Indietro normale), vibrazioni, modalità OLED. Il launcher legge le preferenze da `LauncherSettings`; qui l'aspetto sono due numeri (`Look`: tema sistema/scuro/chiaro e colore d'accento tra i 21 di Windows Phone), scelti nella scheda impostazioni.
- **Sicurezza** (`security/`): `Crypt` (era `NoteCrypt`), `KeystoreCrypt`, `SecureStore` (alias Keystore `metrogram_secure_store`), `AtomicEncryptedFile`, `TgKey`/`TgKeyStore`, con `TgKeyTest`.
- **Stringhe**: `tg_*` in `strings_telegram*.xml` e `ui_*`, `live_today`, `messages_yesterday`, `search_clear` in `strings_ui.xml`, nelle 6 lingue (en, it, de, es, fr, pt). `app_name` è «MetroGram».
- **Build**: `BuildConfig.TELEGRAM_API_ID/HASH` da `local.properties`, `-keep class org.drinkless.tdlib.**` in `proguard-rules.pro`, `scripts/tdlib/` con le stesse versioni e checksum. Nessun codice nativo in Gradle.
- **Test** (`src/test`): `TgTextTest`, `TgStoreTest`, `TgChatsScreenTest`, `TelegramScreenTest`, `TgSessionTest` (finto `TdGateway`), `TgKeyTest`; `src/androidTest`: `TdlibVersionTest`. Debug: `TgDemo` (modalità finta, file `files/tgdemo`).

## Decisioni

- **Protocollo**: TDLib, la libreria ufficiale di Telegram (licenza Boost). Il launcher non parla MTProto da solo.
- **TDLib dai sorgenti**: nessun binario di terzi nell'app. Script riproducibile con tag ufficiale di `tdlib/td` e OpenSSL fissati, NDK 27 e CMake 3.22.1 (già nel progetto). Adatto a F-Droid. Il peso dell'app non conta.
- **api_id / api_hash**: li crea l'utente su my.telegram.org (serve il suo numero). Si leggono da `local.properties` (fuori da git) e finiscono in `BuildConfig`; senza, l'app compila ma il login dice che mancano. Da decidere prima di una release pubblica: valori nel repository (come fanno i client liberi) o nei segreti di build.
- **Stile**: Windows Phone puro, con i componenti della casa (`MiniActivity`, `MiniFrame`, pivot, titoli minuscoli, accento, tile piatte, `HubButton`). Niente Material.
- **Regole dei termini API di Telegram** (da rileggere su core.telegram.org/api/terms prima della release): api_id proprio; dire all'utente che l'app usa le API di Telegram; mostrare i messaggi sponsorizzati dei canali pubblici; non toccare conferme di lettura né indicatori di scrittura (niente "modalità fantasma"); rispettare i limiti di frequenza.

## Sicurezza

- Database di TDLib cifrato con una chiave casuale tenuta nel Keystore (`KeystoreCrypt` / `AtomicEncryptedFile`), mai in chiaro su disco.
- File di TDLib in `noBackupFilesDir`; esclusi da backup e da trasferimento tra dispositivi.
- Chat segrete (cifratura end-to-end) supportate da TDLib: da esporre.
- Blocco dell'app con codice o impronta; opzione `FLAG_SECURE` (niente schermate negli ultimi usati né screenshot); anteprime delle notifiche nascoste a scelta.
- Nessun contenuto di messaggi nei log (c'è `LogPrivacyTest`), nessuna analisi, nessuna rete oltre ai server di Telegram.
- Sessioni attive visibili e terminabili; verifica in due passaggi (password) gestita.

## Tappe

1. **[fatta] TDLib compilato**: script in `scripts/tdlib/`, librerie nativi per arm64-v8a, armeabi-v7a, x86_64, binding Java/Kotlin generati, prova di avvio (`TdApi.getOption`/versione) in un test. Niente interfaccia.
2. **[fatta] Collegamento e accesso**: wrapper Kotlin con coroutine e flussi degli aggiornamenti, chiave del database nel Keystore, schermate di accesso (numero, codice, password a due passaggi, QR), stato "mancano api_id".
3. **[fatta] Elenco chat e conversazione**: pivot (chat, contatti, impostazioni), testo, risposte, modifica, elimina, letti, "sta scrivendo", ricerca.
4. **[da fare] Media**: foto, video, file, messaggi vocali, adesivi, scarica e invia, anteprime.
5. **[da fare] Gruppi e canali**: membri, permessi, canali con messaggi sponsorizzati, inoltro, fissati, argomenti.
6. **[da fare] Notifiche e tile**: servizio in primo piano scelto dall'utente (senza FCM, che non è libero), banner del launcher, tile dal vivo con i non letti, scorciatoie.
7. **[da fare] Sicurezza e rifinitura**: blocco, chat segrete, sessioni, backup, i18n in 6 lingue, documentazione, F-Droid.
8. **[fatta] Estrazione in MetroGram**: vedi «Da dove viene il codice». La tappa 6 va pensata per l'APK a sé: notifiche proprie con `NotificationManager`, e i non letti passati al launcher come tile di terze parti invece di leggere il registro del launcher.
9. **[da fare, nel launcher] Lato launcher**: tile stock «MetroGram» (mini app), pagina che spiega cos'è e a che serve, pulsanti «torna indietro» e «scarica»; scarica dal repository di MetroGram (rilascio di GitHub), verifica sha256 e firma attesa, installa con l'installatore di Android (conferma dell'utente), poi l'icona apre MetroGram.

Fuori da questo giro: chiamate e videochiamate (TDLib non le include), bot a pagamento, storie, Premium.

## Stato

- 2026-12-08: piano scritto, tappa 1 da avviare.
- 2026-12-08, tappa 1 fatta: `scripts/tdlib/build.sh` (+ README) compila TDLib 1.8.71 (commit `f10611ee`, non esistono tag ufficiali dopo v1.8.0) e OpenSSL 3.5.10 (sha256 verificato) con NDK 27.2.12479018 e CMake 3.22.1, per arm64-v8a, armeabi-v7a, x86_64. Installa `libtdjni.so` (18-25 MB, 16 KB page) in `app/src/main/jniLibs/` e `Client`/`TdApi` in `app/src/main/java/org/drinkless/tdlib/`; tutto fuori da git (in `.gitignore`), cache in `~/.cache/metrowin-tdlib`. `-keep class org.drinkless.tdlib.**` in `proguard-rules.pro`. `assembleDebug` e la prova `TdlibVersionTest` (androidTest) ok sull'emulatore arm64. Fatto senza `php`: `TdApi.java` senza javadoc/`@Nullable`.
  - Non fatto/aperto: build release (R8) con TDLib non provata; compilazione e prova sulle ABI armeabi-v7a e x86_64 non eseguite sul dispositivo; clone nuovo = serve lanciare lo script prima di compilare; ricetta F-Droid da scrivere (tappa 7); api_id e wrapper (tappa 2).
- 2026-12-08, tappa 2 fatta (accesso; login reale NON provato: mancano api_id e numero di prova):
  - Codice nel pacchetto `com.metrowin.launcher.telegram`: `TdGateway` (interfaccia sottile su `Client`, `RealTdGateway` spegne il log di TDLib con `SetLogVerbosityLevel(0)` e `LogStreamEmpty`), `TgSession` (stati di `UpdateAuthorizationState`: parametri, numero, codice, password, registrazione, QR, pronto, uscita, chiuso; errori `PHONE_NUMBER_INVALID`, codice sbagliato/scaduto, password, `FLOOD_WAIT`; rete assente da `UpdateConnectionState`), `Telegram` (un solo client per processo; si chiude con la schermata, il successivo aspetta la chiusura del precedente perché il database è bloccato), `TgKeyStore`, `TelegramActivity` con `FLAG_SECURE` sempre acceso, `TelegramScreen` (solo componenti della casa, QR con zxing già nel progetto).
  - Chiave del database: 32 byte casuali, salvati solo cifrati col Keystore (`KeystoreCrypt` + `AtomicEncryptedFile`) in `noBackupFilesDir/tdlib.key`; se illeggibile se ne fa una nuova e si cancella il database (non apribile senza la vecchia); senza Keystore TDLib non parte. Database e file in `noBackupFilesDir/tdlib/`; il manifest esclude già tutto da backup e trasferimento (`allowBackup=false`, `data_extraction_rules`). Nessun log (anche `LogPrivacyTest` ok).
  - api_id/api_hash: `telegram.api_id` e `telegram.api_hash` in `local.properties` → `BuildConfig.TELEGRAM_API_ID/HASH`; senza, la pagina dice «chiavi mancanti» con la procedura di my.telegram.org in 3 righe. Per provare il login: scrivere i due valori e ricompilare.
  - Registrata la mini app `telegram` (`MiniApps`, `MetroCatalog`, `Glyph.Telegram`, ricerca, manifest `singleTask`); stringhe in `strings_telegram.xml` (6 lingue); riga «usa le API di Telegram, client non ufficiale» su ogni pagina.
  - Test: `TgKeyTest` (5), `TgSessionTest` (16), `TelegramScreenTest` (10, Robolectric + Compose con finto TDLib).
  - Non fatto/aperto: login reale con TDLib vero; accessi con e-mail (`WaitEmailAddress/Code`) e acquisto Premium mostrano «non supportato»; codici Firebase/frammento mostrati come generici; QR non provato con la fotocamera di un altro telefono; prefisso internazionale non precompilato dal paese; `FLAG_SECURE` diventa opzione nella tappa 7; build release (R8) non provata; il client si chiude con la schermata (la tappa 6 lo sposta in un servizio).
- 2026-12-08, tappa 3 fatta (chat e conversazione; provata solo col finto TDLib, TDLib vero e login reale NON provati):
  - Codice in `com.metrowin.launcher.telegram`: `TgText` (anteprime per tipo, entità → span, `safeUrl`, iniziali, giorni), `TgStore` (stato solo in memoria, alimentato da `TgSession`: elenco chat con ordine TDLib, archivio, `LoadChats` a pagine fino a 404, cronologia a pagine in su, invio/risposta/modifica/elimina/inoltro, bozza `SetChatDraftMessage`, `SendChatAction` ogni 5 s, `ViewMessages` solo per messaggi in vista e schermata in primo piano, cerca chat/contatti/messaggi, nuova chat privata da @username), `TgHome` (pivot chat · contatti · impostazioni, riga «connessione…» da `UpdateConnectionState`), `TgConversation` (bolle, separatori di giorno, mittente nei gruppi, citazione, inoltrato, modificato, stato invio/letto, link con conferma, salta all'ultimo con contatore), `TgUi`. Impostazioni: account, esci, riga sull'uso delle API.
  - Sicurezza: nessun testo/nome/numero nei log (test con `ShadowLog`); nessuna copia dei messaggi fuori dal database cifrato di TDLib (testo e bozze in `remember`, mai `rememberSaveable`; si salva solo l'id della chat); `FLAG_SECURE` invariato; si aprono solo http/https/mailto/tel e il dialogo mostra l'indirizzo vero; «elimina per tutti» solo se `canBeDeletedForAllUsers`; chat segrete mostrate con la loro etichetta.
  - Stringhe: `strings_telegram_chats.xml` in 6 lingue. `whatsnew_body` non toccato. `BubbleShape` di Messages ora `internal`.
  - Prova sull'emulatore: modalità finta solo in build debug (`src/debug/.../TgDemo.kt`, attiva col file `files/tgdemo`, agganciata via `Class.forName` sotto `BuildConfig.DEBUG`; in release non esiste). Visti elenco (fissate, gruppi, canale, mute, non letti), conversazione (giorni, bolle, citazione, tastiera) e dialogo azioni.
  - Test: `TgTextTest` (7), `TgStoreTest` (20), `TgChatsScreenTest` (21, Robolectric + Compose: elenco, apertura, paginazione, invio, risposta, modifica, elimina, bozza, ricerca, offline, nessun contenuto nei log), `TelegramScreenTest` (10, aggiornato: uscita passa dalla tab impostazioni).
  - Non fatto/aperto: login e rete reali; ordine/paginazione con server vero (404 di `LoadChats` e pagine vuote solo simulati); media, adesivi, sondaggi mostrati solo come descrizione (tappa 4); topic dei forum, canali con messaggi sponsorizzati, fissati (tappa 5); scorrimento fluido con migliaia di messaggi non misurato; contatti sincronizzati dal telefono non richiesti; tag `TgChatKind.Secret` mai visto con chat segreta vera.
