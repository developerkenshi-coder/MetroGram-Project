# Rilascio di MetroGram

Una release è un APK firmato con la **chiave ufficiale** più il suo `.sha256`, pubblicati come release di GitHub. Il launcher scarica da lì e controlla l'impronta (SHA-256) del **certificato di firma**: se la chiave cambia, il launcher rifiuta l'aggiornamento e anche Android rifiuta di sovrascrivere l'app. La chiave si crea **una volta sola** e non si perde.

## 1. Creare la chiave (una volta)

Fuori dal repository (esempio: `~/chiavi/`). Un solo file `.jks`, alias `metrogram`, una sola password (per il file e per la chiave: il formato PKCS12 le vuole uguali).

```bash
mkdir -p ~/chiavi && keytool -genkeypair -v -keystore ~/chiavi/metrogram.jks -storetype PKCS12 -alias metrogram -keyalg RSA -keysize 4096 -validity 36500
```

Il certificato dura 100 anni (36500 giorni): una scadenza costringerebbe a cambiare chiave, cioè a far reinstallare l'app a tutti.

**Copia di sicurezza, subito**: il `.jks` e la password in due posti diversi (gestore di password + disco cifrato/chiavetta). Senza la chiave non esistono più aggiornamenti per chi ha già l'app. Il file non va mai nel repository (`.gitignore` esclude `*.jks`, `*.keystore`, `keystore.properties`, `local.properties`, `release/`).

Impronta del certificato (da annotare e mettere nel launcher):

```bash
keytool -list -v -keystore ~/chiavi/metrogram.jks -alias metrogram | grep "SHA-256"
```

## 2. Compilare in locale

Le chiavi Telegram (`api_id`, `api_hash`) **non** vanno nella release: l'APK è pubblico e chiunque potrebbe estrarle. Ogni persona inserisce le sue nell'app; lo script si ferma se le trova in `local.properties`.

Serve, fuori da git:

- `keystore.properties` nella radice:

```properties
storeFile=/Users/tu/chiavi/metrogram.jks
storePassword=...
keyAlias=metrogram
keyPassword=...
```

Poi:

```bash
scripts/release.sh
```

Lo script: controlla il file (senza stamparne i valori) e che non ci siano chiavi Telegram, compila TDLib dai sorgenti se manca (`scripts/tdlib/build.sh`), lancia `assembleRelease` (R8 attivo; Gradle firma con la chiave di `keystore.properties`), verifica con `apksigner verify` (firma v2, un solo firmatario) e che le tre `libtdjni.so` (arm64-v8a, armeabi-v7a, x86_64) siano dentro, legge nome e versione con `aapt2 dump badging`, scrive `release/MetroGram-<versione>.apk` e `release/MetroGram-<versione>.apk.sha256`, e stampa **`Signing certificate SHA-256`**: è quell'impronta che il launcher confronta con il file scaricato. Deve essere sempre la stessa, a ogni release.

Accanto all'APK universale scrive un APK per processore (`MetroGram-<versione>-<abi>.apk`, più il `.sha256`), molto più piccolo.

## 3. Compilare con GitHub (workflow)

`.github/workflows/release.yml` parte con un tag `v*`. Nelle impostazioni del repository (Settings → Secrets and variables → Actions → New repository secret) vanno i **due segreti**:

| Segreto | Contenuto |
| --- | --- |
| `KEYSTORE_BASE64` | il file `.jks` in base64: `base64 -i ~/chiavi/metrogram.jks \| pbcopy` |
| `KEYSTORE_PASSWORD` | la password del file e della chiave (l'alias è fisso: `metrogram`) |

Prima del tag, il workflow `secrets` (Actions → secrets → Run workflow) controlla che i due segreti ci siano e siano giusti, senza stamparne i valori.

Il workflow: lavoro `test` (`testDebugUnitTest lintDebug`, senza segreti) → lavoro `release` (scrive i file dei segreti solo nel runner, lancia `scripts/release.sh`, controlla che il tag e la versione dell'APK coincidano, crea la release con APK, `.sha256` e, come note, la sezione di quella versione in `CHANGELOG.md`, poi cancella i file delle chiavi). Permessi: `contents: read` per i test, `contents: write` solo per la release. TDLib si compila solo se la cache (chiave = hash di `scripts/tdlib/build.sh`, che contiene le versioni fissate) è vuota: la prima volta è lungo (decine di minuti).

**Non è provato su GitHub**: è stato controllato come YAML e con gli stessi passi fatti a mano (`scripts/release.sh`). Alla prima release, guardare il log; un errore comune sarebbe un pacchetto mancante nella compilazione di TDLib sul runner.

## 4. Versione e tag

- `versionName` e `versionCode` sono in `app/build.gradle.kts`. A ogni release: `versionCode` +1 (sempre crescente, o Android rifiuta l'aggiornamento) e `versionName` nuovo (`0.1.0`, `0.2.0`…).
- Il tag è `v` + `versionName`: versione `0.2.0` → tag `v0.2.0`. Il workflow fallisce se non coincidono.
- `CHANGELOG.md` deve avere una sezione con il titolo `## ` + `versionName` (i titoli dentro la sezione sono `###`): il workflow la pubblica come note della release e si ferma subito se manca.
- L'app cerca lì i suoi aggiornamenti (`TgUpdate.kt`): confronta i numeri del tag, mostra le note (inglese; il testo italiano è quello dentro `<details>`) e scarica `MetroGram-<versione>-<abi>.apk` o, se manca, `MetroGram-<versione>.apk`. Non cambiare questi nomi: le app già installate non troverebbero più l'aggiornamento. Bozze e pre-release sono ignorate.

```bash
git tag v0.2.0
git push origin v0.2.0
```

(La spinta la fa l'utente; il workflow parte da sola.)

## 5. Dopo la release: verifica dell'impronta

Scaricare l'APK dalla release e controllare:

```bash
shasum -a 256 -c MetroGram-0.2.0.apk.sha256
$ANDROID_HOME/build-tools/<versione>/apksigner verify --print-certs MetroGram-0.2.0.apk
```

L'impronta SHA-256 del certificato stampata da `apksigner` deve essere uguale a quella annotata al passo 1 (e a quella scritta nel launcher). Se differisce, **non pubblicare**: la release è stata firmata con un'altra chiave.

## Cosa non è provato

- Il workflow su GitHub (vedi sopra).
- Una release firmata con la chiave ufficiale: la prova è stata fatta con la chiave di debug di Android e chiavi Telegram finte, solo per vedere che lo script funziona e che l'APK con R8 arriva alla schermata del numero.
- Compilazione di TDLib sul runner Linux (lo script è provato solo su macOS).

## La chiave unica (debug e release)

Una sola chiave firma ogni APK, debug e release: `~/.metrogram/metrogram.jks` con `~/.metrogram/keystore.properties` (fuori dal repository, permessi 600). Gradle la cerca prima in `keystore.properties` nella radice, poi lì; `scripts/release.sh` uguale. Così ogni checkout, worktree e sessione usa la stessa chiave e un APK si installa sopra l'altro. Mai committarla, mai cambiarla, copia di sicurezza in due posti. Impronta SHA-256 del certificato: `2dd31d49786c875b3387f3d132494a57ff42ced6c47ec8622726f8d202d809ee`.
