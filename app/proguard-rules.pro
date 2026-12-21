# TDLib: the native library finds these classes and their fields by name (JNI), so the whole binding stays as generated.
-keep class org.drinkless.tdlib.** { *; }

# okio (pulled in by lottie) mentions the JSR-305 annotation, which is not on the classpath; it is only a hint for tools.
-dontwarn javax.annotation.Nullable
