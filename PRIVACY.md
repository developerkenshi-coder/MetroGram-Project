# Privacy

**English** · [Italiano](#italiano)

MetroGram is an unofficial Telegram client. It is free software (GPL-3.0); you can read what it does.

## What leaves your phone

- **Only Telegram.** The app talks to the servers of Telegram (through TDLib, the official library) and to nothing else: no analytics, no crash reports, no advertising, no Firebase, no Google Play services, no server of the authors. No clear text traffic.
- **A proxy, if you add one.** In Settings > Security > Proxy you can add an MTProto or SOCKS5 proxy. Then the traffic to Telegram goes through the proxy you chose, and its owner can see that you use Telegram.
- What Telegram receives, stores and may show to others is decided by Telegram, not by this app: see the terms and the privacy policy of Telegram. MetroGram uses the Telegram API and is **not made or endorsed by Telegram**; using an unofficial client is allowed by Telegram under its API terms, but the account is yours and so is the responsibility.
- Photos you send are redrawn without EXIF data (no location in them); the app says so before sending.

## Permissions and why

| Permission | Why |
| --- | --- |
| `INTERNET` | Talk to Telegram. |
| `ACCESS_NETWORK_STATE` | The "download on Wi-Fi only" choice. |
| `RECORD_AUDIO` | Voice messages; asked only the first time you record. |
| `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION` | Send your position; asked only when you do, with a confirmation. |
| `USE_BIOMETRIC` | Unlock the app with your fingerprint or face (an option; the system does the check, the app never sees it). |
| `POST_NOTIFICATIONS` | Show notifications (only if you turn them on). |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | The real-time notification mode (an option): a permanent notification and a connection kept open to Telegram. |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | The queue of voice messages with the screen off: a notification with previous, pause and next that shows only "Voice messages" and the place in the queue; it stops when the queue ends. |
| `RECEIVE_BOOT_COMPLETED` | Start the periodic or real-time mode again after a restart. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Only behind a button you press, to keep the real-time mode alive. |
| `com.metrowin.launcher.permission.PUBLISH_TILE` | Give the number of unread messages to the MetroWin launcher tile (if you use it). |

The camera needs no permission (the system camera app takes the picture); pictures and files come from the system pickers, so the app has no access to your storage.

## Where the data is

- Everything is in the private storage of the app (`noBackupFilesDir`): the database and files of TDLib, the notification settings, the app lock. Nothing goes to a cloud backup or to a new phone (`allowBackup` is off and the data extraction rules exclude all).
- The TDLib database is encrypted with a random key that is kept only inside the Android Keystore of this phone. The app lock (PIN or password, optional) protects the screen; it is not a second layer of encryption. The code is kept only as a slow salted hash.
- Secret chats exist only on this phone, and the app keeps their screen protected (no screenshots, nothing in Recents) and never shows them in a notification.
- No message text, name or number is written in the logs.

## How to delete it

- **Sign out** (Settings > Sign out): ends the session at Telegram. Tick "delete local data" to also remove the app's preferences and caches here.
- **Delete the data of the app** in the Android settings (Apps > MetroGram > Storage > Delete data), or uninstall the app: removes the database and the key.
- **Your account at Telegram** is not deleted by any of this: Settings > Security lets you set the time of inactivity after which Telegram deletes it ("If I am away, delete my account") and end other sessions.

# Italiano

MetroGram è un client Telegram non ufficiale. È software libero (GPL-3.0): si può leggere cosa fa.

## Cosa esce dal telefono

- **Solo Telegram.** L'app parla con i server di Telegram (con TDLib, la libreria ufficiale) e con nient'altro: nessuna analisi, nessun rapporto di errori, nessuna pubblicità, niente Firebase, niente Google Play services, nessun server degli autori. Nessun traffico in chiaro.
- **Un proxy, se lo aggiungi.** In Impostazioni > Sicurezza > Proxy puoi aggiungere un proxy MTProto o SOCKS5. Da quel momento il traffico verso Telegram passa dal proxy che hai scelto, e il suo gestore vede che usi Telegram.
- Cosa Telegram riceve, conserva e mostra agli altri lo decide Telegram, non questa app: valgono i termini e l'informativa di Telegram. MetroGram usa le API di Telegram e **non è fatta né approvata da Telegram**; un client non ufficiale è ammesso dai termini delle API, ma l'account è tuo e la responsabilità anche.
- Le foto inviate sono ridisegnate senza dati EXIF (niente posizione); l'app lo dice prima di inviare.

## Permessi e perché

| Permesso | Perché |
| --- | --- |
| `INTERNET` | Parlare con Telegram. |
| `ACCESS_NETWORK_STATE` | La scelta «scarica solo con il Wi-Fi». |
| `RECORD_AUDIO` | I messaggi vocali; chiesto solo la prima volta che registri. |
| `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION` | Inviare la posizione; chiesti solo quando lo fai, con conferma. |
| `USE_BIOMETRIC` | Sbloccare l'app con impronta o volto (opzione; il controllo lo fa il sistema, l'app non lo vede). |
| `POST_NOTIFICATIONS` | Mostrare le notifiche (solo se le attivi). |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Il modo notifiche in tempo reale (opzione): una notifica fissa e una connessione tenuta aperta con Telegram. |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | La coda dei vocali a schermo spento: una notifica con precedente, pausa e successivo che mostra solo «Messaggi vocali» e il punto nella coda; si ferma quando la coda finisce. |
| `RECEIVE_BOOT_COMPLETED` | Far ripartire il modo periodico o in tempo reale dopo un riavvio. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Solo dietro un pulsante che premi tu, per tenere vivo il modo in tempo reale. |
| `com.metrowin.launcher.permission.PUBLISH_TILE` | Dare il numero dei messaggi non letti alla tile del launcher MetroWin (se lo usi). |

La fotocamera non chiede permessi (scatta l'app fotocamera di sistema); foto e file arrivano dai selettori di sistema, quindi l'app non ha accesso alla tua memoria.

## Dove sono i dati

- Tutto è nella memoria privata dell'app (`noBackupFilesDir`): database e file di TDLib, impostazioni delle notifiche, blocco dell'app. Niente va in un backup nel cloud o su un telefono nuovo (`allowBackup` è spento e le regole di estrazione escludono tutto).
- Il database di TDLib è cifrato con una chiave casuale che vive solo nel Keystore di Android di questo telefono. Il blocco dell'app (PIN o password, opzionale) protegge lo schermo; non è un secondo strato di cifratura. Il codice è conservato solo come hash lento con sale.
- Le chat segrete esistono solo su questo telefono; l'app ne tiene protetto lo schermo (niente schermate, niente anteprima in Recenti) e non le mostra mai in una notifica.
- Nei log non finisce testo di messaggi, nomi o numeri.

## Come cancellarli

- **Esci** (Impostazioni > Esci): chiude la sessione presso Telegram. Con «cancella i dati locali» spuntato si tolgono anche preferenze e cache dell'app qui.
- **Cancella i dati dell'app** nelle impostazioni di Android (App > MetroGram > Spazio > Cancella dati), oppure disinstalla: tolgono database e chiave.
- **Il tuo account presso Telegram** non lo cancella nulla di tutto questo: Impostazioni > Sicurezza permette di scegliere dopo quanta inattività Telegram lo elimina, e di chiudere le altre sessioni.
