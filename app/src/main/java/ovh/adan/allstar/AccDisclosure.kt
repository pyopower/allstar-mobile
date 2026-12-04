package ovh.adan.allstar

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.provider.Settings

/**
 * Prominent disclosure of the AccessibilityService use (Google Play User Data policy): shown before
 * sending the user to the Android accessibility settings, and again if the service is switched on
 * from those settings without having accepted it here. Until accepted, the service ignores every key.
 */
object AccDisclosure {
    const val EXTRA = "ovh.adan.allstar.ACC_DISCLOSURE"

    /** The service asked for it (switched on without consent). */
    fun fromIntent(a: Activity, i: Intent?) {
        if (i?.getBooleanExtra(EXTRA, false) != true) return
        i.removeExtra(EXTRA)
        if (!Radio.prefs.accConsent) a.window.decorView.post { show(a) }
    }

    /** First time the app opens: the disclosure comes up by itself (Google Play wants it in the normal flow, not only in Settings). */
    fun firstRun(a: Activity) {
        if (Radio.prefs.accAsked || HwPtt.accessibilityOn(a)) return
        a.window.decorView.post { show(a) }
    }

    fun show(a: Activity) {
        if (a.isFinishing) return
        val on = HwPtt.accessibilityOn(a)
        AlertDialog.Builder(a)
            .setTitle(R.string.acc_consent_title)
            .setMessage(R.string.acc_disclosure)
            .setCancelable(false)
            .setPositiveButton(if (on) R.string.acc_consent_accept else R.string.acc_consent_ok) { _, _ ->
                Radio.prefs.accAsked = true
                Radio.prefs.accConsent = true
                if (!on) openSettings(a)
            }
            .setNegativeButton(R.string.acc_consent_no) { _, _ ->
                Radio.prefs.accAsked = true
                Radio.prefs.accConsent = false
                // already on: switch it off again (Android 7+ does it itself, older ones via the settings)
                if (on && !PttAccessibilityService.turnOff()) openSettings(a)
            }
            .show()
    }

    fun openSettings(a: Activity) { runCatching { a.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } }
}
