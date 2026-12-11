# Notifiche e tile (tappa 6)

Notifiche senza Firebase e senza servizi Google: l'app chiede a TDLib gli aggiornamenti e fa lei le notifiche con `NotificationManager`. Il numero dei non letti va al launcher come tile di terze parti.

## I tre modi (a scelta dell'utente, in Impostazioni > notifiche)

| Modo | Come | Costo |
|---|---|---|
| Solo con l'app aperta (**predefinito**) | Il client vive con la schermata (e finché la schermata non è chiusa). Nessun servizio, nessun lavoro, nessun permesso in più. | Nessuno. Chiusa l'app, niente notifiche. |
| Periodico | `JobScheduler`, lavoro persistente ogni 15 min (id 4711, il minimo di Android). Il lavoro apre il client, aspetta rete e connessione (al massimo 20 s), lascia a TDLib 8 s per ricevere, poi chiude (al massimo 60 s in tutto). | Poca batteria; i messaggi arrivano fino a ~15 min dopo (Android può ritardare di più in Doze). |
| Tempo reale | Servizio in primo piano con la notifica fissa «MetroGram è in ascolto» (canale a parte, a bassa importanza). | Più batteria e una notifica sempre visibile. Android la obbliga. |

`RECEIVE_BOOT_COMPLETED` è dichiarato ma `BootReceiver` non fa nulla se il modo è «solo con l'app aperta»: negli altri due rimette a posto lavoro o servizio dopo il riavvio e dopo un aggiornamento dell'app.

### Perché `foregroundServiceType="specialUse"`

- `dataSync`: da Android 15 dura al massimo 6 ore su 24, poi il sistema lo ferma. Un ascolto che dura giorni non ci sta.
- `remoteMessaging`: è per messaggi tra dispositivi dello stesso utente, non per un client di una rete di messaggi.
- `specialUse`: nessun limite di tempo, ma serve dire a cosa serve. Nel manifest c'è `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` con la spiegazione («tiene aperta la connessione con Telegram per mostrare i messaggi senza servizi Google»), e i permessi `FOREGROUND_SERVICE` e `FOREGROUND_SERVICE_SPECIAL_USE`. Per un'app su Google Play servirebbe anche la dichiarazione nel modulo; per F-Droid no.

### Batteria

L'esclusione dall'ottimizzazione batteria (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) si chiede **solo** quando l'utente tocca il pulsante, che compare solo con un modo diverso da «solo con l'app aperta», e con il testo che dice cosa cambia. L'app non la chiede mai da sola e non insiste. Senza l'esclusione il modo periodico e quello in tempo reale funzionano lo stesso, ma su alcuni telefoni (produttori con gestori di energia aggressivi) il sistema può fermarli.

### Un client solo

`Telegram` tiene un solo `Client` di TDLib per processo, con un elenco di «proprietari» (`screen`, `service`, `job`). Si chiude quando l'ultimo lo lascia. Schermata e servizio condividono la stessa sessione; chiudere lo schermo non spegne il servizio. All'uscita dall'account (`LogOut`) la sessione si chiude pulita e ne nasce una nuova per il login.

## Notifiche

- Da `UpdateNotificationGroup` (gruppi di notifiche di TDLib; l'app imposta `notification_group_count_max` = 10 e `notification_group_size_max` = 10, senza non ne arriva nessuna), `UpdateNotification`, `UpdateActiveNotifications`, e `GetScopeNotificationSettings` per privati, gruppi e canali.
- Una notifica Android per gruppo di TDLib (cioè per chat), `MessagingStyle` con mittente e testo, più una notifica riepilogo del gruppo Android.
- Canali separati: privati, gruppi, canali, altro. Il canale dipende anche da suono e vibrazione scelti (`tg_<tipo>_<suono><vibrazione>`): su Android 8+ suono e vibrazione sono del canale e non si cambiano dopo la creazione. Importanza alta se c'è suono o vibrazione, bassa se no. I canali vecchi non si cancellano mai.
- Risposta rapida (`RemoteInput` → `SendMessage`, poi si aspetta che il messaggio non sia più in invio, poi `ViewMessages`), «Segna come letto» (`ViewMessages` con `MessageSourceNotification`), tocco → apre la chat (`com.metrowin.metrogram.OPEN_CHAT`). Le azioni chiedono lo sblocco del telefono (`setAuthenticationRequired`).
- Con la chat aperta in primo piano non si notifica (e si dice a TDLib di toglierla). Se leggi altrove, TDLib toglie il gruppo e l'app toglie la notifica (`RemoveNotificationGroup` e `NotificationManager.cancel`).
- Un tocco su una notifica appena dopo l'avvio: se la chat non è ancora nota al client l'app aspetta (fino a 3 s) per scegliere la pagina giusta (un forum si apre sugli argomenti).
- `POST_NOTIFICATIONS` si chiede al primo uso, con una finestra che spiega, e non si insiste: se dici no, non si richiede.

## Privacy

- **Con il blocco dell'app attivo** (tappa 7): il contenuto delle notifiche è nascosto di norma (`TgNotifier`: `lockHides`, a meno che in Sicurezza non si scelga «mostra il contenuto»), e **la risposta rapida non c'è** a meno che l'utente la permetta (Sicurezza > «risposta dalla notifica»); anche se l'azione fosse stata creata prima, `NotifyReceiver` rifiuta `ACTION_REPLY` quando il blocco è attivo e la risposta non è permessa. Le chat segrete non hanno mai risposta rapida né testo. Provato: `TgNotifierTest`, `NotifyRulesTest`.
- **Mai** il testo delle chat segrete in una notifica (tipo `NotificationTypeNewSecretChat`, e `secret` nelle regole).
- Opzione «mostra il contenuto»: *mai*, *solo a telefono sbloccato* (**predefinito**: sulla schermata di blocco `VISIBILITY_PRIVATE` con una `publicVersion` che dice solo «Nuovo messaggio»), *sempre*. Opzione a parte per nascondere anche i nomi. Se Telegram dice di non mostrare l'anteprima per quella chat (`showPreview=false`), l'app lo rispetta.
- Niente nei log (lo prova un test con `ShadowLog`), niente su file o preferenze: le preferenze `tgnotify` hanno solo scelte (modo, contenuto, suono, silenzio fino a quando, «già chiesto»), mai testi né nomi. Lo stato dei gruppi sta in memoria.
- Le notifiche si tolgono all'uscita dall'account (`AuthorizationStateLoggingOut`), insieme alle scorciatoie e al numero sulla tile.
- Cosa Android può tenere: la cronologia delle notifiche del sistema (impostazione «cronologia delle notifiche», spenta di default) e i servizi di accessibilità o assistenti di notifica installati dall'utente possono leggere ciò che la notifica mostra. Per questo il predefinito nasconde il testo sulla schermata di blocco e c'è «mai». Le notifiche sono `setLocalOnly` (non passano a un orologio collegato).

## Concentrazione e avvisi (lotto L9)

Pagina `Impostazioni > Notifiche > Concentrazione e avvisi` (`CalmPage`, scelte in `CalmPrefs`, preferenze `tgcalm`: solo numeri e interruttori). Persone, parole e suoni di una persona stanno nel file sigillato `local.dat` (`TgLocal`), mai in chiaro. Tutto si decide sul telefono; a Telegram non va niente. Il testo di un messaggio non entra mai in un log né in queste notifiche.

- **Silenzio che non perde nulla (56, 99, 58).** Un'ora di concentrazione, un evento «occupato» del calendario o una chat che scrive troppo rendono la notifica *silenziosa*: arriva lo stesso, senza suono né vibrazione (canale `tg_<tipo>_00`, importanza bassa, `setSilent`). Una chat **VIP** (`TgLocal.vips`, dalle eccezioni di notifica della chat) passa sempre. Il silenzio totale già esistente («silenzia per un'ora») vince su tutto.
- **Ore (56).** Giorni (bit 0 lunedì … 6 domenica) e due orari a mezz'ora; la notte che passa la mezzanotte appartiene al giorno in cui comincia; orari uguali = tutto il giorno (`CalmRules.inWindow`).
- **Calendario (99).** `READ_CALENDAR` è facoltativo e si chiede solo toccando l'interruttore. Si legge `CalendarContract.Instances` con quattro colonne (inizio, fine, «occupato», «tutto il giorno»): mai titolo, luogo né invitati. Conta solo un evento in corso segnato «occupato» e non di tutto il giorno. Risposta tenuta 30 s. Senza permesso è sempre «libero».
- **Chat che esplode (58).** `CalmRules.Burst` conta le notifiche di messaggio per chat (default 20 in 5 minuti → silenzio per 60 minuti; soglie a passi nella pagina). **Via scelta: solo locale.** Il silenziamento di Telegram (`SetChatNotificationSettings`) è dell'account: zittirebbe anche gli altri dispositivi dell'utente e l'app dovrebbe poi ricordarsi di toglierlo, anche se il telefono si spegne a metà. Il silenzio locale non cambia nulla altrove, finisce da solo allo scadere del tempo e non lascia stato da ripulire. Lo stato (conteggi e fine del silenzio) sta solo in memoria: se il processo muore si ricomincia da capo, e il caso peggiore è una notifica sonora in più. Le chat VIP sono escluse.
- **Parole in una chat silenziata (57).** TDLib non fa notifiche per una chat silenziata, quindi il notificatore guarda `UpdateNewMessage`: se la chat è silenziata (da sé o dal suo tipo di chat), il messaggio è in entrata, non è di una chat segreta, la chat non è quella aperta sullo schermo e il testo contiene una delle parole (minuscole, `contains`), arriva un avviso che dice solo «È comparsa una parola che tieni d'occhio» (mai il messaggio, mai la parola); il nome della chat solo dove le notifiche possono dire i nomi (`TgReminders.showsTitle`), sulla schermata di blocco solo il nome dell'app. Un avviso ogni 30 s per chat. Funziona quando il client è vivo (app aperta o modo periodico/tempo reale).
- **Suono e vibrazione di una persona (93).** Un canale Android per persona (`tg_p_<chat>_<hash>`): un tono scelto con il selettore di sistema e uno di sei schemi di vibrazione. Android non lascia cambiare un canale dopo la creazione, quindi ogni scelta ha un id nuovo e quelli vecchi della persona si cancellano (`NotifyChannels.person`); `NotifyChannels.prune` toglie i canali avanzati all'avvio dell'account e a ogni cambio. **Limite: 20 persone** (`CalmRules.MAX_PERSONAL`). Il nome del canale è il nome della persona e si vede solo nelle impostazioni di Android. Non vince mai sul silenzio, sulla concentrazione né sull'eccezione «suono: no» della chat.
- **Riassunto del mattino (55).** Allarme inesatto giornaliero (`MorningAlarm`, come i compleanni) all'ora scelta: apre il client per un momento come il modo periodico, conta i non letti delle chat non silenziate (`MorningAlarm.rowsOf`: non le salvate, non le richieste di sconosciuti) e fa una notifica con i totali e un numero per chat, mai un testo. Nomi solo dove le notifiche possono dirli; sulla schermata di blocco solo il totale. Con il modo «solo con l'app aperta» l'app si apre comunque per quel momento: l'utente l'ha chiesto accendendo il riassunto. Non dice nulla se non ci sono non letti. Il conteggio non vede il silenzio per tipo di chat (usa quello della singola chat, come la lista).
- **Modo secondo la batteria (95).** Il modo scelto nelle notifiche diventa il *massimo*: sotto il 50% passa a «ogni 15 min», sotto il 20% a «solo con l'app aperta» (soglie a passi di 5, con 5 punti di distanza tra le due); sotto carica usa quello scelto. Non parte mai un servizio in primo piano se non si è scelto il tempo reale. Per salire serve un margine di 5 punti sopra la soglia, così un livello a cavallo di una soglia non fa rimbalzare il modo. Il livello si guarda con la trasmissione appiccicosa `ACTION_BATTERY_CHANGED` (senza permesso), a ogni `NotifyControl.apply` (schermo che si apre, impostazioni, riavvio) e con un lavoro ogni 15 minuti (`BatteryJob`, id 4712, persistente) che c'è solo con la regola accesa. **Limite:** da lavoro in secondo piano Android 12+ può rifiutare di avviare un servizio in primo piano; il tentativo si ripete al lavoro dopo o all'apertura dell'app. La pagina delle notifiche dice quale modo è in funzione.
- **Lettura vocale (89).** Spenta finché non si accende. Con un nuovo messaggio (non in modo silenzioso, non di una chat segreta, non di un canale, non con il blocco dell'app che nasconde le parole, non con «mai il testo» nelle notifiche) e, di base, solo con cuffie, Bluetooth, USB o l'auto collegati (`AudioManager.getDevices`, `UiModeManager`), il sistema parla (`TextToSpeech`) per **annunciare** chi scrive (o solo «nuovo messaggio»); il testo **non** si legge. Il sì è il tasto play/pausa della cuffia o dell'auto (una `MediaSession` attiva solo mentre c'è un'offerta, al massimo 90 s) o il pulsante «Leggi a voce» della notifica (chiede lo sblocco). Avanti, indietro o stop dicono no. Un'offerta senza risposta scade e il testo si dimentica; sta solo in memoria. Il testo non va in nessun log. Limite: l'offerta vive nel processo, quindi con l'app chiusa nel modo periodico il processo può essere già morto quando si preme il pulsante.

## Tile del launcher (numero dei non letti)

Lato MetroGram (fatto): `TileUnread` pubblica **solo un numero**, mai testo né nomi, con `ContentResolver.call` su `content://com.metrowin.launcher.tiles` (il contratto è in `docs/progetti/tile-sdk.md` del launcher: provider con permesso `com.metrowin.launcher.permission.PUBLISH_TILE`, dichiarato in `<queries>` e `uses-permission`).

- Si pubblica su `UpdateUnreadMessageCount` e `UpdateUnreadChatCount` (lista principale: messaggi non letti di chat non silenziate più chat segnate come non lette), con una pausa minima di 350 ms fra due chiamate (il launcher ne ammette una ogni 250 ms) e senza pubblicare lo stesso numero due volte.
- A 0 chiama `clear`; all'uscita dall'account pure; tetto 99 999. Ogni eccezione (launcher assente, permesso negato, provider spento) si ignora: la tile è un abbellimento, non deve rompere le notifiche.
- Provata sull'emulatore con il launcher vero: la tile `com.metrowin.metrogram` è comparsa nel registro del launcher con `count` 5, poi 6, senza titolo né testo.

### Richieste per la tappa 9 (lato launcher; non fatte qui)

1. La tile è identificata dal pacchetto `com.metrowin.metrogram`. La tile stock «MetroGram» della tappa 9 deve **usare lo stesso pacchetto** come chiave, così che numero e icona stiano sulla stessa tile.
2. Il launcher deve avere acceso l'interruttore delle tile di terze parti (`thirdPartyTiles`); senza, le pubblicazioni sono rifiutate e MetroGram non lo sa (ignora l'errore). La pagina di spiegazione della tappa 9 dovrebbe dirlo e offrire il collegamento all'interruttore.
3. Autorità e permesso sono quelli della build normale (`com.metrowin.launcher.tiles`); una build con `-PidSuffix` ha un'autorità diversa e MetroGram non la vede.
4. Se MetroGram è installato **prima** del launcher (o aggiornato dopo), il permesso `PUBLISH_TILE` potrebbe non essere concesso: non provato; ci vorrebbe una reinstallazione o un permesso con `protectionLevel` più basso. Da decidere nel launcher.
5. Il launcher tiene il numero in chiaro nelle sue preferenze (`metrowin_tiles.xml`): è solo un numero, ma va saputo.
6. Il launcher dovrebbe svuotare la tile (`clear`) quando MetroGram viene disinstallato (oggi la tile resta con l'ultimo numero).
7. Dopo la chiusura dell'app in modo «solo con l'app aperta» il numero resta quello dell'ultima volta (non c'è nessuno che aggiorna): mostrarlo vecchio o no è una scelta della tile stock.

## Scorciatoie

- Dinamiche: le ultime 4 chat, **solo il nome**; nessuna se «nascondi nomi» o se il contenuto è «mai» sulla schermata di blocco (`NotifyRules.shortcutsAllowed`). Tolte all'uscita dall'account.
- Statica: «Nuovo messaggio» (`com.metrowin.metrogram.NEW_MESSAGE`) apre la pagina dei contatti pronta a scegliere.

## Cosa NON è provato

- Lotto L9 (concentrazione e avvisi): provato con Robolectric e il finto TDLib (focus, VIP, calendario con un provider finto, parole, raffica, canale per persona, riassunto, modo batteria, offerta di lettura con voce e tasti finti). **Non provato su un telefono vero:** la voce vera del sistema (`TextToSpeech`) e il suo ducking, i tasti di una cuffia o dell'auto vera sulla `MediaSession`, il selettore di toni di sistema, il calendario vero con il permesso, l'allarme del mattino con il telefono in Doze, il lavoro della batteria in secondo piano e l'avvio del servizio da lì (Android 12+), la resa dei canali per persona nelle impostazioni di Android.

- TDLib vero: tutto con il finto (`FakeTd`) e con la modalità dimostrativa. I nomi delle opzioni `notification_group_count_max` e `notification_group_size_max` sono quelli della documentazione di TDLib, ma non confermati contro il client vero.
- Il servizio in primo piano sull'emulatore vive finché lo si guarda; **non provati** i giorni in Doze, il riavvio del processo dal sistema, il riavvio dopo lo spegnimento su un telefono vero (`BootReceiver`), il comportamento con i gestori di energia dei produttori.
- Le risposte da un argomento di forum usano solo `replyTo`, non il `topicId`.
- Scartare il riepilogo con uno scorrimento non toglie le notifiche figlie su TDLib (resta da fare).
- Il tocco su `POST_NOTIFICATIONS` di sistema non è stato premuto sull'emulatore (concesso con `pm grant`); la finestra di spiegazione dell'app sì.
- Un client che resta in memoria per processo: a ogni uscita/accesso resta qualche coroutine, trascurabile.
