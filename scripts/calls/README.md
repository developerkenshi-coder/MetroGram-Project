# The media library of the calls

**Not run yet**: nothing here has been compiled. The app has the signaling, the screens and the audio of one-to-one calls behind the `CallEngine` interface, and shows no call button until an engine is set.

`build.sh` builds `libmetrocalls.so` (tgcalls, WebRTC, libvpx, Opus, libyuv, libsrtp, rnnoise, abseil, OpenSSL) from source and copies the Java classes of WebRTC into `app/src/main/java/org/`. The CMake recipes are those of Telegram X (GPL-3.0). Every input is pinned to a git commit.

```
scripts/tdlib/build.sh     # first: OpenSSL comes from here
scripts/calls/build.sh     # ABIS="arm64-v8a" to build one only
```

Sources are kept in `~/.cache/metrowin-calls` (`CALLS_CACHE`). The libraries and the copied Java are generated and not in git.

Still to do after the first good build:

1. `metrocalls.cpp`: pass the log path of `CallConfig` to tgcalls (`config.logPath`).
2. `call/NativeCall.kt`, `call/TgCallsEngine.kt` (implements `CallEngine`), `org/telegram/messenger/voip/VideoCapturerDevice.java`; set `Calls.engine`.
3. R8 keep rules for `org.webrtc.**`, `org.jni_zero.**`, the JNI classes and `org.telegram.messenger.voip.**`.
4. The same step in `.github/workflows/ci.yml` and `release.yml`; the libraries in `THIRD_PARTY.md`.
5. A real call between two accounts.

## Trying a real call

Two Telegram accounts on two phones (the other may be the official app). Voice and video, in both directions: answer, decline, miss; screen locked and app locked; earpiece, speaker, Bluetooth, wired; turn the camera off, on and round; switch from Wi-Fi to mobile data during the call; check that the four emoji are the same on both sides.
