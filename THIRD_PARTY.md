# Third party notices

MetroGram is free software under the GNU General Public License version 3 (see `LICENSE`). It uses and ships the following.

## TDLib (Telegram Database Library)

The official Telegram library, built from source by `scripts/tdlib/build.sh` at the pinned commit `f10611ee1f03f91ddae8185483a1ccfd3d664668` (version 1.8.71).
Licence: Boost Software License 1.0. <https://github.com/tdlib/td>

No binary of a third party is downloaded or committed: the native library (`libtdjni.so`) and the Java binding (`Client.java`, `TdApi.java`) are generated and are not in git.

## OpenSSL

OpenSSL 3.5.10, linked statically into `libtdjni.so`, built from the source archive whose SHA-256 the script checks.
Licence: Apache License 2.0. <https://www.openssl.org>

## Calls: tgcalls, WebRTC and what they use

Built from source by `scripts/calls/build.sh`, every input pinned to a commit, into `libmetrocalls.so`; the Java classes of WebRTC are copied into the app. None of it is in git.

| Component | Licence |
| --- | --- |
| [tgcalls](https://github.com/TGX-Android/tgcalls) | LGPL-3.0 |
| [WebRTC](https://github.com/TGX-Android/webrtc), [libvpx](https://github.com/webmproject/libvpx), [libyuv](https://chromium.googlesource.com/libyuv/libyuv), [libsrtp](https://github.com/cisco/libsrtp), [Opus](https://github.com/xiph/opus), [rnnoise](https://github.com/xiph/rnnoise), jni_zero | BSD 3-Clause |
| [PFFFT](https://chromium.googlesource.com/chromium/src/third_party) | BSD-like (FFTPACK) |
| [Abseil](https://github.com/abseil/abseil-cpp) | Apache License 2.0 |
| [Telegram X](https://github.com/TGX-Android/Telegram-X): the CMake recipes, the model of the JNI bridge | GPL-3.0 |

OpenSSL (below) is linked into it too. The licence texts are in [`licenses/calls-libraries.txt`](licenses/calls-libraries.txt).

## ZXing

`com.google.zxing:core` 3.5.3, draws the QR codes (the login by QR, the profile, a shared proxy) and reads the QR code of another device or of a proxy from a photo.
Licence: Apache License 2.0. <https://github.com/zxing/zxing>

## AndroidX, Jetpack Compose, Kotlin, kotlinx.coroutines

The libraries of Google and JetBrains the interface is built on (`androidx.activity`, `androidx.core`, `androidx.lifecycle`, `androidx.compose.*`, `kotlinx-coroutines-android`, the Kotlin standard library).
Licence: Apache License 2.0.

## Custom Tabs (no library)

The option "links in a tab over the app" asks the browser for a Custom Tab with the documented extras of its protocol (`android.support.customtabs.extra.SESSION` and `...TOOLBAR_COLOR`, see `TgLinks`). `androidx.browser` (Apache License 2.0) is not used, so nothing new is shipped and no dependency is added to the verification file.

## Selawik (font)

`app/src/main/res/font/selawik_*.ttf` are Selawik Light, Regular and Semibold (`selawkl.ttf`, `selawk.ttf`, `selawksb.ttf` of release 1.01 of
<https://github.com/microsoft/Selawik>), unmodified, copyright 2015 Microsoft Corporation, used under the SIL Open Font License 1.1.
The licence text, with the reserved font name, is in [`licenses/Selawik-OFL-1.1.txt`](licenses/Selawik-OFL-1.1.txt).

Selawik stands in for Segoe WP, the Windows Phone typeface, which is proprietary and cannot be bundled: it has the metrics of Segoe UI, its successor.

## Code taken from MetroWinLauncher

The Windows Phone look (`app/src/main/java/com/metrowin/metrogram/ui`: text, buttons, text box, dialog, pivot, page turn, application bar, press effect), the encryption of the key
(`security`) and the Telegram client itself were written for the MetroWin launcher by the same author and are taken from it, under the same licence (GPL-3.0).
The accent colours are the 21 of Windows Phone 8.1, transcribed from the colour picker of the phone (Microsoft published them only as an image, so a shade may be off).

## Images

The app icon (a flat paper plane on the cyan of the Windows Phone palette) and the signs of the application bar (`Marks.kt`, path data) are drawings made for this project.
They are not the logo of Telegram. No other picture is shipped.

"Telegram" and its logo belong to Telegram FZ-LLC; MetroGram is an unofficial client that uses the public Telegram API.
