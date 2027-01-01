# F-Droid: bozza della ricetta e problemi aperti

Stato: **bozza, non inviata e non provata** su un server di F-Droid. Qui si mette la ricetta di partenza e, soprattutto, i problemi da decidere prima di chiedere l'inserimento. Nessuna decisione è presa in questo file.

## Cosa è già a posto per F-Droid

- Licenza GPL-3.0 (`LICENSE`), terze parti elencate in `THIRD_PARTY.md`: TDLib (Boost), OpenSSL (Apache 2.0), ZXing, AndroidX/Compose/Kotlin (Apache 2.0), Selawik (OFL).
- **Nessun binario di terzi** nel repository: TDLib e OpenSSL si compilano dai sorgenti con `scripts/tdlib/build.sh` (commit e checksum fissati). Le librerie e il binding Java sono generati e fuori da git.
- Niente Google Play services, niente Firebase, niente analisi, niente pubblicità, niente traffico in chiaro (`PRIVACY.md`).
- `vcsInfo.include = false` e `dependenciesInfo` spento in `app/build.gradle.kts`: il commit e l'elenco delle dipendenze non finiscono nell'APK (aiutano la compilazione riproducibile e la scansione).
- Librerie native allineate a pagine da 16 KB; ABI: arm64-v8a, armeabi-v7a, x86_64.

## Bozza di metadati (`metadata/com.metrowin.metrogram.yml` in `fdroiddata`)

```yaml
Categories:
  - Internet
License: GPL-3.0-only
AuthorName: developerkenshi-coder
SourceCode: https://github.com/developerkenshi-coder/MetroGram-Project
IssueTracker: https://github.com/developerkenshi-coder/MetroGram-Project/issues

AntiFeatures:
  NonFreeNet:
    en-US: Needs the servers of Telegram, whose server software is not free.

AutoName: MetroGram

RepoType: git
Repo: https://github.com/developerkenshi-coder/MetroGram-Project.git

Builds:
  - versionName: 0.1.0
    versionCode: 1
    commit: v0.1.0
    subdir: app
    sudo:
      - apt-get update
      - apt-get install -y gperf ninja-build libssl-dev cmake perl
    ndk: 27.2.12479018
    # TDLib e OpenSSL dai sorgenti; poi le chiavi (vedi "Il problema delle chiavi").
    prebuild:
      - cd .. && HOST_OPENSSL=/usr scripts/tdlib/build.sh
      - printf 'telegram.api_id=%s\ntelegram.api_hash=%s\n' "$$API_ID$$" "$$API_HASH$$" > ../local.properties
    gradle:
      - yes

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: 0.1.0
CurrentVersionCode: 1
```

I segnaposto `$$API_ID$$` e `$$API_HASH$$` non sono sintassi di F-Droid: indicano il punto dove il problema delle chiavi (sotto) va risolto. Il nome del repository e dell'autore sono quelli attuali e possono cambiare.

## Il problema delle chiavi (api_id / api_hash)

Ogni app Telegram ha un `api_id` e un `api_hash` suoi, legati all'account di chi li ha creati su my.telegram.org. L'app compila senza (e dice «chiavi mancanti»), ma senza non entra. Per un APK costruito da F-Droid le chiavi devono stare da qualche parte. Opzioni, senza scegliere:

1. **Chiavi nel repository (o nella ricetta, che è pubblica).** Come fanno molti client liberi. Pro: F-Droid compila da solo, la compilazione è riproducibile, chiunque costruisce l'app e funziona. Contro: sono pubbliche, quindi qualsiasi cosa ne faccia uso ricade sull'account che le ha create; se Telegram vede troppo traffico o abusi può limitarle o revocarle (errore `API_ID_PUBLISHED_FLOOD`: le chiavi pubblicate e usate da molti vengono rallentate) e **tutti** gli utenti dell'app restano senza accesso fino a una nuova versione. Il rischio ricade sull'autore; serve un account Telegram dedicato.
2. **Chiavi iniettate dall'autore, F-Droid pubblica l'APK dell'autore.** Compilazione riproducibile verificata da F-Droid senza le chiavi nel sorgente, con `Binaries:` e `AllowedAPKSigningKeys:` (F-Droid mette online l'APK firmato dall'autore, dopo aver verificato che coincida con la sua compilazione). Contro: le chiavi finiscono comunque dentro l'APK (e si leggono con un decompilatore: nascondere non è possibile); la compilazione di F-Droid dovrebbe avere le stesse chiavi per risultare identica, quindi si ricade nell'opzione 1; e si dipende dalla compilazione riproducibile (non provata: TDLib e R8 vanno confrontati byte per byte su due macchine).
3. **L'utente mette le sue chiavi nell'app** (campi in una pagina, salvati cifrati). Pro: nessun rischio condiviso, F-Droid compila senza segreti. Contro: serve un account sviluppatore e un numero di telefono per ogni utente (my.telegram.org), cioè quasi nessuno lo farà; è quello che fa oggi l'app nelle release pubbliche.
4. **Compilazione di F-Droid senza chiavi.** L'APK di F-Droid dice «chiavi mancanti» e basta: inutile, serve solo a chi compila da sé. Non è una vera opzione.

Domanda da decidere: chi regge il rischio di chiavi pubbliche revocabili, e se per F-Droid vale una chiave dedicata separata da quella dei rilasci di GitHub.

## Altri problemi

- **Firma.** Se F-Droid firma con la sua chiave, chi ha installato l'APK dal rilascio di GitHub (o dal launcher, che controlla l'impronta della chiave dell'autore, vedi `docs/rilascio.md`) **non può aggiornare** da F-Droid e viceversa: Android rifiuta una firma diversa. Per avere una sola firma serve la compilazione riproducibile (opzione 2 sopra). Da decidere.
- **Aggiornamento dall'app.** «Cerca aggiornamenti» scarica l'APK dalle release di GitHub: in una copia firmata da F-Droid Android lo rifiuterebbe (firma diversa), e F-Droid vuole che gli aggiornamenti passino da lui. Nella versione per F-Droid `UpdateSection` va tolta.
- **TDLib dai sorgenti nel server di F-Droid.** `scripts/tdlib/build.sh` scarica da rete (commit di `tdlib/td` e archivio di OpenSSL, verificati con commit e sha256). F-Droid di norma non dà rete alla fase di compilazione di Gradle e vuole le dipendenze come `srclibs`: la ricetta sopra potrebbe richiedere TDLib e OpenSSL come `srclibs` e lo script con una modalità «senza rete». Non provato. Anche il tempo (decine di minuti per tre ABI) e la memoria vanno verificati con i limiti del server; si può ridurre alle ABI che servono.
- **Anti-feature.** `NonFreeNet` (serve Telegram). Non servono `NonFreeDep` (nessuna libreria non libera) né `Tracking` (niente analisi).
- **Metadati di Fastlane** (`fastlane/metadata/android/<lingua>/`: titolo, descrizione breve e lunga, icona, schermate): da scrivere, in inglese e italiano almeno.
- **Marchio e nome.** L'app dice di non essere ufficiale e non usa il logo di Telegram; da ricontrollare con le regole di F-Droid sui marchi.
- **Il modo in tempo reale** usa un servizio in primo piano con `FOREGROUND_SERVICE_SPECIAL_USE`: F-Droid non lo vieta, ma la descrizione deve dirlo.

## Cosa serve per provarlo davvero

Un clone di `fdroiddata`, `fdroid build -v -l com.metrowin.metrogram` in locale (server di prova o `fdroid-server` con Docker), per vedere se TDLib compila nel loro ambiente e quanto ci mette. Non fatto.
