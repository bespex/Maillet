package run.bespex.maillet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import run.bespex.maillet.core.MailSummary

/** The mark of a row: what the mail is here (ANTWORT DA, AUFGABE for the old task folder, WARTET), in words and colour. */
@Composable
fun Tag(item: Item) {
    if (item.kind == Kind.WAIT) { WaitState(item); return }
    val (text, fg, bg) = when {
        item.kind == Kind.NEW && item.answerTo != null -> Triple(stringResource(R.string.tag_answer), mq.accent, mq.accentSoft)
        item.kind == Kind.TASK -> Triple(stringResource(R.string.tag_task), mq.amber, mq.amberSoft)
        else -> return
    }
    Text(
        text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp,
        modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/**
 * What a mail that waits for an answer is: an amber dot and how long it has waited, "nachgehakt" after a nudge (M4). A dot that always
 * looks the same: age is no deadline, so nothing is coloured or announced by it.
 */
@Composable
fun WaitState(item: Item) {
    val age = ageText(LocalContext.current, item.mail.date)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("●", color = mq.amber, fontSize = 11.sp)
        Text(
            stringResource(R.string.wait_state, age) + if (item.followed) " · " + stringResource(R.string.wait_followed) else "",
            color = mq.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        )
    }
}

/** The initials on a quiet colour of the person's own, always the same for a name; the colour means nothing else. */
@Composable
fun Avatar(name: String, size: Int = 44) {
    val hue = Math.floorMod(name.lowercase().hashCode(), 360).toFloat()
    val ground = if (mq.dark) Color.hsl(hue, 0.32f, 0.23f) else Color.hsl(hue, 0.55f, 0.89f)
    val ink = if (mq.dark) Color.hsl(hue, 0.55f, 0.82f) else Color.hsl(hue, 0.55f, 0.26f)
    Box(Modifier.size(size.dp).clip(CircleShape).background(ground), contentAlignment = Alignment.Center) {
        Text(initials(name), color = ink, fontWeight = FontWeight.Bold, fontSize = (size * 0.35f).sp)
    }
}

/** The other person of a mail: the sender, or the first recipient of mail of one's own. */
fun person(item: Item): String = (if (item.outgoing) item.mail.to.firstOrNull() else item.mail.from)?.display ?: ""

/** Who a mail is "from" in a list: the sender, or "An …" for mail of one's own. */
@Composable
fun who(item: Item): String = when {
    !item.outgoing -> person(item)
    item.mail.to.isEmpty() -> stringResource(R.string.no_recipient)
    else -> stringResource(R.string.to_x, person(item))
}

/** The mail of the moment as a large card (the first of the new ones). */
@Composable
fun MailHero(item: Item, preview: String, onOpen: () -> Unit, menu: @Composable () -> Unit = {}, chip: (@Composable () -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    val m = item.mail
    val shape = RoundedCornerShape(28.dp)
    // The card itself; the swipe row around it is plain.
    // The account as a small plaque on the lower edge, half on the card (A57): it takes no room from the card.
    Box(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
    Column(
        Modifier.fillMaxWidth().card(shape, rimTop = mq.accent).clickable(remember { MutableInteractionSource() }, null, onClick = onOpen).padding(20.dp),
    ) {
        // One line on top: the mark of the card (A30) on the left, what the mail is in the middle, its time on the right.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.in_focus).uppercase(), color = mq.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp, maxLines = 1, modifier = Modifier.weight(1f),
            )
            Tag(item)
            Text(whenText(ctx, m.date), color = mq.muted, fontSize = 13.sp, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f).padding(end = 28.dp))
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(person(item))
            Column {
                Text(who(item), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(m.from?.address ?: "", color = mq.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(m.subject.ifBlank { stringResource(R.string.no_subject) }, fontFamily = MailFont, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 29.sp, modifier = Modifier.padding(top = 14.dp))
        // Enough of the text to decide without opening the mail.
        if (preview.isNotEmpty()) Text(preview, color = mq.muted, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        if (m.hasAttachments) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Ic("clip", mq.muted, 18.dp)
            Text(stringResource(R.string.has_attachments), color = mq.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
        }
        chip?.let { Box(Modifier.padding(top = 6.dp)) { it() } }
        actions()
    }
    // "Mehr" at the top right, over the card, so that its tap area does not make the top line higher (A60).
    Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp)) { menu() }
    Text(
        item.account.label, color = mq.muted, fontSize = 11.5.sp, maxLines = 1,
        modifier = Modifier.align(Alignment.BottomCenter).offset(y = 9.dp).clip(RoundedCornerShape(10.dp)).background(mq.surface)
            .border(1.dp, mq.line, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 1.dp),
    )
    }
}
