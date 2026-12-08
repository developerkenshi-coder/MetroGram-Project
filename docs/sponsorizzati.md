# Messaggi sponsorizzati

Regola dei termini dell'API di Telegram (core.telegram.org/api/terms, da rileggere prima di ogni release): un'app di terzi che mostra i canali pubblici **deve** mostrare i messaggi sponsorizzati che Telegram manda, marcati come tali, con le azioni previste. Non si nascondono, non si filtrano, non si sostituiscono. In MetroGram nessuna impostazione li spegne e il codice non ha un interruttore per farlo.

## Come è fatto

- `TgStore.loadSponsored()`: all'apertura di un **canale** (`TgChatKind.Channel`) chiede `GetChatSponsoredMessages`. Ogni messaggio che torna diventa un `TgSponsored` in `TgConv.sponsored`; nessuno viene scartato (nessun filtro su titolo, testo o sponsor).
- `TgConversation.kt`, `SponsoredCard`: scheda in fondo alla cronologia (indice 0 della lista rovesciata, come chiede Telegram), con l'etichetta «SPONSORIZZATO» (`tg_g_sponsored`, in maiuscolo, nei colori d'accento), titolo, testo, pulsante e «Perché vedo questo?».
- **Visto**: `TgStore.sponsoredShown(id)` manda `ViewMessages(chat, [id])` una sola volta per messaggio (`sponsoredSeen`), quando la scheda entra in composizione, cioè quando è davvero sullo schermo.
- **Click**: `ClickChatSponsoredMessage` parte **solo** dopo un tocco vero sul corpo della scheda **e** la conferma dell'indirizzo («Aprire questo link?» mostra l'indirizzo intero). Con «annulla» non parte nulla. L'indirizzo passa da `safeUrl` (solo http/https/mailto/tel); se non è sicuro la scheda non è toccabile, ma resta visibile.
- **«Perché vedo questo?»** (`SponsoredDialog`): mostra chi paga (`sponsor.info`) e il testo `additionalInfo`; se `canBeReported`, il pulsante «segnala» chiama `ReportChatSponsoredMessage` con le opzioni che Telegram dà (`ReportSponsoredResultOptionRequired` → elenco di scelte; `Ok` / `AdsHidden` → la scheda sparisce perché Telegram ha accettato; `PremiumRequired` e errori → frase chiara). L'unico modo in cui una scheda sparisce è una risposta di Telegram, mai una scelta dell'app.
- Le finestre di dialogo stanno fuori dalla lista (`SponsoredDialog`): dentro una `LazyColumn` non avrebbero altezza.
- Nessun testo di messaggio, titolo o indirizzo finisce nei log.

## Provato

- Test JVM e Robolectric (`TgGroupsScreenTest`, finto TDLib): la scheda è mostrata e marcata; `ViewMessages` parte una volta con l'id giusto e nessun click; il click è registrato solo dopo «apri» e non dopo «annulla»; «perché vedo questo?» mostra sponsor e informazione; il rapporto passa dall'API.
- Emulatore, modalità finta (`TgDemo`, canale «Daily news» con un annuncio inventato): scheda marcata in fondo alla cronologia e finestra «Perché vedo questo?» con sponsor, informazione e «segnala».

## Non dimostrabile senza un TDLib vero

- Che `ViewMessages` sia la chiamata che Telegram conta come «visualizzazione» per la versione di TDLib in uso (1.8.71): è ricavato dalla documentazione di TDLib, il finto TDLib registra solo che parte. Da verificare con un account vero e con il testo aggiornato dei termini.
- Che i click e le visualizzazioni compaiano nei conteggi lato server, e il comportamento di `messagesBetween` (quanti messaggi tra un annuncio e l'altro: oggi gli annunci stanno tutti in fondo).
- Gli annunci dei canali non pubblici o senza annunci: il finto TDLib risponde vuoto, la scheda non c'è, ma non è provato su server.
- Il testo esatto dei termini può cambiare: rileggerlo prima di pubblicare.
