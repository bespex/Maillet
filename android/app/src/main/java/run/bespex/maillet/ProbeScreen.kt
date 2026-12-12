package run.bespex.maillet

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import run.bespex.maillet.core.AccountSettings
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.Outgoing
import run.bespex.maillet.core.Security
import run.bespex.maillet.core.ServerSettings

private fun security(port: Int, ssl: Int, starttls: Int) = when (port) {
    ssl -> Security.SSL
    starttls -> Security.STARTTLS
    else -> Security.SSL
}

/** The connection test of E2 (A5, A3): not the real interface, only enough to try a service on a phone. */
@Composable
fun ProbeScreen() {
    var imapHost by remember { mutableStateOf("") }
    var imapPort by remember { mutableStateOf("993") }
    var smtpHost by remember { mutableStateOf("") }
    var smtpPort by remember { mutableStateOf("465") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    val log by Probe.log.collectAsState()
    val idle by Probe.idleRunning.collectAsState()
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    fun account() = AccountSettings(
        imap = ServerSettings(imapHost.trim(), imapPort.toIntOrNull() ?: 993, security(imapPort.toIntOrNull() ?: 993, 993, 143)),
        smtp = ServerSettings(smtpHost.trim(), smtpPort.toIntOrNull() ?: 465, security(smtpPort.toIntOrNull() ?: 465, 465, 587)),
        user = user.trim(), password = pass,
    ).also { Probe.account = it }

    fun run(label: String, block: (AccountSettings) -> String) = scope.launch {
        val a = account()
        Probe.add("$label …")
        val result = withContext(Dispatchers.IO) { runCatching { block(a) } }
        Probe.add(result.fold({ "$label: $it" }, { "$label failed: ${it.javaClass.simpleName}: ${it.message}" }))
    }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        account()
        context.startForegroundService(Intent(context, ProbeService::class.java))
    }

    Column(Modifier.statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Maillet · connection test", fontSize = 20.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(imapHost, { imapHost = it }, Modifier.weight(1f), label = { Text("IMAP server") }, singleLine = true)
            OutlinedTextField(imapPort, { imapPort = it }, Modifier.weight(0.45f), label = { Text("Port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(smtpHost, { smtpHost = it }, Modifier.weight(1f), label = { Text("SMTP server") }, singleLine = true)
            OutlinedTextField(smtpPort, { smtpPort = it }, Modifier.weight(0.45f), label = { Text("Port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("User name (also the sender address)") }, singleLine = true)
        OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("Password (kept in memory only)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { run("IMAP") { a -> MailClient(a).use { it.testConnection() } } }) { Text("Check IMAP") }
            Button(onClick = {
                run("SMTP") { a -> MailClient(a).use { it.send(Outgoing(to = listOf(a.address), subject = "Maillet test", text = "Sent from the connection test.")) }.let { "sent $it" } }
            }) { Text("Send test") }
        }
        Button(onClick = {
            if (idle) context.startService(Intent(context, ProbeService::class.java).setAction("run.bespex.maillet.STOP"))
            else notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }) { Text(if (idle) "Stop IDLE" else "Start IDLE") }
        LazyColumn(Modifier.weight(1f, fill = true)) {
            items(log) { Text(it, fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp)) }
        }
    }
}
