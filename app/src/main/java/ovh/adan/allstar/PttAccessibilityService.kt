package ovh.adan.allstar

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * OPTIONAL accessibility service (the user switches it on in Android settings): the PTT key assigned
 * in the app also works with the app minimised or the screen off. It only looks at that key, lets every
 * other key through and does not read the screen. It does nothing until the user has accepted the
 * in-app disclosure (AccDisclosure); switched on without it, it opens the app to show it.
 */
class PttAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        instance = this
        Radio.init(this)
        if (!Radio.prefs.accConsent) packageManager.getLaunchIntentForPackage(packageName)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            it.putExtra(AccDisclosure.EXTRA, true)
            runCatching { startActivity(it) }
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        Radio.init(this)
        if (!Radio.prefs.accConsent) return false
        // not connected: the key does whatever it normally does
        if (Radio.state.value.conn != Conn.CONNECTED) return false
        return HwPtt.onKey(event)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var instance: PttAccessibilityService? = null

        /** Switch the service off (Android 7+); false when it has to be done in the settings. */
        fun turnOff(): Boolean {
            val s = instance ?: return false
            if (Build.VERSION.SDK_INT < 24) return false
            s.disableSelf(); return true
        }
    }
}
