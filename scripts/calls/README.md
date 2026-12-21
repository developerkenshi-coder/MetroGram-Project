# The media library of the calls

`build.sh` builds `libmetrocalls.so` (tgcalls, WebRTC, libvpx, Opus, libyuv, libsrtp, rnnoise, abseil, OpenSSL) from source and copies the Java classes of WebRTC into `app/src/main/java/org/`. The CMake recipes are those of Telegram X (GPL-3.0). Every input is pinned to a git commit.

```
scripts/tdlib/build.sh     # first: OpenSSL comes from here
scripts/calls/build.sh     # ABIS="arm64-v8a" to build one only
```

Sources are kept in `~/.cache/metrowin-calls` (`CALLS_CACHE`). The libraries and the copied Java are generated and not in git.

Run it before the first build of the app: `TgCallsEngine` compiles against the copied Java. A library adds 11 to 18 MB per ABI to the APK (`-PabiSplit` for one APK per processor).

On-device check (the library loads, every version starts and stops, the camera opens): `./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.metrowin.metrogram.CallEngineTest`.

## Trying a real call

Two Telegram accounts on two phones (the other may be the official app). Voice and video, in both directions: answer, decline, miss; screen locked and app locked; earpiece, speaker, Bluetooth, wired; turn the camera off, on and round; switch from Wi-Fi to mobile data during the call; check that the four emoji are the same on both sides.
