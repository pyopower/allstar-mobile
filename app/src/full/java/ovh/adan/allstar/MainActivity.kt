package ovh.adan.allstar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ovh.adan.allstar.data.Profile
import ovh.adan.allstar.data.SetupLink
import ovh.adan.allstar.ui.AllStarTheme
import ovh.adan.allstar.ui.NodeSheet
import ovh.adan.allstar.ui.NodesScreen
import ovh.adan.allstar.ui.RadioScreen
import ovh.adan.allstar.ui.SettingsScreen
import ovh.adan.allstar.ui.PocKeys
import ovh.adan.allstar.ui.PocScreen
import ovh.adan.allstar.data.UiMode
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment

/** Small screen in both directions (PoC radios ~320x430 dp, not a phone at a large display size),
 *  no touchscreen, or a phone keypad. */
fun autoPoc(c: Configuration): Boolean =
    (c.smallestScreenWidthDp in 1..339 && maxOf(c.screenWidthDp, c.screenHeightDp) < 560) ||
        c.touchscreen == Configuration.TOUCHSCREEN_NOTOUCH || c.keyboard == Configuration.KEYBOARD_12KEY

class MainActivity : ComponentActivity() {
    private var pendingConnect: Profile? = null
    private var goToNodes: (() -> Unit)? = null
    /** Profile from a mobileasl:// setup link, waiting to be reviewed in Settings. */
    private var importRequest by mutableStateOf<Profile?>(null)

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) Toast.makeText(this, R.string.mic_needed, Toast.LENGTH_LONG).show()
        pendingConnect?.let { Radio.connect(it) }
        pendingConnect = null
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(Lang.wrap(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Radio.init(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        handleLink(intent)
        setContent { AllStarTheme { App() } }
        if (savedInstanceState == null && Radio.prefs.autoConnect && Radio.state.value.conn == Conn.DISCONNECTED) {
            Radio.prefs.activeProfile?.takeIf { it.isComplete }?.let { p ->
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    Radio.autoConnect(p)
                else connect(p)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Radio.uiVisible = true
        // started at boot as listen-only: now that the app is visible, add the microphone
        if (Radio.state.value.conn != Conn.DISCONNECTED) LinkService.start(this)
    }

    override fun onStop() {
        Radio.uiVisible = false
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    private fun handleLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        SetupLink.parse(intent.dataString)?.let { importRequest = mergeImport(it) }
    }

    /** Re-running the setup script on the same node updates the existing profile instead of duplicating it. */
    private fun mergeImport(p: Profile): Profile {
        val old = Radio.prefs.profiles.firstOrNull { it.host.equals(p.host, true) && it.username == p.username && it.node == p.node }
        return old?.let { p.copy(id = it.id, name = it.name, callsign = it.callsign) } ?: p
    }

    private fun connect(p: Profile) {
        if (p.account && p.node.isBlank()) {
            // nothing to call yet: pick a node in the Nodes tab
            android.widget.Toast.makeText(this, R.string.pick_node_first, android.widget.Toast.LENGTH_LONG).show()
            goToNodes?.invoke()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            Radio.connect(p)
        } else {
            pendingConnect = p
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        // Settings > hardware PTT key > Assign: the next key pressed becomes the PTT
        if (PocKeys.learnPtt) {
            if (code == KeyEvent.KEYCODE_BACK) { if (event.action == KeyEvent.ACTION_UP) PocKeys.learnPtt = false; return true }
            if (code != KeyEvent.KEYCODE_POWER && code != KeyEvent.KEYCODE_HOME) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    Radio.prefs.hwPttKey = code; Radio.prefs.hwPttAviso = -1; PocKeys.learnPtt = false
                    // explain the accessibility service right away (prominent disclosure, Google Play)
                    if (!HwPtt.accessibilityOn(this)) window.decorView.post { askAccessibility() }
                    Toast.makeText(this, getString(R.string.hw_ptt_assigned, HwPtt.keyName(code)), Toast.LENGTH_SHORT).show()
                }
                return true
            }
        }
        if (Radio.state.value.conn == Conn.CONNECTED && HwPtt.onKey(event)) return true
        if (Radio.prefs.volumeKeyPtt && code == KeyEvent.KEYCODE_VOLUME_DOWN && Radio.state.value.conn == Conn.CONNECTED) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (Radio.prefs.pttMode == ovh.adan.allstar.data.PttMode.HOLD) Radio.pttDown() else Radio.togglePtt()
            } else if (event.action == KeyEvent.ACTION_UP && Radio.prefs.pttMode == ovh.adan.allstar.data.PttMode.HOLD) {
                Radio.pttUp()
            }
            return true
        }
        if (pocRadioShown && pocKeypad(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** Prominent disclosure and explicit consent before the accessibility settings (Google Play policy). */
    private fun askAccessibility() {
        if (isFinishing) return
        android.app.AlertDialog.Builder(this)
            .setTitle(R.string.acc_consent_title)
            .setMessage(R.string.acc_disclosure)
            .setPositiveButton(R.string.acc_consent_ok) { _, _ ->
                Radio.prefs.accAsked = true
                runCatching { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
            .setNegativeButton(R.string.acc_consent_no) { _, _ -> Radio.prefs.accAsked = true }
            .show()
    }

    /** PoC main screen: the radio keypad types DTMF or a node number; OK / call sends, back / delete erases. */
    private var pocRadioShown = false
    private var pocKeyAt = 0L
    private fun pocKeypad(e: KeyEvent): Boolean {
        val ch = when (e.keyCode) {
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> '0' + (e.keyCode - KeyEvent.KEYCODE_0)
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> '0' + (e.keyCode - KeyEvent.KEYCODE_NUMPAD_0)
            KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> '*'
            KeyEvent.KEYCODE_POUND -> '#'
            else -> null
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - pocKeyAt > 20_000) PocKeys.buffer = ""          // forgotten half-typed number
        if (ch != null) {
            if (e.action == KeyEvent.ACTION_DOWN && PocKeys.buffer.length < 16) { PocKeys.buffer += ch; pocKeyAt = now }
            return true
        }
        if (PocKeys.buffer.isEmpty()) return false
        when (e.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_CALL -> {
                if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                    val b = PocKeys.buffer; PocKeys.buffer = ""
                    // a bare number is a node: ask what to do with it; anything with * or # goes out as DTMF
                    if (b.all { it.isDigit() }) PocKeys.actionsFor = b
                    else if (Radio.state.value.conn == Conn.CONNECTED) Radio.dtmf(b)
                }
                return true
            }
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_CLEAR -> {
                if (e.action == KeyEvent.ACTION_DOWN) { PocKeys.buffer = PocKeys.buffer.dropLast(1); pocKeyAt = now }
                return true
            }
            KeyEvent.KEYCODE_ENDCALL -> { PocKeys.buffer = ""; return true }
        }
        return false
    }

    /** PoC layout when chosen, or (automatic) on small screens and radios without touch / with a keypad. */
    private fun pocLayout(): Boolean = when (Radio.prefs.uiMode) {
        UiMode.POC -> true
        UiMode.NORMAL -> false
        UiMode.AUTO -> autoPoc(resources.configuration)
    }

    @Composable
    private fun App() {
        val state by Radio.state.collectAsStateWithLifecycle()
        var tab by rememberSaveable { mutableIntStateOf(0) }
        goToNodes = { tab = 1 }
        var version by remember { mutableIntStateOf(0) }       // bump to re-read prefs
        var openNode by remember { mutableStateOf<String?>(null) }
        var addRequest by remember { mutableStateOf<Profile?>(null) }
        val prefs = Radio.prefs
        // read prefs under `version` so changes recompose
        val profiles = remember(version) { prefs.profiles }
        val active = remember(version) { prefs.activeProfile }
        val favorites = remember(version) { prefs.favorites }
        val recents = remember(version, state.events.size) { prefs.recents }
        val pttMode = remember(version) { prefs.pttMode }

        LaunchedEffect(importRequest) {
            importRequest?.let { addRequest = it; tab = 2; importRequest = null }
        }

        LaunchedEffect(version) {
            if (prefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        val toggleFav: (String) -> Unit = { n ->
            Radio.directory.rememberEchoLink(n)
            prefs.favorites = if (n in prefs.favorites) prefs.favorites - n else prefs.favorites + n
            version++
        }

        val poc = remember(version) { pocLayout() }
        var pocPage by rememberSaveable { mutableIntStateOf(0) }
        pocRadioShown = poc && pocPage == 0 && openNode == null
        if (poc) {
            goToNodes = { pocPage = 1 }
            LaunchedEffect(addRequest) { if (addRequest != null) pocPage = 2 }
            if (pocPage != 0) BackHandler { pocPage = 0 }
            Scaffold(containerColor = MaterialTheme.colorScheme.background) { pad ->
                Box(Modifier.fillMaxSize().padding(pad)) {
                    if (pocPage == 0) PocScreen(state, active, favorites, recents, pttMode,
                        hwPtt = prefs.hwPttKey >= 0,
                        onConnect = { connect(it) }, onOpenNodes = { pocPage = 1 }, onOpenSettings = { pocPage = 2 },
                        onOpenNode = { openNode = it })
                    else Column(Modifier.fillMaxSize()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { pocPage = 0 }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close)) }
                            Text(stringResource(if (pocPage == 1) R.string.tab_nodes else R.string.tab_settings), style = MaterialTheme.typography.titleMedium)
                        }
                        Box(Modifier.weight(1f)) {
                            if (pocPage == 1) NodesScreen(state, favorites, recents, toggleFav) { openNode = it }
                            else Settings(profiles, addRequest, { addRequest = null }, version) { version++ }
                        }
                    }
                }
            }
        } else
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.CellTower, null) }, label = { Text(stringResource(R.string.tab_radio)) })
                    NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.TravelExplore, null) }, label = { Text(stringResource(R.string.tab_nodes)) })
                    NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Settings, null) }, label = { Text(stringResource(R.string.tab_settings)) })
                }
            },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad)) {
                when (tab) {
                    0 -> RadioScreen(state, profiles, active, pttMode,
                        onConnect = { connect(it) },
                        onSelectProfile = { prefs.activeProfileId = it.id; version++ },
                        onAddProfile = { tab = 2; addRequest = Profile() },
                        onOpenNode = { openNode = it })
                    1 -> NodesScreen(state, favorites, recents, toggleFav) { openNode = it }
                    2 -> Settings(profiles, addRequest, { addRequest = null }, version) { version++ }
                }
            }
        }

        openNode?.let { n ->
            NodeSheet(n, state, n in favorites, onToggleFavorite = { toggleFav(n) }, onDismiss = { openNode = null },
                onLinkRequested = { openNode = null; tab = 0; pocPage = 0 },
                onCallNode = if (active?.account == true) { num ->
                    val p = active.copy(node = num)
                    prefs.profiles = prefs.profiles.map { if (it.id == p.id) p else it }
                    version++
                    openNode = null; tab = 0; pocPage = 0
                    connect(p)
                } else null)
        }
    }

    @Composable
    private fun Settings(profiles: List<Profile>, addRequest: Profile?, onHandled: () -> Unit, version: Int, bump: () -> Unit) {
        val prefs = Radio.prefs
        SettingsScreen(profiles, prefs.activeProfileId,
            onSaveProfile = { p ->
                prefs.profiles = prefs.profiles.filter { it.id != p.id } + p
                if (prefs.activeProfileId == null || prefs.profiles.size == 1) prefs.activeProfileId = p.id
                bump()
            },
            onDeleteProfile = { p -> prefs.profiles = prefs.profiles.filter { it.id != p.id }; bump() },
            onSelectProfile = { prefs.activeProfileId = it.id; bump() },
            editRequest = addRequest, onEditRequestHandled = onHandled,
            onImportLink = { mergeImport(it) },
            settingsVersion = version, onSettingsChanged = bump)
    }
}
