package run.bespex.maillet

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
import androidx.compose.runtime.getValue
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
fun SetupScreen(model: MailModel, existing: Account?, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    val s = existing?.settings
    var address by remember { mutableStateOf(s?.address ?: "") }
    var password by remember { mutableStateOf("") }
    var label by remember { mutableStateOf(existing?.label ?: "") }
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
            user = user.ifBlank { address }.trim(), password = pw, address = address.trim(), allowInvalidCerts = invalid,
        )
    }

    fun onAddress(v: String) {
        address = v
        if (existing == null) guessServers(v)?.let { g -> imapHost = g.imapHost; smtpHost = g.smtpHost; imapPort = g.imapPort.toString(); smtpPort = g.smtpPort.toString() }
    }

    val ok = address.contains('@') && imapHost.isNotBlank() && smtpHost.isNotBlank() && (password.isNotEmpty() || existing != null)
    Column(Modifier.fillMaxSize().background(mq.page).statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
        Row { IconTap("back", stringResource(R.string.back), onDone) }
        Header(stringResource(if (existing == null) R.string.add_account else R.string.edit_account), stringResource(R.string.setup_hint))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(address, ::onAddress, stringResource(R.string.f_address), KeyboardType.Email)
            Field(password, { password = it }, stringResource(if (existing == null) R.string.f_password else R.string.f_password_keep), KeyboardType.Password, secret = true)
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.f_invalid_certs), modifier = Modifier.weight(1f), fontSize = 15.sp)
                Switch(invalid, { invalid = it })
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
                    result = r.fold({ true to "✓ IMAP · SMTP" }, { false to (it.message ?: it.javaClass.simpleName) })
                    busy = false
                }
            })
            PrimaryButton(stringResource(R.string.save), {
                val st = settings()
                model.saveAccount(Account(existing?.id ?: UUID.randomUUID().toString(), label.ifBlank { address.substringAfter('@') }, st, archive.trim(), existing?.disabled ?: false))
                onDone()
            }, enabled = ok)
            if (existing != null) SecondaryButton(stringResource(R.string.remove_account), { model.removeAccount(existing.id); onDone() })
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Text, modifier: Modifier = Modifier, secret: Boolean = false) {
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    )
}
