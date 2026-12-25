package run.bespex.maillet

import run.bespex.maillet.kit.LocalWide
import run.bespex.maillet.kit.readWidth

import androidx.compose.foundation.layout.fillMaxHeight
import android.content.Intent
import android.graphics.Color as AColor
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import run.bespex.maillet.core.Attachment
import run.bespex.maillet.core.FolderRole
import run.bespex.maillet.core.MailBody
import java.io.File

/** Reading one mail: head, then the text (plain, or HTML in a WebView without script and, unless allowed, without network). */
@Composable
fun ReaderScreen(model: MailModel, item: Item, onCompose: (Seed) -> Unit, onBack: () -> Unit, onDone: () -> Unit = { model.decide(item, Act.DONE); onBack() }) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var body by remember(item.key) { mutableStateOf<MailBody?>(null) }
    var error by remember(item.key) { mutableStateOf<String?>(null) }
    var images by remember(item.key) { mutableStateOf(model.prefs.imagesAlways) }
    LaunchedEffect(item.key) {
        runCatching { model.body(item) }.onSuccess { body = it; model.markSeen(item) }.onFailure { error = Errors.text(ctx, it) }
    }
    // The attachment being fetched (its place in the mail), and what went wrong with the last one.
    var busy by remember(item.key) { mutableStateOf<Int?>(null) }
    var fileNote by remember(item.key) { mutableStateOf<String?>(null) }
    var saving by remember(item.key) { mutableStateOf<Attachment?>(null) }
    // "Speichern": the system asks where (no storage permission needed), then the file is written there.
    val pickPlace = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        val a = saving
        val target = result.data?.data
        saving = null
        if (a == null || target == null || result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        scope.launch {
            busy = a.partIndex
            fileNote = saveAttachment(ctx, model, item, a, target)
            busy = null
            if (fileNote == null) android.widget.Toast.makeText(ctx, R.string.att_saved, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val m = item.mail
    var kept by remember(item.key) { mutableStateOf(m.flagged) }
    val filing = remember(item.key) { mutableStateOf(false) }
    val keep: (Boolean) -> Unit = { model.keep(item, it); kept = it }
    val tagged = (item.kind == Kind.NEW && item.answerTo != null) || item.kind == Kind.TASK || item.kind == Kind.WAIT
    val headPart = @Composable {
        Column(Modifier.padding(horizontal = 20.dp)) {
            // Stands out by weight and face, not by size: an ordinary subject fits in one or two lines.
            Text(m.subject.ifBlank { stringResource(R.string.no_subject) }, fontFamily = MailFont, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 25.sp)
            var headOpen by remember(item.key) { mutableStateOf(false) }
            MailHead(item, headOpen) { headOpen = !headOpen }
            // A borrowed name always shows; whether the sender is a contact only with the head open.
            if (!item.outgoing) SenderMark(m, full = headOpen)
            // The list may have changed since the mail was opened: a begun answer is saved or thrown away meanwhile.
            val now by model.focus.collectAsState()
            val previews by model.previews.collectAsState()
            val live = item.copy(begun = now.items.firstOrNull { it.key == item.key }?.begun)
            val code by androidx.compose.runtime.produceState<String?>(null, body) {
                value = body?.let { b -> withContext(Dispatchers.Default) { run.bespex.maillet.core.Codes.findIn(m.subject, b) } }
            }
            chipOf(live, roleOf(model, item), previews[item.key].orEmpty(), body, code)?.let { FindingChip(model, live, it, body, onBack) }
            item.answerTo?.let {
                Text(stringResource(R.string.answer_to, it.subject), color = mq.accent, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp)).background(mq.accentSoft).padding(14.dp))
            }
        }
    }
    val bodyPart = @Composable { col: androidx.compose.foundation.layout.ColumnScope ->
        with(col) {
        val b = body
        when {
            error != null -> Column(Modifier.padding(horizontal = 20.dp)) { Notice(error!!) }
            b == null -> Text(stringResource(R.string.loading), color = mq.muted, modifier = Modifier.padding(20.dp))
            else -> {
                if (b.attachments.isNotEmpty()) {
                    Attachments(item.key, b.attachments, busy) { a, what ->
                        if (busy != null) return@Attachments
                        fileNote = null
                        // Saving asks for the place first; the file is fetched once it is chosen.
                        if (what == FileUse.SAVE) { saving = a; runCatching { pickPlace.launch(createIntent(a)) }.onFailure { saving = null; fileNote = ctx.getString(R.string.att_no_app) } }
                        else scope.launch { busy = a.partIndex; fileNote = useAttachment(ctx, model, item, a, what); busy = null }
                    }
                    fileNote?.let { Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp)) { Notice(it) } }
                }
                val hasRemote = b.html?.let { REMOTE.containsMatchIn(it) } == true
                if (hasRemote && !images) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(mq.surface2).padding(start = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ic("image", mq.muted, 20.dp)
                        Text(stringResource(R.string.images_blocked), color = mq.muted, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(10.dp))
                        Text(stringResource(R.string.load_images), color = mq.accent, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, modifier = Modifier.clickable { images = true }.padding(14.dp))
                    }
                }
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    if (b.html != null) HtmlBody(b.html!!, images) else PlainBody(item.key, b.text?.trim().orEmpty()) { link ->
                        // A mail address opens in writing here; everything else goes to the app that knows it (the browser).
                        val mail = if (link.startsWith("mailto:", true)) prefillOf(Intent(Intent.ACTION_VIEW, Uri.parse(link))) else null
                        if (mail != null) onCompose(Seed(Mode.NEW, prefill = mail))
                        else runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            .onFailure { android.widget.Toast.makeText(ctx, R.string.link_no_app, android.widget.Toast.LENGTH_SHORT).show() }
                    }
                }
            }
        }
        }
    }
    // Wide (A64): one rail at the left, as in every sub view: the way back, under a hairline the actions spread over the height,
    // the menu at the foot; the mail gets the rest of the width.
    if (LocalWide.current) {
        Row(Modifier.fillMaxSize().background(mq.page)) {
            SubRail(null, onBack) {
                if (body != null) ActionBar(model, item, kept, keep, onBack, { onCompose(it) }, Modifier.weight(1f).padding(vertical = 4.dp), filing = filing, vertical = true, onDone = onDone)
                else Box(Modifier.weight(1f))
                MailMenu(model, item, kept, keep, { filing.value = true }, onCompose, onBack, onDone = onDone)
            }
            // The mail no wider than a line can be read comfortably (rule 12); the rest stays margin on both sides.
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.readWidth().fillMaxSize().statusBarsPadding().padding(top = 8.dp)) {
                    if (tagged) Box(Modifier.padding(start = 20.dp, bottom = 6.dp)) { Tag(item) }
                    headPart()
                    bodyPart(this)
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().background(mq.page).statusBarsPadding()) {
        // The same head as every sub view: arrow and logo lead back, the menu stands at the right (A36).
        HeadRow(onBack, Modifier.padding(start = 16.dp, end = 8.dp, bottom = 10.dp)) {
            Box(Modifier.weight(1f))
            // What the mail is (ANTWORT DA …) beside the menu, not on a line of its own.
            if (tagged) Box(Modifier.heightIn(min = LOGO_BOX).padding(end = 4.dp), contentAlignment = Alignment.Center) { Tag(item) }
            Box(Modifier.heightIn(min = LOGO_BOX), contentAlignment = Alignment.Center) { MailMenu(model, item, kept, keep, { filing.value = true }, onCompose, onBack, onDone = onDone) }
        }
        headPart()
        bodyPart(this)
        if (body != null) ActionBar(model, item, kept, keep, onBack, { onCompose(it) }, Modifier.navigationBarsPadding().padding(bottom = 4.dp), filing = filing, onDone = onDone)
    }
}

/**
 * Who and when, folded (A57): the sender's name and how long ago; a tap opens the address, all recipients, the full date and the
 * account. Mail of one's own names its recipients instead.
 */
@Composable
private fun MailHead(item: Item, open: Boolean, onToggle: () -> Unit) {
    val ctx = LocalContext.current
    val m = item.mail
    val who = if (item.outgoing) stringResource(R.string.to_x, m.to.joinToString { it.display }) else m.from?.display.orEmpty()
    val others = if (item.outgoing) 0 else (m.to + m.cc).count { it.address.isNotBlank() && !it.address.equals(item.account.settings.address, true) }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onToggle).padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    withStyle(androidx.compose.ui.text.SpanStyle(color = mq.ink, fontWeight = FontWeight.SemiBold)) { append(who) }
                    append(" · ${whenText(ctx, m.date)}")
                    if (others > 0 && !open) append(" · +$others")
                },
                color = mq.muted, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Ic("chev", mq.muted, 16.dp, Modifier.padding(start = 4.dp).rotate(if (open) 180f else 0f))
        }
        if (open) {
            @Composable
            fun line(label: String, value: String) = Row(Modifier.padding(top = 4.dp)) {
                Text(label, color = mq.muted, fontSize = 13.sp, modifier = Modifier.width(56.dp))
                Text(value, color = mq.ink, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
            }
            fun list(p: List<run.bespex.maillet.core.Person>) = p.joinToString("\n") { if (it.name.isNullOrBlank()) it.address else "${it.name} <${it.address}>" }
            Box(Modifier.height(2.dp))
            m.from?.let { line(stringResource(R.string.head_from), list(listOf(it))) }
            if (m.to.isNotEmpty()) line(stringResource(R.string.head_to), list(m.to))
            if (m.cc.isNotEmpty()) line(stringResource(R.string.cc), list(m.cc))
            m.date?.let { line(stringResource(R.string.head_date), java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.FULL, java.text.DateFormat.SHORT).format(java.util.Date.from(it))) }
            line(stringResource(R.string.head_account), item.account.label)
        }
    }
}

/**
 * What the address book says about the sender (A49), when it is in use: a contact; or a warning when someone uses the name of a
 * contact under another address (phishing borrows known names); or, for a person not in the address book, the way to add them.
 */
@Composable
private fun SenderMark(m: run.bespex.maillet.core.MailSummary, full: Boolean) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val contacts by Contacts.entries.collectAsState()
    val from = m.from ?: return
    if (contacts.isEmpty() || !Contacts.active(ctx)) return
    val twin = Contacts.lookalike(m)
    when {
        Contacts.knows(from.address) -> if (full) Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Ic("user", mq.ok, 18.dp)
            Text(stringResource(R.string.contact_known), color = mq.ok, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
        }
        twin != null -> Text(
            stringResource(R.string.contact_lookalike, twin.name, twin.address), color = mq.amber, fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp)).background(mq.surface2).padding(14.dp),
        )
        full && !Contacts.aside(m) && !run.bespex.maillet.core.isNoReply(from.address) -> Row(
            Modifier.padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).clickable { addContact(ctx, from.name, from.address) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ic("userplus", mq.accent, 18.dp)
            Text(stringResource(R.string.contact_unknown), color = mq.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
            Text(stringResource(R.string.contact_add), color = mq.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** Opens "Kontakt anlegen" of the contacts app; the app itself never writes to the address book. */
fun addContact(ctx: android.content.Context, name: String?, address: String) {
    runCatching { ctx.startActivity(Contacts.addIntent(name, address)) }
        .onFailure { android.widget.Toast.makeText(ctx, R.string.contact_no_app, android.widget.Toast.LENGTH_SHORT).show() }
}

private val REMOTE = Regex("(?i)(<img[^>]+src\\s*=\\s*[\"']?https?:|url\\(\\s*[\"']?https?:|<link[^>]+href\\s*=\\s*[\"']?https?:)")

/**
 * "Mehr" at the right of the head and of the focus card (A60; there without "In den Fokus nehmen", [inFocus]): every action on the mail with its name, in three groups (A38): what makes something new
 * (answer, forward), what takes the mail out of the inbox (done, file, delete), what changes it where it stays (star, focus).
 * The bar below repeats the common ones. What makes no sense here is missing: no "done" in the archive, no delete in the trash,
 * a draft only goes on or away. Every move can be taken back.
 */
@Composable
fun MailMenu(model: MailModel, item: Item, kept: Boolean, onKeep: (Boolean) -> Unit, onFile: () -> Unit, onCompose: (Seed) -> Unit, onBack: () -> Unit, inFocus: Boolean = false, onDone: () -> Unit = { model.decide(item, Act.DONE); onBack() }) {
    var open by remember { mutableStateOf(false) }
    val role = roleOf(model, item)
    Box {
        ActionIcon("more", stringResource(R.string.act_more)) { open = true }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp), containerColor = mq.surface) {
            @Composable
            fun entry(icon: String, text: Int, run: () -> Unit) = DropdownMenuItem(
                text = { Text(stringResource(text), fontSize = 16.sp) }, onClick = { open = false; run() }, leadingIcon = { Ic(icon, mq.ink, 22.dp) },
                modifier = Modifier.heightIn(min = 52.dp),
            )
            @Composable
            fun gap() = HorizontalDivider(Modifier.padding(vertical = 4.dp), color = mq.line)
            val delete = mayDelete(model, item, role)
            if (item.draft) {
                entry("edit", R.string.act_edit_draft) { onCompose(Seed(Mode.DRAFT, item)) }
                if (delete) entry("trash", R.string.act_delete) { model.decide(item, Act.TRASH); onBack() }
                return@DropdownMenu
            }
            val waiting = item.kind == Kind.WAIT
            // Something new from the mail.
            if (waiting) entry("reply", R.string.act_chase) { onCompose(Seed(Mode.CHASE, item)) }
            else entry("reply", R.string.reply) { onCompose(Seed(Mode.REPLY, item)) }
            // Answering everyone, only when the mail went to more people than oneself (T38).
            val own = item.account.settings.address.lowercase()
            if (!waiting && (item.mail.to + item.mail.cc).any { it.address.isNotBlank() && it.address.lowercase() != own && it.address.lowercase() != item.mail.from?.address?.lowercase() })
                entry("replyall", R.string.reply_all) { onCompose(Seed(Mode.REPLY, item, all = true)) }
            entry("fwd", R.string.forward) { onCompose(Seed(Mode.FORWARD, item)) }
            gap()
            // The mail leaves the inbox; "done" for a waiting mail ends the waiting and moves nothing.
            if (waiting) entry("check", R.string.act_stop_waiting) { model.endWaiting(item); onBack() }
            else if (role != FolderRole.ARCHIVE) entry("check", R.string.act_done, onDone)
            entry("folder", R.string.act_file, onFile)
            if (delete) entry("trash", R.string.act_delete) { model.decide(item, Act.TRASH); onBack() }
            // The mail stays where it is.
            val star = item.kind != Kind.TASK && !waiting && role != FolderRole.TRASH
            val focus = !inFocus && item.kind in setOf(Kind.NEW, Kind.NOISE, Kind.OLD, Kind.KEPT, Kind.TASK) && !item.isWish(model.prefs.focusKey)
            if (star || focus) gap()
            if (star) entry("star", if (kept) R.string.act_unkeep else R.string.act_keep) { onKeep(!kept) }
            if (focus) entry("focus", R.string.act_focus) { model.takeIntoFocus(item); onBack() }
            // Opened is read; this takes it back. On the card only when there is something to take back.
            val readNow by model.seenNow.collectAsState()
            if (!item.outgoing && (!inFocus || readNow[item.key] ?: item.mail.seen)) entry("eyeoff", R.string.act_unread) { model.markUnread(item); onBack() }
            // The user's word about the sender, as on the desktop (A61).
            val sender = item.mail.from?.address
            if (!item.outgoing && !sender.isNullOrBlank() && item.kind in setOf(Kind.NEW, Kind.NOISE, Kind.KEPT, Kind.OLD)) {
                gap()
                if (Contacts.aside(item.mail)) entry("eye", R.string.act_sender_view) { model.setSenderBox(item, "view") }
                else entry("mute", R.string.act_sender_aside) { model.setSenderBox(item, "aside"); if (inFocus) onBack() }
            }
            // The sender into the address book (A13), when not in it yet.
            val from = item.mail.from
            if (!item.outgoing && from != null && from.address.isNotBlank() && !Contacts.knows(from.address)) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                gap()
                entry("userplus", R.string.act_add_contact) { addContact(ctx, from.name, from.address) }
            }
        }
    }
}

@Composable
fun IconTap(icon: String, description: String, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.padding(0.dp).clip(RoundedCornerShape(24.dp)).clickable(onClick = onClick).semantics { contentDescription = description }.padding(12.dp)) { Ic(icon, mq.ink, 24.dp) }
}

/**
 * The attachments as one quiet line under the head: how many, how large, "Zeigen" (A40). Opened, a list with type, name and size,
 * the first five and then "n weitere"; a long list scrolls in its own space so the text keeps room.
 */
@Composable
private fun Attachments(key: String, list: List<Attachment>, busy: Int?, onUse: (Attachment, FileUse) -> Unit) {
    var open by remember(key) { mutableStateOf(false) }
    var all by remember(key) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
        Row(
            Modifier.fillMaxWidth().clickable { open = !open; all = false }.heightIn(min = 44.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Ic("clip", mq.muted, 18.dp)
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold, color = mq.ink)) { append(pluralStringResource(R.plurals.n_attachments, list.size, list.size)) }
                    append(" · ${sizeText(list.sumOf { it.size })}")
                },
                color = mq.muted, fontSize = 14.sp, modifier = Modifier.weight(1f),
            )
            Text(stringResource(if (open) R.string.att_hide else R.string.att_show), color = mq.accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Ic("chev", mq.accent, 18.dp, Modifier.rotate(if (open) 180f else 0f))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
        if (open) {
            val shown = if (all) list else list.take(5)
            Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                shown.forEachIndexed { i, a ->
                    if (i > 0) Box(Modifier.padding(start = 66.dp, end = 20.dp).fillMaxWidth().height(1.dp).background(mq.line))
                    // A tap opens the file; the menu at the end of the row also saves or shares it. While it is fetched, a small wheel turns.
                    Row(
                        Modifier.fillMaxWidth().clickable { onUse(a, FileUse.OPEN) }.heightIn(min = 50.dp).padding(start = 20.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TypeBadge(a)
                        Text(a.fileName, fontSize = 14.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (busy == a.partIndex) androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), color = mq.accent, strokeWidth = 2.dp)
                        else Text(sizeText(a.size), color = mq.muted, fontSize = 12.5.sp)
                        var menu by remember(key, a.partIndex) { mutableStateOf(false) }
                        Box {
                            ActionIcon("more", stringResource(R.string.att_more, a.fileName), mq.muted) { menu = true }
                            DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(18.dp), containerColor = mq.surface) {
                                listOf(Triple("eye", R.string.att_open, FileUse.OPEN), Triple("save", R.string.att_save, FileUse.SAVE), Triple("share", R.string.att_share, FileUse.SHARE)).forEach { (icon, text, use) ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(text), fontSize = 16.sp) }, onClick = { menu = false; onUse(a, use) }, leadingIcon = { Ic(icon, mq.ink, 22.dp) },
                                        modifier = Modifier.heightIn(min = 52.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                if (shown.size < list.size) Text(
                    pluralStringResource(R.plurals.n_more_attachments, list.size - shown.size, list.size - shown.size), color = mq.accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().clickable { all = true }.padding(horizontal = 20.dp, vertical = 14.dp),
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
        }
    }
}

/** The kind of a file in a small tinted square: its extension (PDF, JPG …), the tint from the extension. */
@Composable
private fun TypeBadge(a: Attachment) {
    val ext = a.fileName.substringAfterLast('.', "").take(4).uppercase().ifEmpty { a.contentType.substringAfter('/').take(4).uppercase() }
    val hue = Math.floorMod(ext.hashCode(), 360).toFloat()
    val ground = if (mq.dark) androidx.compose.ui.graphics.Color.hsl(hue, 0.32f, 0.23f) else androidx.compose.ui.graphics.Color.hsl(hue, 0.55f, 0.90f)
    val ink = if (mq.dark) androidx.compose.ui.graphics.Color.hsl(hue, 0.55f, 0.82f) else androidx.compose.ui.graphics.Color.hsl(hue, 0.55f, 0.28f)
    Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(ground), contentAlignment = Alignment.Center) {
        Text(ext, color = ink, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp, maxLines = 1)
    }
}

internal fun sizeText(n: Int) = if (n < 1024) "$n B" else if (n < 1024 * 1024) "${n / 1024} kB" else "%.1f MB".format(n / 1048576.0)

/** What is done with an attachment. */
private enum class FileUse { OPEN, SAVE, SHARE }

/**
 * A name for the file that is safe as one file name: no path, no leading dots (a name like ".." or "../x" stays inside the folder),
 * never empty.
 */
internal fun safeFileName(name: String): String =
    name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^\\w.\\- ]"), "_").trim().trimStart('.').trim().take(120).ifEmpty { "attachment" }

private fun createIntent(a: Attachment) = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
    .setType(a.contentType.takeIf { it.contains('/') } ?: "application/octet-stream").putExtra(Intent.EXTRA_TITLE, safeFileName(a.fileName))

/**
 * Fetches an attachment and hands it to the app that opens it, or to the one chosen for sharing; the file lives in the cache and
 * is cleared with it. Returns what to tell the user when that did not work, else null.
 */
private suspend fun useAttachment(ctx: android.content.Context, model: MailModel, item: Item, a: Attachment, what: FileUse): String? {
    val uri = runCatching {
        val bytes = model.attachment(item, a.partIndex)
        val file = withContext(Dispatchers.IO) { File(ctx.cacheDir, "attachments").apply { mkdirs() }.resolve(safeFileName(a.fileName)).also { it.writeBytes(bytes) } }
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    }.getOrElse { return ctx.getString(R.string.att_failed, a.fileName, Errors.text(ctx, it)) }
    val type = a.contentType.takeIf { it.contains('/') } ?: "application/octet-stream"
    val intent = if (what == FileUse.SHARE)
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(a.fileName, uri) }, null)
    else Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.fold({ null }, { ctx.getString(R.string.att_no_app) })
}

/** Fetches an attachment and writes it to the place the user chose. Returns what to tell the user when that did not work, else null. */
private suspend fun saveAttachment(ctx: android.content.Context, model: MailModel, item: Item, a: Attachment, target: Uri): String? = runCatching {
    val bytes = model.attachment(item, a.partIndex)
    withContext(Dispatchers.IO) { (ctx.contentResolver.openOutputStream(target) ?: error("Cannot write to the chosen place")).use { it.write(bytes) } }
}.fold({ null }, { ctx.getString(R.string.att_failed, a.fileName, Errors.text(ctx, it)) })

/**
 * A plain text with its signature and the quoted earlier mails folded away (A58); a tap opens them. Links and mail addresses
 * can be tapped ([onLink] gets `http(s)://…` or `mailto:…`), the text can be marked and copied.
 */
@Composable
private fun PlainBody(key: String, text: String, onLink: (String) -> Unit) {
    val parts = remember(key, text) { run.bespex.maillet.core.Folding.text(text) }
    androidx.compose.foundation.text.selection.SelectionContainer {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text(linked(parts.main, onLink), fontFamily = MailFont, fontSize = 17.sp, lineHeight = 25.sp)
            parts.signature?.let { FoldedPart(key, stringResource(R.string.fold_signature), it, onLink) }
            parts.quote?.let { FoldedPart(key, stringResource(R.string.fold_quote), it, onLink) }
        }
    }
}

/** Web links (`http://`, `https://`), `mailto:` links and bare mail addresses in a text. */
private val LINK = Regex("(?i)\\bhttps?://[^\\s<>\"]+|\\bmailto:[^\\s<>\"]+|[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+")

/** [text] with its links made tappable, in the accent and underlined; what closes a sentence or a bracket is not part of a link. */
@Composable
private fun linked(text: String, onLink: (String) -> Unit): androidx.compose.ui.text.AnnotatedString {
    val style = androidx.compose.ui.text.TextLinkStyles(androidx.compose.ui.text.SpanStyle(color = mq.accent, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline))
    return remember(text, style) {
        androidx.compose.ui.text.buildAnnotatedString {
            append(text)
            for (m in LINK.findAll(text)) {
                val raw = m.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '\'', '>')
                if (raw.length < 4) continue
                val target = if (raw.contains("://") || raw.startsWith("mailto:", true)) raw else "mailto:$raw"
                addLink(androidx.compose.ui.text.LinkAnnotation.Clickable(target, style) { onLink(target) }, m.range.first, m.range.first + raw.length)
            }
        }
    }
}

@Composable
private fun FoldedPart(key: String, label: String, text: String, onLink: (String) -> Unit) {
    var open by remember(key, label) { mutableStateOf(false) }
    androidx.compose.foundation.text.selection.DisableSelection {
        Row(
            Modifier.padding(top = 14.dp).clip(RoundedCornerShape(12.dp)).clickable { open = !open }.heightIn(min = 40.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(label, color = mq.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Ic("chev", mq.muted, 16.dp, Modifier.rotate(if (open) 180f else 0f))
        }
    }
    if (open) Text(linked(text, onLink), fontFamily = MailFont, fontSize = 15.sp, lineHeight = 22.sp, color = mq.muted, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun HtmlBody(raw: String, images: Boolean) {
    val sig = stringResource(R.string.fold_signature)
    val quote = stringResource(R.string.fold_quote)
    val foot = stringResource(R.string.fold_footer)
    // Signature, quoted mails and a newsletter's foot folded with <details>, which needs no script (A58).
    val html = remember(raw, sig) {
        run.bespex.maillet.core.Folding.html(raw) { when (it) { run.bespex.maillet.core.Folding.Part.SIGNATURE -> sig; run.bespex.maillet.core.Folding.Part.QUOTE -> quote; run.bespex.maillet.core.Folding.Part.FOOTER -> foot } }
    }
    // The scheme the user chose in the app (A39), not the phone's: otherwise light text lands on the light page.
    val dark = mq.dark
    val ink = if (dark) "#f3f2ef" else "#16181c"
    val page = remember(html, dark) {
        "<html><head><meta name='viewport' content='width=device-width, initial-scale=1'><style>" +
            "body{margin:0;padding:16px 20px;font-family:serif;font-size:17px;line-height:1.5;color:$ink;overflow-wrap:anywhere}" +
            "img{max-width:100%;height:auto}table{max-width:100%}a{color:#0f7f73}" +
            "details.maillet-fold{margin-top:14px}details.maillet-fold>summary{list-style:none;cursor:pointer;color:#8a8780;font:600 14px sans-serif;padding:8px 0}" +
            "details.maillet-fold>summary::-webkit-details-marker{display:none}details.maillet-fold>summary::after{content:' \\25BE'}details.maillet-fold[open]>summary::after{content:' \\25B4'}</style></head><body>$html</body></html>"
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportZoom(false)
                setBackgroundColor(AColor.TRANSPARENT)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(request.url.toString())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        return true
                    }
                }
            }
        },
        update = { wv ->
            wv.settings.blockNetworkLoads = !images
            wv.settings.blockNetworkImage = !images
            wv.settings.isAlgorithmicDarkeningAllowed = dark
            val tag = "${page.hashCode()}/$images"
            if (wv.tag != tag) {
                wv.tag = tag
                wv.loadDataWithBaseURL(null, page, "text/html", "utf-8", null)
            }
        },
    )
}
