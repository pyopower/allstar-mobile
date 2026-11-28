package ovh.adan.allstar

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import ovh.adan.allstar.data.NodeInfo
import ovh.adan.allstar.data.Profile
import ovh.adan.allstar.data.PttMode
import ovh.adan.allstar.data.SetupLink

/**
 * Mobile ASL Client Lite: the same client (IAX core, links, PTT, LED) with a minimal Views UI for PoC
 * radios with Android 4.4+ and small screens (240x320). No Compose, no androidx.
 * Screens: radio (status, node picker, PTT), nodes (search, favourites), settings, profile.
 * Everything works with the D-pad and the radio keypad; the keypad types a node number or DTMF.
 */
class LiteActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private val prefs get() = Radio.prefs
    private var screen = "radio"
    private var learn = false
    private var editing: Profile? = null
    private var pendingConnect: Profile? = null

    // radio screen views
    private var vStatus: TextView? = null
    private var vMute: TextView? = null
    private var vBig: TextView? = null
    private var vWho: TextView? = null
    private var vVu: VuBar? = null
    private var vTarget: TextView? = null
    private var vLinks: TextView? = null
    private var vPtt: TextView? = null
    private var vPower: Button? = null
    private var targetIdx = 0
    private var dtmf = ""
    private var dtmfAt = 0L

    private val BG = Color.parseColor("#0B1220"); private val SURF = Color.parseColor("#141E33")
    private val INK = Color.parseColor("#E8EDF5"); private val MUTE = Color.parseColor("#8A97AD")
    private val RX = Color.parseColor("#2BD47D"); private val TX = Color.parseColor("#FF4D5E")
    private val IDLE = Color.parseColor("#3DA9FC"); private val STAR = Color.parseColor("#FFB020")

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Lang.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Radio.init(this)
        if (Build.VERSION.SDK_INT >= 23) {
            val want = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) want += Manifest.permission.POST_NOTIFICATIONS
            val missing = want.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
        }
        handleLink(intent)
        if (prefs.profiles.isEmpty() && editing == null) { editing = Profile(); screen = "profile" }
        show()
        if (savedInstanceState == null && prefs.autoConnect && Radio.state.value.conn == Conn.DISCONNECTED)
            prefs.activeProfile?.takeIf { it.isComplete }?.let { Radio.autoConnect(it) }
        h.post(tick)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleLink(intent); show() }

    /** mobileasl://add?… setup link (from tools/setup-node.sh): review it in the profile form. */
    private fun handleLink(i: Intent?) {
        if (i?.action != Intent.ACTION_VIEW) return
        SetupLink.parse(i.dataString)?.let { p ->
            val old = prefs.profiles.firstOrNull { it.host.equals(p.host, true) && it.username == p.username && it.node == p.node }
            editing = old?.let { p.copy(id = it.id, name = it.name, callsign = it.callsign) } ?: p
            screen = "profile"
        }
    }

    override fun onStart() {
        super.onStart()
        Radio.uiVisible = true
        if (Radio.state.value.conn != Conn.DISCONNECTED) LinkService.start(this)
    }
    override fun onStop() { Radio.uiVisible = false; super.onStop() }
    override fun onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy() }
    override fun onResume() { super.onResume(); if (screen == "settings") show() }   // accessibility state

    private fun show() {
        vStatus = null; vMute = null; vBig = null; vWho = null; vVu = null; vTarget = null; vLinks = null; vPtt = null; vPower = null
        val v = when (screen) {
            "settings" -> settingsView()
            "nodes" -> nodesView()
            "profile" -> profileView(editing ?: Profile())
            else -> radioView()
        }
        // Android 15+ draws under the system bars: a frame leaves room for them
        setContentView(FrameLayout(this).apply { fitsSystemWindows = true; setBackgroundColor(BG); addView(v) })
        refresh()
    }

    // ---------------------------------------------------------------- state polling

    private val tick = object : Runnable {
        override fun run() { refresh(); h.postDelayed(this, 150) }
    }

    private fun refresh() {
        val s = Radio.state.value
        val busy = s.tx || s.rx
        if (prefs.keepScreenOn || busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        vVu?.setLevel(if (s.tx) s.txLevel else if (s.conn == Conn.CONNECTED) s.rxLevel else -90f, if (s.tx) TX else RX)
        val st = vStatus ?: return
        val p = s.profile.takeIf { s.conn != Conn.DISCONNECTED } ?: prefs.activeProfile
        set(st, "● " + listOfNotNull(p?.node, p?.callsign).filter { it.isNotBlank() }.joinToString(" · "),
            when (s.conn) { Conn.CONNECTED -> RX; Conn.CONNECTING -> STAR; else -> MUTE })
        vMute?.let { m ->
            val off = s.muted || s.inCall
            set(m, "MUTE", if (off) BG else MUTE)
            if (m.tag != off) { m.tag = off; (m.background as? GradientDrawable)?.apply { setColor(if (off) STAR else BG); setStroke(maxOf(1, dp(1)), if (off) STAR else MUTE) } }
            m.visibility = if (s.conn == Conn.DISCONNECTED) View.INVISIBLE else View.VISIBLE
        }
        val now = SystemClock.elapsedRealtime()
        val txSecs = ((now - s.txStartedAt) / 1000).coerceAtLeast(0)
        val totLeft = if (s.tx && s.txEndsAt > 0L) ((s.txEndsAt - now + 999) / 1000).coerceAtLeast(0) else -1L
        vBig?.let { b ->
            when {
                s.conn == Conn.DISCONNECTED -> set(b, getString(R.string.status_disconnected), MUTE)
                s.conn == Conn.CONNECTING -> set(b, getString(R.string.status_connecting), STAR)
                totLeft >= 0 -> set(b, "TOT $totLeft", STAR)
                s.tx -> set(b, "TX %d:%02d".format(txSecs / 60, txSecs % 60), TX)
                s.rx -> set(b, "RX", RX)
                else -> set(b, getString(R.string.status_connected), IDLE)
            }
        }
        vWho?.let { w ->
            val cidFresh = s.cidCall != null && System.currentTimeMillis() - s.cidAt < 15_000
            set(w, when {
                dtmf.isNotEmpty() -> ""
                s.conn != Conn.CONNECTED -> s.reason.orEmpty()
                s.rx && cidFresh -> s.cidCall!!
                s.talkers.isNotEmpty() && !s.tx -> s.talkers.joinToString(", ") { Radio.describe(it) }
                s.cidCall != null -> getString(R.string.cid_last, s.cidCall,
                    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(s.cidAt)))
                else -> ""
            }, if (s.conn == Conn.CONNECTED || s.conn == Conn.CONNECTING) INK else TX)
        }
        vTarget?.let { t ->
            if (dtmf.isNotEmpty()) { set(t, dtmf + "\n" + getString(R.string.poc_dtmf_hint), STAR); return@let }
            val list = choices(s)
            if (targetIdx >= list.size) targetIdx = 0
            val n = list.getOrNull(targetIdx)
            if (n == null) set(t, getString(R.string.poc_no_nodes), MUTE)
            else {
                val info = Radio.directory.lookup(n)
                val linked = s.links.any { it.number == n }
                val sub = listOfNotNull(if (linked) getString(R.string.poc_linked) else null,
                    info?.callsign?.takeIf { it.isNotBlank() }, info?.location?.takeIf { it.isNotBlank() }).joinToString(" · ")
                set(t, n + if (sub.isNotEmpty()) "\n$sub" else "", when { n in s.talkers -> RX; linked -> IDLE; else -> INK })
            }
        }
        vLinks?.let { l ->
            set(l, if (s.conn != Conn.CONNECTED) "" else if (s.links.isEmpty()) getString(R.string.no_links)
                else getString(R.string.poc_links, s.links.size, s.links.joinToString("  ") { it.number }))
        }
        vPtt?.let { b ->
            val hold = prefs.pttMode == PttMode.HOLD
            set(b, when {
                s.conn != Conn.CONNECTED -> "PTT"
                s.tx -> "PTT · " + getString(if (hold) R.string.release_to_listen else R.string.tap_to_stop)
                else -> "PTT · " + getString(if (hold) R.string.hold_to_talk else R.string.tap_to_talk)
            }, if (s.conn == Conn.CONNECTED) INK else MUTE)
            val c = if (s.tx) TX else if (s.rx) Color.parseColor("#123826") else SURF
            if (b.getTag(R.id.lite_bg) != c) { b.setTag(R.id.lite_bg, c); (b.background as? GradientDrawable)?.setColor(c) }
        }
        vPower?.let { pw ->
            val t = getString(if (s.conn == Conn.DISCONNECTED) R.string.connect else R.string.lite_exit)
            if (pw.text.toString() != t) pw.text = t
        }
    }

    /** Linked first, then favourites and recents. */
    private fun choices(s: RadioState) = (s.links.map { it.number } + prefs.favorites.sorted() + prefs.recents).distinct()

    private fun set(v: TextView, t: String, fg: Int? = null) {
        if (v.text.toString() != t) v.text = t
        if (fg != null && v.currentTextColor != fg) v.setTextColor(fg)
    }

    // ---------------------------------------------------------------- radio screen

    private fun radioView(): View {
        val root = col().apply { setPadding(dp(6), dp(4), dp(6), dp(4)) }
        val top = row()
        vStatus = text("", 13f, MUTE, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }
            .also { top.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)) }
        vMute = text("MUTE", 11f, MUTE, bold = true).apply {
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setStroke(maxOf(1, dp(1)), MUTE); setColor(BG) }
            setOnClickListener { if (!Radio.state.value.inCall) Radio.toggleMute(); refresh() }
            isFocusable = false   // does not steal the keys' focus
        }.also { top.addView(it) }
        root.addView(top, lp(match = true))
        vBig = text("", 30f, IDLE, bold = true).apply { gravity = Gravity.CENTER; setSingleLine() }
            .also { root.addView(it, lp(match = true, top = 4)) }
        vWho = text("", 13f, INK).apply { gravity = Gravity.CENTER; marquee(this) }.also { root.addView(it, lp(match = true)) }
        vVu = VuBar(this).also { root.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6)).apply { setMargins(dp(40), dp(4), dp(40), dp(4)) }) }
        // node picker: ◀ [node] ▶ — OK on it = link / monitor / unlink
        val pick = row()
        pick.addView(button("◀") { step(-1) }.apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f) }, LinearLayout.LayoutParams(dp(44), LinearLayout.LayoutParams.MATCH_PARENT))
        vTarget = text("", 15f, INK, bold = true).apply {
            gravity = Gravity.CENTER; setPadding(dp(4), dp(6), dp(4), dp(6)); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            background = focusBg(SURF); isFocusable = true; isClickable = true
            setOnClickListener {
                val n = choices(Radio.state.value).getOrNull(targetIdx)
                if (n == null) { screen = "nodes"; show() } else nodeActions(n)
            }
        }
        pick.addView(vTarget, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        pick.addView(button("▶") { step(1) }.apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f) }, LinearLayout.LayoutParams(dp(44), LinearLayout.LayoutParams.MATCH_PARENT))
        root.addView(pick, lp(match = true, top = 2))
        vLinks = text("", 11f, MUTE).apply { marquee(this) }.also { root.addView(it, lp(match = true, top = 2)) }
        // PTT: touch, or OK while it has the focus
        vPtt = text("PTT", 14f, INK, bold = true).apply {
            gravity = Gravity.CENTER; isFocusable = true
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setStroke(dp(2), IDLE); setColor(SURF) }
            setOnTouchListener { _, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> HwPtt.press(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> HwPtt.press(false)
                }
                true
            }
            setOnKeyListener { _, code, e ->
                if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER) return@setOnKeyListener false
                if (dtmf.isNotEmpty()) return@setOnKeyListener false
                if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) HwPtt.press(true)
                else if (e.action == KeyEvent.ACTION_UP) HwPtt.press(false)
                true
            }
            setOnFocusChangeListener { v, f -> (v.background as? GradientDrawable)?.setStroke(dp(if (f) 3 else 2), if (f) STAR else IDLE) }
        }
        // fills the free space; smaller when a hardware PTT key is assigned
        vPtt?.minHeight = dp(if (prefs.hwPttKey >= 0) 40 else 56)
        root.addView(vPtt, if (prefs.hwPttKey >= 0) lp(match = true, top = 6)
            else LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(6) })
        if (prefs.hwPttKey >= 0) root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        val bar = row()
        vPower = button(getString(R.string.connect)) { power() }
        bar.addView(vPower, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f))
        bar.addView(button(getString(R.string.tab_nodes)) { screen = "nodes"; show() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(button(getString(R.string.tab_settings)) { screen = "settings"; show() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bar, lp(match = true, top = 4))
        h.post { vPtt?.requestFocus() }
        return root
    }

    private fun step(d: Int) {
        val n = choices(Radio.state.value).size
        if (n > 0) targetIdx = (targetIdx + d + n) % n
        refresh()
    }

    private fun power() {
        if (Radio.state.value.conn != Conn.DISCONNECTED) { exitApp(); return }
        val p = prefs.activeProfile
        when {
            p == null -> { editing = Profile(); screen = "profile"; show() }
            p.account && p.node.isBlank() -> { toast(getString(R.string.pick_node_first)); screen = "nodes"; show() }
            !p.isComplete -> { editing = p; screen = "profile"; show() }
            Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> {
                pendingConnect = p; requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
            }
            else -> Radio.connect(p)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2) pendingConnect?.let { Radio.connect(it) }
        pendingConnect = null
    }

    /** Link / monitor / unlink one node (a list: easy with the D-pad), plus favourite and, on an account, call it. */
    private fun nodeActions(n: String) {
        val s = Radio.state.value
        val up = s.conn == Conn.CONNECTED
        val linked = s.links.any { it.number == n }
        val fav = n in prefs.favorites
        val items = mutableListOf<Pair<String, () -> Unit>>()
        if (up && linked) items += getString(R.string.unlink) to { Radio.unlinkNode(n) }
        if (up && !linked) {
            items += getString(R.string.link_tx) to { Radio.linkNode(n) }
            items += getString(R.string.link_monitor) to { Radio.linkNode(n, monitorOnly = true) }
        }
        prefs.activeProfile?.takeIf { it.account }?.let { acc ->
            items += getString(R.string.call_node) to {
                val p = acc.copy(node = n)
                prefs.profiles = prefs.profiles.map { if (it.id == p.id) p else it }
                if (Radio.state.value.conn != Conn.DISCONNECTED) Radio.disconnect()
                h.postDelayed({ Radio.connect(p) }, 600)
            }
        }
        items += getString(if (fav) R.string.lite_fav_remove else R.string.lite_fav_add) to {
            Radio.directory.rememberEchoLink(n)
            prefs.favorites = if (fav) prefs.favorites - n else prefs.favorites + n
            if (screen == "nodes") show()
        }
        val title = Radio.describe(n)
        AlertDialog.Builder(this).setTitle(if (!up && !prefs.activeProfile?.account.orFalse()) "$title\n(${getString(R.string.connect_first)})" else title)
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second(); if (screen == "nodes" && i < items.size - 1) { screen = "radio"; show() } }
            .setNegativeButton(R.string.cancel, null).show()
    }
    private fun Boolean?.orFalse() = this == true

    // ---------------------------------------------------------------- nodes

    private var lastQuery = ""
    private fun nodesView(): View {
        val root = col().apply { setPadding(dp(8), dp(6), dp(8), dp(6)) }
        root.addView(button("◀ " + getString(R.string.tab_radio)) { screen = "radio"; show() }, lp(match = true))
        val q = field(getString(R.string.search_hint), lastQuery, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        val list = col()
        fun fill(query: String) {
            list.removeAllViews()
            val t = query.trim()
            if (t.isEmpty()) {
                val favs = prefs.favorites.sorted(); val rec = prefs.recents.filter { it !in favs }
                if (favs.isNotEmpty()) list.addView(text(getString(R.string.favorites).uppercase(), 11f, MUTE, bold = true), lp(top = 6))
                favs.forEach { list.addView(nodeRow(it, Radio.directory.lookup(it)), lp(match = true, top = 2)) }
                if (rec.isNotEmpty()) list.addView(text(getString(R.string.recents).uppercase(), 11f, MUTE, bold = true), lp(top = 6))
                rec.forEach { list.addView(nodeRow(it, Radio.directory.lookup(it)), lp(match = true, top = 2)) }
                if (favs.isEmpty() && rec.isEmpty()) list.addView(text(getString(R.string.no_favorites), 12f, MUTE), lp(top = 6))
                return
            }
            val direct = Radio.directory.directCandidates(t)
            val found = Radio.directory.search(t, 40)
            direct.forEach { list.addView(nodeRow(it, null), lp(match = true, top = 2)) }
            found.forEach { list.addView(nodeRow(it.number, it), lp(match = true, top = 2)) }
            if (direct.isEmpty() && found.isEmpty()) list.addView(text(
                if (Radio.directory.nodes.value.isEmpty()) getString(R.string.loading_nodes) else getString(R.string.no_results), 12f, MUTE), lp(top = 6))
        }
        val go = row()
        go.addView(q, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        go.addView(button(getString(R.string.lite_search)) { hideKeyboard(); lastQuery = q.text.toString(); fill(lastQuery) })
        q.setOnEditorActionListener { _, _, _ -> hideKeyboard(); lastQuery = q.text.toString(); fill(lastQuery); true }
        root.addView(go, lp(match = true, top = 4))
        root.addView(list, lp(match = true))
        fill(lastQuery)
        return ScrollView(this).apply { setBackgroundColor(BG); addView(root) }
    }

    private fun nodeRow(n: String, info: NodeInfo?): View {
        val s = Radio.state.value
        val linked = s.links.any { it.number == n }
        val sub = listOfNotNull(info?.callsign, info?.description, info?.location).filter { it.isNotBlank() }.joinToString(" · ")
        return button((if (n in prefs.favorites) "★ " else "") + n + (if (linked) "  (" + getString(R.string.poc_linked) + ")" else "") +
            if (sub.isNotEmpty()) "\n$sub" else "") { nodeActions(n) }.apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }
    }

    // ---------------------------------------------------------------- settings

    private fun settingsView(): View {
        val root = col().apply { setPadding(dp(8), dp(6), dp(8), dp(6)) }
        root.addView(button("◀ " + getString(R.string.tab_radio)) { screen = "radio"; show() }, lp(match = true))

        root.addView(head(getString(R.string.profiles)))
        val active = prefs.activeProfile
        prefs.profiles.forEach { p ->
            val r = row()
            r.addView(button((if (p.id == active?.id) "> " else "") + p.title + "\n" + getString(if (p.account) R.string.kind_account else R.string.kind_node)) {
                if (Radio.state.value.conn != Conn.DISCONNECTED && p.id != active?.id) { toast(getString(R.string.lite_disconnect_first)); return@button }
                prefs.activeProfileId = p.id; show()
            }.apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(button(getString(R.string.edit_profile)) { editing = p; screen = "profile"; show() })
            root.addView(r, lp(match = true, top = 2))
        }
        root.addView(button("+ " + getString(R.string.add_profile)) { editing = Profile(); screen = "profile"; show() }, lp(match = true, top = 2))

        root.addView(head(getString(R.string.ptt)))
        root.addView(check(getString(R.string.ptt_toggle), prefs.pttMode == PttMode.TOGGLE) { prefs.pttMode = if (it) PttMode.TOGGLE else PttMode.HOLD })
        root.addView(text(getString(R.string.hw_ptt) + ": " + (if (learn) getString(R.string.hw_ptt_press) else HwPtt.keyName(prefs.hwPttKey)), 13f, if (learn) STAR else INK), lp(top = 4))
        val kr = row()
        kr.addView(button(getString(if (learn) R.string.cancel else R.string.hw_ptt_assign)) { learn = !learn; show() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (prefs.hwPttKey >= 0) kr.addView(button(getString(R.string.hw_ptt_clear)) { prefs.hwPttKey = -1; prefs.hwPttAviso = -1; show() },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(kr, lp(match = true))
        if (prefs.hwPttKey >= 0) {
            val on = HwPtt.accessibilityOn(this)
            root.addView(text(getString(R.string.hw_ptt_bg) + ": " + getString(if (on) R.string.hw_ptt_bg_on else R.string.hw_ptt_bg_off), 12f, MUTE), lp(top = 2))
            root.addView(button(getString(if (on) R.string.hw_ptt_bg_settings else R.string.hw_ptt_bg_enable)) {
                if (on) openAccessibility() else askAccessibility()
            }, lp(match = true))
        }
        root.addView(text(getString(R.string.hw_ptt_sub), 11f, MUTE), lp(top = 2))
        root.addView(check(getString(R.string.volume_ptt), prefs.volumeKeyPtt) { prefs.volumeKeyPtt = it })
        if (Build.VERSION.SDK_INT >= 21) root.addView(check(getString(R.string.bt_ptt), prefs.btPtt) { prefs.btPtt = it; Radio.updateBtPtt() })
        root.addView(check(getString(R.string.cid_send), prefs.sendCallerId) { prefs.sendCallerId = it })
        root.addView(text(getString(R.string.tx_timeout), 13f, INK), lp(top = 4))
        val tots = listOf(60, 120, 180, 300, 600)
        root.addView(spinner(tots.map { "$it s" }, tots.indexOf(prefs.txTimeoutSec).coerceAtLeast(2)) { prefs.txTimeoutSec = tots[it] }, lp(match = true))

        root.addView(head(getString(R.string.lite_device)))
        root.addView(check(getString(R.string.led), prefs.led) { prefs.led = it })
        root.addView(text(getString(R.string.led_sub), 11f, MUTE))
        root.addView(check(getString(R.string.keep_screen), prefs.keepScreenOn) { prefs.keepScreenOn = it })
        root.addView(check(getString(R.string.auto_connect), prefs.autoConnect) { prefs.autoConnect = it })
        root.addView(check(getString(R.string.start_on_boot), prefs.startOnBoot) { prefs.startOnBoot = it })
        root.addView(text(getString(R.string.section_language), 13f, INK), lp(top = 4))
        val langs = listOf("" to getString(R.string.lang_system)) + Lang.OPTIONS
        val cur = Lang.code(this)
        root.addView(spinner(langs.map { it.second }, langs.indexOfFirst { it.first == cur }.coerceAtLeast(0)) { i ->
            if (langs[i].first != Lang.code(this)) { Lang.set(this, langs[i].first); recreate() }
        }, lp(match = true))

        root.addView(button(getString(R.string.quit)) { exitApp() }, lp(match = true, top = 10))
        root.addView(text("Mobile ASL Client ${BuildConfig.VERSION_NAME}\nby C31AG Adán", 11f, MUTE), lp(top = 6))
        return ScrollView(this).apply { setBackgroundColor(BG); addView(root) }
    }

    /** Salir: disconnect and close completely (opening the app again connects by itself). */
    private fun exitApp() {
        Radio.disconnect()
        LinkService.stop(this)
        finish()
        // killing the process at once could leave the service running and Android would revive it
        Handler(mainLooper).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 800)
    }

    private fun openAccessibility() = runCatching { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }

    /** Prominent disclosure and explicit consent before the accessibility settings (Google Play policy). */
    private fun askAccessibility() {
        AlertDialog.Builder(this).setTitle(R.string.acc_consent_title).setMessage(R.string.acc_disclosure)
            .setPositiveButton(R.string.acc_consent_ok) { _, _ -> prefs.accAsked = true; openAccessibility() }
            .setNegativeButton(R.string.acc_consent_no) { _, _ -> prefs.accAsked = true }
            .show()
    }

    // ---------------------------------------------------------------- profile form

    private fun profileView(p0: Profile): View {
        val root = col().apply { setPadding(dp(8), dp(6), dp(8), dp(6)) }
        var account = p0.account
        val isNew = prefs.profiles.none { it.id == p0.id }
        root.addView(text(getString(if (isNew) R.string.add_profile else R.string.edit_profile), 16f, INK, bold = true))
        val kinds = row()
        lateinit var bNode: Button; lateinit var bAcc: Button
        val nodeBox = col(); val accBox = col()
        fun mark() {
            bNode.text = (if (!account) "> " else "") + getString(R.string.kind_node)
            bAcc.text = (if (account) "> " else "") + getString(R.string.kind_account)
            nodeBox.visibility = if (account) View.GONE else View.VISIBLE
            accBox.visibility = if (account) View.VISIBLE else View.GONE
        }
        bNode = button("") { account = false; mark() }; bAcc = button("") { account = true; mark() }
        kinds.addView(bNode, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        kinds.addView(bAcc, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(kinds, lp(match = true, top = 4))
        val txt = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val caps = txt or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        val num = InputType.TYPE_CLASS_NUMBER
        val pw = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        fun labeled(box: LinearLayout, label: String, f: EditText): EditText { box.addView(text(label, 11f, MUTE), lp(top = 4)); box.addView(f, lp(match = true)); return f }
        val fHost = labeled(nodeBox, getString(R.string.f_host), field("", p0.host, txt or InputType.TYPE_TEXT_VARIATION_URI))
        val fPort = labeled(nodeBox, getString(R.string.f_port), field("", p0.port.toString(), num))
        val fUser = labeled(nodeBox, getString(R.string.f_user), field("", p0.username, txt))
        val fSecret = labeled(nodeBox, getString(R.string.f_secret), field("", if (p0.account) "" else p0.secret, pw))
        val fNode = labeled(nodeBox, getString(R.string.f_node), field("", if (p0.account) "" else p0.node, num))
        val fCall = labeled(nodeBox, getString(R.string.f_callsign), field("", if (p0.account) "" else p0.callsign, caps))
        val aCall = labeled(accBox, getString(R.string.f_callsign), field("", if (p0.account) p0.callsign else "", caps))
        val aPw = labeled(accBox, getString(R.string.f_portal_password), field("", if (p0.account) p0.secret else "", pw))
        val aNode = labeled(accBox, getString(R.string.f_target_node), field("", if (p0.account) p0.node else "", num))
        accBox.addView(text(getString(R.string.account_hint), 11f, MUTE), lp(top = 4))
        root.addView(nodeBox, lp(match = true)); root.addView(accBox, lp(match = true))
        mark()
        val btns = row()
        btns.addView(button(getString(R.string.save)) {
            hideKeyboard()
            val p = if (account) p0.copy(account = true, callsign = aCall.text.toString().trim().uppercase(), secret = aPw.text.toString(),
                    node = aNode.text.toString().trim(), host = "", username = "")
                else p0.copy(account = false, host = fHost.text.toString().trim(), port = fPort.text.toString().toIntOrNull() ?: 4569,
                    username = fUser.text.toString().trim(), secret = fSecret.text.toString(), node = fNode.text.toString().trim(),
                    callsign = fCall.text.toString().trim().uppercase())
            if (p.callsign.isBlank() || (!account && (p.host.isBlank() || p.username.isBlank() || p.node.isBlank())) ||
                (account && p.secret.isEmpty())) { toast(getString(R.string.lite_fill_all)); return@button }
            prefs.profiles = prefs.profiles.filter { it.id != p.id } + p
            if (prefs.activeProfileId == null || prefs.profiles.size == 1 || isNew) prefs.activeProfileId = p.id
            editing = null; screen = "radio"; show()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (!isNew) btns.addView(button(getString(R.string.delete)) {
            AlertDialog.Builder(this).setTitle(getString(R.string.delete_confirm, p0.title))
                .setPositiveButton(R.string.delete) { _, _ ->
                    prefs.profiles = prefs.profiles.filter { it.id != p0.id }; editing = null; screen = "settings"; show()
                }.setNegativeButton(R.string.cancel, null).show()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (prefs.profiles.isNotEmpty()) btns.addView(button(getString(R.string.cancel)) { hideKeyboard(); editing = null; screen = "settings"; show() },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(btns, lp(match = true, top = 8))
        return ScrollView(this).apply { setBackgroundColor(BG); addView(root) }
    }

    // ---------------------------------------------------------------- keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        // Settings > hardware PTT > Assign: the next key becomes the PTT
        if (learn && code != KeyEvent.KEYCODE_POWER && code != KeyEvent.KEYCODE_HOME) {
            if (code == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_UP) { learn = false; show() }; return true }
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                prefs.hwPttKey = code; prefs.hwPttAviso = -1; learn = false
                toast(getString(R.string.hw_ptt_assigned, HwPtt.keyName(code))); show()
                // explain the accessibility service right away (prominent disclosure)
                if (!HwPtt.accessibilityOn(this)) askAccessibility()
            }
            return true
        }
        if (Radio.state.value.conn == Conn.CONNECTED && HwPtt.onKey(e)) return true
        if (prefs.volumeKeyPtt && code == KeyEvent.KEYCODE_VOLUME_DOWN && Radio.state.value.conn == Conn.CONNECTED) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) HwPtt.press(true)
            else if (e.action == KeyEvent.ACTION_UP) HwPtt.press(false)
            return true
        }
        if (screen == "radio" && keypad(e)) return true
        if (code == KeyEvent.KEYCODE_BACK && screen != "radio" && !(screen == "profile" && prefs.profiles.isEmpty())) {
            if (e.action == KeyEvent.ACTION_UP) { hideKeyboard(); editing = null; screen = if (screen == "profile") "settings" else "radio"; show() }
            return true
        }
        if (screen == "radio" && code == KeyEvent.KEYCODE_MENU) {
            if (e.action == KeyEvent.ACTION_UP) { screen = "settings"; show() }
            return true
        }
        // channel keys / knob on the radio screen: previous / next node
        if (screen == "radio" && (code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_CHANNEL_DOWN)) {
            if (e.action == KeyEvent.ACTION_DOWN) step(if (code == KeyEvent.KEYCODE_CHANNEL_UP) 1 else -1)
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    /** Radio keypad: digits, * and # build a node number or DTMF; OK / call sends, back / delete erases. */
    private fun keypad(e: KeyEvent): Boolean {
        val ch = when (e.keyCode) {
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> '0' + (e.keyCode - KeyEvent.KEYCODE_0)
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> '0' + (e.keyCode - KeyEvent.KEYCODE_NUMPAD_0)
            KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> '*'
            KeyEvent.KEYCODE_POUND -> '#'
            else -> null
        }
        val now = SystemClock.elapsedRealtime()
        if (dtmf.isNotEmpty() && now - dtmfAt > 20_000) dtmf = ""
        if (ch != null) {
            if (e.action == KeyEvent.ACTION_DOWN && dtmf.length < 16) { dtmf += ch; dtmfAt = now; refresh() }
            return true
        }
        if (dtmf.isEmpty()) return false
        when (e.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_CALL -> {
                if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                    val b = dtmf; dtmf = ""; refresh()
                    // a bare number is a node: ask what to do; anything with * or # goes out as DTMF
                    if (b.all { it.isDigit() }) nodeActions(b)
                    else if (Radio.state.value.conn == Conn.CONNECTED) Radio.dtmf(b)
                }
                return true
            }
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_CLEAR -> {
                if (e.action == KeyEvent.ACTION_DOWN) { dtmf = dtmf.dropLast(1); dtmfAt = now; refresh() }
                return true
            }
            KeyEvent.KEYCODE_ENDCALL -> { dtmf = ""; refresh(); return true }
        }
        return false
    }

    // ---------------------------------------------------------------- small helpers

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    private fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun lp(match: Boolean = false, top: Int = 0) = LinearLayout.LayoutParams(
        if (match) LinearLayout.LayoutParams.MATCH_PARENT else LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, size); setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun head(s: String) = text(s.uppercase(), 11f, STAR, bold = true).apply { setPadding(0, dp(10), 0, dp(2)) }
    private fun marquee(t: TextView) { t.setSingleLine(); t.ellipsize = TextUtils.TruncateAt.MARQUEE; t.marqueeRepeatLimit = -1; t.isSelected = true }
    private fun button(s: String, on: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setOnClickListener { on() }
    }
    /** Background with a visible frame when focused (D-pad). */
    private fun focusBg(fill: Int) = android.graphics.drawable.StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(fill); setStroke(dp(3), STAR) })
        addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(Color.parseColor("#22304D")) })
        addState(intArrayOf(), GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(fill) })
    }
    private fun field(hintTxt: String, value: String, type: Int) = EditText(this).apply {
        // setSingleLine() before inputType: after it, it would undo the password masking
        setSingleLine(); hint = hintTxt; setText(value); inputType = type; setTextColor(INK); setHintTextColor(MUTE)
        if (type and InputType.TYPE_TEXT_VARIATION_PASSWORD != 0)
            transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
    }
    private fun check(s: String, v: Boolean, on: (Boolean) -> Unit) = CheckBox(this).apply {
        text = s; isChecked = v; setTextColor(INK); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setOnCheckedChangeListener { _, c -> on(c) }
    }
    private fun spinner(items: List<String>, sel: Int, on: (Int) -> Unit) = Spinner(this).apply {
        adapter = ArrayAdapter(this@LiteActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(sel, false)
        onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) { if (pos != sel) on(pos) }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
    }
    private fun hideKeyboard() {
        val im = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        currentFocus?.let { im.hideSoftInputFromWindow(it.windowToken, 0) }
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}

/** Level bar: receive or transmit audio, -60..0 dB. */
private class VuBar(ctx: Context) : View(ctx) {
    private val bg = Paint().apply { color = Color.parseColor("#1C2840") }
    private val fg = Paint()
    private var frac = 0f
    fun setLevel(db: Float, color: Int) {
        val f = ((db + 60f) / 60f).coerceIn(0f, 1f)
        if (kotlin.math.abs(f - frac) < 0.02f && fg.color == color) return
        frac = f; fg.color = color; invalidate()
    }
    override fun onDraw(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
        c.drawRect(0f, 0f, width * frac, height.toFloat(), fg)
    }
}
