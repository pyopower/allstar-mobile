package ovh.adan.allstar.ui

import androidx.compose.material3.RadioButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Upload
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import android.widget.Toast
import ovh.adan.allstar.data.SetupLink
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ovh.adan.allstar.BuildConfig
import ovh.adan.allstar.R
import ovh.adan.allstar.Radio
import ovh.adan.allstar.data.Profile
import ovh.adan.allstar.data.PttMode

@Composable
fun SettingsScreen(
    profiles: List<Profile>, activeId: String?,
    onSaveProfile: (Profile) -> Unit, onDeleteProfile: (Profile) -> Unit, onSelectProfile: (Profile) -> Unit,
    editRequest: Profile?, onEditRequestHandled: () -> Unit, onImportLink: (Profile) -> Profile,
    settingsVersion: Int, onSettingsChanged: () -> Unit,
) {
    val prefs = Radio.prefs
    var editing by remember { mutableStateOf<Profile?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Profile?>(null) }
    if (editRequest != null) {
        // an empty new profile (from the welcome screen) asks for the type first; a setup link opens directly
        if (editRequest.host.isBlank() && !editRequest.account && profiles.none { it.id == editRequest.id }) choosing = true
        else editing = editRequest
        onEditRequestHandled()
    }
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showManual by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.tab_settings), style = MaterialTheme.typography.headlineMedium)

        SectionTitle(stringResource(R.string.profiles)) {
            TextButton(onClick = { choosing = true }) {
                Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.add_profile))
            }
        }
        profiles.forEach { p ->
            val active = p.id == (activeId ?: profiles.firstOrNull()?.id)
            Card(onClick = { onSelectProfile(p) }, shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    KindIcon(p.account, active)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.title, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(if (p.account) R.string.kind_account else R.string.kind_node),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (p.account) LocalRadioColors.current.star else MaterialTheme.colorScheme.primary)
                        Text(if (p.account) stringResource(R.string.profile_account_sub, p.node.ifBlank { "—" })
                            else stringResource(R.string.profile_node_sub, p.node, "${p.host}:${p.port}"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (active) Icon(Icons.Default.CheckCircle, stringResource(R.string.active), tint = LocalRadioColors.current.rx)
                    IconButton(onClick = { editing = p }) { Icon(Icons.Default.Edit, stringResource(R.string.edit_profile)) }
                    IconButton(onClick = { deleting = p }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
                }
            }
        }

        // settingsVersion forces recomposition after a preference change
        key(settingsVersion) {
            SettingsCard {
                Text(stringResource(R.string.section_language), style = MaterialTheme.typography.titleMedium)
                val act = LocalContext.current as? android.app.Activity
                val cur = ovh.adan.allstar.Lang.code(LocalContext.current)
                var open by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(ovh.adan.allstar.Lang.OPTIONS.firstOrNull { it.first == cur }?.second ?: stringResource(R.string.lang_system))
                }
                if (open) AlertDialog(
                    onDismissRequest = { open = false },
                    title = { Text(stringResource(R.string.section_language)) },
                    text = {
                        Column {
                            (listOf("" to stringResource(R.string.lang_system)) + ovh.adan.allstar.Lang.OPTIONS).forEach { (code, name) ->
                                Row(Modifier.fillMaxWidth().clickable {
                                    open = false
                                    if (code != cur) { ovh.adan.allstar.Lang.set(act ?: return@clickable, code); act.recreate() }
                                }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = code == cur, onClick = null)
                                    Spacer(Modifier.width(12.dp))
                                    Text(name, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
                )
            }

            SettingsCard {
                Text(stringResource(R.string.ui_mode), style = MaterialTheme.typography.titleMedium)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ovh.adan.allstar.data.UiMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(selected = prefs.uiMode == m, onClick = { prefs.uiMode = m; onSettingsChanged() },
                            shape = SegmentedButtonDefaults.itemShape(i, ovh.adan.allstar.data.UiMode.entries.size)) {
                            Text(stringResource(when (m) {
                                ovh.adan.allstar.data.UiMode.AUTO -> R.string.ui_auto
                                ovh.adan.allstar.data.UiMode.NORMAL -> R.string.ui_normal
                                ovh.adan.allstar.data.UiMode.POC -> R.string.ui_poc
                            }), maxLines = 1)
                        }
                    }
                }
                Text(stringResource(R.string.ui_mode_sub), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            SettingsCard {
                Text(stringResource(R.string.ptt), style = MaterialTheme.typography.titleMedium)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    PttMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(selected = prefs.pttMode == m, onClick = { prefs.pttMode = m; onSettingsChanged() },
                            shape = SegmentedButtonDefaults.itemShape(i, PttMode.entries.size)) {
                            Text(stringResource(if (m == PttMode.HOLD) R.string.ptt_hold else R.string.ptt_toggle))
                        }
                    }
                }
                ToggleRow(stringResource(R.string.bt_ptt), stringResource(R.string.bt_ptt_sub), prefs.btPtt) {
                    prefs.btPtt = it; Radio.updateBtPtt(); onSettingsChanged()
                }
                if (prefs.btPtt) ToggleRow(stringResource(R.string.bt_mic), stringResource(R.string.bt_mic_sub), prefs.btMic) {
                    prefs.btMic = it; onSettingsChanged()
                }
                ToggleRow(stringResource(R.string.volume_ptt), stringResource(R.string.volume_ptt_sub), prefs.volumeKeyPtt) {
                    prefs.volumeKeyPtt = it; onSettingsChanged()
                }
                HwPttRows(onSettingsChanged)
                ToggleRow(stringResource(R.string.keep_screen), null, prefs.keepScreenOn) { prefs.keepScreenOn = it; onSettingsChanged() }
                ToggleRow(stringResource(R.string.led), stringResource(R.string.led_sub), prefs.led) { prefs.led = it; onSettingsChanged() }
                ToggleRow(stringResource(R.string.cid_send), stringResource(R.string.cid_send_sub), prefs.sendCallerId) { prefs.sendCallerId = it; onSettingsChanged() }
                ToggleRow(stringResource(R.string.auto_connect), stringResource(R.string.auto_connect_sub), prefs.autoConnect) {
                    prefs.autoConnect = it; onSettingsChanged()
                }
                ToggleRow(stringResource(R.string.start_on_boot), stringResource(R.string.start_on_boot_sub), prefs.startOnBoot) {
                    prefs.startOnBoot = it; onSettingsChanged()
                }
                HorizontalDivider()
                var gain by remember { mutableFloatStateOf(prefs.micGain) }
                Text("${stringResource(R.string.mic_gain)}: ${"%.1f".format(gain)}×", style = MaterialTheme.typography.bodyMedium)
                Slider(gain, { gain = it }, valueRange = 0.5f..4f, steps = 6, onValueChangeFinished = { Radio.setMicGain(gain) })
                var tot by remember { mutableFloatStateOf(prefs.txTimeoutSec.toFloat()) }
                Text("${stringResource(R.string.tx_timeout)}: ${tot.toInt()} s", style = MaterialTheme.typography.bodyMedium)
                Slider(tot, { tot = it }, valueRange = 30f..600f, steps = 18, onValueChangeFinished = { prefs.txTimeoutSec = tot.toInt() })
                Text(stringResource(R.string.tot_warn), style = MaterialTheme.typography.bodyMedium)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ovh.adan.allstar.data.TotWarn.entries.forEachIndexed { i, w ->
                        SegmentedButton(selected = prefs.totWarn == w, onClick = { prefs.totWarn = w; onSettingsChanged() },
                            shape = SegmentedButtonDefaults.itemShape(i, ovh.adan.allstar.data.TotWarn.entries.size)) {
                            Text(stringResource(when (w) {
                                ovh.adan.allstar.data.TotWarn.VIBRATE -> R.string.tot_warn_vibrate
                                ovh.adan.allstar.data.TotWarn.BEEP -> R.string.tot_warn_beep
                                ovh.adan.allstar.data.TotWarn.NONE -> R.string.tot_warn_none
                            }))
                        }
                    }
                }
            }
        }

        SettingsCard {
            Text(stringResource(R.string.auto_setup_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.auto_setup_text), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer {
                Text(SetupLink.COMMAND, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(10.dp)).padding(12.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    clipboard.setText(AnnotatedString(SetupLink.COMMAND))
                    Toast.makeText(ctx, R.string.copied, Toast.LENGTH_SHORT).show()
                }) { Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.copy_command)) }
                FilledTonalButton(onClick = {
                    val p = SetupLink.parse(clipboard.getText()?.text)
                    if (p == null) Toast.makeText(ctx, R.string.bad_link, Toast.LENGTH_LONG).show()
                    else editing = onImportLink(p)
                }) { Icon(Icons.Default.ContentPaste, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.paste_link)) }
            }
            TextButton(onClick = { showManual = !showManual }) {
                Text(stringResource(R.string.manual_setup))
                Icon(if (showManual) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            if (showManual) {
            Text(stringResource(R.string.setup_help_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.setup_help), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer {
                Text(
                    """
                    ; iax.conf
                    [allstarmobile]
                    type = user
                    context = allstarmobile
                    auth = md5
                    secret = <password>
                    host = dynamic
                    disallow = all
                    allow = ulaw
                    transfer = no

                    ; extensions.conf
                    [allstarmobile]
                    exten => <node>,1,rpt(${'$'}{EXTEN}|X)
                    """.trimIndent(),
                    fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(10.dp)).padding(12.dp),
                )
            }
            }
            Text(stringResource(R.string.external_ptt), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        BackupCard { langChanged ->
            if (langChanged) (ctx as? android.app.Activity)?.recreate() else onSettingsChanged()
        }

        SettingsCard {
            Text(stringResource(R.string.about), style = MaterialTheme.typography.titleMedium)
            Text("Mobile ASL Client ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("by C31AG Adán", style = MaterialTheme.typography.labelLarge, color = LocalRadioColors.current.star,
                modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }

    if (choosing) {
        AddChooser(onPick = { account -> choosing = false; editing = Profile(account = account) }, onDismiss = { choosing = false })
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_confirm, p.title)) },
            confirmButton = {
                TextButton(onClick = { onDeleteProfile(p); deleting = null }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    editing?.let { p ->
        ProfileDialog(p, isNew = profiles.none { it.id == p.id },
            onSave = { onSaveProfile(it); editing = null },
            onDelete = { onDeleteProfile(p); editing = null },
            onDismiss = { editing = null })
    }
}

@Composable
private fun key(v: Int, content: @Composable () -> Unit) = androidx.compose.runtime.key(v) { content() }

/** Antenna for an own node, person for an AllStarLink account. */
@Composable
private fun KindIcon(account: Boolean, active: Boolean) {
    val rc = LocalRadioColors.current
    val fg = when { active -> rc.rx; account -> rc.star; else -> MaterialTheme.colorScheme.primary }
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(fg.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(if (account) Icons.Default.Person else Icons.Default.CellTower, null, tint = fg)
    }
}

/** First step of «Add»: which kind of connection. */
@Composable
private fun AddChooser(onPick: (account: Boolean) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_choose_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ChooserCard(false, R.string.choose_node_title, R.string.choose_node_sub) { onPick(false) }
                ChooserCard(true, R.string.choose_account_title, R.string.choose_account_sub) { onPick(true) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ChooserCard(account: Boolean, title: Int, sub: Int, onClick: () -> Unit) {
    Card(onClick = onClick, shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            KindIcon(account, false)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Hardware PTT key: assign (next key pressed), clear, and the optional accessibility service. */
@Composable
private fun HwPttRows(onChanged: () -> Unit) {
    val prefs = Radio.prefs
    val ctx = LocalContext.current
    val learning = ovh.adan.allstar.ui.PocKeys.learnPtt
    var accOn by remember { mutableStateOf(ovh.adan.allstar.HwPtt.accessibilityOn(ctx)) }
    var ask by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        accOn = ovh.adan.allstar.HwPtt.accessibilityOn(ctx)
        onPauseOrDispose { }
    }
    LaunchedEffect(learning) { if (!learning) onChanged() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.hw_ptt), style = MaterialTheme.typography.bodyLarge)
            Text(if (learning) stringResource(R.string.hw_ptt_press) else ovh.adan.allstar.HwPtt.keyName(prefs.hwPttKey),
                style = MaterialTheme.typography.bodySmall,
                color = if (learning) LocalRadioColors.current.star else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (prefs.hwPttKey >= 0 && !learning) TextButton(onClick = { prefs.hwPttKey = -1; prefs.hwPttAviso = -1; onChanged() }) {
            Text(stringResource(R.string.hw_ptt_clear))
        }
        FilledTonalButton(onClick = { ovh.adan.allstar.ui.PocKeys.learnPtt = !learning }) {
            Text(stringResource(if (learning) R.string.cancel else R.string.hw_ptt_assign))
        }
    }
    if (prefs.hwPttKey >= 0) Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.hw_ptt_bg), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(if (accOn) R.string.hw_ptt_bg_on else R.string.hw_ptt_bg_off), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = {
            if (accOn) runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            else ask = true
        }) { Text(stringResource(if (accOn) R.string.hw_ptt_bg_settings else R.string.hw_ptt_bg_enable)) }
    }
    Text(stringResource(R.string.hw_ptt_sub), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    // prominent disclosure and explicit consent before the accessibility settings (Google Play policy)
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text(stringResource(R.string.acc_consent_title)) },
        text = { Text(stringResource(R.string.acc_disclosure)) },
        confirmButton = {
            TextButton(onClick = {
                ask = false; prefs.accAsked = true
                runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }) { Text(stringResource(R.string.acc_consent_ok)) }
        },
        dismissButton = { TextButton(onClick = { ask = false; prefs.accAsked = true }) { Text(stringResource(R.string.acc_consent_no)) } },
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun ToggleRow(title: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(value, onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileDialog(p: Profile, isNew: Boolean, onSave: (Profile) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(p.name) }
    var host by remember { mutableStateOf(p.host) }
    var port by remember { mutableStateOf(p.port.toString()) }
    var user by remember { mutableStateOf(p.username) }
    var secret by remember { mutableStateOf(p.secret) }
    var node by remember { mutableStateOf(p.node) }
    var call by remember { mutableStateOf(p.callsign) }
    var allmon by remember { mutableStateOf(p.allmon) }
    var permLink by remember { mutableStateOf(p.permLink) }
    var permUnlink by remember { mutableStateOf(p.permUnlink) }
    var show by remember { mutableStateOf(false) }
    val account = p.account
    val valid = if (account) call.isNotBlank() && secret.isNotEmpty() && node.all { it.isDigit() }
        else host.isNotBlank() && user.isNotBlank() && call.isNotBlank() && node.isNotBlank() && node.all { it.isDigit() } &&
            (port.toIntOrNull() ?: 0) in 1..65535

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(when {
            account && isNew -> R.string.dlg_add_account
            account -> R.string.dlg_edit_account
            isNew -> R.string.dlg_add_node
            else -> R.string.edit_profile
        })) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (account) R.string.account_hint else R.string.node_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (account) {
                    Field(call, { call = it.uppercase().trim() }, stringResource(R.string.f_callsign))
                } else {
                    Field(node, { node = it.filter(Char::isDigit) }, stringResource(R.string.f_node), KeyboardType.Number)
                    Field(call, { call = it.uppercase() }, stringResource(R.string.f_callsign))
                    Field(host, { host = it.trim() }, stringResource(R.string.f_host), KeyboardType.Uri)
                    Field(port, { port = it.filter(Char::isDigit) }, stringResource(R.string.f_port), KeyboardType.Number)
                    Field(user, { user = it.trim() }, stringResource(R.string.f_user))
                }
                OutlinedTextField(secret, { secret = it }, label = { Text(stringResource(if (account) R.string.f_portal_password else R.string.f_secret)) }, singleLine = true,
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = { IconButton(onClick = { show = !show }) {
                        Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) } },
                    modifier = Modifier.fillMaxWidth())
                if (account) Field(node, { node = it.filter(Char::isDigit) }, stringResource(R.string.f_target_node), KeyboardType.Number)
                Field(name, { name = it }, stringResource(R.string.f_name))
                if (!account) {
                    Field(allmon, { allmon = it.trim() }, stringResource(R.string.f_allmon), KeyboardType.Uri)
                    Text(stringResource(R.string.f_allmon_sub), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { Field(permLink, { permLink = it.filter { c -> c in DTMF_CHARS } }, stringResource(R.string.f_perm_link), KeyboardType.Phone) }
                        Box(Modifier.weight(1f)) { Field(permUnlink, { permUnlink = it.filter { c -> c in DTMF_CHARS } }, stringResource(R.string.f_perm_unlink), KeyboardType.Phone) }
                    }
                    Text(stringResource(R.string.f_perm_sub), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(if (account) p.copy(name = name.trim(), account = true, secret = secret, node = node,
                        callsign = call.trim(), host = "", username = "", allmon = "")
                    else p.copy(name = name.trim(), host = host, port = port.toInt(), username = user, secret = secret,
                        node = node, callsign = call.trim(), allmon = allmon, account = false,
                        permLink = permLink, permUnlink = permUnlink))
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = onDelete) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

private const val DTMF_CHARS = "0123456789*#ABCD"

@Composable
private fun Field(v: String, on: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(v, on, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = type))
}

/** Export / import of profiles and settings to a file the user picks (Drive, Downloads, …). */
@Composable
private fun BackupCard(onImported: (langChanged: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val prefs = Radio.prefs
    var askExport by remember { mutableStateOf(false) }
    var exportPw by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf<String?>(null) }
    var importPwError by remember { mutableStateOf(false) }
    // the file passwords are not a login: stop Google's password manager from offering to save them
    val autofill = androidx.compose.ui.platform.LocalAutofillManager.current

    // PBKDF2 takes a few seconds on older phones: keep it off the main thread
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    fun doImport(text: String, pw: String) {
        val langBefore = ovh.adan.allstar.Lang.code(ctx)
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.Default) { runCatching { ovh.adan.allstar.data.Backup.import(ctx, prefs, text, pw) } }
            busy = false
            r.onSuccess { n ->
                importText = null; autofill?.cancel()
                Toast.makeText(ctx, ctx.getString(R.string.backup_imported, n), Toast.LENGTH_LONG).show()
                onImported(ovh.adan.allstar.Lang.code(ctx) != langBefore)
            }.onFailure { e ->
                if (e is ovh.adan.allstar.data.Backup.BadPassword) importPwError = true
                else { importText = null; Toast.makeText(ctx, R.string.backup_bad_file, Toast.LENGTH_LONG).show() }
            }
        }
    }

    val saver = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val pw = exportPw; exportPw = ""
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val json = ovh.adan.allstar.data.Backup.export(ctx, prefs, pw)
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) }
                }
            }
            busy = false
            r.onSuccess { Toast.makeText(ctx, R.string.backup_saved, Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(ctx, it.message ?: "error", Toast.LENGTH_LONG).show() }
        }
    }
    val opener = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            ctx.contentResolver.openInputStream(uri)!!.use { s -> s.readBytes().takeIf { it.size < 1_000_000 }?.let { String(it) } }
        }.getOrNull()
        val locked = text?.let { runCatching { ovh.adan.allstar.data.Backup.needsPassword(it) }.getOrNull() }
        when (locked) {
            null -> Toast.makeText(ctx, R.string.backup_bad_file, Toast.LENGTH_LONG).show()
            true -> { importPwError = false; importText = text }
            false -> doImport(text, "")
        }
    }

    SettingsCard {
        Text(stringResource(R.string.backup_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.backup_sub), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(enabled = !busy, onClick = { exportPw = ""; askExport = true }) {
                Icon(Icons.Default.Upload, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.backup_export))
            }
            FilledTonalButton(enabled = !busy, onClick = { opener.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) {
                Icon(Icons.Default.Download, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.backup_import))
            }
        }
        if (busy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
    }

    if (askExport) {
        var pw by remember { mutableStateOf("") }
        var pw2 by remember { mutableStateOf("") }
        val mismatch = pw.isNotEmpty() && pw2.isNotEmpty() && pw != pw2
        AlertDialog(
            onDismissRequest = { askExport = false; autofill?.cancel() },
            title = { Text(stringResource(R.string.backup_export)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.backup_pw_note), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(pw, { pw = it }, label = { Text(stringResource(R.string.backup_pw)) }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, autoCorrectEnabled = false))
                    if (pw.isNotEmpty()) OutlinedTextField(pw2, { pw2 = it }, label = { Text(stringResource(R.string.backup_pw_repeat)) },
                        singleLine = true, isError = mismatch,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, autoCorrectEnabled = false),
                        supportingText = { if (mismatch) Text(stringResource(R.string.backup_pw_mismatch)) })
                }
            },
            confirmButton = {
                TextButton(enabled = pw.isEmpty() || pw == pw2, onClick = {
                    exportPw = pw; askExport = false; autofill?.cancel()
                    val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
                    saver.launch("mobile-asl-client-$day.json")
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { askExport = false; autofill?.cancel() }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    importText?.let { text ->
        var pw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { importText = null; autofill?.cancel() },
            title = { Text(stringResource(R.string.backup_import)) },
            text = {
                OutlinedTextField(pw, { pw = it; importPwError = false }, label = { Text(stringResource(R.string.backup_pw_file)) },
                    singleLine = true, isError = importPwError,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, autoCorrectEnabled = false),
                    supportingText = { if (importPwError) Text(stringResource(R.string.backup_bad_pw)) })
            },
            confirmButton = { TextButton(enabled = pw.isNotEmpty() && !busy, onClick = { doImport(text, pw) }) { Text(stringResource(R.string.backup_import)) } },
            dismissButton = { TextButton(onClick = { importText = null; autofill?.cancel() }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
