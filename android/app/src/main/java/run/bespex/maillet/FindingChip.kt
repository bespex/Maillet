package run.bespex.maillet

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import run.bespex.maillet.core.Codes
import run.bespex.maillet.core.FolderRole
import run.bespex.maillet.core.MailBody
import run.bespex.maillet.core.MailSummary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Whether there is something found in the mail to tell: it stands aside, or its sender offers a way out. */
private fun hasFinding(item: Item): Boolean = item.kind == Kind.NOISE || item.mail.unsubscribe != null

/** What was found in a mail: the chip names it, the menu behind it offers what can be done (A69, A71). */
sealed interface Chip {
    data class Code(val code: String, val old: Boolean) : Chip
    data class Draft(val draft: MailSummary) : Chip
    data class Appointment(val method: String) : Chip
    /** Why it stands aside, and the way out of the newsletter. */
    data object Why : Chip
}

private fun isOld(m: MailSummary) = m.date?.isBefore(Instant.now().minusSeconds(Codes.FRESH_MINUTES * 60)) == true

/** Whether the text of a mail is worth asking for only to find a code in it. */
fun mayHoldCode(item: Item) = !item.outgoing && (!isOld(item.mail) || Codes.worthReading(item.mail.subject, ""))

/**
 * At most one chip for a mail, the most useful one first. In a list [preview] is all there is of the text; the reader knows the
 * whole [body] and the [code] in it, and then only that counts.
 */
@Composable
fun chipOf(item: Item, role: FolderRole?, preview: String, body: MailBody? = null, code: String? = null): Chip? {
    val m = item.mail
    if (item.outgoing || role in setOf(FolderRole.JUNK, FolderRole.TRASH, FolderRole.SENT, FolderRole.DRAFTS)) return null
    val short = remember(item.key, preview) { Codes.findInPreview(m.subject, preview) }
    (code ?: short.takeIf { body == null })?.let { return Chip.Code(it, isOld(m)) }
    item.begun?.let { return Chip.Draft(it) }
    (if (body == null) m.invite else body.invite?.method)?.let { return Chip.Appointment(it) }
    return if (hasFinding(item)) Chip.Why else null
}

/**
 * The chip: it names a finding ("Newsletter"), never an action; the arrow says that a tap opens more. Nothing goes to the sender
 * before "Abbestellen" is chosen there. [onGone]: the mail was finished from the menu.
 */
@Composable
fun FindingChip(model: MailModel, item: Item, chip: Chip, body: MailBody? = null, onGone: () -> Unit = {}) {
    var open by remember { mutableStateOf(false) }
    val m = item.mail
    val name = when (chip) {
        is Chip.Code -> if (chip.old) stringResource(R.string.found_code) else stringResource(R.string.found_code_x, chip.code)
        is Chip.Draft -> stringResource(R.string.found_draft)
        is Chip.Appointment -> stringResource(when (chip.method) { "request" -> R.string.found_request; "cancel" -> R.string.found_cancel; else -> R.string.found_publish })
        Chip.Why -> stringResource(when (m.why) { "newsletter" -> R.string.found_newsletter; "list" -> R.string.found_list; "bulk" -> R.string.found_bulk; "auto", "noreply" -> R.string.found_auto; else -> R.string.found_own })
    }
    val ink = if (chip is Chip.Why) mq.ink else mq.accent
    Box {
        // The surface to tap is higher than the chip.
        Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.DropdownList) { open = true }.padding(vertical = 7.dp)) {
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(mq.surface2).border(1.dp, if (chip is Chip.Why) mq.line else mq.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp)).padding(start = 9.dp, end = 5.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(name, color = ink, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Ic("chev", mq.muted, 14.dp, Modifier.padding(start = 2.dp))
            }
        }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp), containerColor = mq.surface) {
            val close = { open = false }
            when (chip) {
                is Chip.Code -> CodeMenu(model, item, chip, close, onGone)
                is Chip.Draft -> {
                    MenuHead(null, listOf(stringResource(R.string.draft_begun, fullTime(chip.draft.date))))
                    MenuEntry("edit", stringResource(R.string.act_edit_draft), close) { model.writeOn(item) }
                    MenuEntry("trash", stringResource(R.string.discard), close) { model.dropDraft(item) }
                }
                is Chip.Appointment -> InviteMenu(model, item, body, close, onGone)
                Chip.Why -> WhyMenu(model, item, close)
            }
            // Who offers a way out beside a code or an appointment keeps it.
            if (chip !is Chip.Why && chip !is Chip.Draft) LeaveEntry(model, item, close)
        }
    }
}

@Composable
private fun MenuEntry(icon: String, text: String, close: () -> Unit, run: () -> Unit) = DropdownMenuItem(
    text = { Text(text, fontSize = 16.sp) }, onClick = { close(); run() }, leadingIcon = { Ic(icon, mq.ink, 22.dp) }, modifier = Modifier.heightIn(min = 52.dp),
)

/** What was found, above the entries. */
@Composable
private fun MenuHead(title: String?, lines: List<String>, code: Boolean = false) {
    if (title == null && lines.isEmpty()) return
    Column(Modifier.widthIn(max = 280.dp).padding(horizontal = 14.dp, vertical = 8.dp)) {
        title?.let {
            if (code) Text(it, color = mq.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp)
            else Text(it, color = mq.ink, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
        }
        lines.forEach { Text(it, color = mq.muted, fontSize = 13.sp, lineHeight = 18.sp) }
    }
}

private fun fullTime(t: Instant?) = t?.let { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).format(it.atZone(ZoneId.systemDefault())) }.orEmpty()

/** "Erledigt" makes sense where the mail still waits for a decision. */
@Composable
private fun canFinish(model: MailModel, item: Item) = roleOf(model, item) != FolderRole.ARCHIVE

@Composable
private fun CodeMenu(model: MailModel, item: Item, chip: Chip.Code, close: () -> Unit, onGone: () -> Unit) {
    val ctx = LocalContext.current
    MenuHead(chip.code, if (chip.old) listOf(stringResource(R.string.code_old, fullTime(item.mail.date))) else emptyList(), code = true)
    MenuEntry("copy", stringResource(R.string.act_copy_code), close) { copyCode(ctx, chip.code) }
    if (canFinish(model, item)) MenuEntry("check", stringResource(R.string.act_copy_done), close) { copyCode(ctx, chip.code); model.decide(item, Act.DONE); onGone() }
}

/** The appointment; from a list its mail is read first. The calendar app shows it filled in, and saves only when the user says so. */
@Composable
private fun InviteMenu(model: MailModel, item: Item, body: MailBody?, close: () -> Unit, onGone: () -> Unit) {
    val ctx = LocalContext.current
    var read by remember { mutableStateOf(body) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(item.key) { if (read == null) runCatching { model.body(item) }.onSuccess { read = it }.onFailure { error = Errors.text(ctx, it) } }
    val v = read?.invite
    if (v == null) { MenuHead(null, listOf(error ?: stringResource(if (read == null) R.string.invite_reading else R.string.invite_none))); return }
    val off = v.method == "cancel"
    MenuHead(
        v.title.ifBlank { item.mail.subject.ifBlank { stringResource(R.string.no_subject) } },
        listOfNotNull(
            if (off) stringResource(R.string.invite_cancelled) else null, Appointments.time(ctx, v), if (v.repeats != null) stringResource(R.string.invite_repeats) else null,
            v.place, v.organizer?.let { stringResource(R.string.invite_by, it) }, if (v.more > 0) pluralStringResource(R.plurals.invite_more, v.more, v.more) else null,
        ),
    )
    if (!off) MenuEntry("cal", stringResource(R.string.invite_calendar), close) {
        runCatching { ctx.startActivity(Appointments.intent(v, item.mail.subject)) }.onFailure { android.widget.Toast.makeText(ctx, R.string.invite_no_app, android.widget.Toast.LENGTH_LONG).show() }
    } else if (canFinish(model, item)) MenuEntry("check", stringResource(R.string.act_done), close) { model.decide(item, Act.DONE); onGone() }
}

@Composable
private fun WhyMenu(model: MailModel, item: Item, close: () -> Unit) {
    val m = item.mail
    // A sender who stands under "Im Blick" all the same has nothing to explain.
    val why = if (!Contacts.aside(m)) null else stringResource(when (m.why) { "newsletter" -> R.string.why_newsletter; "list" -> R.string.why_list; "bulk" -> R.string.why_bulk; "auto" -> R.string.why_auto; "noreply" -> R.string.why_noreply; else -> R.string.why_own })
    val note = model.prefs.unsubscribed[m.from?.address?.lowercase()]
        ?.let { stringResource(R.string.unsub_on, DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))) }
    MenuHead(null, listOfNotNull(why, note))
    LeaveEntry(model, item, close)
    val same = model.asideFrom(item).size
    if (same > 1) MenuEntry("check", pluralStringResource(R.plurals.found_done, same, same), close) { model.clearFrom(item) }
    if (Contacts.aside(m) && !m.from?.address.isNullOrBlank()) MenuEntry("eye", stringResource(R.string.act_sender_view), close) { model.setSenderBox(item, "view") }
}

@Composable
private fun LeaveEntry(model: MailModel, item: Item, close: () -> Unit) {
    val o = item.mail.unsubscribe ?: return
    val page = o.oneClick == null && o.mail == null
    val left = model.prefs.unsubscribed[item.mail.from?.address?.lowercase()] != null
    MenuEntry(if (page) "web" else "ban", stringResource(if (page) R.string.unsub_page else if (left) R.string.unsub_again else R.string.unsub), close) { model.unsubscribe(item) }
}

/** After "Abbestellen": what happened, and whether the mails already there may go too. The page to finish on opens first. */
@Composable
fun LeftNote(model: MailModel, onCleared: (Set<String>) -> Unit) {
    val left by model.left.collectAsState()
    val l = left ?: return
    val ctx = LocalContext.current
    val who = who(l.item)
    val said = stringResource(if (l.page != null) R.string.unsub_opened else R.string.unsub_sent, who)
    LaunchedEffect(l) {
        l.page?.let { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { android.widget.Toast.makeText(ctx, R.string.link_no_app, android.widget.Toast.LENGTH_SHORT).show(); model.left.value = null; return@LaunchedEffect } }
        if (l.mails == 0) { android.widget.Toast.makeText(ctx, said, android.widget.Toast.LENGTH_LONG).show(); model.left.value = null }
    }
    if (l.mails > 0) AlertDialog(
        onDismissRequest = { model.left.value = null }, containerColor = mq.surface,
        title = { Text(said, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = mq.ink) },
        text = { Text(pluralStringResource(R.plurals.unsub_ask, l.mails, l.mails), fontSize = 15.sp, color = mq.muted) },
        confirmButton = { TextButton({ model.left.value = null; onCleared(model.clearFrom(l.item)) }) { Text(stringResource(R.string.act_done), color = mq.accent, fontWeight = FontWeight.ExtraBold) } },
        dismissButton = { TextButton({ model.left.value = null }) { Text(stringResource(R.string.unsub_leave), color = mq.ink) } },
    )
}
