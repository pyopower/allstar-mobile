package ovh.adan.allstar

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * OPTIONAL accessibility service (the user switches it on in Android settings): the PTT key assigned
 * in the app also works with the app minimised or the screen off. It only looks at that key, lets every
 * other key through and does not read the screen.
 */
class PttAccessibilityService : AccessibilityService() {
    override fun onKeyEvent(event: KeyEvent): Boolean {
        Radio.init(this)
        // not connected: the key does whatever it normally does
        if (Radio.state.value.conn != Conn.CONNECTED) return false
        return HwPtt.onKey(event)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
