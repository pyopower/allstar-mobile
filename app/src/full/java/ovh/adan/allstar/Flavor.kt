package ovh.adan.allstar

/** Full build (Android 7+): the platform TLS stack is fine. */
object Flavor {
    const val AUTO_CONNECT_DEFAULT = false
    fun tlsProvider(): java.security.Provider? = null
}
