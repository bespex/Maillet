package run.bespex.maillet

import run.bespex.maillet.kit.LocalWide
import run.bespex.maillet.kit.SHEET_WIDTH
import run.bespex.maillet.kit.readWidth

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import kotlinx.coroutines.launch
import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import run.bespex.maillet.core.MailBody
import run.bespex.maillet.core.Outgoing
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

enum class Mode { NEW, REPLY, FORWARD, DRAFT, CHASE }

/**
 * What a new mail starts from: nothing, an answer to a mail, a forward, or a draft to write on. [all] answers everyone at once;
 * [prefill] comes from outside, a `mailto:` link or something shared with Maillet.
 */
data class Seed(val mode: Mode, val item: Item? = null, val all: Boolean = false, val prefill: Prefill? = null)

/** A mail begun by another app: addresses, subject and text of a `mailto:` link, or text and files shared with Maillet. */
data class Prefill(
    val to: List<String> = emptyList(),
    val cc: List<String> = emptyList(),
    val bcc: List<String> = emptyList(),
    val subject: String = "",
    val text: String = "",
    val files: List<android.net.Uri> = emptyList(),
)

/**
 * What is being written. Held by the layer it is shown in, which the model keeps: so the mail outlives a turn of the screen and
 * a change of the scheme, and comes back as it was when it could not be sent. The files stay in memory only.
 */
class Writing(val id: String = java.util.UUID.randomUUID().toString()) {
    var account by mutableStateOf<Account?>(null)
    var to by mutableStateOf("")
    var cc by mutableStateOf("")
    var bcc by mutableStateOf("")
    var subject by mutableStateOf("")
    var tv by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))
    /** The others of a mail answered, offered as "+N" behind the recipient (T38); empty once they are in. */
    var others by mutableStateOf(listOf<run.bespex.maillet.core.Person>())
    /** Files sent along, added through the paper clip (A51). */
    var files by mutableStateOf(listOf<run.bespex.maillet.core.Enclosure>())
    var inReplyTo by mutableStateOf<String?>(null)
    var references by mutableStateOf(emptyList<String>())
    var expect by mutableStateOf(false)
    var finishAfter by mutableStateOf(true)
    var showCc by mutableStateOf(false)
    var ready by mutableStateOf(false)
    /** The start (quote, draft, what another app handed over) is in: it is not fetched again. */
    var seeded = false
    /** The draft on the server this mail replaces once it is sent or kept again. */
    var draft: Pair<String, Long>? = null
    /** The mail as it started or as the server holds it as a draft; null when it is new here. Leaving saves only a change. */
    var initial: Outgoing? = null
    /** Said above the mail: why it is back (the send failed) or where it comes from (left unsent by an earlier run). */
    var note by mutableStateOf<String?>(null)
}

/** The sender's name as owner, for "Lenas Mail ist erledigt": the first name when the address shows it is a person, else the whole name. */
internal fun ownerName(ctx: android.content.Context, p: run.bespex.maillet.core.Person?): String? {
    val name = p?.name?.trim()?.takeIf { it.isNotEmpty() && !it.contains('@') } ?: return null
    val parts = name.split(Regex("\\s+"))
    val first = parts.first().trim(',', '"', '\'')
    val local = p.address.substringBefore('@').lowercase()
    val short = if (parts.size in 2..3 && first.length > 1 && local.contains(first.lowercase())) first else name
    val sibilant = short.lowercase().let { it.endsWith("s") || it.endsWith("ß") || it.endsWith("x") || it.endsWith("z") }
    return ctx.getString(if (sibilant) R.string.possessive_sibilant else R.string.possessive, short)
}

private fun plain(b: MailBody): String = b.text?.trim()?.takeIf { it.isNotEmpty() }
    ?: b.html?.let { Html.fromHtml(it, Html.FROM_HTML_MODE_COMPACT).toString().trim() }.orEmpty()

private fun quote(ctx: android.content.Context, item: Item, text: String): String {
    val m = item.mail
    val date = m.date?.let { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).format(it.atZone(ZoneId.systemDefault())) } ?: ""
    return "\n\n" + ctx.getString(R.string.quote_intro, date, m.from?.display ?: "") + "\n" + text.lines().joinToString("\n") { "> $it" }
}

private fun addresses(s: String) = s.split(',', ';', ' ', '\n').map { it.trim() }.filter { it.contains('@') }

private fun prefixed(prefix: String, subject: String) = if (subject.trim().startsWith(prefix, ignoreCase = true)) subject.trim() else "$prefix $subject".trim()

/** Writing: a new mail, an answer, a forward or a draft. Answering can finish the mail in one go. */
@Composable
internal fun ComposeScreen(model: MailModel, layer: Layer.Compose, onClose: () -> Unit) {
    val seed = layer.seed
    val w = layer.writing
    val ctx = LocalContext.current
    val accounts by model.accounts.collectAsState()
    val item = seed.item
    // The account chosen, else the one of the mail answered, else the first that is in use.
    val account = w.account ?: item?.account ?: accounts.firstOrNull { !it.disabled } ?: accounts.firstOrNull()
    var to by w::to
    var cc by w::cc
    var bcc by w::bcc
    var others by w::others
    var files by w::files
    var showFiles by remember { mutableStateOf(false) }
    val attachLabel = stringResource(R.string.attach_title)
    val sendLabel = stringResource(R.string.send)
    val fileScope = androidx.compose.runtime.rememberCoroutineScope()
    val pickFiles = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        fileScope.launch {
            val read = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { uris.mapNotNull { readFile(ctx, it) } }
            val room = MAX_ATTACHMENTS - files.sumOf { it.size }
            var used = 0
            val fit = read.takeWhile { used += it.size; used <= room }
            files = files + fit
            if (fit.size < read.size) android.widget.Toast.makeText(ctx, ctx.getString(R.string.attach_too_big, MAX_ATTACHMENTS / 1048576), android.widget.Toast.LENGTH_LONG).show()
        }
    }
    // Names for the addresses in the head (T54): the mail answered first, then the address book.
    val names = remember(item, Contacts.entries.collectAsState().value) {
        val m = item?.mail
        Contacts.entries.value.associate { it.address.lowercase() to it.name }.filterValues { it.isNotBlank() } +
            (listOfNotNull(m?.from) + m?.to.orEmpty() + m?.cc.orEmpty()).filter { !it.name.isNullOrBlank() }.associate { it.address.lowercase() to it.name!! }
    }
    // Suggestions from the address book (A49) for the field being written in: "to", "cc" or none.
    var writingIn by remember { mutableStateOf("") }
    val contacts by Contacts.entries.collectAsState()
    LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Contacts.ensure(ctx) } }
    // Without the address book: offered once where it helps, at "An"; allowing it switches it on (A49).
    var offer by remember { mutableStateOf(!Contacts.active(ctx) && !model.prefs.contactsOfferDone) }
    val contactScope = androidx.compose.runtime.rememberCoroutineScope()
    val askContacts = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        offer = false; model.prefs.contactsOfferDone = true
        if (granted) {
            model.prefs.useContacts = true
            contactScope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Contacts.ensure(ctx) }; model.refresh() }
        }
    }
    var subject by w::subject
    var tv by w::tv
    val text = tv.text
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val toFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var inReplyTo by w::inReplyTo
    var references by w::references
    var expect by w::expect
    var ready by w::ready
    var showCc by w::showCc
    var menu by remember { mutableStateOf(false) }

    fun outgoing() = Outgoing(addresses(to), addresses(cc), subject, text, inReplyTo, references, files, addresses(bcc))

    LaunchedEffect(layer) {
        // Back after a turn of the screen, or back from a send that failed: everything is there already.
        if (w.seeded) {
            ready = true
            runCatching { if (to.isBlank()) toFocus.requestFocus() else focus.requestFocus() }
            return@LaunchedEffect
        }
        if (seed.mode == Mode.DRAFT && item != null) model.holdBack(item)
        if (seed.mode == Mode.DRAFT && item != null) w.draft = item.mail.folder to item.mail.uid
        // A mail begun elsewhere (T43): a mailto: link or something shared.
        seed.prefill?.let { p ->
            to = p.to.joinToString(", "); cc = p.cc.joinToString(", "); bcc = p.bcc.joinToString(", "); showCc = p.cc.isNotEmpty() || p.bcc.isNotEmpty()
            subject = p.subject; tv = androidx.compose.ui.text.input.TextFieldValue(p.text, androidx.compose.ui.text.TextRange(0))
            if (p.files.isNotEmpty()) {
                val read = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { p.files.mapNotNull { readFile(ctx, it) } }
                if (read.size < p.files.size) android.widget.Toast.makeText(ctx, ctx.getString(R.string.attach_unreadable), android.widget.Toast.LENGTH_LONG).show()
                var used = 0
                val fit = read.takeWhile { used += it.size; used <= MAX_ATTACHMENTS }
                files = fit
                if (fit.size < read.size) android.widget.Toast.makeText(ctx, ctx.getString(R.string.attach_too_big, MAX_ATTACHMENTS / 1048576), android.widget.Toast.LENGTH_LONG).show()
            }
            w.seeded = true
            ready = true
            runCatching { if (to.isBlank()) toFocus.requestFocus() else focus.requestFocus() }
            return@LaunchedEffect
        }
        // A new mail starts in the "To" field, with the keyboard up.
        if (item == null) { w.seeded = true; ready = true; runCatching { toFocus.requestFocus() }; return@LaunchedEffect }
        runCatching {
            when (seed.mode) {
                Mode.REPLY -> {
                    val body = plain(model.body(item))
                    val m = item.mail
                    val own = setOf(item.account.settings.address.lowercase())
                    // Answers go where the sender asks (Reply-To), the rest of the people of the mail can be added. An answer to
                    // a mail of one's own (in "Gesendet") goes to the people it was written to, not to oneself.
                    val mine = item.sent || m.from?.address?.lowercase() in own
                    val answer = if (mine && m.to.isNotEmpty()) m.to else m.replyTo.ifEmpty { listOfNotNull(m.from) }
                    to = answer.joinToString(", ") { it.address }
                    val taken = answer.map { it.address.lowercase() }.toSet()
                    val rest = (if (mine) m.cc else m.to + m.cc).filter { it.address.isNotBlank() && it.address.lowercase() !in own && it.address.lowercase() !in taken }
                        .distinctBy { it.address.lowercase() }
                    if (seed.all && rest.isNotEmpty()) { cc = rest.joinToString(", ") { it.address }; showCc = true } else others = rest
                    subject = prefixed("Re:", m.subject)
                    inReplyTo = m.messageId
                    references = m.references
                    tv = androidx.compose.ui.text.input.TextFieldValue(quote(ctx, item, body), androidx.compose.ui.text.TextRange(0))
                }
                Mode.CHASE -> {
                    // A nudge: an answer to one's own mail, to the same people, with "Antwort erwartet" on.
                    val m = item.mail
                    to = m.to.joinToString(", ") { it.address }
                    subject = prefixed("Re:", m.subject)
                    inReplyTo = m.messageId
                    references = m.references
                    expect = true
                    tv = androidx.compose.ui.text.input.TextFieldValue(quote(ctx, item, plain(model.body(item))), androidx.compose.ui.text.TextRange(0))
                }
                Mode.FORWARD -> {
                    tv = androidx.compose.ui.text.input.TextFieldValue(quote(ctx, item, plain(model.body(item))), androidx.compose.ui.text.TextRange(0))
                    subject = prefixed("Fwd:", item.mail.subject)
                    // The files go along (T41); what does not fit is left out and said so.
                    if (item.mail.hasAttachments) {
                        val all = model.attachments(item)
                        var used = 0
                        val fit = all.takeWhile { used += it.size; used <= MAX_ATTACHMENTS }
                        files = fit
                        if (fit.size < all.size) android.widget.Toast.makeText(ctx, ctx.getString(R.string.attach_too_big, MAX_ATTACHMENTS / 1048576), android.widget.Toast.LENGTH_LONG).show()
                    }
                }
                Mode.DRAFT -> {
                    val d = model.readDraft(item)
                    to = d.to.joinToString(", "); cc = d.cc.joinToString(", "); bcc = d.bcc.joinToString(", "); showCc = d.cc.isNotEmpty() || d.bcc.isNotEmpty()
                    subject = d.subject; tv = androidx.compose.ui.text.input.TextFieldValue(d.text, androidx.compose.ui.text.TextRange(0)); inReplyTo = d.inReplyTo; references = d.references
                    files = d.attachments
                }
                Mode.NEW -> {}
            }
        }.onFailure { w.note = model.why(it) }
        // What the mail starts with: leaving it untouched keeps no draft.
        w.initial = outgoing()
        w.seeded = true
        ready = true
        runCatching { if (seed.mode == Mode.REPLY || seed.mode == Mode.CHASE || ((seed.mode == Mode.FORWARD || seed.mode == Mode.DRAFT) && to.isNotBlank())) focus.requestFocus() else toFocus.requestFocus() }
    }

    fun isEmpty() = files.isEmpty() && to.isBlank() && cc.isBlank() && bcc.isBlank() && subject.isBlank() && text.isBlank()
    fun changed() = outgoing() != w.initial
    val canSend = ready && account != null && (addresses(to) + addresses(cc) + addresses(bcc)).isNotEmpty()

    // Leaving the app with a mail under way: the text is put down on the phone, in case the app is ended meanwhile.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) {
        val a = account
        if (a != null && ready && !isEmpty() && changed()) model.unsent.save(Unsent.of(w.id, a, outgoing(), sending = false))
    }

    // An untouched answer, forward or draft leaves nothing behind; an emptied draft goes; everything else is kept as a draft.
    fun leave() {
        val a = account
        model.unsent.remove(w.id)
        if (a != null && ready && !isEmpty() && changed()) model.saveDraft(a, outgoing(), w.draft, w.id)
        if (a != null && ready && isEmpty()) w.draft?.let { model.discardDraft(a, it) }
        onClose()
    }
    BackHandler { leave() }

    fun send(finish: Boolean) {
        val a = account ?: return
        w.note = null
        model.send(a, outgoing(), expect, if (finish) item else null, w.draft, chase = if (seed.mode == Mode.CHASE) item else null, origin = layer)
        onClose()
    }

    // Text before extras (T17): the head holds "Senden", An and Betreff are one line each, the text gets the rest, and one
    // row of choices sits over the keyboard.
    var finishAfter by w::finishAfter
    val answering = item != null && seed.mode == Mode.REPLY && item.kind != Kind.WAIT
    // With the keyboard up the text gets the room: the bar below goes, "Senden" moves into the head.
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    val imeOpen = androidx.compose.foundation.layout.WindowInsets.isImeVisible
    // Empty Cc and Bcc fold away again once left; opening them goes straight into Cc.
    val ccFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var wantCc by remember { mutableStateOf(false) }
    LaunchedEffect(showCc, wantCc) {
        if (!(showCc && wantCc)) return@LaunchedEffect
        repeat(3) { androidx.compose.runtime.withFrameNanos { } }
        runCatching { ccFocus.requestFocus() }
        wantCc = false
    }
    // Writing somewhere else (another address line, the subject, the text) folds an empty Cc and Bcc away.
    var elsewhere by remember { mutableStateOf(0) }
    LaunchedEffect(elsewhere) {
        if (elsewhere == 0) return@LaunchedEffect
        kotlinx.coroutines.delay(200)
        if (writingIn != "cc" && writingIn != "bcc" && !wantCc && cc.isBlank() && bcc.isBlank()) showCc = false
    }
    val scroll = rememberScrollState()
    // The place being written stays above the keyboard while the text grows (the scroll does not follow by itself).
    val caret = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var textLayout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    var inText by remember { mutableStateOf(false) }
    LaunchedEffect(tv.text, tv.selection, inText, imeOpen) {
        val l = textLayout ?: return@LaunchedEffect
        if (!inText) return@LaunchedEffect
        kotlinx.coroutines.delay(30)
        val r = l.getCursorRect(tv.selection.end.coerceIn(0, l.layoutInput.text.length))
        caret.bringIntoView(androidx.compose.ui.geometry.Rect(r.left, r.top - 8f, r.right, r.bottom + 32f))
    }
    val title = stringResource(when (seed.mode) { Mode.REPLY -> R.string.reply; Mode.FORWARD -> R.string.forward; Mode.DRAFT -> R.string.draft; Mode.CHASE -> R.string.act_chase; Mode.NEW -> R.string.new_mail })
    val wide = LocalWide.current
    // Wide (A64), An and Betreff fold into one line while the text is written with the keyboard up; a tap opens them again.
    var headWanted by remember { mutableStateOf(false) }
    LaunchedEffect(imeOpen) { if (!imeOpen) headWanted = false }
    val folded = wide && imeOpen && inText && !headWanted
    val thenDone = ownerName(ctx, item?.mail?.from)?.let { stringResource(R.string.then_done_named, it) } ?: stringResource(R.string.then_done)
    val clipButton = @Composable {
    Row(
        Modifier.clip(RoundedCornerShape(24.dp)).clickable { if (files.isEmpty()) pickFiles.launch(arrayOf("*/*")) else showFiles = true }
            .semantics { contentDescription = attachLabel }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ic("clip", if (files.isEmpty()) mq.ink else mq.accent, 24.dp)
        if (files.isNotEmpty()) Text("${files.size}", color = mq.accent, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.padding(start = 3.dp))
    }
    }
    val sendIcon = @Composable {
    Box(
        Modifier.clip(RoundedCornerShape(24.dp)).clickable(enabled = canSend) { send(answering && finishAfter) }
            .semantics { contentDescription = sendLabel }.padding(12.dp),
    ) { Ic("send", if (canSend) mq.accent else mq.muted, 24.dp) }
    }
    val moreButton = @Composable {
    // "Mehr": what is done to the mail as a whole; for now only throwing it away, more comes later.
    var more by remember { mutableStateOf(false) }
    Box {
        IconTap("more", stringResource(R.string.act_more)) { more = true }
        DropdownMenu(more, { more = false }, shape = RoundedCornerShape(18.dp), containerColor = mq.surface) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.act_delete), fontSize = 16.sp) }, leadingIcon = { Ic("trash", mq.ink, 22.dp) },
                onClick = { more = false; model.unsent.remove(w.id); account?.let { a -> w.draft?.let { model.discardDraft(a, it) } }; onClose() },
                modifier = Modifier.heightIn(min = 52.dp),
            )
        }
    }
    }
    Row(Modifier.fillMaxSize().background(mq.page).statusBarsPadding().imePadding()) {
    // Wide: the way back, the title, the paper clip and "Mehr" in a rail at the left (A64).
    if (wide) SubRail(if (imeOpen) null else title, { leave() }) {
        clipButton()
        Box(Modifier.weight(1f))
        moreButton()
    }
    // Wide, the text is no wider than a line can be read comfortably (rule 12), centred in the room between the rails.
    val textWidth = if (wide) Modifier.readWidth() else Modifier
    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!wide) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap("back", stringResource(R.string.back)) { leave() }
            Text(title, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f).padding(start = 6.dp))
            clipButton()
            if (imeOpen) sendIcon()
            moreButton()
        }
        // The folded head stays put above the text, so the options are at hand however far the text is scrolled.
        if (folded) Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            FoldedHead(
                stringResource(R.string.f_to), addresses(to).take(2).joinToString(", ") { shortName(it, names) }, subject,
                expect, { expect = it }, if (answering) thenDone else null, finishAfter, { finishAfter = it },
            ) { headWanted = true }
        }
        // Head and text scroll as one: a long text pushes the head away, the cursor stays in view.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).then(textWidth).fillMaxWidth()) {
        val room = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = if (wide) 20.dp else 16.dp)) {
            if (!folded) {
            // Why the mail is here again: it did not go out, or it was left unsent by an earlier run.
            w.note?.let { Notice(it) }
            // The account sends: a line of its own, only when there is a choice.
            if (accounts.count { !it.disabled } > 1) Box {
                Row(Modifier.fillMaxWidth().height(HEAD_LINE).clickable { menu = true }, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.f_from), color = mq.muted, fontSize = 14.sp, modifier = Modifier.width(64.dp))
                    Text("${account?.label ?: ""} · ${account?.settings?.address ?: ""}", fontSize = 16.sp, color = mq.ink, maxLines = 1, modifier = Modifier.weight(1f))
                    Ic("chev", mq.muted, 20.dp)
                }
                DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(18.dp), containerColor = mq.surface) {
                    accounts.filter { !it.disabled }.forEach { a -> DropdownMenuItem({ Text("${a.label} · ${a.settings.address}") }, { w.account = a; menu = false }) }
                }
            }
            if (accounts.count { !it.disabled } > 1) Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
            AddressLine(stringResource(R.string.f_to), to, { to = it }, names, Modifier.focusRequester(toFocus).onFocusChanged { if (it.isFocused) { writingIn = "to"; elsewhere++ } else if (writingIn == "to") writingIn = "" }) {
                // Answer all (T38): the others of the mail as "+N"; a tap puts them into Cc, a long press says who they are.
                if (others.isNotEmpty()) {
                    val names = others.joinToString(", ") { it.display }
                    val said = stringResource(R.string.reply_all_with, names)
                    Text(
                        "+${others.size}", color = mq.accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 14.sp,
                        modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(14.dp))
                            .border(1.5.dp, mq.accent, RoundedCornerShape(14.dp))
                            .combinedClickable(onLongClick = { android.widget.Toast.makeText(ctx, said, android.widget.Toast.LENGTH_LONG).show() }) {
                                val add = others.map { it.address }
                                cc = (addresses(cc) + add).distinct().joinToString(", ") + ", "
                                others = emptyList(); showCc = true
                            }
                            .semantics { contentDescription = said }.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                if (!showCc) Text(stringResource(R.string.cc_bcc), color = mq.accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { showCc = true; wantCc = true }.padding(horizontal = 12.dp, vertical = 6.dp))
            }
            if (writingIn == "to" && contacts.isNotEmpty()) Suggestions(to) { to = it }
            if (offer) Row(Modifier.fillMaxWidth().padding(start = 64.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Ic("user", mq.muted, 18.dp)
                Text(stringResource(R.string.contacts_offer), color = mq.muted, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                Text(stringResource(R.string.contacts_offer_yes), color = mq.accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable {
                        if (Contacts.allowed(ctx)) { model.prefs.useContacts = true; model.prefs.contactsOfferDone = true; offer = false; contactScope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Contacts.ensure(ctx) } } }
                        else askContacts.launch(android.Manifest.permission.READ_CONTACTS)
                    }.padding(10.dp))
                Box(Modifier.clip(RoundedCornerShape(14.dp)).clickable { offer = false; model.prefs.contactsOfferDone = true }.padding(8.dp)) { Ic("x", mq.muted, 18.dp) }
            }
            if (showCc) AddressLine(stringResource(R.string.cc), cc, { cc = it }, names, Modifier.focusRequester(ccFocus).onFocusChanged { if (it.isFocused) writingIn = "cc" else if (writingIn == "cc") writingIn = "" })
            if (showCc && writingIn == "cc" && contacts.isNotEmpty()) Suggestions(cc) { cc = it }
            if (showCc) AddressLine(stringResource(R.string.bcc), bcc, { bcc = it }, names, Modifier.onFocusChanged { if (it.isFocused) writingIn = "bcc" else if (writingIn == "bcc") writingIn = "" })
            if (showCc && writingIn == "bcc" && contacts.isNotEmpty()) Suggestions(bcc) { bcc = it }
            // The subject may take two lines; it stays one line of text (no line breaks).
            Line(stringResource(R.string.f_subject), subject, { subject = it.replace('\n', ' ') }, KeyboardType.Text, Modifier.onFocusChanged { if (it.isFocused) elsewhere++ }, lines = 2)
            }
            androidx.compose.foundation.text.BasicTextField(
                tv, { tv = it },
                Modifier.fillMaxWidth().heightIn(min = room * 0.6f).padding(top = 14.dp, bottom = 16.dp).focusRequester(focus)
                    .onFocusChanged { inText = it.isFocused; if (it.isFocused) elsewhere++ }.bringIntoViewRequester(caret),
                onTextLayout = { textLayout = it },
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = MailFont, fontSize = 17.sp, lineHeight = 24.sp, color = mq.ink),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(mq.accent),
                decorationBox = { inner ->
                    Box { if (tv.text.isEmpty()) Text(stringResource(R.string.f_text), color = mq.muted, fontFamily = MailFont, fontSize = 17.sp); inner() }
                },
            )
        }
        }
        if (showFiles) Enclosures(files, { gone -> files = files.filter { it !== gone }; if (files.isEmpty()) showFiles = false }, { pickFiles.launch(arrayOf("*/*")) }) { showFiles = false }
        // The toolbar below: the options as check boxes on the left, "Senden" at the right; gone while the keyboard is up.
        if (!wide && !imeOpen) Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
        if (!wide && !imeOpen) Row(
            Modifier.fillMaxWidth().background(mq.surface).navigationBarsPadding().padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Option(stringResource(R.string.expect_answer), expect) { expect = it }
                if (answering) Option(ownerName(ctx, item?.mail?.from)?.let { stringResource(R.string.then_done_named, it) } ?: stringResource(R.string.then_done), finishAfter) { finishAfter = it }
            }
            Text(
                stringResource(R.string.send), color = if (canSend) mq.onAccent else mq.muted, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 16.sp,
                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(22.dp)).background(if (canSend) mq.accent else mq.surface3)
                    .clickable(enabled = canSend) { send(answering && finishAfter) }.padding(horizontal = 22.dp, vertical = 12.dp),
            )
        }
    }
    // Wide: the options and "Senden" in a column at the right, under the thumb; with the keyboard up only the round "Senden" (A64).
    if (wide) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(mq.line))
        if (imeOpen) Column(Modifier.width(72.dp).fillMaxHeight().navigationBarsPadding().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(52.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (canSend) mq.accent else mq.surface3)
                    .clickable(enabled = canSend) { send(answering && finishAfter) }.semantics { contentDescription = sendLabel },
                contentAlignment = Alignment.Center,
            ) { Ic("send", if (canSend) mq.onAccent else mq.muted, 24.dp) }
        }
        else Column(Modifier.width(212.dp).fillMaxHeight().background(mq.surface).navigationBarsPadding().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 10.dp)) {
            Option(stringResource(R.string.expect_answer), expect, lines = 2) { expect = it }
            if (answering) Option(thenDone, finishAfter, lines = 2) { finishAfter = it }
            Box(Modifier.weight(1f))
            Text(
                stringResource(R.string.send), color = if (canSend) mq.onAccent else mq.muted, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 16.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp).clip(RoundedCornerShape(24.dp)).background(if (canSend) mq.accent else mq.surface3)
                    .clickable(enabled = canSend) { send(answering && finishAfter) }.padding(vertical = 14.dp),
            )
        }
    }
    }
}

/** An option of the mail as a check box with its name; the whole is the target. */
@Composable
private fun Option(label: String, value: Boolean, lines: Int = 1, set: (Boolean) -> Unit) {
    Row(
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp))
            .toggleable(value, role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = set).padding(end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Checkbox(value, null, Modifier.padding(horizontal = 10.dp), colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = mq.accent, checkmarkColor = mq.onAccent, uncheckedColor = mq.muted))
        Text(label, fontSize = 15.sp, lineHeight = 19.sp, color = mq.ink, maxLines = lines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/**
 * The head folded into one line (A64), while the text is written in a wide window with the keyboard up: to whom and the subject,
 * and the two options as small switches, so they stay at hand. A tap on the names opens the head again.
 */
@Composable
private fun FoldedHead(
    toLabel: String, who: String, subject: String, expect: Boolean, setExpect: (Boolean) -> Unit,
    thenDone: String?, finish: Boolean, setFinish: (Boolean) -> Unit, open: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                withStyle(androidx.compose.ui.text.SpanStyle(color = mq.muted)) { append("$toLabel ") }
                withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)) { append(who) }
                if (subject.isNotBlank()) withStyle(androidx.compose.ui.text.SpanStyle(color = mq.muted, fontFamily = MailFont)) { append(" · $subject") }
            },
            fontSize = 14.sp, color = mq.ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(onClick = open).padding(vertical = 10.dp),
        )
        Pill(stringResource(R.string.expect_answer), expect, setExpect)
        if (thenDone != null) Pill(thenDone, finish, setFinish)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
}

/** A small switch with its name: outlined when off, in the accent when on. */
@Composable
private fun Pill(label: String, on: Boolean, set: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Text(
        if (on) "✓ $label" else label, fontSize = 12.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = if (on) mq.accent else mq.muted,
        modifier = Modifier.padding(start = 6.dp).widthIn(max = 200.dp).clip(shape).background(if (on) mq.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
            .border(1.5.dp, if (on) mq.accent else mq.line, shape)
            .toggleable(on, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = set).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/**
 * Contacts for the address being written (the text after the last comma): name and address, a tap puts the address in its place
 * and makes room for the next one. Nothing shows for an address already complete.
 */
@Composable
private fun Suggestions(value: String, set: (String) -> Unit) {
    val cut = maxOf(value.lastIndexOf(','), value.lastIndexOf(';')) + 1
    val typed = value.substring(cut).trim()
    val hits = remember(typed) { Contacts.suggest(typed) }.filter { it.address != typed.lowercase() }
    if (typed.isEmpty() || hits.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(start = 64.dp, top = 4.dp, bottom = 4.dp)) {
        hits.forEach { c ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                    val before = value.substring(0, cut).trimEnd()
                    set((if (before.isEmpty()) "" else "$before ") + c.address + ", ")
                }.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ic("user", mq.muted, 20.dp)
                Column(Modifier.padding(start = 10.dp)) {
                    if (c.name.isNotBlank()) Text(c.name, fontSize = 15.sp, color = mq.ink, maxLines = 1)
                    Text(c.address, fontSize = 13.sp, color = mq.muted, maxLines = 1)
                }
            }
        }
    }
}

/** At most this much is sent along in one mail: more is refused by many services anyway. */
private const val MAX_ATTACHMENTS = 20 * 1048576

/** A picked file with its name and type, or null when it cannot be read. */
private fun readFile(ctx: android.content.Context, uri: android.net.Uri): run.bespex.maillet.core.Enclosure? = runCatching {
    // Only what a content provider hands out: another app may send a file:// address that points into this app's own private files.
    if (uri.scheme != android.content.ContentResolver.SCHEME_CONTENT) return null
    val cr = ctx.contentResolver
    val name = cr.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        ?: uri.lastPathSegment ?: "file"
    // One byte more than the limit is enough to know it does not fit; a huge file is never read whole.
    val data = cr.openInputStream(uri)?.use { it.readNBytes(MAX_ATTACHMENTS + 1) } ?: return null
    run.bespex.maillet.core.Enclosure(name, cr.getType(uri) ?: "application/octet-stream", data)
}.getOrNull()

/** The files sent along, in a sheet from below: name and size each, × to take one out, and the way to add more. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun Enclosures(files: List<run.bespex.maillet.core.Enclosure>, remove: (run.bespex.maillet.core.Enclosure) -> Unit, add: () -> Unit, onClose: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onClose, sheetMaxWidth = SHEET_WIDTH, containerColor = mq.page) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                Text(stringResource(R.string.attach_title), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                Text(sizeText(files.sumOf { it.size }), color = mq.muted, fontSize = 14.sp)
            }
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                files.forEach { f ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Ic("file", mq.muted, 22.dp)
                        Text(f.name, fontSize = 16.sp, color = mq.ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 12.dp))
                        Text(sizeText(f.size), fontSize = 13.sp, color = mq.muted, modifier = Modifier.padding(horizontal = 8.dp))
                        Box(Modifier.clip(RoundedCornerShape(16.dp)).clickable { remove(f) }.padding(10.dp)) { Ic("x", mq.muted, 20.dp) }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
                }
            }
            SecondaryButton(stringResource(R.string.attach_add), add, Modifier.padding(top = 14.dp))
        }
    }
}

/** A recipient's short name (T54): the known name, else the address with its domain cut to the last two parts. */
internal fun shortName(address: String, names: Map<String, String>): String {
    names[address.lowercase()]?.let { return it }
    val at = address.lastIndexOf('@')
    if (at < 0) return address
    val dom = address.substring(at + 1).split('.')
    return if (dom.size > 2) address.substring(0, at) + "@…" + dom.takeLast(2).joinToString(".") else address
}

/** The parts of an address line: the recipients complete (followed by a comma), and what is being typed after them. */
private fun split(value: String): Pair<List<String>, String> {
    val cut = maxOf(value.lastIndexOf(','), value.lastIndexOf(';')) + 1
    return value.substring(0, cut).split(',', ';').map { it.trim() }.filter { it.isNotEmpty() } to value.substring(cut).trimStart()
}

private fun joined(list: List<String>, tail: String) = list.joinToString("") { "$it, " } + tail

/**
 * An address line, compact (T54): the recipients by short name, the first two and "+N"; behind them the field for the next one.
 * A tap on the names opens the list to see the full addresses, take one out or add one. Leaving the line makes a typed address a
 * recipient.
 */
@Composable
private fun AddressLine(label: String, value: String, set: (String) -> Unit, names: Map<String, String>, field: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    val (list, tail) = split(value)
    var focused by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    // A typed or given address becomes a recipient once the line is left.
    LaunchedEffect(focused, value) { if (!focused && tail.contains('@')) set(joined(list + tail.trim(), "")) }
    var tf by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(tail, androidx.compose.ui.text.TextRange(tail.length))) }
    if (tf.text != tail) tf = androidx.compose.ui.text.input.TextFieldValue(tail, androidx.compose.ui.text.TextRange(tail.length))
    Row(Modifier.fillMaxWidth().heightIn(min = HEAD_LINE), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = mq.muted, fontSize = 14.sp, modifier = Modifier.width(64.dp))
        if (list.isNotEmpty()) Text(
            androidx.compose.ui.text.buildAnnotatedString {
                append(list.take(2).joinToString(", ") { shortName(it, names) })
                if (list.size > 2) withStyle(androidx.compose.ui.text.SpanStyle(color = mq.accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)) { append(" +${list.size - 2}") }
            },
            fontSize = 16.sp, color = mq.ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(3f, fill = false).clip(RoundedCornerShape(10.dp)).clickable { sheet = true }.padding(vertical = 10.dp).padding(end = 6.dp),
        )
        androidx.compose.foundation.text.BasicTextField(
            tf,
            { tf = it.copy(text = it.text.replace('\n', ' ')); set(joined(list, tf.text)) },
            Modifier.weight(1f).then(field).onFocusChanged { focused = it.isFocused }, singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, color = mq.ink),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(mq.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = androidx.compose.ui.text.input.ImeAction.Next),
        )
        end()
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
    if (sheet) Recipients(label, list, names, { set(joined(it, tail)) }) { sheet = false }
}

/** The recipients of one line as a list from below (T54): name and full address each, × to take one out, a field to add one. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun Recipients(label: String, list: List<String>, names: Map<String, String>, set: (List<String>) -> Unit, onClose: () -> Unit) {
    var input by remember { mutableStateOf("") }
    fun take(s: String) {
        val (done, rest) = split(s)
        if (done.isNotEmpty()) set((list + done).distinctBy { it.lowercase() })
        input = rest
    }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = { if (input.contains('@')) take("$input,"); onClose() }, sheetMaxWidth = SHEET_WIDTH, containerColor = mq.page) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().imePadding().padding(bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                Text(label, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                Text("${list.size}", color = mq.muted, fontSize = 14.sp)
            }
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                list.forEach { a ->
                    val name = names[a.lowercase()]
                    val bad = !a.contains('@')
                    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(name ?: a, 36)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(name ?: a, fontSize = 16.sp, color = if (bad) mq.amber else mq.ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            if (name != null) Text(a, fontSize = 13.sp, color = mq.muted, maxLines = 2)
                            if (bad) Text(stringResource(R.string.rcpt_invalid), fontSize = 13.sp, color = mq.amber)
                        }
                        Box(Modifier.clip(RoundedCornerShape(16.dp)).clickable { set(list - a) }.semantics { contentDescription = a }.padding(10.dp)) { Ic("x", mq.muted, 20.dp) }
                    }
                    Box(Modifier.fillMaxWidth().padding(start = 48.dp).height(1.dp).background(mq.line))
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Ic("userplus", mq.accent, 22.dp)
                androidx.compose.foundation.text.BasicTextField(
                    input, { take(it.replace('\n', ',')) }, Modifier.weight(1f).padding(start = 14.dp), singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, color = mq.ink),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(mq.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { take("$input,") }),
                    decorationBox = { inner -> Box { if (input.isEmpty()) Text(stringResource(R.string.rcpt_add), color = mq.muted, fontSize = 16.sp); inner() } },
                )
            }
            if (Contacts.entries.collectAsState().value.isNotEmpty()) Suggestions(input) { take(it) }
        }
    }
}

/** The height of every line of the head (Von, An, Cc, Betreff): the same rhythm whatever sits at the end of a line. */
private val HEAD_LINE = 48.dp

/** One line of the head of a mail: the word, the field, hairline below; room for something at the end. */
@Composable
private fun Line(label: String, value: String, set: (String) -> Unit, type: KeyboardType, field: Modifier = Modifier, lines: Int = 1, end: @Composable () -> Unit = {}) {
    // A value set from outside (a suggestion taken, a draft opened) puts the cursor at its end, ready for the next address.
    // A field of several lines (the subject) shows its beginning instead.
    val at = if (lines > 1) 0 else value.length
    var tf by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(at))) }
    if (tf.text != value) tf = androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(if (lines > 1) 0 else value.length))
    Row(Modifier.fillMaxWidth().heightIn(min = HEAD_LINE).padding(vertical = if (lines > 1) 12.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = mq.muted, fontSize = 14.sp, modifier = Modifier.width(64.dp))
        androidx.compose.foundation.text.BasicTextField(
            tf, { tf = it.copy(text = it.text.replace('\n', ' ')); set(tf.text) }, Modifier.weight(1f).then(field), singleLine = lines == 1, maxLines = lines,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, color = mq.ink),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(mq.accent),
            keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = androidx.compose.ui.text.input.ImeAction.Next),
        )
        end()
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
}
