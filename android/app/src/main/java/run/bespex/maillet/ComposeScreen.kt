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

enum class Mode { NEW, REPLY, FORWARD, DRAFT }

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
    var subject by remember { mutableStateOf("") }
    var tv by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    val text = tv.text
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var inReplyTo by remember { mutableStateOf<String?>(null) }
    var references by remember { mutableStateOf(emptyList<String>()) }
    var expect by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(seed.mode == Mode.NEW) }
    var showCc by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val oldDraft = if (seed.mode == Mode.DRAFT && item != null) item.mail.folder to item.mail.uid else null

    LaunchedEffect(seed) {
        if (item == null) return@LaunchedEffect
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
        if (seed.mode == Mode.REPLY || seed.mode == Mode.FORWARD) runCatching { focus.requestFocus() }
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
        model.send(a, outgoing(), expect, if (finish) item else null, oldDraft)
        onClose()
    }

    Column(Modifier.fillMaxSize().background(mq.page).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap("back", stringResource(R.string.back)) { leave() }
            Text(
                stringResource(when (seed.mode) { Mode.REPLY -> R.string.reply; Mode.FORWARD -> R.string.forward; Mode.DRAFT -> R.string.draft; Mode.NEW -> R.string.new_mail }),
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f).padding(start = 6.dp),
            )
            IconTap("trash", stringResource(R.string.discard)) {
                account?.let { a -> oldDraft?.let { model.discardDraft(a, it) } }
                onClose()
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (accounts.size > 1) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(mq.surface2).clickable { menu = true }.padding(14.dp)) {
                Text(stringResource(R.string.from_label, account?.settings?.address ?: ""), modifier = Modifier.weight(1f), fontSize = 15.sp)
                Ic("chev", mq.muted)
                DropdownMenu(menu, { menu = false }) {
                    accounts.filter { !it.disabled }.forEach { a -> DropdownMenuItem({ Text("${a.label} · ${a.settings.address}") }, { account = a; menu = false }) }
                }
            }
            OutlinedTextField(to, { to = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.f_to)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                trailingIcon = { if (!showCc) Text(stringResource(R.string.cc), color = mq.accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.clickable { showCc = true }.padding(12.dp)) })
            if (showCc) OutlinedTextField(cc, { cc = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.cc)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
            OutlinedTextField(subject, { subject = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.f_subject)) })
            OutlinedTextField(tv, { tv = it }, Modifier.fillMaxWidth().padding(bottom = 12.dp).focusRequester(focus), minLines = 8, label = { Text(stringResource(R.string.f_text)) },
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = MailFont, fontSize = 17.sp, lineHeight = 24.sp))
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.toggleable(expect, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = { expect = it }), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.expect_answer), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 15.sp)
                    Text(stringResource(R.string.expect_hint), color = mq.muted, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                Switch(expect, null)
            }
            if (item != null && seed.mode == Mode.REPLY && item.kind != Kind.WAIT) {
                PrimaryButton(stringResource(R.string.send_done), { send(true) }, enabled = canSend)
                SecondaryButton(stringResource(R.string.send), { send(false) }.let { f -> { if (canSend) f() } })
            } else PrimaryButton(stringResource(R.string.send), { send(false) }, enabled = canSend)
        }
    }
}
