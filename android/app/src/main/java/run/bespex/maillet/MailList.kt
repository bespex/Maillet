package run.bespex.maillet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How much a list shows of a mail, as on the desktop: one line, two lines, or the subject on its own with a preview (A35). */
enum class Density { COMPACT, NORMAL, FULL }

/** The swipes of a row: right and left. */
class Swipes(val right: SwipeAction? = null, val left: SwipeAction? = null)

/** Where the text of a row begins, right of the avatar or symbol; the hairlines start here too. */
val TEXT_START = 68.dp

@Composable
fun Hairline(start: androidx.compose.ui.unit.Dp = TEXT_START) {
    Box(Modifier.padding(start = start, end = 16.dp).fillMaxWidth().height(1.dp).background(mq.line))
}

/**
 * Mails in one card with hairlines between them (A35). The short preview texts come after the list; they are asked for only
 * when the density shows them. [swipes] gives the actions of a row, [most] limits the density (bulk mail stays compact),
 * [age] says how long a mail has been there instead of when it came.
 */
@Composable
fun MailList(
    model: MailModel, items: List<Item>, onOpen: (Item) -> Unit, modifier: Modifier = Modifier,
    most: Density = Density.FULL, age: Boolean = false, swipes: (@Composable (Item) -> Swipes)? = null,
) {
    if (items.isEmpty()) return
    val chosen by model.density.collectAsState()
    val previews by model.previews.collectAsState()
    val accounts by model.accounts.collectAsState()
    val density = minOf(chosen, most)
    val keys = items.map { it.key }
    LaunchedEffect(keys, density) { if (density != Density.COMPACT) model.loadPreviews(items) }
    Column(modifier.fillMaxWidth().card(RoundedCornerShape(24.dp))) {
        items.forEachIndexed { i, item ->
            key(item.key) {
                if (i > 0) Hairline(if (density == Density.COMPACT) 16.dp else TEXT_START)
                val row = @Composable { MailRow(item, density, previews[item.key].orEmpty(), accounts.size > 1, age) { onOpen(item) } }
                if (swipes == null) row() else swipes(item).let { SwipeRow(it.right, it.left, joined = true) { row() } }
            }
        }
    }
}

/** One mail in a list. A dot and a bold name mark what is unread; colour alone never does. */
@Composable
private fun MailRow(item: Item, density: Density, preview: String, showAccount: Boolean, age: Boolean, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val m = item.mail
    val unread = !m.seen && !item.outgoing
    val unreadText = stringResource(R.string.unread)
    val subject = m.subject.ifBlank { stringResource(R.string.no_subject) }
    val weight = if (unread) FontWeight.Bold else FontWeight.Medium
    val stamp = if (age) ageText(ctx, m.date) else rowTime(ctx, m.date)
    val base = Modifier.fillMaxWidth().clickable(onClick = onOpen).semantics { if (unread) stateDescription = unreadText }
    if (density == Density.COMPACT) {
        Row(base.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).then(if (unread) Modifier.background(mq.accent) else Modifier))
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = weight)) { append(who(item)) }
                    append(" · ")
                    withStyle(SpanStyle(fontFamily = MailFont)) { append(subject) }
                },
                fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Stamp(m.hasAttachments, stamp)
        }
        return
    }
    Row(base.padding(horizontal = 16.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box {
            Avatar(person(item), 40)
            if (unread) Box(Modifier.align(Alignment.TopEnd).offset(2.dp, (-2).dp).size(15.dp).clip(CircleShape).background(mq.surface).padding(2.dp).clip(CircleShape).background(mq.accent))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(who(item), fontWeight = weight, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (showAccount) Text(item.account.label, color = mq.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 96.dp))
                }
                Stamp(m.hasAttachments, stamp)
            }
            val muted = mq.muted
            Text(
                buildAnnotatedString {
                    append(subject)
                    if (density == Density.NORMAL && preview.isNotEmpty()) withStyle(SpanStyle(fontFamily = FontFamily.Default, fontSize = 14.sp, color = muted)) { append(" – $preview") }
                },
                fontFamily = MailFont, fontSize = 15.5.sp, lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (density == Density.FULL && preview.isNotEmpty()) Text(preview, color = muted, fontSize = 14.sp, lineHeight = 19.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.kind == Kind.WAIT || item.kind == Kind.TASK || item.answerTo != null) Box(Modifier.padding(top = 5.dp)) { Tag(item) }
        }
    }
}

@Composable
private fun Stamp(clip: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (clip) {
            val has = stringResource(R.string.has_attachments)
            Ic("clip", mq.muted, 15.dp, Modifier.semantics { contentDescription = has })
        }
        Text(text, color = mq.muted, fontSize = 13.sp, maxLines = 1)
    }
}

private val DensityMarks = mapOf(
    Density.COMPACT to "M4 6h16M4 10h16M4 14h16M4 18h16",
    Density.NORMAL to "M4 6h16M4 10h10M4 15h16M4 19h10",
    Density.FULL to "M4 5h4v4H4zM12 5h8M12 9h6M4 15h4v4H4zM12 15h8M12 19h6",
)

/** The three densities, in the head of a list; the choice holds for every list. */
@Composable
fun DensitySwitch(model: MailModel) {
    val density by model.density.collectAsState()
    val tick = rememberTick()
    Row {
        Density.entries.forEach { d ->
            val on = d == density
            val name = stringResource(when (d) { Density.COMPACT -> R.string.density_compact; Density.NORMAL -> R.string.density_normal; Density.FULL -> R.string.density_full })
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(if (on) mq.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable(role = Role.RadioButton) { tick(); model.setDensity(d) }.semantics { contentDescription = name; selected = on },
                contentAlignment = Alignment.Center,
            ) { SymbolIcon(pathMark(DensityMarks.getValue(d)), if (on) mq.accent else mq.muted, size = 22.dp) }
        }
    }
}
