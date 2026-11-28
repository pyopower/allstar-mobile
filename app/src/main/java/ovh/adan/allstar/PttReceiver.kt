package ovh.adan.allstar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** PTT from hardware buttons / bridge apps (e.g. PTT Bridge, rugged phones) sent to this app. */
class PttReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = HwPtt.onBroadcast(context, intent)
}
