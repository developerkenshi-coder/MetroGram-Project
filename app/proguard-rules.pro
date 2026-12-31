# TDLib: the native library finds these classes and their fields by name (JNI), so the whole binding stays as generated.
-keep class org.drinkless.tdlib.** { *; }

# okio (pulled in by lottie) mentions the JSR-305 annotation, which is not on the classpath; it is only a hint for tools.
-dontwarn javax.annotation.Nullable

# Calls: libmetrocalls.so finds WebRTC, its own JNI classes, their methods and fields by name.
-keep class org.webrtc.** { *; }
-keep class org.jni_zero.** { *; }
-keep class org.telegram.messenger.voip.** { *; }
-keep class com.metrowin.metrogram.call.NativeCall { *; }
-keep class com.metrowin.metrogram.call.CallEndpoint { *; }
-keep class * implements com.metrowin.metrogram.call.NativeCall$Listener { *; }
-keep class * implements com.metrowin.metrogram.call.NativeCall$GroupListener { *; }
