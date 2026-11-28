package ovh.adan.allstar

import java.io.File

/** Red/green front LED of Concox/Inrico PoC radios (T298S…) through /dev/led_custom. Elsewhere it does not
 *  exist and the notification light (setLights) is used instead. */
object LedCustom {
    @JvmStatic private external fun set(green: Int, on: Int): Int

    val available: Boolean by lazy {
        val f = File("/dev/led_custom")
        f.exists() && f.canWrite() && try { System.loadLibrary("ledcustom"); true } catch (_: Throwable) { false }
    }

    /** color 0 = off; otherwise the LED for it (green for the receive colour, red for anything else). */
    fun show(color: Int, rxColor: Int) {
        if (!available) return
        runCatching {
            val g = set(1, if (color != 0 && color == rxColor) 1 else 0)
            val r = set(0, if (color != 0 && color != rxColor) 1 else 0)
            android.util.Log.i("AslLed", "color=${Integer.toHexString(color)} ioctl green=$g red=$r")
        }
    }
}
