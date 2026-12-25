package run.bespex.maillet

import run.bespex.maillet.kit.SHEET_WIDTH

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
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
import run.bespex.maillet.core.FolderRole

/** One symbol, no label: the name is for screen readers. */
@Composable
fun ActionIcon(icon: String, description: String, tint: androidx.compose.ui.graphics.Color = mq.ink, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Ic(icon, tint, 26.dp) }
}

/**
 * Whether a mail may be deleted here (A48): out of the inbox ("Im Blick", Gemerkt, the inbox folder) and out of "Gesendet" only
 * when delete is offered, since some people never delete a mail; out of the archive, spam, drafts and own folders always; out of
 * the trash never (that would be for good: the button "Papierkorb leeren" does it).
 */
fun mayDelete(model: MailModel, item: Item, role: run.bespex.maillet.core.FolderRole?): Boolean = when {
    role == FolderRole.TRASH -> false
    item.mail.folder.equals("INBOX", ignoreCase = true) || role == FolderRole.INBOX || role == FolderRole.SENT || item.kind == Kind.WAIT -> model.prefs.deleteOffered
    else -> true
}

/** The role of the folder the mail lies in (archive, trash, …), or null for the inbox and plain folders. */
@Composable
fun roleOf(model: MailModel, item: Item): run.bespex.maillet.core.FolderRole? {
    val boxes by model.boxes.collectAsState()
    return boxes.folders[item.account.id]?.firstOrNull { it.name == item.mail.folder }?.role
}

/**
 * The common decisions as symbols (A38): reply, keep (the star), file, (when switched on) delete with a second tap, and "done" always
 * at the right end. What makes no sense where the mail lies is missing: no "done" in the archive, no star and no delete in the
 * trash. [kept] says the mail is starred; [onKeep] sets or takes away the star (A30). "Mehr" stands at the top ([MailMenu]).
 * [onDone] is what "done" does. [filing] opens the folder picker; pass it to open the picker from elsewhere too.
 */
@Composable
fun ActionBar(
    model: MailModel, item: Item, kept: Boolean, onKeep: (Boolean) -> Unit, onDecided: () -> Unit, onCompose: (Seed) -> Unit,
    modifier: Modifier = Modifier, filing: MutableState<Boolean> = remember { mutableStateOf(false) }, vertical: Boolean = false,
    onDone: () -> Unit = { model.decide(item, Act.DONE); onDecided() },
) {
    var sure by remember { mutableStateOf(false) }
    val glide = LocalGlide.current
    val role = roleOf(model, item)
    LaunchedEffect(sure) { if (sure) { delay(3000); sure = false } }
    val actions = @Composable {
        if (item.draft) ActionIcon("edit", stringResource(R.string.act_edit_draft), mq.accent) { onCompose(Seed(Mode.DRAFT, item)) }
        else {
        val waiting = item.kind == Kind.WAIT
        // A sent mail that waits for an answer is nudged ("Nachhaken") or no longer expected; every other mail is answered or done.
        if (waiting) ActionIcon("reply", stringResource(R.string.act_chase), mq.accent) { onCompose(Seed(Mode.CHASE, item)) }
        else ActionIcon("reply", stringResource(R.string.reply), mq.accent) { onCompose(Seed(Mode.REPLY, item)) }
        if (item.kind != Kind.TASK && !waiting && role != FolderRole.TRASH) {
            ActionIcon(if (kept) "starfill" else "star", stringResource(if (kept) R.string.act_unkeep else R.string.act_keep), if (kept) mq.amber else mq.ink) { if (kept) onKeep(false) else glide(-1f) { onKeep(true) } }
        }
        ActionIcon("folder", stringResource(R.string.act_file)) { filing.value = true }
        if (mayDelete(model, item, role)) {
            if (sure) Text(
                stringResource(R.string.act_sure), color = mq.onDanger, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(mq.danger).clickable { glide(1f) { model.decide(item, Act.TRASH); onDecided() } }.padding(horizontal = 14.dp, vertical = 14.dp),
            ) else ActionIcon("trash", stringResource(R.string.act_delete)) { sure = true }
        }
        if (waiting) ActionIcon("check", stringResource(R.string.act_stop_waiting), mq.ok) { model.endWaiting(item); onDecided() }
        else if (role != FolderRole.ARCHIVE) ActionIcon("check", stringResource(R.string.act_done), mq.ok) { glide(1f, onDone) }
        }
    }
    // Wide (A64), the actions stand in a column at the right edge, under the thumb.
    if (vertical) Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) { actions() }
    else Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) { actions() }
    if (filing.value) FilePicker(model, item.account, onPick = { filing.value = false; glide(1f) { model.decide(item, Act.FILE, it); onDecided() } }, onClose = { filing.value = false })
}

private fun fileOrder(f: FolderInfo) = if (f.role == run.bespex.maillet.core.FolderRole.ARCHIVE) 0 else 1

/** Chooses a folder to file the mail in: all folders of the account, with a search. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilePicker(model: MailModel, account: Account, onPick: (String) -> Unit, onClose: () -> Unit) {
    var folders by remember { mutableStateOf<List<FolderInfo>?>(null) }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(account.id) { folders = runCatching { model.folders(account) }.getOrDefault(emptyList()) }
    ModalBottomSheet(onDismissRequest = onClose, sheetMaxWidth = SHEET_WIDTH, containerColor = mq.page) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().heightIn(min = 320.dp)) {
            Text(stringResource(R.string.file_title), fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(bottom = 10.dp))
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.search_folder)) })
            val list = folders?.filter { it.selectable && it.name.contains(q, true) }?.sortedWith(compareBy({ fileOrder(it) }, { it.name.lowercase() })).orEmpty()
            LazyColumn(Modifier.padding(top = 8.dp)) {
                items(list, key = { it.name }) { f ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(f.name) }.padding(vertical = 14.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Ic("folder", mq.muted, 22.dp)
                        Text(folderLabel(f), fontSize = 17.sp)
                    }
                }
            }
        }
    }
}
