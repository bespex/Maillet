package run.bespex.maillet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import run.bespex.maillet.core.FolderInfo
import run.bespex.maillet.core.FolderRole
import run.bespex.maillet.core.MailSummary

private fun icon(f: FolderInfo) = when (f.role) {
    FolderRole.INBOX -> "inbox"; FolderRole.SENT -> "send"; FolderRole.DRAFTS -> "file"
    FolderRole.ARCHIVE -> "box"; FolderRole.TRASH -> "trash"; FolderRole.JUNK -> "mute"; null -> "folder"
}

private fun order(f: FolderInfo) = when (f.role) {
    FolderRole.INBOX -> 0; FolderRole.SENT -> 1; FolderRole.DRAFTS -> 2; FolderRole.ARCHIVE -> 3; FolderRole.TRASH -> 5; FolderRole.JUNK -> 6; null -> 4
}

/** "Postfächer": with one account its folders as a plain list, with several each account folds open (A20). */
@Composable
fun BoxesScreen(model: MailModel, onFolder: (Account, String) -> Unit, onAddAccount: () -> Unit) {
    val accounts by model.accounts.collectAsState()
    var open by remember { mutableStateOf(accounts.firstOrNull()?.id) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 120.dp)) {
        Header(stringResource(R.string.nav_boxes), if (accounts.size > 1) stringResource(R.string.n_accounts, accounts.size) else accounts.firstOrNull()?.label)
        if (accounts.isEmpty()) {
            Text(stringResource(R.string.no_account), color = mq.muted, fontSize = 17.sp)
            PrimaryButton(stringResource(R.string.add_account), onAddAccount, Modifier.padding(top = 16.dp))
        }
        accounts.forEach { a ->
            if (accounts.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).card(RoundedCornerShape(22.dp)).clickable { open = if (open == a.id) null else a.id }.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(a.label, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                    Ic("chev", mq.muted)
                }
            }
            if (accounts.size == 1 || open == a.id) FolderList(model, a) { onFolder(a, it) }
        }
    }
}

@Composable
private fun FolderList(model: MailModel, a: Account, onFolder: (String) -> Unit) {
    var folders by remember(a.id) { mutableStateOf<List<FolderInfo>?>(null) }
    var error by remember(a.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(a.id) { runCatching { model.folders(a) }.onSuccess { folders = it }.onFailure { error = it.message } }
    error?.let { Notice(it) }
    if (folders == null && error == null) Text(stringResource(R.string.loading), color = mq.muted, modifier = Modifier.padding(8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        folders?.filter { it.selectable }?.sortedWith(compareBy({ order(it) }, { it.name.lowercase() }))?.forEach { f ->
            Row(
                Modifier.fillMaxWidth().card(RoundedCornerShape(20.dp)).clickable { onFolder(f.name) }.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Ic(icon(f))
                Text(f.name, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            }
        }
    }
}

/** The mails of one folder, newest first. */
@Composable
fun FolderScreen(model: MailModel, account: Account, folder: String, onOpen: (Item) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var mails by remember(folder) { mutableStateOf<List<MailSummary>?>(null) }
    var error by remember(folder) { mutableStateOf<String?>(null) }
    var drafts by remember(folder) { mutableStateOf(false) }
    LaunchedEffect(folder) { drafts = runCatching { model.folders(account).firstOrNull { it.name == folder }?.role == FolderRole.DRAFTS }.getOrDefault(false) }
    LaunchedEffect(folder) { runCatching { model.mailsOf(account, folder) }.onSuccess { mails = it }.onFailure { error = it.message } }
    Column(Modifier.fillMaxSize().background(mq.page).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
        Row { IconTap("back", stringResource(R.string.back), onBack) }
        Header(folder, mails?.size?.let { stringResource(R.string.n_mails, it) })
        error?.let { Notice(it) }
        if (mails == null && error == null) Text(stringResource(R.string.loading), color = mq.muted)
        mails?.forEach { m -> Item(account, m, Kind.REST, draft = drafts).let { i -> MailRow(i) { onOpen(i) } } }
    }
}
