package ovh.adan.allstar

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps the process (network + audio) alive while a node connection is up. */
class LinkService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private val scope = CoroutineScope(Dispatchers.Main)
    private var watch: Job? = null
    /** Started by BOOT_COMPLETED: Android never lets such a service gain the microphone type. */
    private var fromBoot = false

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Lang.wrap(base))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            Radio.disconnect()
            return START_NOT_STICKY
        }
        instance = this
        if (intent?.action == ACTION_BOOT) fromBoot = true
        createChannel()
        enterForeground()
        acquireLocks()
        if (intent?.action == ACTION_BOOT) bootConnect()
        if (watch == null) watch = scope.launch {
            Radio.state.map { Triple(it.conn, it.rx, it.tx) }.distinctUntilChanged().collect {
                updateLed()
                // Once disconnected the service is being stopped: posting now would leave an orphan
                // (non-foreground, ongoing) notification behind after the service is gone.
                if (it.first != Conn.DISCONNECTED && instance === this@LinkService)
                    nm().notify(NOTIF_ID, buildNotification(Radio.state.value))
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Android 14+ forbids microphone/media foreground services started from the background
     * (phone boot), so those start as "specialUse" (listen only) and gain the microphone type
     * the next time the app is on screen.
     */
    fun enterForeground() {
        val micOk = Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val types = when {
            Build.VERSION.SDK_INT >= 34 && !Radio.uiVisible -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            Build.VERSION.SDK_INT >= 30 ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or (if (micOk) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
            else -> 0
        }
        runCatching { foreground(types) }
            .onFailure { android.util.Log.w("LinkService", "startForeground types=$types failed", it); if (types != 0 && Build.VERSION.SDK_INT >= 34)
                foreground(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) }
    }

    private fun foreground(types: Int) {
        val n = buildNotification(Radio.state.value)
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, types) else startForeground(NOTIF_ID, n)
    }

    private fun nm() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    // ---- RX / TX LED ----
    /** Red transmitting, green receiving, off when idle: for a PoC on the belt with the screen off.
     *  Inrico/Concox PoCs (T298S…) have their own LED device; elsewhere it is asked through the
     *  notification (setLights), which only phones up to Android 7 honour, and only with the screen off. */
    private var ledColor = 0
    private fun updateLed() {
        val s = Radio.state.value
        val c = when {
            !Radio.prefs.led || s.conn != Conn.CONNECTED -> 0
            s.tx -> LED_TX
            s.rx -> LED_RX
            else -> 0
        }
        if (c == ledColor) return
        ledColor = c
        if (LedCustom.available) LedCustom.show(c, LED_RX)
        else if (Build.VERSION.SDK_INT < 26 && instance === this && s.conn != Conn.DISCONNECTED) nm().notify(NOTIF_ID, buildNotification(s))
    }

    /** After boot: wait for a working network, then connect to the last used node. */
    private fun bootConnect() {
        val p = Radio.prefs.activeProfile ?: return stopSelf()
        scope.launch {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            for (i in 0 until 90) {
                val ok = if (Build.VERSION.SDK_INT >= 23)
                    cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
                else @Suppress("DEPRECATION") cm.activeNetworkInfo?.isConnected == true
                if (ok) break
                kotlinx.coroutines.delay(2000)
            }
            Radio.autoConnect(p)
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        watch?.cancel()
        if (LedCustom.available) LedCustom.show(0, LED_RX)
        ledColor = 0
        @Suppress("DEPRECATION") stopForeground(true)
        nm().cancel(NOTIF_ID)
        runCatching { wake?.release() }
        runCatching { wifi?.release() }
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        if (wake == null) wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AllStarMobile:link").apply { setReferenceCounted(false); acquire() }
        if (wifi == null) {
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(mode, "AllStarMobile:link").apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = nm()
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun buildNotification(s: RadioState): Notification {
        val imm = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: Intent()
        val open = PendingIntent.getActivity(this, 0, launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), imm)
        val disc = PendingIntent.getService(this, 1, Intent(this, LinkService::class.java).setAction(ACTION_DISCONNECT), imm)
        val node = s.profile?.node.orEmpty()
        val text = when {
            s.tx -> getString(R.string.status_tx)
            s.rx -> getString(R.string.status_rx)
            s.conn == Conn.CONNECTED -> getString(R.string.status_connected)
            else -> getString(R.string.status_connecting)
        }
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        @Suppress("DEPRECATION")
        return b.setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(getString(R.string.notif_title, node))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .apply { if (Build.VERSION.SDK_INT >= 21) setCategory(Notification.CATEGORY_CALL) }
            .addAction(0, getString(R.string.disconnect), disc)
            // 0 ms off = steady (only honoured up to Android 7, by devices with a notification LED)
            .apply { if (ledColor != 0 && !LedCustom.available) setLights(ledColor, 1000, 0) }
            .build()
    }

    companion object {
        private const val CHANNEL = "link"
        private const val NOTIF_ID = 1
        private const val LED_TX = 0xFFFF0000.toInt()
        private const val LED_RX = 0xFF00FF00.toInt()
        private const val ACTION_DISCONNECT = "ovh.adan.allstar.DISCONNECT"
        const val ACTION_BOOT = "ovh.adan.allstar.BOOT"
        @Volatile private var instance: LinkService? = null

        /** Start the service, or just refresh its foreground types if it is already running. */
        fun start(ctx: Context) {
            instance?.let { s ->
                if (s.fromBoot && Radio.uiVisible && Build.VERSION.SDK_INT >= 34) {
                    // re-create it from the visible app so it may use the microphone; the IAX
                    // connection lives in Radio and is not affected
                    ctx.stopService(Intent(ctx, LinkService::class.java))
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        if (Radio.state.value.conn != Conn.DISCONNECTED && instance == null)
                            startFg(ctx, Intent(ctx, LinkService::class.java))
                    }, 400)
                } else s.enterForeground()
                return
            }
            startFg(ctx, Intent(ctx, LinkService::class.java))
        }

        fun startOnBoot(ctx: Context) =
            startFg(ctx, Intent(ctx, LinkService::class.java).setAction(ACTION_BOOT))
        private fun startFg(ctx: Context, i: Intent) {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, LinkService::class.java)) }
    }
}
