package run.bespex.maillet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import run.bespex.maillet.core.FolderInfo

/** One symbol, no label: the name is for screen readers. */
@Composable
fun ActionIcon(icon: String, description: String, tint: androidx.compose.ui.graphics.Color = mq.ink, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Ic(icon, tint, 26.dp) }
}

/** The decisions as symbols: done, task, pin, file, and (when switched on) delete with a second tap. */
@Composable
fun ActionBar(model: MailModel, item: Item, pinned: Boolean, onPin: (Boolean) -> Unit, onDecided: () -> Unit, onCompose: (Seed) -> Unit, modifier: Modifier = Modifier) {
    var filing by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    LaunchedEffect(sure) { if (sure) { delay(3000); sure = false } }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        if (item.draft) { ActionIcon("edit", stringResource(R.string.act_edit_draft), mq.accent) { onCompose(Seed(Mode.DRAFT, item)) }; return@Row }
        ActionIcon("reply", stringResource(R.string.reply), mq.accent) { onCompose(Seed(Mode.REPLY, item)) }
        ActionIcon("check", stringResource(R.string.act_done), mq.ok) { model.decide(item, Act.DONE); onDecided() }
        if (item.kind != Kind.TASK) ActionIcon("task", stringResource(R.string.act_task), mq.amber) { model.decide(item, Act.TASK); onDecided() }
        ActionIcon("star", stringResource(if (pinned) R.string.act_unpin else R.string.act_pin), if (pinned) mq.amber else mq.ink) { model.pin(item, !pinned); onPin(!pinned) }
        ActionIcon("folder", stringResource(R.string.act_file)) { filing = true }
        Box {
            ActionIcon("more", stringResource(R.string.act_more)) { more = true }
            androidx.compose.material3.DropdownMenu(more, { more = false }) {
                androidx.compose.material3.DropdownMenuItem({ Text(stringResource(R.string.forward)) }, { more = false; onCompose(Seed(Mode.FORWARD, item)) })
            }
        }
        if (model.prefs.deleteOffered) {
            if (sure) Text(
                stringResource(R.string.act_sure), color = mq.onAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(mq.accent).clickable { model.decide(item, Act.TRASH); onDecided() }.padding(horizontal = 14.dp, vertical = 14.dp),
            ) else ActionIcon("trash", stringResource(R.string.act_delete)) { sure = true }
        }
    }
    if (filing) FilePicker(model, item.account, onPick = { filing = false; model.decide(item, Act.FILE, it); onDecided() }, onClose = { filing = false })
}

private fun fileOrder(f: FolderInfo) = if (f.role == run.bespex.maillet.core.FolderRole.ARCHIVE) 0 else 1

/** Chooses a folder to file the mail in: all folders of the account, with a search. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilePicker(model: MailModel, account: Account, onPick: (String) -> Unit, onClose: () -> Unit) {
    var folders by remember { mutableStateOf<List<FolderInfo>?>(null) }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(account.id) { folders = runCatching { model.folders(account) }.getOrDefault(emptyList()) }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = mq.page) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().heightIn(min = 320.dp)) {
            Text(stringResource(R.string.file_title), fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(bottom = 10.dp))
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.search_folder)) })
            val list = folders?.filter { it.selectable && it.name.contains(q, true) }?.sortedWith(compareBy({ fileOrder(it) }, { it.name.lowercase() })).orEmpty()
            LazyColumn(Modifier.padding(top = 8.dp)) {
                items(list, key = { it.name }) { f ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(f.name) }.padding(vertical = 14.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Ic("folder", mq.muted, 22.dp)
                        Text(f.name, fontSize = 17.sp)
                    }
                }
            }
        }
    }
}

/** A row that can be swiped: right = done, left = task. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeRow(model: MailModel, item: Item, onOpen: () -> Unit) {
    if (item.kind == Kind.WAIT) { MailRow(item, onOpen); return }
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        when {
            v == SwipeToDismissBoxValue.StartToEnd -> { model.decide(item, Act.DONE); true }
            v == SwipeToDismissBoxValue.EndToStart && item.kind != Kind.TASK -> { model.decide(item, Act.TASK); true }
            else -> false
        }
    })
    SwipeToDismissBox(
        state, enableDismissFromEndToStart = item.kind != Kind.TASK,
        backgroundContent = {
            val right = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Box(
                Modifier.fillMaxSize().padding(bottom = 10.dp).clip(RoundedCornerShape(22.dp)).background(if (right) mq.ok else mq.amber).padding(horizontal = 24.dp),
                contentAlignment = if (right) Alignment.CenterStart else Alignment.CenterEnd,
            ) { Ic(if (right) "check" else "task", mq.onAccent, 28.dp) }
        },
    ) { MailRow(item, onOpen) }
}
