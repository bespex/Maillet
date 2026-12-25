package run.bespex.maillet

import run.bespex.maillet.kit.SideBySide

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import run.bespex.maillet.core.FolderInfo
import run.bespex.maillet.core.FolderRole
import run.bespex.maillet.core.FolderRoles

@Composable
private fun OutboxStrip(
    items: List<OutboxItem>, accounts: List<Account>, showAccount: Boolean,
    onRetryAll: () -> Unit, onRetry: (String) -> Unit, onEdit: (String) -> Unit, onDelete: (String) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 14.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, mq.accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .background(mq.surface)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SymbolIcon(SendMark, mq.accent, size = 18.dp)
            Text(stringResource(R.string.outbox_title), color = mq.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(num(items.size), color = mq.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Box(Modifier.weight(1f))
            Text(
                stringResource(R.string.outbox_send_all), color = mq.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onRetryAll).padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        items.forEach { item ->
            val accLabel = accounts.firstOrNull { it.id == item.account }?.label
            Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(1.dp).background(mq.line))
            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(item.subject.ifBlank { stringResource(R.string.no_subject) }, color = mq.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val dest = listOfNotNull(item.to.joinToString(", ").takeIf { it.isNotBlank() }, accLabel.takeIf { showAccount }).joinToString(" · ")
                if (dest.isNotEmpty()) Text(dest, color = mq.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    item.error ?: stringResource(R.string.outbox_waiting),
                    color = if (item.error != null) mq.amber else mq.muted,
                    fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(stringResource(R.string.outbox_retry), color = mq.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onRetry(item.id) }.padding(vertical = 2.dp))
                    Text(stringResource(R.string.outbox_edit), color = mq.ink, fontSize = 13.sp, modifier = Modifier.clickable { onEdit(item.id) }.padding(vertical = 2.dp))
                    Text(stringResource(R.string.outbox_delete), color = mq.muted, fontSize = 13.sp, modifier = Modifier.clickable { onDelete(item.id) }.padding(vertical = 2.dp))
                }
            }
        }
    }
}

private fun roleSymbol(role: FolderRole?): Symbol = when (role) {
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

/** What a place is called: "Alle Eingänge", the name of its role, or the last part of the folder's path. */
fun placeName(c: android.content.Context, p: Place): String = when {
    p.role == FolderRole.INBOX && p.targets.size > 1 -> c.getString(R.string.all_inboxes)
    p.role != null -> FolderRoles.display(p.role, c.resources.configuration.locales[0].language)
    else -> p.targets.first().second.let { parts(it).lastOrNull() ?: it.name }
}

private const val ALL = "all"

/**
 * "Postfächer" (A35): numbers only, no mails. The inbox stands out with what is unread; drafts, sent and archive are rows, the archive
 * last, below spam and trash. With several accounts "Alle" adds them up; the user's own folders belong to one account.
 * The names are there at once, the numbers follow. [covered]: something lies on top; what is below is read again afterwards.
 */
@Composable
fun BoxesScreen(model: MailModel, covered: Boolean, onFolder: (Place) -> Unit, onAddAccount: () -> Unit) {
    val known by model.accounts.collectAsState()
    val accounts = remember(known) { model.active() }
    val state by model.focus.collectAsState()
    val boxes by model.boxes.collectAsState()
    val allOutbox by model.outbox.collectAsState()
    val outboxTick by OutboxEvents.changed.collectAsState()
    val ctx = LocalContext.current
    var chosen by rememberSaveable { mutableStateOf(ALL) }
    val one = if (accounts.size == 1) accounts.first() else accounts.firstOrNull { it.id == chosen }
    LaunchedEffect(outboxTick) { model.refreshOutbox() }
    LaunchedEffect(covered, state.checked, accounts) { if (!covered) model.loadBoxes() }
    PullToRefreshBox(isRefreshing = state.loading, onRefresh = model::refresh, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            val checked = state.checked?.let { stringResource(R.string.checked_at, android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date.from(it))) }
            Header(stringResource(R.string.nav_boxes), listOfNotNull(one?.label ?: stringResource(R.string.n_accounts, accounts.size).takeIf { accounts.isNotEmpty() }, checked).joinToString(" · "))
            if (accounts.isEmpty()) {
                Text(stringResource(R.string.no_account), color = mq.muted, fontSize = 17.sp)
                PrimaryButton(stringResource(R.string.add_account), onAddAccount, Modifier.padding(top = 16.dp))
                return@Column
            }
            fun place(role: FolderRole, of: List<Account>): Place? =
                of.mapNotNull { a -> boxes.folders[a.id]?.firstOrNull { it.role == role && it.selectable }?.let { a to it } }.takeIf { it.isNotEmpty() }?.let(::Place)
            if (accounts.size > 1) {
                Column {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                        TabText(stringResource(R.string.all), one == null) { chosen = ALL }
                        accounts.forEach { a -> TabText(a.label, a.id == one?.id, place(FolderRole.INBOX, listOf(a))?.let(boxes::count)?.unread ?: 0) { chosen = a.id } }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
                    Box(Modifier.height(8.dp))
                }
            }
            val shown = if (one != null) listOf(one) else accounts
            val shownOutbox = remember(allOutbox, one?.id) { if (one != null) allOutbox.filter { it.account == one.id } else allOutbox }
            if (shownOutbox.isNotEmpty()) OutboxStrip(shownOutbox, accounts, showAccount = one == null, onRetryAll = { model.retryOutbox(null) }, onRetry = model::retryOutbox, onEdit = model::editOutbox, onDelete = model::deleteOutbox)
            shown.forEach { a -> boxes.errors[a.id]?.let { Notice("${a.label}: $it") } }
            if (shown.none { it.id in boxes.folders }) {
                if (shown.none { it.id in boxes.errors }) Text(stringResource(R.string.loading), color = mq.muted, modifier = Modifier.padding(8.dp))
                return@Column
            }
            val ids = shown.map { it.id }.toSet()
            val mails = state.items.filter { it.account.id in ids }
            val standard = @androidx.compose.runtime.Composable {
            place(FolderRole.INBOX, shown)?.let { InboxCard(it, boxes, mails) { onFolder(it) } }
            // Every other folder of the role list is a plain row; spam and trash too, without tiles (A40).
            val rows = listOf(FolderRole.DRAFTS, FolderRole.SENT, FolderRole.JUNK, FolderRole.TRASH, FolderRole.ARCHIVE).mapNotNull { place(it, shown) }
            if (rows.isNotEmpty()) Column(Modifier.fillMaxWidth()) {
                Hairline(0.dp, 0.dp)
                rows.forEach { p ->
                    val waiting = if (p.role == FolderRole.SENT) keptView(mails).waiting.size else 0
                    val n = boxes.count(p)?.total
                    FolderRow(
                        roleSymbol(p.role), placeName(ctx, p), if (p.role == FolderRole.ARCHIVE) null else n?.let(::num) ?: "",
                        // Drafts wait to be finished: the one number here that asks for something.
                        live = p.role == FolderRole.DRAFTS && (n ?: 0) > 0,
                        sub = if (waiting > 0) pluralStringResource(R.plurals.n_waiting, waiting, waiting) else null, dot = true,
                    ) { onFolder(p) }
                    Hairline(FOLDER_TEXT, 0.dp)
                }
            }
            }
            val ownPart = @androidx.compose.runtime.Composable {
            if (one != null) OwnFolders(model, one, boxes.folders[one.id].orEmpty().filter { it.role == null }, boxes, onFolder)
            else {
                Label(stringResource(R.string.label_my_folders), top = 22.dp)
                Column(Modifier.fillMaxWidth()) {
                    accounts.filter { it.id in boxes.folders }.forEachIndexed { i, a ->
                        if (i > 0) Hairline(FOLDER_TEXT, 0.dp)
                        val names = levelOf(boxes.folders.getValue(a.id).filter { it.role == null }, emptyList()).joinToString { it.name }
                        FolderRow(FolderMark, a.label, null, sub = names.ifEmpty { stringResource(R.string.no_own_folders) }, more = true) { chosen = a.id }
                    }
                }
            }
            }
            // Wide (A64): the folders every account has on the left, the own folders beside them.
            SideBySide(left = standard, right = ownPart)
        }
    }
}

/** The inbox: how many mails are unread, how many there are, since when the oldest lies there and whether an answer has come. */
@Composable
private fun InboxCard(p: Place, boxes: BoxesState, mails: List<Item>, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val n = boxes.count(p)
    val inbox = p.targets.map { (a, f) -> a.id to f.name }.toSet()
    val loaded = mails.filter { (it.account.id to it.mail.folder) in inbox }
    val answers = loaded.count { it.kind == Kind.NEW && it.answerTo != null }
    // The oldest is only known when the whole inbox is loaded.
    val oldest = if (n != null && n.total > 0 && loaded.size >= n.total) loaded.mapNotNull { it.mail.date }.minOrNull() else null
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(top = 18.dp, bottom = 16.dp, start = 2.dp, end = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(placeName(ctx, p), color = mq.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Chevron()
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 70.dp), verticalAlignment = Alignment.Bottom) {
            if (n != null) {
                Text(num(n.unread), color = if (n.unread > 0) mq.accent else mq.muted, fontWeight = FontWeight.ExtraLight, fontSize = 64.sp, lineHeight = 70.sp, letterSpacing = (-2).sp, modifier = Modifier.alignByBaseline())
                Text(stringResource(R.string.unread), fontSize = 16.sp, modifier = Modifier.alignByBaseline().padding(start = 10.dp))
            }
            Column(Modifier.weight(1f).padding(start = 8.dp, bottom = 8.dp), horizontalAlignment = Alignment.End) {
                if (answers > 0) Text(
                    pluralStringResource(R.plurals.n_answers, answers, answers), color = mq.onAccent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp,
                    modifier = Modifier.padding(bottom = 3.dp).clip(RoundedCornerShape(7.dp)).background(mq.accent).padding(horizontal = 7.dp, vertical = 2.dp),
                )
                if (n != null) Text(pluralStringResource(R.plurals.n_in_inbox, n.total, num(n.total)), color = mq.muted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.End)
                if (oldest != null) Text(stringResource(R.string.oldest, rowTime(ctx, oldest)), color = mq.muted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
private fun Chevron() = Ic("chev", mq.muted, 20.dp, Modifier.rotate(-90f))

/** Where the name of a folder row begins; the hairlines start here. */
private val FOLDER_TEXT = 40.dp

/** A folder as a row: symbol, name, its number ("" while it is asked for), a short line below; [more] when the row leads further down. */
@Composable
private fun FolderRow(symbol: Symbol, name: String, number: String?, live: Boolean = false, sub: String? = null, dot: Boolean = false, more: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(FOLDER_TEXT).padding(end = 16.dp), contentAlignment = Alignment.CenterStart) { SymbolIcon(symbol, mq.muted, size = 22.dp) }
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 16.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (dot) Text("●", color = mq.amber, fontSize = 10.sp)
                Text(sub, color = mq.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (more) Chevron()
        else if (number != null) Text(number, color = if (live) mq.accent else mq.muted, fontWeight = if (live) FontWeight.Medium else FontWeight.Light, fontSize = 16.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

/** An account as a tab: the chosen one underlined in the accent, with the unread number when there is one. */
@Composable
private fun TabText(text: String, selected: Boolean, count: Int = 0, onClick: () -> Unit) {
    Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max).clickable(onClick = onClick).semantics { this.selected = selected }) {
        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text, color = if (selected) mq.ink else mq.muted, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            if (count > 0) Text(num(count), color = mq.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(2.dp)).background(if (selected) mq.accent else androidx.compose.ui.graphics.Color.Transparent))
    }
}

/** "Meine Ordner" of one account, one level at a time, with the number of mails; a search from eight folders on. */
@Composable
private fun OwnFolders(model: MailModel, account: Account, own: List<FolderInfo>, boxes: BoxesState, onFolder: (Place) -> Unit) {
    var path by remember(account.id) { mutableStateOf(emptyList<String>()) }
    var q by remember(account.id) { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    BackHandler(enabled = path.isNotEmpty()) { path = path.dropLast(1) }
    val level = levelOf(own, path)
    val self = if (path.isEmpty()) null else own.firstOrNull { parts(it) == path && it.selectable }
    if (path.isEmpty()) Label(stringResource(R.string.label_my_folders), level.size.takeIf { it > 0 }, top = 22.dp)
    else Row(
        Modifier.padding(top = 16.dp, bottom = 2.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.back)) { path = path.dropLast(1) }.heightIn(min = 48.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Ic("back", mq.accent, 18.dp)
        Text((listOf(stringResource(R.string.label_my_folders)) + path).joinToString(" › ").uppercase(), color = mq.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
    }
    if (own.size >= 8 && path.isEmpty()) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(bottom = 10.dp), singleLine = true, label = { Text(stringResource(R.string.search_folder)) })
    }
    val here = level.filter { path.isNotEmpty() || q.isBlank() || it.name.contains(q, true) }
    // Only the numbers that are on screen are asked for.
    val wanted = listOfNotNull(self?.name) + level.filter { !it.children && it.folder?.selectable == true }.map { it.folder!!.name }
    LaunchedEffect(account.id, wanted) { model.countFolders(account, wanted) }
    Column(Modifier.fillMaxWidth()) {
        fun number(f: FolderInfo?) = f?.let { boxes.count(account, it.name) }?.total?.let(::num) ?: ""
        self?.let { f ->
            FolderRow(FolderMark, stringResource(R.string.this_folder), number(f)) { onFolder(Place(listOf(account to f))) }
            Hairline(FOLDER_TEXT, 0.dp)
        }
        here.forEach { l ->
            if (l.children || l.folder == null) {
                val n = levelOf(own, path + l.name).size
                FolderRow(FolderMark, l.name, null, sub = pluralStringResource(R.plurals.n_subfolders, n, n), more = true) { path = path + l.name }
            } else FolderRow(FolderMark, l.name, number(l.folder)) { onFolder(Place(listOf(account to l.folder))) }
            Hairline(FOLDER_TEXT, 0.dp)
        }
        Row(Modifier.fillMaxWidth().clickable { asking = true }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(FOLDER_TEXT).padding(end = 16.dp), contentAlignment = Alignment.CenterStart) { SymbolIcon(pathMark("M12 5v14M5 12h14"), mq.accent, size = 22.dp) }
            Text(stringResource(R.string.new_folder), color = mq.accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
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
                        runCatching { model.createFolder(account, own, path, n) }.onSuccess { model.loadBoxes() }.onFailure { model.problem.value = model.why(it) }
                    }
                }) { Text(stringResource(R.string.create)) }
            },
            dismissButton = { androidx.compose.material3.TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** A choice between a few: the chosen one in the accent, with a number when there is one to show. */
@Composable
fun Pill(text: String, selected: Boolean, count: Int = 0, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.heightIn(min = 44.dp).clip(shape).background(if (selected) mq.accentSoft else mq.surface)
            .border(1.dp, if (selected) mq.accent else mq.line, shape).clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(text, color = if (selected) mq.accent else mq.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (count > 0) Text(num(count), color = mq.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

/** The newest mails of a place, by day. */
@Composable
fun FolderScreen(model: MailModel, place: Place, onOpen: (Item) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    var mails by remember(place) { mutableStateOf<List<Item>?>(null) }
    var errors by remember(place) { mutableStateOf<Map<String, String>>(emptyMap()) }
    val boxes by model.boxes.collectAsState()
    val state by model.focus.collectAsState()
    // Read again after a refresh: an undo brings a mail back.
    // How many mails of every folder are asked for: grows with "Ältere laden", so that a refresh keeps what was loaded.
    var limit by remember(place) { mutableStateOf(PAGE) }
    var loadingOlder by remember(place) { mutableStateOf(false) }
    // Nothing older came: the end of the folder is reached.
    var atEnd by remember(place) { mutableStateOf(false) }
    LaunchedEffect(place, state.checked) {
        val (list, failed) = model.mailsOf(place, limit)
        mails = list
        errors = failed
        place.targets.forEach { (a, f) -> model.countFolders(a, listOf(f.name)) }
    }
    val total = boxes.count(place)?.total
    var emptying by remember(place) { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    if (emptying) {
        val n = total ?: mails?.size ?: 0
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { emptying = false },
            title = { Text(pluralStringResource(R.plurals.empty_confirm, n, num(n))) },
            text = { Text(stringResource(R.string.empty_cannot_undo)) },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    emptying = false
                    mails = emptyList()
                    scope.launch {
                        val (_, failed) = model.emptyPlace(place)
                        if (failed != null) model.problem.value = failed
                        val (list, err) = model.mailsOf(place)
                        mails = list
                        errors = err
                    }
                }) { Text(stringResource(R.string.empty_now), color = mq.danger) }
            },
            dismissButton = { androidx.compose.material3.TextButton({ emptying = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    SubFrame(placeName(ctx, place), onBack) {
    Column(Modifier.fillMaxSize().background(mq.page).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
        val where = if (place.targets.size > 1) stringResource(R.string.all_accounts) else place.targets.first().first.label
        Header(placeName(ctx, place), listOfNotNull(where, total?.let { pluralStringResource(R.plurals.n_mails, it, num(it)) }).joinToString(" · "), onBack)
        errors.forEach { (id, msg) -> Notice("${place.targets.firstOrNull { it.first.id == id }?.first?.label ?: id}: $msg") }
        val list = mails
        if (list == null) { Text(stringResource(R.string.loading), color = mq.muted); return@Column }
        if ((place.role == FolderRole.JUNK || place.role == FolderRole.TRASH) && list.isNotEmpty()) {
            SecondaryButton(stringResource(if (place.role == FolderRole.JUNK) R.string.empty_spam else R.string.empty_trash), { emptying = true }, Modifier.fillMaxWidth().padding(bottom = 18.dp))
        }
        if (list.isEmpty() && errors.isEmpty()) Text(pluralStringResource(R.plurals.n_mails, 0, num(0)), color = mq.muted, fontSize = 17.sp, modifier = Modifier.padding(top = 24.dp))
        list.groupBy { dayGroup(it.mail.date) }.entries.forEachIndexed { i, (day, part) ->
            Label(stringResource(day), top = if (i == 0) 0.dp else 24.dp)
            val drop: (String) -> Unit = { gone -> mails = mails?.filter { m -> m.key != gone } }
            when (place.role) {
                FolderRole.INBOX -> MailList(model, part, onOpen, byDay = true) { inboxSwipes(model, it, drop) }
                FolderRole.SENT -> MailList(model, part, onOpen, byDay = true)
                FolderRole.DRAFTS -> MailList(model, part, onOpen, byDay = true) { draftSwipes(model, it, drop) }
                else -> MailList(model, part, onOpen, byDay = true) { folderSwipes(model, place.role, it, drop) }
            }
        }
        // "Ältere laden": the next page of every folder of the place; gone once the folder has no older mail.
        if (list.size >= PAGE && !atEnd && total != null && total > list.size) {
            Text(stringResource(R.string.newest_of, num(list.size), num(total)), color = mq.muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 10.dp))
            SecondaryButton(stringResource(if (loadingOlder) R.string.loading else R.string.load_older), {
                if (loadingOlder) return@SecondaryButton
                loadingOlder = true
                scope.launch {
                    runCatching { model.olderOf(place, mails.orEmpty()) }
                        .onSuccess { more ->
                            if (more.isEmpty()) atEnd = true
                            else { limit += PAGE; mails = (mails.orEmpty() + more).distinctBy { it.key }.sortedByDescending { it.mail.date } }
                        }
                        .onFailure { model.problem.value = model.why(it) }
                    loadingOlder = false
                }
            })
        }
    }
    }
}

/**
 * A mail in the inbox under "Postfächer" swipes as in "Im Blick" (A43, A45): right is done; left keeps it, or deletes a mail
 * under "Nebenbei" when delete is offered. A mail that leaves the inbox leaves the list at once; a kept one has no left swipe.
 */
@Composable
private fun inboxSwipes(model: MailModel, item: Item, drop: (String) -> Unit): Swipes {
    fun SwipeAction.leaving() = SwipeAction(label, symbol, ground, ink) { drop(item.key); run() }
    val left = when {
        item.mail.flagged || item.kind == Kind.KEPT -> null
        Contacts.aside(item.mail) && model.prefs.deleteOffered -> trashAction(model, item).leaving()
        else -> keepAction(model, item)
    }
    return Swipes(doneAction(model, item).leaving(), left)
}

/**
 * A mail in another folder (A47): right brings it back into the inbox ("Kein Spam" from spam, "Wiederherstellen" from the
 * trash); left deletes it, always (A48). In the trash there is no left swipe: deleting for good is the button.
 */
@Composable
private fun folderSwipes(model: MailModel, role: FolderRole?, item: Item, drop: (String) -> Unit): Swipes {
    fun SwipeAction.leaving() = SwipeAction(label, symbol, ground, ink) { drop(item.key); run() }
    val back = when (role) { FolderRole.JUNK -> R.string.act_not_spam; FolderRole.TRASH -> R.string.act_restore; else -> R.string.act_to_inbox }
    val left = if (role != FolderRole.TRASH) trashAction(model, item).leaving() else null
    return Swipes(restoreAction(model, item, back).leaving(), left)
}

/** A draft: only left, to delete it, always (A48); there is nowhere else for it to go (A47). */
@Composable
private fun draftSwipes(model: MailModel, item: Item, drop: (String) -> Unit): Swipes =
    Swipes(left = trashAction(model, item).let { a -> SwipeAction(a.label, a.symbol, a.ground, a.ink) { drop(item.key); a.run() } })
