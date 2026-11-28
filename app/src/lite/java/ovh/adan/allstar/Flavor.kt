package ovh.adan.allstar

/** Lite build: on Android 4.4 the platform TLS lacks the modern cipher suites (AES-GCM, ChaCha20)
 *  many servers require; Conscrypt brings them. Newer Android versions keep their own stack. */
object Flavor {
    /** A PoC is a radio: open it and it is on the air (the bottom button is "Exit", not "Disconnect"). */
    const val AUTO_CONNECT_DEFAULT = true
    fun tlsProvider(): java.security.Provider? =
        if (android.os.Build.VERSION.SDK_INT < 21) runCatching { org.conscrypt.Conscrypt.newProvider() }.getOrNull() else null
}
