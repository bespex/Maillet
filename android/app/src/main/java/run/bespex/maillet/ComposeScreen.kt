package run.bespex.maillet

import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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

/** What a new mail starts from: nothing, an answer to a mail, a forward, or a draft to write on. */
data class Seed(val mode: Mode, val item: Item? = null)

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
fun ComposeScreen(model: MailModel, seed: Seed, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val accounts by model.accounts.collectAsState()
    val item = seed.item
    var account by remember { mutableStateOf(item?.account ?: accounts.firstOrNull { !it.disabled } ?: accounts.firstOrNull()) }
    var to by remember { mutableStateOf("") }
    var cc by remember { mutableStateOf("") }
    // Suggestions from the address book (A49) for the field being written in: "to", "cc" or none.
    var writingIn by remember { mutableStateOf("") }
    val contacts by Contacts.entries.collectAsState()
    LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Contacts.ensure(ctx) } }
    var subject by remember { mutableStateOf("") }
    var tv by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    val text = tv.text
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val toFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var inReplyTo by remember { mutableStateOf<String?>(null) }
    var references by remember { mutableStateOf(emptyList<String>()) }
    var expect by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(seed.mode == Mode.NEW) }
    var showCc by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val oldDraft = if (seed.mode == Mode.DRAFT && item != null) item.mail.folder to item.mail.uid else null

    LaunchedEffect(seed) {
        // A new mail starts in the "To" field, with the keyboard up.
        if (item == null) { runCatching { toFocus.requestFocus() }; return@LaunchedEffect }
        runCatching {
            when (seed.mode) {
                Mode.REPLY -> {
                    val body = plain(model.body(item))
                    val m = item.mail
                    to = (m.from?.address ?: "")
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
                }
                Mode.DRAFT -> {
                    val d = model.readDraft(item)
                    to = d.to.joinToString(", "); cc = d.cc.joinToString(", "); showCc = d.cc.isNotEmpty()
                    subject = d.subject; tv = androidx.compose.ui.text.input.TextFieldValue(d.text, androidx.compose.ui.text.TextRange(0)); inReplyTo = d.inReplyTo; references = d.references
                }
                Mode.NEW -> {}
            }
        }.onFailure { model.problem.value = it.message }
        ready = true
        runCatching { if (seed.mode == Mode.REPLY || seed.mode == Mode.CHASE || (seed.mode == Mode.FORWARD && to.isNotBlank())) focus.requestFocus() else toFocus.requestFocus() }
    }

    fun outgoing() = Outgoing(addresses(to), addresses(cc), subject, text, inReplyTo, references)
    fun isEmpty() = to.isBlank() && cc.isBlank() && subject.isBlank() && (text.isBlank() || (seed.mode != Mode.NEW && seed.mode != Mode.DRAFT && text.trimStart().startsWith("\n")))
    val canSend = ready && account != null && addresses(to).isNotEmpty()

    fun leave() {
        val a = account
        if (a != null && ready && !isEmpty()) model.saveDraft(a, outgoing(), oldDraft)
        if (a != null && ready && isEmpty() && oldDraft != null) model.discardDraft(a, oldDraft)
        onClose()
    }
    BackHandler { leave() }

    fun send(finish: Boolean) {
        val a = account ?: return
        model.send(a, outgoing(), expect, if (finish) item else null, oldDraft, chase = if (seed.mode == Mode.CHASE) item else null)
        onClose()
    }

    // Text before extras (T17): the head holds "Senden", An and Betreff are one line each, the text gets the rest, and one
    // row of choices sits over the keyboard.
    var finishAfter by remember { mutableStateOf(true) }
    val answering = item != null && seed.mode == Mode.REPLY && item.kind != Kind.WAIT
    val title = stringResource(when (seed.mode) { Mode.REPLY -> R.string.reply; Mode.FORWARD -> R.string.forward; Mode.DRAFT -> R.string.draft; Mode.CHASE -> R.string.act_chase; Mode.NEW -> R.string.new_mail })
    Column(Modifier.fillMaxSize().background(mq.page).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap("back", stringResource(R.string.back)) { leave() }
            Text(title, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f).padding(start = 6.dp))
            IconTap("trash", stringResource(R.string.discard)) {
                account?.let { a -> oldDraft?.let { model.discardDraft(a, it) } }
                onClose()
            }
            Text(
                stringResource(R.string.send), color = if (canSend) mq.onAccent else mq.muted, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 16.sp,
                modifier = Modifier.padding(start = 4.dp, end = 8.dp).clip(RoundedCornerShape(22.dp)).background(if (canSend) mq.accent else mq.surface3)
                    .clickable(enabled = canSend) { send(answering && finishAfter) }.padding(horizontal = 20.dp, vertical = 11.dp),
            )
        }
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Line(stringResource(R.string.f_to), to, { to = it }, KeyboardType.Email, Modifier.focusRequester(toFocus).onFocusChanged { if (it.isFocused) writingIn = "to" else if (writingIn == "to") writingIn = "" }) {
                if (!showCc) Text(stringResource(R.string.cc), color = mq.accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.clickable { showCc = true }.padding(12.dp))
            }
            if (writingIn == "to" && contacts.isNotEmpty()) Suggestions(to) { to = it }
            if (showCc) Line(stringResource(R.string.cc), cc, { cc = it }, KeyboardType.Email, Modifier.onFocusChanged { if (it.isFocused) writingIn = "cc" else if (writingIn == "cc") writingIn = "" })
            if (showCc && writingIn == "cc" && contacts.isNotEmpty()) Suggestions(cc) { cc = it }
            Line(stringResource(R.string.f_subject), subject, { subject = it }, KeyboardType.Text)
            androidx.compose.foundation.text.BasicTextField(
                tv, { tv = it },
                Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp).focusRequester(focus),
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = MailFont, fontSize = 17.sp, lineHeight = 24.sp, color = mq.ink),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(mq.accent),
                decorationBox = { inner ->
                    Box { if (tv.text.isEmpty()) Text(stringResource(R.string.f_text), color = mq.muted, fontFamily = MailFont, fontSize = 17.sp); inner() }
                },
            )
        }
        // One row over the keyboard: the account, "Antwort erwartet" and, for an answer, "& erledigt".
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Pill(stringResource(R.string.expect_answer), expect) { expect = !expect }
            if (answering) Pill(stringResource(R.string.and_done), finishAfter) { finishAfter = !finishAfter }
            if (accounts.size > 1) Box {
                Pill(stringResource(R.string.from_label, account?.label ?: ""), false) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    accounts.filter { !it.disabled }.forEach { a -> DropdownMenuItem({ Text("${a.label} · ${a.settings.address}") }, { account = a; menu = false }) }
                }
            }
        }
    }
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

/** One line of the head of a mail: the word, the field, hairline below; room for something at the end. */
@Composable
private fun Line(label: String, value: String, set: (String) -> Unit, type: KeyboardType, field: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    // A value set from outside (a suggestion taken, a draft opened) puts the cursor at its end, ready for the next address.
    var tf by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(value.length))) }
    if (tf.text != value) tf = androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(value.length))
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = mq.muted, fontSize = 14.sp, modifier = Modifier.width(64.dp))
        androidx.compose.foundation.text.BasicTextField(
            tf, { tf = it; set(it.text) }, Modifier.weight(1f).then(field), singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, color = mq.ink),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(mq.accent),
            keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = androidx.compose.ui.text.input.ImeAction.Next),
        )
        end()
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
}
