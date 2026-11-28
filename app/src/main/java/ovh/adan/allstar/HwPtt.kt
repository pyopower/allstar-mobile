package ovh.adan.allstar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import ovh.adan.allstar.data.PttMode

/**
 * Hardware PTT of PoC radios and rugged phones.
 *  - The key the user assigns in Settings (any key code): works with the app on screen, and with the
 *    optional accessibility service also minimised or with the screen off.
 *  - The system broadcasts PoC firmwares send for their PTT key. Android 8+ does not deliver them to
 *    the manifest receiver, so they are also registered here while a node connection is up.
 */
object HwPtt {
    val DOWN_ACTIONS = listOf("android.intent.action.PTT.down", "com.android.intent.PTT.down",
        "android.intent.action.PTT_DOWN", "com.inrico.ptt.down", "com.runbo.ptt.down", "com.runbo.ptt.key.down",
        "com.zello.ptt.down", "com.sonim.intent.action.PTT_KEY_DOWN", "ovh.adan.allstar.PTT_DOWN")
    val UP_ACTIONS = listOf("android.intent.action.PTT.up", "com.android.intent.PTT.up",
        "android.intent.action.PTT_UP", "com.inrico.ptt.up", "com.runbo.ptt.up", "com.runbo.ptt.key.up",
        "com.zello.ptt.up", "com.sonim.intent.action.PTT_KEY_UP", "ovh.adan.allstar.PTT_UP")
    /** MeiG systems (Hytera P50…): every key as a broadcast, extras keycode + action (0 down / 1 up). */
    const val MEIG_KEY = "com.meigsmart.meigkeyaccessibility.onkeyevent"

    private var rx: BroadcastReceiver? = null
    @Volatile private var keyDown = false
    @Volatile private var lastBroadcastMs = 0L
    @Volatile private var keyMs = 0L
    @Volatile private var meigK = -1
    @Volatile private var meigMs = 0L

    /** Listen to the PoC broadcasts only while connected (or connecting) to a node. */
    fun update(ctx: Context, connected: Boolean) {
        val app = ctx.applicationContext
        if (!connected) { rx?.let { runCatching { app.unregisterReceiver(it) } }; rx = null; return }
        if (rx != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { onBroadcast(app, i ?: return) }
        }
        val f = IntentFilter().apply { (DOWN_ACTIONS + UP_ACTIONS + MEIG_KEY).forEach { addAction(it) } }
        runCatching {
            // they come from the manufacturer's PTT service, another app
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, f, Context.RECEIVER_EXPORTED)
            else @Suppress("UnspecifiedRegisterReceiverFlag") app.registerReceiver(r, f)
            rx = r
        }
    }

    /** From the dynamic receiver and from the manifest one (both may get the same broadcast). */
    fun onBroadcast(ctx: Context, i: Intent) {
        val a = i.action ?: return
        if (a == MEIG_KEY) { meig(ctx, i); return }
        val down = a in DOWN_ACTIONS
        if (!down && a !in UP_ACTIONS) return
        // the same press can arrive twice (manifest + dynamic receiver, or two action names)
        val now = SystemClock.elapsedRealtime()
        if (now - lastBroadcastMs < 150 && down == Radio.state.value.tx) return
        lastBroadcastMs = now
        Radio.init(ctx)
        press(down)
    }

    /** MeiG sends every key: the one that arrives together with the assigned PTT key is learnt as the PTT. */
    private fun meig(ctx: Context, i: Intent) {
        val k = i.getIntExtra("keycode", -1)
        val isDown = i.getIntExtra("action", -1) == 0
        Radio.init(ctx)
        val prefs = Radio.prefs
        if (k >= 0 && k == prefs.hwPttAviso) { press(isDown); return }
        if (isDown) { meigK = k; meigMs = SystemClock.elapsedRealtime(); learnAviso() }
    }

    private fun learnAviso() {
        if (meigK < 0 || kotlin.math.abs(meigMs - keyMs) > 400) return
        if (Radio.prefs.hwPttAviso != meigK) Radio.prefs.hwPttAviso = meigK
    }

    /**
     * The assigned PTT key, from the activity (screen on) or the accessibility service.
     * Returns true when the key is ours (it is then consumed: no volume change, nothing opens).
     */
    fun onKey(e: KeyEvent): Boolean {
        val key = Radio.prefs.hwPttKey
        if (key < 0 || e.keyCode != key) return false
        when (e.action) {
            KeyEvent.ACTION_DOWN -> if (e.repeatCount == 0 && !keyDown) {
                keyDown = true; keyMs = SystemClock.elapsedRealtime(); learnAviso(); press(true)
            }
            KeyEvent.ACTION_UP -> if (keyDown) { keyDown = false; press(false) }
        }
        return true
    }

    /** Down/up of any hardware PTT, following the PTT mode (hold, or one press on / one press off). */
    fun press(down: Boolean) {
        if (Radio.state.value.conn != Conn.CONNECTED) return
        if (Radio.prefs.pttMode == PttMode.HOLD) { if (down) Radio.pttDown() else Radio.pttUp() }
        else if (down) Radio.togglePtt()
    }

    fun keyName(code: Int): String =
        if (code < 0) "—" else KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_") + " ($code)"

    /** Is the optional accessibility service switched on in Android settings? */
    fun accessibilityOn(ctx: Context): Boolean {
        val on = android.provider.Settings.Secure.getString(ctx.contentResolver,
            android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return on.split(':').any { it.equals("${ctx.packageName}/${PttAccessibilityService::class.java.name}", true) }
    }
}
