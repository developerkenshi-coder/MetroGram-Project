# Privacy

**English** · [Italiano](#italiano)

MetroGram is an unofficial Telegram client. It is free software (GPL-3.0); you can read what it does.

## What leaves your phone

- **Only Telegram.** The app talks to the servers of Telegram (through TDLib, the official library) and to nothing else: no analytics, no crash reports, no advertising, no Firebase, no Google Play services, no server of the authors. No clear text traffic.
- **A proxy, if you add one.** In Settings > Security > Proxy you can add an MTProto or SOCKS5 proxy. Then the traffic to Telegram goes through the proxy you chose, and its owner can see that you use Telegram.
- What Telegram receives, stores and may show to others is decided by Telegram, not by this app: see the terms and the privacy policy of Telegram. MetroGram uses the Telegram API and is **not made or endorsed by Telegram**; using an unofficial client is allowed by Telegram under its API terms, but the account is yours and so is the responsibility.
- **Calls** go through Telegram: audio and video are end-to-end encrypted between the two phones. With a direct (peer-to-peer) connection the other person can learn your IP address; Settings > Privacy says who gets one.
- **Calls, extras**: by default a call with someone who is not a contact goes through Telegram's servers, so they do not learn your IP. Screen sharing starts only after Android asks you. Live captions (off by default) are made by the speech recognizer on the phone: the voice does not leave it. Secret questions and call notes are kept only on the phone, sealed. A call in your quiet hours sends a written reply only if you turned that on.
- Photos you send are redrawn without EXIF data (no location in them); the app says so before sending.
- **Bot mini apps** open a web page of the bot owner, never of this app: only after a question, only public `https` addresses, in a separate process without any bridge to the data of the app, and with cache, cookies and storage cleared on close. The page sees what any web page sees (your IP address, what you type in it) and Telegram gives the bot the data that says who you are. Do not open mini apps of bots you do not trust.
- **Translations** are made by Telegram's own translator (the text goes to Telegram, as the message already did), never for secret chats, and are not saved. GIF search goes through Telegram's search bot.
- **Links** open outside the app, after a question that shows the whole address: in your browser, or (an option, off by default) in a tab that your browser draws over the app (Custom Tabs). Either way the page is loaded by your browser, with its own storage and cookies; the app loads no web page of its own for a link, and shows only `http` and `https` addresses.
- **Security and fraud checks** (Settings > Security) are done only on the phone: the look-alike names and links, the words of a fraud, the IBAN and card numbers (checked by their check digits), the dangerous files and the link cleaning read the text that is already on the screen and send nothing anywhere; nothing of it is written in the logs. The data of the card of risk (the month the account was made, the country of its number, the groups in common) are what Telegram itself gives to the app, shown and not kept. The preview of a chat reads its last messages without opening it, so it marks nothing as read and hides nothing: the other side sees what it always sees. A code copied from a message leaves the clipboard after the time you choose (Android lets only the app in front clear it, so after a long time out of sight it goes when you return).

## Permissions and why

| Permission | Why |
| --- | --- |
| `INTERNET` | Talk to Telegram. |
| `ACCESS_NETWORK_STATE` | The "download on Wi-Fi only" choice. |
| `RECORD_AUDIO` | Voice messages; asked only the first time you record. |
| `CAMERA` | Video in calls; also asked before the camera app takes a picture or a round video, because Android requires it once an app declares it. Asked only at first use. |
| `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH` (Android 11 and older), `WAKE_LOCK` | Calls: choose earpiece, speaker or headset; turn the screen off at the ear. |
| `USE_FULL_SCREEN_INTENT`, `MANAGE_OWN_CALLS`, `FOREGROUND_SERVICE_PHONE_CALL`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_CAMERA`, `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Calls: ring over the lock screen and keep the call going in the background, with a notification. |
| `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION` | Send your position, or share it live; asked only when you do, with a confirmation. |
| `FOREGROUND_SERVICE_LOCATION` | Keep a live location going with the screen off: a notification that names no chat and has a stop button; it ends at its time, on log out and with the panic wipe. |
| `READ_CONTACTS` | Only when you press "import the phone book" and say yes in the window that explains it: the names and numbers are read, kept in memory only while the page is open, and sent to Telegram only if you confirm the import. Never asked at start; the app works without it. |
| `USE_BIOMETRIC` | Unlock the app with your fingerprint or face (an option; the system does the check, the app never sees it). |
| `POST_NOTIFICATIONS` | Show notifications (only if you turn them on). |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | The real-time notification mode (an option): a permanent notification and a connection kept open to Telegram. |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | The queue of voice messages with the screen off: a notification with previous, pause and next that shows only "Voice messages" and the place in the queue; it stops when the queue ends. |
| `RECEIVE_BOOT_COMPLETED` | Start the periodic or real-time mode again after a restart. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Only behind a button you press, to keep the real-time mode alive. |
| `com.metrowin.launcher.permission.PUBLISH_TILE` | Give the number of unread messages to the MetroWin launcher tile (if you use it). |
| `REQUEST_INSTALL_PACKAGES` | Hand an .apk you tap in a chat to the installer of the phone. The app installs nothing by itself. |
| `READ_CALENDAR` | Optional, asked only when you turn on "quiet during calendar events": the app reads only the times and the "busy" mark of an event under way, never its title, place or guests; nothing is kept or sent. The app works without it. |

Pictures are taken by the system camera app; pictures and files come from the system pickers, so the app has no access to your storage. What you download with a tap is also copied into Downloads/Media MetroGram (Android 10 and later; the app can only add files there, and never for a chat that forbids saving or for voice messages).

## Where the data is

- Everything is in the private storage of the app (`noBackupFilesDir`): the database and files of TDLib, the notification settings, the app lock. Nothing goes to a cloud backup or to a new phone (`allowBackup` is off and the data extraction rules exclude all).
- The TDLib database is encrypted with a random key that is kept only inside the Android Keystore of this phone. The app lock (PIN or password, optional) protects the screen; it is not a second layer of encryption. The code is kept only as a slow salted hash.
- Secret chats exist only on this phone, and the app keeps their screen protected (no screenshots, nothing in Recents) and never shows them in a notification.
- No message text, name or number is written in the logs.
- Accounts: with more than one account each one has its own TDLib database and key, and the list of accounts is sealed with the Keystore like the rest. Your favorites and the birthdays of your contacts are kept only on the phone, sealed; the daily birthday reminder is a local notification and sends nothing. Logging out with deletion and the panic wipe leave every account and erase all of it.
- Look and gestures: the choices (background, text size, corners, emoji, how links open, the gestures, the keys) are plain preferences with nothing private in them, and the picture you choose as a background is kept in the private folder, cut down to 1280 pixels (not sealed: it is a wallpaper, and it goes with the delete of local data); the background of a single chat is kept in the sealed local data. The disguise is the state of the icon in the system, not data of the app: it stays after a wipe, and you undo it in the same page. Shake and the volume keys are read only while a chat is open and the choice is on; the shake reads the accelerometer (no permission), keeps no reading and sends nothing.
- Focus and alerts: the switches, hours and levels are plain preferences with nothing private in them (`tgcalm`); the VIP chats, the words you watch and the sound and vibration of a person are kept in the sealed local data. The words are matched on the phone against the messages that arrive, and an alert for a word never shows the message or the word. The calendar is read only for the "busy" mark and the times, and only if you gave the permission. The summary of the morning has only numbers. Reading aloud is off until you turn it on, uses the speech of the system on the phone, reads a message only after your yes and never a secret chat; the text is kept in memory for at most 90 seconds and written nowhere. A person with a sound of their own is a notification channel of Android named after them, visible in the system settings. Quiet for a chat that writes too much changes nothing at Telegram.
- Security and fraud: the choices (privacy screen, link cleaning and its list of tracking words, warnings, the box of requests, the clipboard time, the panic key and its confirmation) are plain preferences with nothing private in them (`tgsafe`); the list of strangers you accepted is kept in the sealed local data. Forgetting on this phone deletes only downloaded copies (cache and files of TDLib), never a message on Telegram. The panic key is five presses of the volume-down key within three seconds with the app in front (off until you turn it on); it asks first unless you turned that off, and then leaves the account and erases as the exit with deletion does.
- Integrations and data (nothing here talks to a server): the tile for the launcher, the share sheet, the widget and the quick tile are all local. The tile can show a name you type, which then appears on the Start screen of the launcher. "Share with MetroGram" takes only what another app hands over, and sends nothing until you pick a chat and say yes. Chats in the share sheet (off at first) and names in the widget (off at first) go away when the app is locked, when you turn them off and when you sign out; the widget keeps only a sealed copy (`widget.dat`) and shows just "locked" while the app is locked. The quick tile "Saved messages" has a fixed title. Statistics are off until you turn them on, count only messages per day, per hour and per chat (never text) and are sealed (`activity.dat`). An exported chat or a backup is a file you choose where to put; with a passphrase it is sealed with AES-256-GCM, the key coming from PBKDF2-HMAC-SHA256 with 600,000 rounds, and the passphrase is kept nowhere (lose it and the file is lost). A backup holds your settings, labels and notes but never the lock, the proxy or the fraud choices. The diagnostics report lists states and error codes, never text, names or numbers.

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
- **Le chiamate** passano da Telegram: audio e video sono cifrati da un telefono all'altro. Con un collegamento diretto (peer-to-peer) l'altra persona può sapere il tuo indirizzo IP; in Impostazioni > Privacy scegli chi può averlo.
- **Chiamate, funzioni in più**: di norma la chiamata con chi non è tra i contatti passa dai server di Telegram, così non vede il tuo IP. La condivisione dello schermo parte solo dopo la richiesta di Android. I sottotitoli (spenti di norma) li fa il riconoscimento vocale del telefono: la voce non esce. Domande segrete e appunti restano solo sul telefono, cifrati. Nelle ore di silenzio parte una risposta scritta solo se l'hai attivata.
- Le foto inviate sono ridisegnate senza dati EXIF (niente posizione); l'app lo dice prima di inviare.
- **Le mini app dei bot** aprono una pagina web di chi gestisce il bot, mai di questa app: solo dopo una domanda, solo indirizzi `https` pubblici, in un processo a parte senza alcun ponte verso i dati dell'app, con cache, cookie e archivio cancellati alla chiusura. La pagina vede ciò che vede ogni pagina web (il tuo indirizzo IP, ciò che scrivi) e Telegram dà al bot i dati che dicono chi sei. Non aprire mini app di bot di cui non ti fidi.
- **Le traduzioni** le fa il traduttore di Telegram (il testo va a Telegram, come già il messaggio), mai per le chat segrete, e non si salvano. La ricerca delle GIF passa dal bot di ricerca di Telegram.
- **I link** si aprono fuori dall'app, dopo una domanda che mostra l'indirizzo intero: nel browser, o (un'opzione, spenta di base) in una scheda che il browser disegna sopra l'app (Custom Tabs). In ogni caso la pagina la carica il tuo browser, con la sua memoria e i suoi cookie; l'app non carica da sé pagine web per un link, e mostra solo indirizzi `http` e `https`.
- **I controlli di sicurezza e antifrode** (Impostazioni > Sicurezza) si fanno solo sul telefono: nomi e link che imitano, le parole di una truffa, i numeri di IBAN e di carta (controllati con le cifre di controllo), i file pericolosi e la pulizia dei link leggono il testo già sullo schermo e non inviano nulla; niente di tutto questo finisce nei log. I dati della scheda di rischio (il mese di iscrizione, il paese del numero, i gruppi in comune) sono quelli che Telegram stessa dà all'app, mostrati e non conservati. L'anteprima di una chat legge gli ultimi messaggi senza aprirla, quindi non segna nulla come letto e non nasconde nulla: l'altra parte vede ciò che vede sempre. Un codice copiato da un messaggio lascia gli appunti dopo il tempo che scegli (Android lascia svuotarli solo all'app in primo piano, quindi dopo molto tempo fuori vista se ne va quando torni).

## Permessi e perché

| Permesso | Perché |
| --- | --- |
| `INTERNET` | Parlare con Telegram. |
| `ACCESS_NETWORK_STATE` | La scelta «scarica solo con il Wi-Fi». |
| `RECORD_AUDIO` | I messaggi vocali; chiesto solo la prima volta che registri. |
| `CAMERA` | Il video nelle chiamate; chiesto anche prima che l'app fotocamera scatti una foto o un video tondo, perché Android lo pretende quando un'app lo dichiara. Solo al primo uso. |
| `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH` (Android 11 e precedenti), `WAKE_LOCK` | Chiamate: scegliere auricolare, vivavoce o cuffie; spegnere lo schermo all'orecchio. |
| `USE_FULL_SCREEN_INTENT`, `MANAGE_OWN_CALLS`, `FOREGROUND_SERVICE_PHONE_CALL`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_CAMERA`, `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Chiamate: squillare sopra il blocco schermo e tenere viva la chiamata in sottofondo, con una notifica. |
| `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION` | Inviare la posizione o condividerla dal vivo; chiesti solo quando lo fai, con conferma. |
| `FOREGROUND_SERVICE_LOCATION` | Tenere viva la posizione dal vivo a schermo spento: una notifica che non nomina la chat e ha il tasto «ferma»; finisce all'ora stabilita, all'uscita e con la cancellazione di panico. |
| `READ_CONTACTS` | Solo quando premi «importa la rubrica» e dici sì nella finestra che lo spiega: nomi e numeri si leggono, restano in memoria solo finché la pagina è aperta e vanno a Telegram solo se confermi l'importazione. Mai chiesto all'avvio; l'app funziona anche senza. |
| `USE_BIOMETRIC` | Sbloccare l'app con impronta o volto (opzione; il controllo lo fa il sistema, l'app non lo vede). |
| `POST_NOTIFICATIONS` | Mostrare le notifiche (solo se le attivi). |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Il modo notifiche in tempo reale (opzione): una notifica fissa e una connessione tenuta aperta con Telegram. |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | La coda dei vocali a schermo spento: una notifica con precedente, pausa e successivo che mostra solo «Messaggi vocali» e il punto nella coda; si ferma quando la coda finisce. |
| `RECEIVE_BOOT_COMPLETED` | Far ripartire il modo periodico o in tempo reale dopo un riavvio. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Solo dietro un pulsante che premi tu, per tenere vivo il modo in tempo reale. |
| `com.metrowin.launcher.permission.PUBLISH_TILE` | Dare il numero dei messaggi non letti alla tile del launcher MetroWin (se lo usi). |
| `REQUEST_INSTALL_PACKAGES` | Passare all'installer del telefono un .apk che tocchi in una chat. L'app non installa nulla da sola. |
| `READ_CALENDAR` | Facoltativo, chiesto solo quando accendi «silenzio durante gli eventi del calendario»: l'app legge solo gli orari e il segno «occupato» di un evento in corso, mai titolo, luogo o invitati; niente viene tenuto né inviato. L'app funziona anche senza. |

Le foto le scatta l'app fotocamera di sistema; foto e file arrivano dai selettori di sistema, quindi l'app non ha accesso alla tua memoria. Ciò che scarichi con un tocco viene copiato anche in Download/Media MetroGram (Android 10 e successivi; l'app può solo aggiungere file lì, e mai per una chat che vieta di salvare né per i messaggi vocali).

## Dove sono i dati

- Tutto è nella memoria privata dell'app (`noBackupFilesDir`): database e file di TDLib, impostazioni delle notifiche, blocco dell'app. Niente va in un backup nel cloud o su un telefono nuovo (`allowBackup` è spento e le regole di estrazione escludono tutto).
- Il database di TDLib è cifrato con una chiave casuale che vive solo nel Keystore di Android di questo telefono. Il blocco dell'app (PIN o password, opzionale) protegge lo schermo; non è un secondo strato di cifratura. Il codice è conservato solo come hash lento con sale.
- Le chat segrete esistono solo su questo telefono; l'app ne tiene protetto lo schermo (niente schermate, niente anteprima in Recenti) e non le mostra mai in una notifica.
- Nei log non finisce testo di messaggi, nomi o numeri.
- Account: con più di un account ognuno ha il suo database TDLib e la sua chiave, e l'elenco degli account è sigillato col Keystore come il resto. I preferiti e i compleanni dei contatti stanno solo sul telefono, sigillati; il promemoria giornaliero dei compleanni è una notifica locale e non invia nulla. L'uscita con cancellazione e la cancellazione di panico escono da tutti gli account e cancellano tutto.
- Aspetto e gesti: le scelte (sfondo, dimensione del testo, angoli, emoji, come si aprono i link, i gesti, i tasti) sono semplici preferenze senza nulla di privato, e l'immagine scelta come sfondo sta nella cartella privata, ridotta a 1280 pixel (non sigillata: è uno sfondo, e va via con la cancellazione dei dati locali); lo sfondo di una singola chat sta nei dati locali sigillati. La mimetizzazione è lo stato dell'icona nel sistema, non un dato dell'app: resta dopo una cancellazione e si annulla nella stessa pagina. Lo scossone e i tasti del volume si leggono solo con una chat aperta e la scelta accesa; lo scossone legge l'accelerometro (nessun permesso), non conserva letture e non invia nulla.
- Concentrazione e avvisi: gli interruttori, gli orari e le soglie sono semplici preferenze senza nulla di privato (`tgcalm`); le chat VIP, le parole che tieni d'occhio e il suono e la vibrazione di una persona stanno nei dati locali sigillati. Le parole si confrontano sul telefono con i messaggi che arrivano, e un avviso per una parola non mostra mai il messaggio né la parola. Il calendario si legge solo per il segno «occupato» e gli orari, e solo se hai dato il permesso. Il riassunto del mattino ha solo numeri. La lettura vocale è spenta finché non la accendi, usa la voce di sistema sul telefono, legge un messaggio solo dopo il tuo sì e mai una chat segreta; il testo sta in memoria al massimo 90 secondi e non è scritto da nessuna parte. Una persona con un suono proprio è un canale di notifica di Android con il suo nome, visibile nelle impostazioni del sistema. Il silenzio per una chat che scrive troppo non cambia nulla su Telegram.
- Sicurezza e antifrode: le scelte (schermo di riservatezza, pulizia dei link e la sua lista di parole di tracciamento, avvisi, cassetta delle richieste, tempo degli appunti, tasto antipanico e la sua conferma) sono semplici preferenze senza nulla di privato (`tgsafe`); l'elenco degli sconosciuti che hai accettato sta nei dati locali sigillati. «Dimentica sul telefono» cancella solo le copie scaricate (cache e file di TDLib), mai un messaggio su Telegram. Il tasto antipanico sono cinque pressioni di volume-giù in 3 secondi con l'app davanti (spento finché non lo accendi); chiede conferma salvo che tu la tolga, poi esce dall'account e cancella come l'uscita con cancellazione.
- Integrazioni e dati (niente qui parla con un server): la tile per il launcher, il foglio di condivisione, il widget e il tile rapido sono tutti locali. La tile può mostrare un nome che scrivi tu, che poi compare sulla Start del launcher. «Condividi con MetroGram» prende solo quello che un'altra app consegna e non invia nulla finché non scegli una chat e dici sì. Le chat nel foglio di condivisione (spente di serie) e i nomi nel widget (spenti di serie) spariscono quando l'app è bloccata, quando li spegni e quando esci dall'account; il widget tiene solo una copia sigillata (`widget.dat`) e con l'app bloccata mostra solo «bloccato». Il tile rapido «Messaggi salvati» ha un titolo fisso. Le statistiche sono spente finché non le accendi, contano solo messaggi per giorno, per ora e per chat (mai il testo) e sono sigillate (`activity.dat`). Una chat esportata o un backup è un file che metti dove vuoi tu; con una passphrase è sigillato con AES-256-GCM, con la chiave da PBKDF2-HMAC-SHA256 a 600 000 giri, e la passphrase non è conservata da nessuna parte (se la perdi, il file è perso). Il backup contiene impostazioni, etichette e note ma mai il blocco, il proxy e le scelte antifrode. Il rapporto di diagnostica elenca stati e codici di errore, mai testo, nomi o numeri.

## Come cancellarli

- **Esci** (Impostazioni > Esci): chiude la sessione presso Telegram. Con «cancella i dati locali» spuntato si tolgono anche preferenze e cache dell'app qui.
- **Cancella i dati dell'app** nelle impostazioni di Android (App > MetroGram > Spazio > Cancella dati), oppure disinstalla: tolgono database e chiave.
- **Il tuo account presso Telegram** non lo cancella nulla di tutto questo: Impostazioni > Sicurezza permette di scegliere dopo quanta inattività Telegram lo elimina, e di chiudere le altre sessioni.
