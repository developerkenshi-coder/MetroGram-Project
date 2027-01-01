# TDLib dai sorgenti (MetroGram)

`build.sh` compila TDLib (libreria ufficiale di Telegram) e OpenSSL per Android, e installa nell'app:

- `app/src/main/jniLibs/<abi>/libtdjni.so` (arm64-v8a, armeabi-v7a, x86_64; OpenSSL e libc++ sono dentro, statici)
- `app/src/main/java/org/drinkless/tdlib/{Client,TdApi}.java` (pacchetto a parte, fuori da `com.metrowin.metrogram`)

Nessun binario di terzi: tutto parte dai sorgenti e il risultato dipende solo dalle versioni fissate in cima allo script.

## Versioni fissate

| Cosa | Valore | Verifica |
|---|---|---|
| TDLib | 1.8.71, commit `f10611ee1f03f91ddae8185483a1ccfd3d664668` | lo script controlla `git rev-parse HEAD`. Il progetto `tdlib/td` non ha tag dopo `v1.8.0` (2022): il commit "Update version to 1.8.71." è la versione ufficiale |
| OpenSSL | 3.5.10 (serie LTS) | sha256 `809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03`, uguale al file `.sha256` pubblicato da OpenSSL |
| NDK | 27.2.12479018 | solo per TDLib: Gradle non compila codice nativo, le `.so` sono costruite da questo script |
| CMake | 3.22.1 | dall'SDK Android |
| API | 26 | `minSdk` dell'app |

Per aggiornare: cambia le variabili in cima a `build.sh` (e `1.8.71` in `TdlibVersionTest`), controlla il sha256 sul sito di OpenSSL, rilancia.

## Uso

```bash
scripts/tdlib/build.sh
```

Serve: NDK e CMake nell'SDK (`ANDROID_HOME`, default `~/Library/Android/sdk`), `git curl perl make gperf`, e gli header OpenSSL del computer (`HOST_OPENSSL`, default `/opt/homebrew/opt/openssl@3`): servono solo al generatore dei binding, non finiscono nell'app. `php` non serve e lo script lo ignora anche se c'è: `TdApi.java` esce sempre senza javadoc né `@Nullable`/`@IntDef`, così il codice Kotlin compila allo stesso modo su ogni computer.

Sorgenti scaricati e passaggi finiti stanno in `~/.cache/metrowin-tdlib` (`TDLIB_CACHE` per cambiarlo), condivisi tra worktree: un secondo lancio copia soltanto. Per ricompilare un passo, cancella la sua cartella lì. Tempo: decine di minuti la prima volta (`JOBS=4`).

## Dentro o fuori da git: fuori

Le `.so` e i binding sono in `.gitignore` e si rigenerano.

- Le `.so` pesano decine di MB per versione e ogni aggiornamento resterebbe per sempre nella storia.
- F-Droid rifiuta binari già compilati nel repository: li vuole costruiti dai sorgenti. Qui basta lanciare questo script come passo di preparazione della ricetta.
- `TdApi.java` è generato ed enorme: nel diff non si legge, e il sorgente vero è `td_api.tl` del commit fissato.

Conseguenza: dopo un clone nuovo o in un worktree nuovo l'app non compila finché non si lancia lo script (con la cache, pochi secondi).

## Prova

`app/src/androidTest/.../TdlibVersionTest.kt`: crea un `Client`, chiede `getOption("version")`, confronta con la versione fissata. Va sull'emulatore o su un telefono (`./gradlew :app:connectedDebugAndroidTest`); Robolectric non carica le `.so`.
