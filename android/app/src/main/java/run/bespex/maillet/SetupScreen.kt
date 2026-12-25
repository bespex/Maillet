package run.bespex.maillet

import run.bespex.maillet.kit.formWidth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import run.bespex.maillet.core.AccountSettings
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.Security
import run.bespex.maillet.core.ServerSettings
import java.util.UUID

/** Set up or change an account: address and password are enough for known services; server and ports can be changed. */
@Composable
fun SetupScreen(model: MailModel, existing: Account?, onDone: () -> Unit, pendingShare: Boolean = false, onSaved: () -> Unit = onDone) {
    BackHandler(onBack = onDone)
    val s = existing?.settings
    var address by remember { mutableStateOf(s?.address ?: "") }
    var password by remember { mutableStateOf("") }
    var label by remember { mutableStateOf(existing?.label ?: "") }
    // The name the recipients see beside the address; without one the address stands alone.
    var name by remember { mutableStateOf(s?.displayName ?: "") }
    var imapHost by remember { mutableStateOf(s?.imap?.host ?: "") }
    var imapPort by remember { mutableStateOf((s?.imap?.port ?: 993).toString()) }
    var smtpHost by remember { mutableStateOf(s?.smtp?.host ?: "") }
    var smtpPort by remember { mutableStateOf((s?.smtp?.port ?: 465).toString()) }
    var user by remember { mutableStateOf(s?.user ?: "") }
    var invalid by remember { mutableStateOf(s?.allowInvalidCerts ?: false) }
    var archive by remember { mutableStateOf(existing?.archiveFolder ?: "") }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun sec(port: Int, ssl: Int) = if (port == ssl) Security.SSL else Security.STARTTLS
    fun settings(): AccountSettings {
        val ip = imapPort.toIntOrNull() ?: 993
        val sp = smtpPort.toIntOrNull() ?: 465
        val pw = password.ifEmpty { s?.password ?: "" }
        return AccountSettings(
            imap = ServerSettings(imapHost.trim(), ip, sec(ip, 993)), smtp = ServerSettings(smtpHost.trim(), sp, sec(sp, 465)),
            user = user.ifBlank { address }.trim(), password = pw, address = address.trim(), displayName = name.trim(), allowInvalidCerts = invalid,
        )
    }

    val ctx = androidx.compose.ui.platform.LocalContext.current
    var list by remember { mutableStateOf(MailProviders.local(ctx)) }
    LaunchedEffect(Unit) { list = withContext(Dispatchers.IO) { MailProviders.refresh(ctx) } }
    var chosen by remember { mutableStateOf<MailProvider?>(null) }
    var picking by remember { mutableStateOf(existing == null) }
    val provider = chosen ?: list.find(address)

    fun apply(p: MailProvider, addr: String) {
        imapHost = p.imapHost; imapPort = p.imapPort.toString(); smtpHost = p.smtpHost; smtpPort = p.smtpPort.toString()
        user = if (p.usernameIsLocalPart) addr.substringBefore('@') else ""
        if (archive.isBlank() && p.archiveFolder != null) archive = p.archiveFolder
    }

    fun onAddress(v: String) {
        address = v
        if (existing != null || chosen != null) return
        val p = list.find(v)
        if (p != null && p.signInSupported) apply(p, v)
        else if (p != null) { imapHost = ""; smtpHost = "" }
        else guessServers(v)?.let { g -> imapHost = g.imapHost; smtpHost = g.smtpHost; imapPort = g.imapPort.toString(); smtpPort = g.smtpPort.toString(); user = "" }
    }

    val ok = address.contains('@') && imapHost.isNotBlank() && smtpHost.isNotBlank() && (password.isNotEmpty() || existing != null)
    if (picking) {
        ProviderPicker(list.offered, onDone, onPick = { p -> chosen = p; if (p != null) apply(p, address); picking = false }, pendingShare = pendingShare)
        return
    }
    SubFrame(stringResource(if (existing == null) R.string.add_account else R.string.edit_account), onDone) {
    Column(Modifier.formWidth().fillMaxSize().background(mq.page).statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
        Header(stringResource(if (existing == null) R.string.add_account else R.string.edit_account), null, onDone, below = {
            HeadHint(stringResource(if (pendingShare) R.string.setup_pending_share else R.string.setup_hint))
        })
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(address, ::onAddress, stringResource(R.string.f_address), KeyboardType.Email)
            // An address of one's own at Google (Workspace) is known by the server only.
            val isGmailAddress = address.trim().lowercase().let { it.endsWith("@gmail.com") || it.endsWith("@googlemail.com") }
            if (Errors.isGoogle(imapHost) || isGmailAddress) GoogleCard() else provider?.let { p -> ProviderCard(p) }
            Field(password, { password = it }, stringResource(if (existing == null) R.string.f_password else R.string.f_password_keep), KeyboardType.Password, secret = true)
            Field(name, { name = it }, stringResource(R.string.f_name))
            Field(label, { label = it }, stringResource(R.string.f_label))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(imapHost, { imapHost = it }, stringResource(R.string.f_imap), KeyboardType.Uri, Modifier.weight(1f))
                Field(imapPort, { imapPort = it }, stringResource(R.string.f_port), KeyboardType.Number, Modifier.weight(0.42f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(smtpHost, { smtpHost = it }, stringResource(R.string.f_smtp), KeyboardType.Uri, Modifier.weight(1f))
                Field(smtpPort, { smtpPort = it }, stringResource(R.string.f_port), KeyboardType.Number, Modifier.weight(0.42f))
            }
            Field(user, { user = it }, stringResource(R.string.f_user), KeyboardType.Email)
            Field(archive, { archive = it }, stringResource(R.string.f_archive))
            Row(Modifier.toggleable(invalid, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = { invalid = it }), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.f_invalid_certs), modifier = Modifier.weight(1f), fontSize = 15.sp)
                Switch(invalid, null)
            }
        }
        result?.let { (good, text) -> Text(text, color = if (good) mq.ok else mq.amber, modifier = Modifier.padding(top = 14.dp), fontSize = 14.sp) }
        Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(stringResource(if (busy) R.string.checking else R.string.check_connection), {
                if (busy) return@SecondaryButton
                busy = true; result = null
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching { MailClient(settings()).use { it.testConnection(); it.testSmtp() } }
                    }
                    result = r.fold({ true to ctx.getString(R.string.check_ok_both) }, { false to Errors.text(ctx, it, imapHost) })
                    busy = false
                }
            })
            PrimaryButton(stringResource(R.string.save), {
                val st = settings()
                model.saveAccount(Account(existing?.id ?: UUID.randomUUID().toString(), label.ifBlank { address.substringAfter('@') }, st, archive.trim(), existing?.disabled ?: false))
                onSaved()
            }, enabled = ok)
            if (existing != null) {
                // The settings account (A61): said so, or offered; removing it first names where the shared settings go.
                val shared by model.sharedStatus.collectAsState()
                val home = shared.account == existing.id
                if (home) Text(stringResource(R.string.settings_home_this), color = mq.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 6.dp))
                else if (shared.ids[existing.id] != null) SecondaryButton(stringResource(R.string.settings_home_make), { model.makeHome(existing) })
                var asking by remember { mutableStateOf(false) }
                SecondaryButton(stringResource(R.string.remove_account), { if (home) asking = true else { model.removeAccount(existing.id); onDone() } })
                if (asking) {
                    val next = model.successor(existing)
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { asking = false },
                        title = { Text(stringResource(R.string.remove_account)) },
                        text = { Text(if (next != null) stringResource(R.string.remove_home_text, existing.label, next.label) else stringResource(R.string.remove_home_last, existing.label)) },
                        confirmButton = { androidx.compose.material3.TextButton({ asking = false; model.removeAccount(existing.id); onDone() }) { Text(stringResource(R.string.remove_confirm)) } },
                        dismissButton = { androidx.compose.material3.TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Text, modifier: Modifier = Modifier, secret: Boolean = false) {
    var shown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (secret && !shown) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        trailingIcon = if (secret) ({
            androidx.compose.material3.IconButton({ shown = !shown }) {
                Ic(if (shown) "eyeoff" else "eye", mq.muted)
            }
        }) else null,
    )
}

/** Google has no app passwords before the 2-Step Verification is on, and drops them when the password changes. */
@Composable
private fun GoogleCard() {
    Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).background(mq.accentSoft).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.google_title), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = mq.accent, fontSize = 15.sp)
        Text(stringResource(R.string.google_two_step_text), fontSize = 14.sp)
        CardLink(stringResource(R.string.google_two_step), "https://support.google.com/accounts/answer/185839")
        Text(stringResource(R.string.google_app_password_text), fontSize = 14.sp)
        CardLink(stringResource(R.string.provider_open_app_password), "https://myaccount.google.com/apppasswords")
        Text(stringResource(R.string.google_changed), color = mq.muted, fontSize = 13.sp)
    }
}

@Composable
private fun CardLink(text: String, link: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Text(
        text, color = mq.accent, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold, fontSize = 14.sp,
        modifier = Modifier.clickable { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }.padding(vertical = 6.dp),
    )
}

/** What the list knows about the service of the address: its name, what to do first, and where to get an app password. */
@Composable
private fun ProviderCard(p: MailProvider) {
    val warn = !p.signInSupported
    Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).background(if (warn) mq.amberSoft else mq.accentSoft).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(if (warn) R.string.provider_unsupported else R.string.provider_known, p.name), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = if (warn) mq.amber else mq.accent, fontSize = 15.sp)
        if (warn) Text(stringResource(R.string.provider_oauth), color = mq.amber, fontSize = 14.sp)
        else if (p.method == "app-password") Text(stringResource(R.string.provider_app_password), fontSize = 14.sp)
        if (!warn) p.note()?.let { Text(it, fontSize = 14.sp) }
        if (!warn) (p.appPasswordLink ?: p.docsLink)?.let { CardLink(stringResource(if (p.appPasswordLink != null) R.string.provider_open_app_password else R.string.provider_open_docs), it) }
    }
}
