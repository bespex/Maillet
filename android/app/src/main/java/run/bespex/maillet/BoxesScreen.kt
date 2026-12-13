package run.bespex.maillet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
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

private fun tileSymbol(role: FolderRole?): Symbol = when (role) {
    FolderRole.INBOX -> InboxMark; FolderRole.SENT -> SendMark; FolderRole.DRAFTS -> DraftMark
    FolderRole.ARCHIVE -> ArchiveMark; FolderRole.TRASH -> TrashMark; FolderRole.JUNK -> SpamMark; null -> FolderMark
}

/** The parts of a folder's path below the inbox prefix some servers put before every folder. */
private fun parts(f: FolderInfo): List<String> {
    val p = f.name.split(f.separator).filter { it.isNotEmpty() }
    return if (p.size > 1 && p.first().equals("INBOX", ignoreCase = true)) p.drop(1) else p
}

/** What stands at one level of the user's own folders: its name, the folder itself if there is one, and whether more lie below. */
private data class Level(val name: String, val folder: FolderInfo?, val children: Boolean)

private fun levelOf(own: List<FolderInfo>, path: List<String>): List<Level> {
    val below = own.map { it to parts(it) }.filter { (_, p) -> p.size > path.size && p.take(path.size) == path }
    return below.map { (_, p) -> p[path.size] }.distinct().sortedBy { it.lowercase() }.map { name ->
        val exact = below.firstOrNull { (_, p) -> p.size == path.size + 1 && p[path.size] == name }?.first
        Level(name, exact, below.any { (_, p) -> p.size > path.size + 1 && p[path.size] == name })
    }
}

/**
 * "Postfächer" (A30): the inbox as a big tile with its unread count, five small tiles (drafts, sent, archive, spam, trash)
 * named by their role in the language of the app, then "Meine Ordner" as cards, one level at a time. With several accounts a
 * pill picks the account. Numbers only where something is to be done: inbox and drafts.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoxesScreen(model: MailModel, onFolder: (Account, String) -> Unit, onAddAccount: () -> Unit) {
    val accounts by model.accounts.collectAsState()
    var chosen by rememberSaveable { mutableStateOf(accounts.firstOrNull()?.id) }
    val account = accounts.firstOrNull { it.id == chosen } ?: accounts.firstOrNull()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp)) {
        Header(stringResource(R.string.nav_boxes), if (accounts.size > 1) stringResource(R.string.n_accounts, accounts.size) else account?.label)
        if (account == null) {
            Text(stringResource(R.string.no_account), color = mq.muted, fontSize = 17.sp)
            PrimaryButton(stringResource(R.string.add_account), onAddAccount, Modifier.padding(top = 16.dp))
            return@Column
        }
        if (accounts.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                accounts.forEach { a -> Pill(a.label, a.id == account.id) { chosen = a.id } }
            }
        }
        var folders by remember(account.id) { mutableStateOf<List<FolderInfo>?>(null) }
        var error by remember(account.id) { mutableStateOf<String?>(null) }
        var reload by remember { mutableStateOf(0) }
        LaunchedEffect(account.id, reload) { runCatching { model.folders(account) }.onSuccess { folders = it; error = null }.onFailure { error = it.message } }
        error?.let { Notice(it) }
        val list = folders
        if (list == null && error == null) Text(stringResource(R.string.loading), color = mq.muted, modifier = Modifier.padding(8.dp))
        if (list == null) return@Column
        val byRole = list.filter { it.selectable && it.role != null }.groupBy { it.role }
        byRole[FolderRole.INBOX]?.firstOrNull()?.let { f ->
            Row(
                Modifier.fillMaxWidth().card(RoundedCornerShape(26.dp)).clickable { onFolder(account, f.name) }.padding(horizontal = 20.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SymbolIcon(InboxMark, mq.accent, size = 32.dp, stroke = 1.8f)
                Text(folderLabel(f), fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                if (f.unread > 0) {
                    Text(f.unread.toString(), color = mq.accent, fontWeight = FontWeight.Light, fontSize = 34.sp)
                    Text(stringResource(R.string.unread), color = mq.muted, fontSize = 13.sp)
                }
            }
        }
        val small = listOf(FolderRole.DRAFTS, FolderRole.SENT, FolderRole.ARCHIVE, FolderRole.JUNK, FolderRole.TRASH).mapNotNull { r -> byRole[r]?.firstOrNull() }
        if (small.isNotEmpty()) {
            FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), maxItemsInEachRow = 3, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                small.forEach { f ->
                    Column(
                        Modifier.weight(1f).card(RoundedCornerShape(22.dp)).clickable { onFolder(account, f.name) }.padding(vertical = 16.dp, horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box {
                            SymbolIcon(tileSymbol(f.role), mq.ink, size = 28.dp, stroke = 1.7f)
                            // Only the drafts carry a number: what still waits to be finished.
                            if (f.unread > 0) Text(
                                f.unread.toString(), color = mq.onAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-6).dp).clip(CircleShape).background(mq.accent).padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                        Text(folderLabel(f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                    }
                }
                // Keeps the last row's tiles as wide as the others.
                repeat((3 - small.size % 3) % 3) { Box(Modifier.weight(1f)) }
            }
        }
        OwnFolders(model, account, list.filter { it.role == null }, onFolder) { reload++ }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OwnFolders(model: MailModel, account: Account, own: List<FolderInfo>, onFolder: (Account, String) -> Unit, created: () -> Unit) {
    var path by remember(account.id) { mutableStateOf(emptyList<String>()) }
    var q by remember(account.id) { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    BackHandler(enabled = path.isNotEmpty()) { path = path.dropLast(1) }
    Label(if (path.isEmpty()) stringResource(R.string.label_my_folders) else path.joinToString(" › "))
    if (own.size >= 8 && path.isEmpty()) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(bottom = 10.dp), singleLine = true, label = { Text(stringResource(R.string.search_folder)) })
    }
    val here = levelOf(own, path).filter { q.isBlank() || it.name.contains(q, true) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (path.isNotEmpty()) {
            // One step back, and the folder itself when it holds mail.
            Pill("‹ " + stringResource(R.string.back), false) { path = path.dropLast(1) }
            own.firstOrNull { parts(it) == path && it.selectable }?.let { f ->
                FolderCard(path.last(), stringResource(R.string.this_folder), account, f, false) { onFolder(account, f.name) }
            }
        }
        here.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { l ->
                    Box(Modifier.weight(1f)) {
                        FolderCard(l.name, null, account, l.folder, l.children) {
                            if (l.children || l.folder == null) path = path + l.name else onFolder(account, l.folder.name)
                        }
                    }
                }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).dashedBorder(mq.muted.copy(alpha = 0.5f), 22.dp).clickable { asking = true }.padding(vertical = 18.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) { Text("+ " + stringResource(R.string.new_folder), color = mq.muted, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
    }
    if (asking) {
        var name by remember { mutableStateOf("") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.new_folder)) },
            text = { OutlinedTextField(name, { name = it.replace("\n", "") }, singleLine = true, label = { Text(stringResource(R.string.folder_name)) }) },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    val n = name.trim()
                    asking = false
                    if (n.isNotEmpty()) scope.launch {
                        runCatching { model.createFolder(account, own, path, n) }.onSuccess { created() }.onFailure { model.problem.value = it.message }
                    }
                }) { Text(stringResource(R.string.create)) }
            },
            dismissButton = { androidx.compose.material3.TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private val DOTS = listOf<@Composable () -> Color>({ mq.accent }, { mq.amber }, { mq.ok }, { mq.wait })

/** One folder of the user's own as a card with a colour dot, "›" when more lies below it. */
@Composable
private fun FolderCard(name: String, sub: String?, account: Account, folder: FolderInfo?, children: Boolean, onClick: () -> Unit) {
    val dot = DOTS[Math.floorMod(name.hashCode(), DOTS.size)]()
    Row(
        Modifier.fillMaxWidth().card(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (sub != null) Text(sub, color = mq.muted, fontSize = 12.sp)
        }
        if (children) Text("›", color = mq.muted, fontSize = 22.sp)
    }
}

/** A choice between a few: the chosen one in the accent. */
@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.heightIn(min = 44.dp).clip(shape).background(if (selected) mq.accentSoft else mq.surface2)
            .border(1.dp, if (selected) mq.accent else mq.line, shape).clickable(onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (selected) mq.accent else mq.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
}

private fun Modifier.dashedBorder(color: Color, radius: androidx.compose.ui.unit.Dp): Modifier = drawBehind {
    drawRoundRect(color, cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
}

/** The mails of one folder, newest first. */
@Composable
fun FolderScreen(model: MailModel, account: Account, folder: String, onOpen: (Item) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var mails by remember(folder) { mutableStateOf<List<MailSummary>?>(null) }
    var error by remember(folder) { mutableStateOf<String?>(null) }
    var drafts by remember(folder) { mutableStateOf(false) }
    var title by remember(folder) { mutableStateOf(folder) }
    LaunchedEffect(folder) {
        runCatching { model.folders(account).firstOrNull { it.name == folder } }.getOrNull()?.let { drafts = it.role == FolderRole.DRAFTS; title = folderLabel(it) }
    }
    LaunchedEffect(folder) { runCatching { model.mailsOf(account, folder) }.onSuccess { mails = it }.onFailure { error = it.message } }
    Column(Modifier.fillMaxSize().background(mq.page).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
        Row { IconTap("back", stringResource(R.string.back), onBack) }
        Header(title, mails?.size?.let { stringResource(R.string.n_mails, it) })
        error?.let { Notice(it) }
        if (mails == null && error == null) Text(stringResource(R.string.loading), color = mq.muted)
        mails?.forEach { m -> Item(account, m, Kind.REST, draft = drafts).let { i -> MailRow(i, { onOpen(i) }) } }
    }
}
