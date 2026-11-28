-keep class ovh.adan.allstar.** { *; }
# Conscrypt (modern TLS of the lite build on Android 4.4): JNI and reflection; it references
# platform classes of old Android versions that are not in the SDK
-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**
-dontwarn com.android.org.conscrypt.**
-dontwarn org.apache.harmony.xnet.provider.jsse.**
