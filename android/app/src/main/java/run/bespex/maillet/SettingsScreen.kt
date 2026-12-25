package run.bespex.maillet

import run.bespex.maillet.kit.Diagnostics
import run.bespex.maillet.kit.formWidth

import run.bespex.maillet.kit.LocalWide
import run.bespex.maillet.kit.SHEET_WIDTH

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The parts of the settings (A44): the overview lists them, each opens a page of its own. */
enum class SettingsPage { ACCOUNTS, DISPLAY, ACTIONS, NOTIFY, CONTACTS, ABOUT }

/**
 * Settings: an overview of the parts, each with a line of how it stands now; a tap opens its page, whose logo leads back
 * (A41, A44). [page] is kept by the app so that the back key closes the page first.
 */
@Composable
fun SettingsScreen(model: MailModel, page: SettingsPage?, onPage: (SettingsPage?) -> Unit, onEditAccount: (Account?) -> Unit) {
    // Wide (A64): the overview on the left, the chosen page beside it; without a choice the accounts.
    if (LocalWide.current) {
        val open = page ?: SettingsPage.ACCOUNTS
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(0.42f)) { SettingsOverview(model, onPage, open) }
            Box(Modifier.width(1.dp).fillMaxHeight().background(mq.line))
            Box(Modifier.weight(0.58f)) {
                androidx.compose.runtime.key(open) {
                    when (open) {
                        SettingsPage.ACCOUNTS -> SettingsPageFrame(stringResource(R.string.label_accounts), null) { AccountsPart(model, onEditAccount) }
                        SettingsPage.DISPLAY -> SettingsPageFrame(stringResource(R.string.label_display), null) { DisplayPart(model) }
                        SettingsPage.ACTIONS -> SettingsPageFrame(stringResource(R.string.set_cat_actions), null) { ActionsPart(model) }
                        SettingsPage.NOTIFY -> SettingsPageFrame(stringResource(R.string.label_notify), null) { NotifyPart(model) }
                        SettingsPage.CONTACTS -> SettingsPageFrame(stringResource(R.string.label_contacts), null) { ContactsPart(model) }
                        SettingsPage.ABOUT -> SettingsPageFrame(stringResource(R.string.label_about), null) { AboutPart(model) }
                    }
                }
            }
        }
        return
    }
    when (page) {
        null -> SettingsOverview(model, onPage)
        SettingsPage.ACCOUNTS -> SettingsPageFrame(stringResource(R.string.label_accounts), { onPage(null) }) { AccountsPart(model, onEditAccount) }
        SettingsPage.DISPLAY -> SettingsPageFrame(stringResource(R.string.label_display), { onPage(null) }) { DisplayPart(model) }
        SettingsPage.ACTIONS -> SettingsPageFrame(stringResource(R.string.set_cat_actions), { onPage(null) }) { ActionsPart(model) }
        SettingsPage.NOTIFY -> SettingsPageFrame(stringResource(R.string.label_notify), { onPage(null) }) { NotifyPart(model) }
        SettingsPage.CONTACTS -> SettingsPageFrame(stringResource(R.string.label_contacts), { onPage(null) }) { ContactsPart(model) }
        SettingsPage.ABOUT -> SettingsPageFrame(stringResource(R.string.label_about), { onPage(null) }) { AboutPart(model) }
    }
}

@Composable
private fun SettingsOverview(model: MailModel, onPage: (SettingsPage?) -> Unit, open: SettingsPage? = null) {
    val accounts by model.accounts.collectAsState()
    val errors by model.accountErrors.collectAsState()
    val theme by model.theme.collectAsState()
    val p = model.prefs
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
        Header(stringResource(R.string.settings), null)
        Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
        // An account that cannot be read shows here already, in amber.
        val broken = accounts.firstOrNull { !it.disabled && errors[it.id] != null }
        PartRow("inbox", 
            stringResource(R.string.label_accounts),
            broken?.let { "${it.label}: ${errors[it.id]}" } ?: accounts.joinToString(" · ") { it.label }.ifEmpty { stringResource(R.string.no_account) },
            warn = broken != null,
            on = open == SettingsPage.ACCOUNTS,
        ) { onPage(SettingsPage.ACCOUNTS) }
        val themeName = stringResource(when (theme) { "light" -> R.string.theme_light; "dark" -> R.string.theme_dark; else -> R.string.theme_system })
        PartRow("eye", stringResource(R.string.label_display), "$themeName · ${stringResource(if (p.imagesAlways) R.string.sum_images_on else R.string.sum_images_off)}", on = open == SettingsPage.DISPLAY) { onPage(SettingsPage.DISPLAY) }
        val wait = p.undoSendSeconds
        PartRow("check", 
            stringResource(R.string.set_cat_actions),
            "${stringResource(if (p.deleteOffered) R.string.sum_delete_on else R.string.sum_delete_off)} · ${if (wait > 0) stringResource(R.string.sum_wait, wait) else stringResource(R.string.sum_wait_none)}",
            on = open == SettingsPage.ACTIONS,
        ) { onPage(SettingsPage.ACTIONS) }
        val mode = when (p.notifyMode) { "poll" -> stringResource(R.string.sum_poll, p.pollMinutes); "push" -> stringResource(R.string.notify_push); else -> stringResource(R.string.notify_off) }
        PartRow("clock", stringResource(R.string.label_notify), if (p.notifyMode != "off" && p.notifyAside) "$mode · ${stringResource(R.string.sum_aside_on)}" else mode, on = open == SettingsPage.NOTIFY) { onPage(SettingsPage.NOTIFY) }
        val contacts by Contacts.entries.collectAsState()
        PartRow("user", 
            stringResource(R.string.label_contacts),
            if (Contacts.active(ctx)) pluralStringResource(R.plurals.sum_contacts, contacts.size, contacts.size) else stringResource(R.string.sum_contacts_off),
            on = open == SettingsPage.CONTACTS,
        ) { onPage(SettingsPage.CONTACTS) }
        val version = remember { Diagnostics.versionLabel(ctx) }
        PartRow(
            "info",
            stringResource(R.string.label_about),
            stringResource(R.string.version, version),
            on = open == SettingsPage.ABOUT,
        ) { onPage(SettingsPage.ABOUT) }
    }
}

/** A part in the overview, flat like a folder row: its sign, name, how it stands now, and ">" because it opens a page. */
@Composable
private fun PartRow(icon: String, title: String, summary: String, warn: Boolean = false, on: Boolean = false, onClick: () -> Unit) {
    // [on]: the page shown beside the overview (A64), set off quietly.
    Row(Modifier.fillMaxWidth().then(if (on) Modifier.clip(RoundedCornerShape(14.dp)).background(mq.accentSoft) else Modifier).clickable(onClick = onClick).padding(horizontal = if (LocalWide.current) 8.dp else 0.dp).heightIn(min = 64.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(40.dp), contentAlignment = Alignment.CenterStart) { Ic(icon, if (warn) mq.amber else mq.muted, 22.dp) }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.5.sp)
            Text(summary, color = if (warn) mq.amber else mq.muted, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Ic("chev", mq.muted, 20.dp, Modifier.padding(start = 8.dp).rotate(-90f))
    }
    Box(Modifier.padding(start = 40.dp).fillMaxWidth().height(1.dp).background(mq.line))
}

/** A page of the settings: the head with the way back, then its content. */
@Composable
private fun SettingsPageFrame(title: String, onBack: (() -> Unit)?, content: @Composable () -> Unit) {
    Column(Modifier.formWidth().fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
        Header(title, null, onBack)
        content()
    }
}

@Composable
private fun AccountsPart(model: MailModel, onEditAccount: (Account?) -> Unit) {
    val accounts by model.accounts.collectAsState()
    val focus by model.focus.collectAsState()
    val shared by model.sharedStatus.collectAsState()
    val errors by model.accountErrors.collectAsState()
    accounts.forEach { a ->
        val err = errors[a.id]
        Row(Modifier.fillMaxWidth().ruled(mq.line).clickable { onEditAccount(a) }.padding(horizontal = 6.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(when { a.disabled -> mq.muted; err != null -> mq.amber; focus.reads[a.id]?.fresh == true -> mq.ok; else -> mq.muted }))
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(a.label, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(err ?: if (a.disabled) stringResource(R.string.disabled) else a.settings.address, color = if (err != null) mq.amber else mq.muted, fontSize = 13.sp)
                if (model.isHome(a)) Text(stringResource(R.string.settings_home), color = mq.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Ic("chev", mq.muted)
        }
    }
    SecondaryButton(stringResource(R.string.add_account), { onEditAccount(null) }, Modifier.padding(top = 4.dp))
    // Where the shared settings are (A61); a warning when that account is not on this phone.
    if (shared.missing) Notice(shared.label?.let { stringResource(R.string.settings_home_missing, it) } ?: stringResource(R.string.settings_home_elsewhere))
    else if (accounts.isNotEmpty()) Text(stringResource(R.string.settings_home_hint), color = mq.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 18.dp, start = 6.dp, end = 6.dp))
}

@Composable
private fun DisplayPart(model: MailModel) {
    val theme by model.theme.collectAsState()
    var images by remember { mutableStateOf(model.prefs.imagesAlways) }
    Column(Modifier.fillMaxWidth().ruled(mq.line).padding(horizontal = 6.dp, vertical = 16.dp)) {
        Text(stringResource(R.string.set_theme), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark).forEach { (t, name) ->
                Pill(stringResource(name), theme == t) { model.setTheme(t) }
            }
        }
    }
    val density by model.density.collectAsState()
    Column(Modifier.fillMaxWidth().ruled(mq.line).padding(horizontal = 6.dp, vertical = 16.dp)) {
        Text(stringResource(R.string.set_density), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Density.entries.forEach { d ->
            val on = d == density
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).background(if (on) mq.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                    .selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) { model.setDensity(d) }.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SymbolIcon(pathMark(DensityMarks.getValue(d)), if (on) mq.accent else mq.muted, size = 22.dp)
                Text(stringResource(when (d) { Density.COMPACT -> R.string.density_compact; Density.NORMAL -> R.string.density_normal; Density.FULL -> R.string.density_full }), color = if (on) mq.accent else mq.ink, fontSize = 15.sp)
            }
        }
    }
    SwitchRow(stringResource(R.string.set_images), stringResource(R.string.set_images_hint), images) { images = it; model.prefs.imagesAlways = it }
}

@Composable
private fun ActionsPart(model: MailModel) {
    var delete by remember { mutableStateOf(model.prefs.deleteOffered) }
    var wait by remember { mutableStateOf(model.prefs.undoSendSeconds) }
    SwitchRow(stringResource(R.string.set_delete), stringResource(R.string.set_delete_hint), delete) { delete = it; model.prefs.deleteOffered = it; model.syncSettings() }
    SettingRow(stringResource(R.string.set_undo), stringResource(R.string.set_undo_hint)) {
        Stepper("−") { if (wait > 0) { wait = (wait - 5).coerceAtLeast(0); model.prefs.undoSendSeconds = wait; model.syncSettings() } }
        Text(stringResource(R.string.unit_seconds, wait), fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 8.dp))
        Stepper("+") { if (wait < 60) { wait = (wait + 5).coerceAtMost(60); model.prefs.undoSendSeconds = wait; model.syncSettings() } }
    }
}

@Composable
private fun NotifyPart(model: MailModel) {
    var poll by remember { mutableStateOf(model.prefs.pollMinutes) }
    var aside by remember { mutableStateOf(model.prefs.notifyAside) }
    var checking by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf<Int?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val mode = NotifyChoices(model)
    if (mode == "poll") SettingRow(stringResource(R.string.set_poll), null) {
        Stepper("−") { if (poll > 15) { poll = (poll - 15).coerceAtLeast(15); model.prefs.pollMinutes = poll; Background.apply(ctx, model.prefs) } }
        Text("$poll min", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 8.dp))
        Stepper("+") { if (poll < 240) { poll += 15; model.prefs.pollMinutes = poll; Background.apply(ctx, model.prefs) } }
    }
    if (mode != "off") SwitchRow(stringResource(R.string.set_aside), stringResource(R.string.set_aside_hint), aside) { aside = it; model.prefs.notifyAside = it }
    if (mode != "off") Text(
        stringResource(R.string.notify_codes) + if (mode == "poll") " " + stringResource(R.string.notify_codes_poll) else "",
        color = mq.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 14.dp),
    )
    SecondaryButton(stringResource(if (checking) R.string.checking else R.string.check_now), {
        if (checking) return@SecondaryButton
        checking = true; checked = null
        scope.launch { checked = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Notifier.checkAll(ctx) }; checking = false; model.refresh() }
    }, Modifier.padding(top = 8.dp))
    checked?.let { f -> Text(if (f == 0) stringResource(R.string.check_ok) else pluralStringResource(R.plurals.n_accounts_failed, f, f), color = if (f == 0) mq.ok else mq.amber, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
}

/**
 * How new mail is announced: off, a check every so often, or at once. Choosing one that announces asks for the permission. What
 * stands in the way is said below the choices, each with the way into the system settings: notifications not allowed (then
 * nothing is announced at all), and for "Sofort" the battery saving of the phone, which may end the service. Returns the mode.
 */
@Composable
private fun NotifyChoices(model: MailModel): String {
    var mode by remember { mutableStateOf(model.prefs.notifyMode) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun allowed() = androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    fun unrestricted() = ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    var allowed by remember { mutableStateOf(allowed()) }
    var unrestricted by remember { mutableStateOf(unrestricted()) }
    // Back from the system settings: look again.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { allowed = allowed(); unrestricted = unrestricted(); onPauseOrDispose { } }
    val askPermission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { allowed = allowed() }
    fun pick(m: String) {
        if (m != "off" && !allowed) askPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        mode = m; model.prefs.notifyMode = m; Background.apply(ctx, model.prefs, reload = true)
    }
    listOf("off" to R.string.notify_off, "poll" to R.string.notify_poll, "push" to R.string.notify_push).forEach { (m, title) ->
        Row(Modifier.fillMaxWidth().ruled(mq.line).selectable(mode == m, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = { pick(m) }).padding(horizontal = 6.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.RadioButton(mode == m, null)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(stringResource(title), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(stringResource(when (m) { "off" -> R.string.notify_off_hint; "poll" -> R.string.notify_poll_hint; else -> R.string.notify_push_hint }), color = mq.muted, fontSize = 13.sp)
            }
        }
    }
    fun go(intent: android.content.Intent) {
        runCatching { ctx.startActivity(intent) }.onFailure {
            runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null))) }
        }
    }
    if (mode != "off" && !allowed) {
        Box(Modifier.padding(top = 12.dp)) { Notice(stringResource(R.string.notify_denied)) }
        SecondaryButton(stringResource(R.string.notify_open_settings), {
            go(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }, Modifier.padding(bottom = 8.dp))
    }
    if (mode == "push" && !unrestricted) Column(Modifier.fillMaxWidth().ruled(mq.line).padding(horizontal = 6.dp, vertical = 14.dp)) {
        Text(stringResource(R.string.notify_battery), color = mq.muted, fontSize = 13.sp, lineHeight = 18.sp)
        Text(
            stringResource(R.string.notify_battery_open), color = mq.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp,
            modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).clickable { go(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }.padding(vertical = 12.dp),
        )
    }
    return mode
}

/**
 * The question after the first account (A9): the app announces nothing by itself, so it asks once how new mail is to be
 * announced. A sheet from below with the same choices as the settings; closing it leaves "off".
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NotifyAsk(model: MailModel, onClose: () -> Unit) {
    val sheet = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, sheetMaxWidth = SHEET_WIDTH, containerColor = mq.page) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Text(stringResource(R.string.notify_ask_title), fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text(stringResource(R.string.notify_ask_text), color = mq.muted, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
            NotifyChoices(model)
            PrimaryButton(stringResource(R.string.notify_ask_done), onClose, Modifier.padding(top = 16.dp))
        }
    }
}

/**
 * The address book (A49): one switch, which asks for "Kontakte lesen" when turned on. Denied, the switch stays off and a button
 * leads to the app's page in the system settings, where the permission can still be given.
 */
@Composable
private fun ContactsPart(model: MailModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val contacts by Contacts.entries.collectAsState()
    var on by remember { mutableStateOf(Contacts.active(ctx)) }
    var denied by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun apply(v: Boolean) {
        on = v; model.prefs.useContacts = v
        scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Contacts.ensure(ctx) }; model.refresh() }
    }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        apply(granted)
    }
    SwitchRow(stringResource(R.string.set_contacts), stringResource(R.string.set_contacts_hint), on) { v ->
        if (v && !Contacts.allowed(ctx)) ask.launch(android.Manifest.permission.READ_CONTACTS) else apply(v)
    }
    if (on) Text(pluralStringResource(R.plurals.sum_contacts, contacts.size, contacts.size), color = mq.muted, fontSize = 14.sp, modifier = Modifier.padding(start = 6.dp, top = 4.dp, bottom = 8.dp))
    if (denied) {
        Text(stringResource(R.string.contacts_denied), color = mq.amber, fontSize = 14.sp, modifier = Modifier.padding(start = 6.dp, top = 4.dp, bottom = 8.dp))
        SecondaryButton(stringResource(R.string.open_app_settings), {
            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)))
        })
    }
    Text(stringResource(R.string.contacts_where), color = mq.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp, top = 12.dp))
}

@Composable
private fun AboutPart(model: MailModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val accounts by model.accounts.collectAsState()
    val errors by model.accountErrors.collectAsState()
    val version = remember { Diagnostics.versionLabel(ctx) }
    var copied by remember { mutableStateOf(false) }

    fun buildReport(): String {
        val active = accounts.count { !it.disabled }
        val errCount = accounts.count { !it.disabled && errors[it.id] != null }
        val extras = listOf(
            "Accounts" to "$active active ($errCount with error)",
            "Notify" to model.prefs.notifyMode,
        )
        return Diagnostics.formatReport(ctx, "Maillet", extras)
    }

    Text(stringResource(R.string.version, version), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, top = 12.dp))
    Text(stringResource(R.string.about_privacy_note), color = mq.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 16.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        SecondaryButton(stringResource(if (copied) R.string.about_copied else R.string.about_copy_diagnostics), {
            Diagnostics.copyToClipboard(ctx, "Maillet diagnostics", buildReport())
            copied = true
        })
        SecondaryButton(stringResource(R.string.about_share_diagnostics), {
            val intent = Diagnostics.shareIntent("Maillet diagnostics", buildReport())
            runCatching { ctx.startActivity(android.content.Intent.createChooser(intent, null)) }
        })
    }
    Box(Modifier.height(10.dp))
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        SecondaryButton(stringResource(R.string.about_report_issue), {
            val uri = android.net.Uri.parse("https://github.com/bespex/Maillet/issues/new?template=bug_report.yml")
            runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) }
        })
    }
}

@Composable
private fun Stepper(text: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(mq.surface2).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Text(text, fontSize = 22.sp) }
}

/** A setting: title with its control on the right, the hint below across the full width. */
@Composable
private fun SettingRow(title: String, hint: String?, modifier: Modifier = Modifier, control: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().ruled(mq.line).then(modifier).padding(horizontal = 6.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
            control()
        }
        if (hint != null) Text(hint, color = mq.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun SwitchRow(title: String, hint: String, value: Boolean, onChange: (Boolean) -> Unit) {
    SettingRow(title, hint, Modifier.toggleable(value, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange)) { Switch(value, null) }
}


/** Settings stand flat on the page, one row under the other with a hairline below, as the folders do (A40, A57). */
private fun Modifier.ruled(color: androidx.compose.ui.graphics.Color) = drawBehind {
    drawLine(color, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), 1.dp.toPx())
}
