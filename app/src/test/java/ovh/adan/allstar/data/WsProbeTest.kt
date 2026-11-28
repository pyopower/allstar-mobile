package ovh.adan.allstar.data

import org.junit.Test

class WsProbeTest {
    @Test fun allmonStream() {
        val url = System.getenv("WS_URL") ?: return
        val got = mutableListOf<String>()
        val w = WebSocketLite(url, "test")
        Thread { Thread.sleep(6000); w.close() }.start()
        runCatching { w.run { got += it } }
        println("WSPROBE messages=${got.size} first=${got.firstOrNull()?.take(200)}")
        check(got.size >= 3)
    }
}
