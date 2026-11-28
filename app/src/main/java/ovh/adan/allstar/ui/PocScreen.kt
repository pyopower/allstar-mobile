package ovh.adan.allstar.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ovh.adan.allstar.Conn
import ovh.adan.allstar.HwPtt
import ovh.adan.allstar.R
import ovh.adan.allstar.Radio
import ovh.adan.allstar.RadioState
import ovh.adan.allstar.data.Profile
import ovh.adan.allstar.data.PttMode

/**
 * Typed on the radio's keypad in PoC mode (see MainActivity): DTMF to send, or a node number
 * that opens the link / monitor / unlink choice.
 */
object PocKeys {
    var buffer by mutableStateOf("")
    /** Node number whose actions dialog is open. */
    var actionsFor by mutableStateOf<String?>(null)
    /** Settings > hardware PTT > Assign: waiting for the key. */
    var learnPtt by mutableStateOf(false)
}

/** Visible focus for D-pad / keypad navigation. Put it before the clickable / focusable it belongs to. */
@Composable
fun Modifier.focusRing(shape: Shape = RoundedCornerShape(12.dp)): Modifier {
    var focused by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme.primary
    return onFocusChanged { focused = it.isFocused }.then(if (focused) Modifier.border(3.dp, c, shape) else Modifier)
}

/**
 * PoC / small-screen layout: one screen, big text, everything reachable with the D-pad and the radio keys.
 *  - top: status, node, mute, connect/disconnect and the menu (Nodes, Keypad, Settings, Minimise, Quit);
 *  - middle: what is going on (RX / TX / who talks) and the node picker ◀ ▶ (linked, favourites, recents);
 *    OK on it = link / monitor / unlink;
 *  - bottom: PTT (touch, or OK when focused), smaller when a hardware PTT key is assigned.
 */
@Composable
fun PocScreen(
    state: RadioState,
    active: Profile?,
    favorites: Set<String>,
    recents: List<String>,
    pttMode: PttMode,
    hwPtt: Boolean,
    onConnect: (Profile) -> Unit,
    onOpenNodes: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNode: (String) -> Unit,
) {
    val rc = LocalRadioColors.current
    val up = state.conn == Conn.CONNECTED
    val pttFocus = remember { FocusRequester() }
    // start with the PTT focused: OK talks at once, the arrows move around
    LaunchedEffect(Unit) { runCatching { pttFocus.requestFocus() } }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TopRow(state, active, onConnect, onOpenNodes, onOpenSettings)
        if (active == null) {
            Text(stringResource(R.string.welcome_text), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(8.dp))
            TextButton(onClick = onOpenSettings, modifier = Modifier.focusRing()) { Text(stringResource(R.string.add_node)) }
            return@Column
        }
        StatusBox(state, Modifier.fillMaxWidth().weight(1f))

        // node picker: linked first, then favourites and recents
        val choices = remember(state.links, favorites, recents) {
            (state.links.map { it.number } + favorites.sorted() + recents).distinct()
        }
        var idx by rememberSaveable { mutableIntStateOf(0) }
        if (idx >= choices.size) idx = 0
        val target = choices.getOrNull(idx)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Arrow("◀", stringResource(R.string.poc_prev), enabled = choices.size > 1) { idx = (idx - 1 + choices.size) % choices.size }
            Box(Modifier.weight(1f).padding(horizontal = 6.dp).height(56.dp).clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .focusRing(RoundedCornerShape(10.dp))
                .clickable { if (target == null) onOpenNodes() else PocKeys.actionsFor = target },
                contentAlignment = Alignment.Center) {
                if (target == null) Text(stringResource(R.string.poc_no_nodes), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2)
                else {
                    val echo = Radio.directory.echo.collectAsState().value   // repaint when the EchoLink list arrives
                    val info = remember(target, echo) { Radio.directory.lookup(target) }
                    val linked = state.links.any { it.number == target }
                    val talking = target in state.talkers
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(target, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black, fontSize = 20.sp,
                            color = when { talking -> rc.rx; linked -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.onSurface })
                        val sub = listOfNotNull(if (linked) stringResource(R.string.poc_linked) else null,
                            info?.callsign?.takeIf { it.isNotBlank() }, info?.location?.takeIf { it.isNotBlank() }).joinToString(" · ")
                        if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 1500))
                    }
                }
            }
            Arrow("▶", stringResource(R.string.poc_next), enabled = choices.size > 1) { idx = (idx + 1) % choices.size }
        }
        // linked nodes on one line
        if (up) Text(
            if (state.links.isEmpty()) stringResource(R.string.no_links)
            else stringResource(R.string.poc_links, state.links.size, state.links.joinToString("  ") { it.number }),
            style = MaterialTheme.typography.labelMedium, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 2000))

        PttZone(state, pttMode, Modifier.fillMaxWidth().then(if (hwPtt) Modifier.height(64.dp) else Modifier.fillMaxHeight(0.36f))
            .focusRequester(pttFocus))
    }

    // DTMF typed on the radio keypad
    if (PocKeys.buffer.isNotEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(PocKeys.buffer, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black, fontSize = 30.sp)
            Text(stringResource(R.string.poc_dtmf_hint), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }

    PocKeys.actionsFor?.let { n -> NodeActions(n, state, onOpenNode) }
}

@Composable
private fun TopRow(state: RadioState, active: Profile?, onConnect: (Profile) -> Unit, onOpenNodes: () -> Unit, onOpenSettings: () -> Unit) {
    val rc = LocalRadioColors.current
    val act = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    var menu by remember { mutableStateOf(false) }
    var keypad by remember { mutableStateOf(false) }
    val dot = when (state.conn) { Conn.CONNECTED -> rc.rx; Conn.CONNECTING -> rc.star; else -> rc.muted }
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(dot, Modifier.size(10.dp))
        val shown = state.profile.takeIf { state.conn != Conn.DISCONNECTED } ?: active
        Text(listOfNotNull(shown?.node, shown?.callsign).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 6.dp).weight(1f))
        if (state.conn != Conn.DISCONNECTED) IconBox(
            when { state.inCall -> Icons.Default.PhoneInTalk; state.muted -> Icons.AutoMirrored.Filled.VolumeOff; else -> Icons.AutoMirrored.Filled.VolumeUp },
            stringResource(if (state.muted) R.string.unmute else R.string.mute),
            if (state.muted || state.inCall) rc.star else MaterialTheme.colorScheme.onSurfaceVariant,
        ) { if (!state.inCall) Radio.toggleMute() }
        if (active != null) IconBox(Icons.Default.PowerSettingsNew,
            stringResource(if (state.conn != Conn.DISCONNECTED) R.string.disconnect else R.string.connect),
            if (state.conn != Conn.DISCONNECTED) rc.rx else MaterialTheme.colorScheme.onSurfaceVariant,
        ) { if (state.conn != Conn.DISCONNECTED) Radio.disconnect() else onConnect(active) }
        Box {
            IconBox(Icons.Default.Menu, stringResource(R.string.poc_menu), MaterialTheme.colorScheme.onSurface) { menu = true }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.tab_nodes)) }, onClick = { menu = false; onOpenNodes() })
                if (state.conn == Conn.CONNECTED) DropdownMenuItem(text = { Text(stringResource(R.string.keypad)) },
                    onClick = { menu = false; keypad = true })
                if (state.conn == Conn.CONNECTED && state.links.size > 1) DropdownMenuItem(text = { Text(stringResource(R.string.unlink_all)) },
                    onClick = { menu = false; Radio.unlinkAll() })
                DropdownMenuItem(text = { Text(stringResource(R.string.tab_settings)) }, onClick = { menu = false; onOpenSettings() })
                DropdownMenuItem(text = { Text(stringResource(R.string.minimize)) }, onClick = { menu = false; act?.moveTaskToBack(true) })
                DropdownMenuItem(text = { Text(stringResource(R.string.quit)) },
                    onClick = { menu = false; Radio.disconnect(); act?.finishAndRemoveTask() })
            }
        }
    }
    if (keypad) QuickCommands { keypad = false }
}

@Composable
private fun IconBox(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).focusRing(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) { Icon(icon, label, tint = tint) }
}

@Composable
private fun Arrow(arrow: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(width = 52.dp, height = 56.dp).clip(RoundedCornerShape(10.dp))
        .background(MaterialTheme.colorScheme.surfaceContainer).semantics { contentDescription = label }
        .focusRing(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(arrow, fontSize = 22.sp, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
    }
}

/** What is going on, as big as it fits. */
@Composable
private fun StatusBox(state: RadioState, modifier: Modifier) {
    val rc = LocalRadioColors.current
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.tx) { while (state.tx) { now = android.os.SystemClock.elapsedRealtime(); delay(250) } }
    val txSecs = ((now - state.txStartedAt) / 1000).coerceAtLeast(0)
    val totLeft = if (state.tx && state.txEndsAt > 0L) ((state.txEndsAt - now + 999) / 1000).coerceAtLeast(0) else -1L
    val cidFresh = state.cidCall != null && System.currentTimeMillis() - state.cidAt < 15_000
    val (big, color) = when {
        state.conn == Conn.DISCONNECTED -> stringResource(R.string.status_disconnected) to rc.muted
        state.conn == Conn.CONNECTING -> stringResource(R.string.status_connecting) to rc.star
        totLeft >= 0 -> "TOT $totLeft" to rc.star
        state.tx -> "TX %d:%02d".format(txSecs / 60, txSecs % 60) to rc.tx
        state.rx -> "RX" to rc.rx
        else -> stringResource(R.string.status_connected) to rc.idle
    }
    val small = when {
        state.conn != Conn.CONNECTED -> state.reason.orEmpty()
        state.rx && cidFresh -> state.cidCall!!
        state.talkers.isNotEmpty() && !state.tx -> state.talkers.joinToString(", ") { Radio.describe(it) }
        state.cidCall != null -> stringResource(R.string.cid_last, state.cidCall,
            java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(state.cidAt)))
        else -> ""
    }
    val border by animateColorAsState(if (state.rx || state.tx) color else MaterialTheme.colorScheme.outlineVariant, label = "b")
    BoxWithConstraints(modifier.clip(RoundedCornerShape(14.dp)).background(LocalRadioColors.current.card)
        .border(2.dp, border, RoundedCornerShape(14.dp)).padding(8.dp), contentAlignment = Alignment.Center) {
        val size = minOf(maxWidth.value / (big.length.coerceAtLeast(4) * 0.62f), maxHeight.value * 0.45f, 56f)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(big, fontSize = size.sp, lineHeight = (size * 1.05f).sp, fontWeight = FontWeight.Black, color = color,
                textAlign = TextAlign.Center, maxLines = 1)
            if (small.isNotEmpty()) Text(small, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                color = if (state.conn == Conn.CONNECTED) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 1500))
            if (state.conn == Conn.CONNECTED)
                LevelMeter(if (state.tx) state.txLevel else state.rxLevel, if (state.tx) rc.tx else rc.rx,
                    Modifier.fillMaxWidth(0.8f), segments = 16)
        }
    }
}

/** PTT: hold (or tap, in toggle mode) with the finger, or OK / centre key while it has the focus. */
@Composable
private fun PttZone(state: RadioState, mode: PttMode, modifier: Modifier) {
    val rc = LocalRadioColors.current
    val haptic = LocalHapticFeedback.current
    val enabled = state.conn == Conn.CONNECTED
    var focused by remember { mutableStateOf(false) }
    val bg = when { !enabled -> MaterialTheme.colorScheme.surfaceContainer; state.tx -> rc.tx.copy(alpha = 0.45f)
        state.rx -> rc.rx.copy(alpha = 0.18f); else -> MaterialTheme.colorScheme.surfaceContainerHigh }
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.clip(shape).background(bg)
        .border(if (focused) 3.dp else 2.dp, when { focused -> MaterialTheme.colorScheme.primary; state.tx -> rc.tx
            else -> MaterialTheme.colorScheme.outlineVariant }, shape)
        .onFocusChanged { focused = it.isFocused }
        .onKeyEvent { e ->
            if (e.key != Key.Enter && e.key != Key.NumPadEnter && e.key != Key.DirectionCenter) return@onKeyEvent false
            if (!enabled) return@onKeyEvent true
            when (e.type) {
                KeyEventType.KeyDown -> if (e.nativeKeyEvent.repeatCount == 0) HwPtt.press(true)
                KeyEventType.KeyUp -> HwPtt.press(false)
            }
            true
        }
        .focusable()
        .pointerInput(enabled, mode) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                awaitFirstDown()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (mode == PttMode.HOLD) { Radio.pttDown(); waitForUpOrCancellation(); Radio.pttUp() }
                else { waitForUpOrCancellation(); Radio.togglePtt() }
            }
        },
        contentAlignment = Alignment.Center) {
        Text("PTT", fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
    }
}

/** Link / monitor / unlink one node: buttons in a column, easy with the D-pad. */
@Composable
private fun NodeActions(n: String, state: RadioState, onOpenNode: (String) -> Unit) {
    val up = state.conn == Conn.CONNECTED
    val linked = state.links.any { it.number == n }
    val first = remember { FocusRequester() }
    val close = { PocKeys.actionsFor = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(Radio.describe(n), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                @Composable
                fun item(label: String, fr: FocusRequester? = null, onClick: () -> Unit) {
                    Text(label, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth().then(if (fr != null) Modifier.focusRequester(fr) else Modifier)
                            .clip(RoundedCornerShape(10.dp)).focusRing(RoundedCornerShape(10.dp))
                            .clickable { close(); onClick() }.padding(horizontal = 12.dp, vertical = 12.dp))
                }
                if (!up) Text(stringResource(R.string.connect_first), style = MaterialTheme.typography.bodyMedium)
                else if (linked) item(stringResource(R.string.unlink), first) { Radio.unlinkNode(n) }
                else {
                    item(stringResource(R.string.link_tx), first) { Radio.linkNode(n) }
                    item(stringResource(R.string.link_monitor)) { Radio.linkNode(n, monitorOnly = true) }
                }
                item(stringResource(R.string.poc_info), if (!up) first else null) { onOpenNode(n) }
            }
        },
        confirmButton = { TextButton(onClick = close, modifier = Modifier.focusRing()) { Text(stringResource(R.string.cancel)) } },
    )
    LaunchedEffect(Unit) { delay(100); runCatching { first.requestFocus() } }
}

/** Menu > Keypad: the usual commands, one key each (digits are typed with the radio keypad). */
@Composable
private fun QuickCommands(onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    val cmds = listOf("*70" to R.string.cmd_status, "*722" to R.string.cmd_time, "*721" to R.string.cmd_id)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.quick_commands)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                cmds.forEachIndexed { i, (code, desc) ->
                    Row(Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .clip(RoundedCornerShape(10.dp)).focusRing(RoundedCornerShape(10.dp))
                        .clickable { onClose(); Radio.dtmf(code) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(code, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 12.dp))
                        Text(stringResource(desc), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(stringResource(R.string.poc_dtmf_help), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.focusRing()) { Text(stringResource(R.string.close)) } },
    )
    LaunchedEffect(Unit) { delay(100); runCatching { first.requestFocus() } }
}
