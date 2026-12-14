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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import run.bespex.maillet.core.MailSummary

/** The mark of a row: what the mail is here (NEU, ANTWORT DA, AUFGABE for the old task folder, WARTET), in words and colour. */
@Composable
fun Tag(item: Item) {
    if (item.kind == Kind.WAIT) { WaitState(item); return }
    val (text, fg, bg) = when {
        item.kind == Kind.NEW && item.answerTo != null -> Triple(stringResource(R.string.tag_answer), mq.accent, mq.accentSoft)
        item.kind == Kind.NEW -> Triple(stringResource(R.string.tag_new), mq.accent, mq.accentSoft)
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

@Composable
fun Avatar(name: String, size: Int = 44) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(mq.surface2), contentAlignment = Alignment.Center) {
        Text(initials(name), color = mq.muted, fontWeight = FontWeight.ExtraBold, fontSize = (size * 0.34f).sp)
    }
}

/** Who a mail is "from" in a list: the sender, or "An …" for mail we sent. */
@Composable
fun who(item: Item): String {
    val m = item.mail
    return if (item.kind == Kind.WAIT) stringResource(R.string.to_x, m.to.firstOrNull()?.display ?: "") else m.from?.display ?: ""
}

/** One mail in a list: avatar, sender, subject in serif, the tag and the time. Opens the mail. */
@Composable
fun MailRow(item: Item, onOpen: () -> Unit, bare: Boolean = false) {
    val ctx = LocalContext.current
    val m = item.mail
    val rim = when (item.kind) { Kind.NEW -> mq.accent; Kind.KEPT, Kind.TASK -> mq.amber; Kind.WAIT -> mq.wait; Kind.NOISE, Kind.OLD, Kind.REST -> Color.Transparent }
    val shape = RoundedCornerShape(22.dp)
    // Bare: the swipe row brings the card.
    val frame = if (bare) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().padding(bottom = 10.dp).card(shape)
    Row(
        frame.clickable(remember { MutableInteractionSource() }, null, onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 5.dp, height = 76.dp).background(rim))
        Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Avatar(who(item))
            Column(Modifier.weight(1f)) {
                Text(who(item), fontWeight = if (m.seen && item.kind != Kind.NEW) FontWeight.Medium else FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(m.subject.ifBlank { stringResource(R.string.no_subject) }, fontFamily = MailFont, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    Tag(item)
                    // What is kept or waits shows how long (M4, M5); the rest shows when it came.
                    val stamp = when (item.kind) { Kind.WAIT -> null; Kind.KEPT, Kind.TASK -> ageText(ctx, m.date); else -> whenText(ctx, m.date) }
                    if (stamp != null) Text(stamp, color = mq.muted, fontSize = 13.sp)
                }
            }
        }
    }
}

/** The mail of the moment as a large card (the first of the new ones). */
@Composable
fun MailHero(item: Item, onOpen: () -> Unit, actions: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    val m = item.mail
    val shape = RoundedCornerShape(28.dp)
    // The card itself; the swipe row around it is plain.
    Column(
        Modifier.fillMaxWidth().card(shape, rimTop = mq.accent).clickable(remember { MutableInteractionSource() }, null, onClick = onOpen).padding(20.dp),
    ) {
        // The mark of the card: word and colour (A30), then what the mail is.
        Text(
            "● " + stringResource(R.string.in_focus).uppercase(), color = mq.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp, modifier = Modifier.padding(bottom = 8.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tag(item)
            Text("${item.account.label} · ${whenText(ctx, m.date)}", color = mq.muted, fontSize = 13.sp)
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(who(item))
            Column {
                Text(who(item), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(m.from?.address ?: "", color = mq.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(m.subject.ifBlank { stringResource(R.string.no_subject) }, fontFamily = MailFont, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 29.sp, modifier = Modifier.padding(top = 14.dp))
        if (m.hasAttachments) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Ic("clip", mq.muted, 18.dp)
            Text(stringResource(R.string.has_attachments), color = mq.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
        }
        actions()
    }
}
