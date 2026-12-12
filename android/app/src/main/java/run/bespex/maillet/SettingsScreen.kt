package run.bespex.maillet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Settings: accounts first (with a warning when one cannot be read), then how mail is shown. */
@Composable
fun SettingsScreen(model: MailModel, onEditAccount: (Account?) -> Unit, onProbe: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val accounts by model.accounts.collectAsState()
    val focus by model.focus.collectAsState()
    var images by remember { mutableStateOf(model.prefs.imagesAlways) }
    var rest by remember { mutableStateOf(model.prefs.showRest) }
    var delete by remember { mutableStateOf(model.prefs.deleteOffered) }
    var days by remember { mutableStateOf(model.prefs.inboxDays) }
    var wait by remember { mutableStateOf(model.prefs.undoSendSeconds) }
    Column(Modifier.fillMaxSize().background(mq.page).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
        Row { IconTap("back", stringResource(R.string.back), onBack) }
        Header(stringResource(R.string.settings), null)
        Label(stringResource(R.string.label_accounts), accounts.size)
        accounts.forEach { a ->
            val err = focus.errors[a.id]
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).card(RoundedCornerShape(20.dp)).clickable { onEditAccount(a) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(when { a.disabled -> mq.muted; err != null -> mq.accent; focus.loaded -> mq.ok; else -> mq.muted }))
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(a.label, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(err ?: if (a.disabled) stringResource(R.string.disabled) else a.settings.address, color = if (err != null) mq.amber else mq.muted, fontSize = 13.sp)
                }
                Ic("chev", mq.muted)
            }
        }
        SecondaryButton(stringResource(R.string.add_account), { onEditAccount(null) }, Modifier.padding(top = 4.dp))
        Label(stringResource(R.string.label_display))
        SwitchRow(stringResource(R.string.set_images), stringResource(R.string.set_images_hint), images) { images = it; model.prefs.imagesAlways = it }
        SwitchRow(stringResource(R.string.set_rest), stringResource(R.string.set_rest_hint), rest) { rest = it; model.prefs.showRest = it; model.refresh() }
        SwitchRow(stringResource(R.string.set_delete), stringResource(R.string.set_delete_hint), delete) { delete = it; model.prefs.deleteOffered = it }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).card(RoundedCornerShape(20.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.set_days), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(stringResource(R.string.set_days_hint), color = mq.muted, fontSize = 13.sp)
            }
            Stepper("−") { if (days > 1) { days--; model.prefs.inboxDays = days; model.refresh() } }
            Text("$days", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 12.dp))
            Stepper("+") { if (days < 60) { days++; model.prefs.inboxDays = days; model.refresh() } }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).card(RoundedCornerShape(20.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.set_undo), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(stringResource(R.string.set_undo_hint), color = mq.muted, fontSize = 13.sp)
            }
            Stepper("−") { if (wait > 0) { wait = (wait - 5).coerceAtLeast(0); model.prefs.undoSendSeconds = wait } }
            Text("$wait s", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 8.dp))
            Stepper("+") { if (wait < 60) { wait = (wait + 5).coerceAtMost(60); model.prefs.undoSendSeconds = wait } }
        }
        Label(stringResource(R.string.label_test))
        SecondaryButton(stringResource(R.string.open_probe), onProbe)
    }
}

@Composable
private fun Stepper(text: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(mq.surface2).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Text(text, fontSize = 22.sp) }
}

@Composable
private fun SwitchRow(title: String, hint: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).card(RoundedCornerShape(20.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(hint, color = mq.muted, fontSize = 13.sp)
        }
        Switch(value, onChange)
    }
}
