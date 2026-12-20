package run.bespex.maillet

import run.bespex.maillet.kit.TwoColumnList

import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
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

/**
 * The width of the time column (A40): a multiple of the size of its own text, so that "gestern" fits at every font size of the
 * phone (Android enlarges small text more than large text, so a width in sp alone would fall behind).
 */
@Composable
private fun timeWidth() = with(androidx.compose.ui.platform.LocalDensity.current) { 12.5.sp.toDp() * 4.4f }

@Composable
fun Hairline(start: androidx.compose.ui.unit.Dp = TEXT_START, end: androidx.compose.ui.unit.Dp = 16.dp) {
    Box(Modifier.padding(start = start, end = end).fillMaxWidth().height(1.dp).background(mq.line))
}

/**
 * Mails as a plain list on the page, hairlines between them (A40, "Verzeichnis"). The short preview texts come after the list;
 * they are asked for only when the density shows them. [swipes] gives the actions of a row, [most] limits the density, [age] says
 * how long a mail has been there instead of when it came. A [quiet] list is "Nebenbei" (A43): the subject in the plain font and
 * smaller, a grey stroke for unread, at most one line of preview, so that it never passes for a list of mail from people.
 */
@Composable
fun MailList(
    model: MailModel, items: List<Item>, onOpen: (Item) -> Unit, modifier: Modifier = Modifier,
    most: Density = Density.FULL, age: Boolean = false, byDay: Boolean = false, quiet: Boolean = false, swipes: (@Composable (Item) -> Swipes)? = null,
) {
    if (items.isEmpty()) return
    val chosen by model.density.collectAsState()
    val previews by model.previews.collectAsState()
    val seenNow by model.seenNow.collectAsState()
    val accounts by model.accounts.collectAsState()
    val density = minOf(chosen, most)
    val keys = items.map { it.key }
    LaunchedEffect(keys, density) { if (density != Density.COMPACT) model.loadPreviews(items) }
    val line = timeWidth() + 12.dp
    val cell = @Composable { item: Item ->
        key(item.key) {
            val row = @Composable { MailRow(item, density, previews[item.key].orEmpty(), accounts.size > 1, age, byDay, quiet, item.key in seenNow) { onOpen(item) } }
            if (swipes == null) row() else swipes(item).let { SwipeRow(it.right, it.left, joined = true) { Box(Modifier.background(mq.page)) { row() } } }
        }
    }
    // Wide enough (A64), the rows stand in two columns, read left to right, then down.
    TwoColumnList(items, modifier, between = { Hairline(line, 0.dp) }) { cell(it) }
}

/**
 * One mail in a list: the time in a column of its own, then sender (small capitals), subject (in the mail font) and preview. No
 * picture. Unread mail has a stroke at the left edge and full ink; mail already read steps back into grey. The stroke carries the
 * state without colour; the sender is never bold.
 */
@Composable
private fun MailRow(item: Item, density: Density, preview: String, showAccount: Boolean, age: Boolean, byDay: Boolean, quiet: Boolean, seenNow: Boolean, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val m = item.mail
    val unread = !m.seen && !seenNow && !item.outgoing
    val unreadText = stringResource(R.string.unread)
    val subject = m.subject.ifBlank { stringResource(R.string.no_subject) }
    val (stamp, clock) = if (age) ageText(ctx, m.date) to null else listTime(ctx, m.date, byDay)
    val ink = if (unread) mq.ink else mq.muted
    val base = Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onOpen).semantics { if (unread) stateDescription = unreadText }
    Row(base) {
        // Short of the row's ends, so that the strokes of unread neighbours stay apart.
        Box(Modifier.width(2.dp).fillMaxHeight().padding(vertical = 5.dp).then(if (unread) Modifier.clip(RoundedCornerShape(1.dp)).background(if (quiet) mq.muted else mq.accent) else Modifier))
        val compact = density == Density.COMPACT
        Row(
            Modifier.weight(1f).then(if (compact) Modifier.heightIn(min = if (quiet) 42.dp else 46.dp) else Modifier).padding(vertical = if (compact) 6.dp else if (quiet) 9.dp else 12.dp),
            verticalAlignment = if (compact) Alignment.CenterVertically else Alignment.Top,
        ) {
            Column(Modifier.width(timeWidth()), horizontalAlignment = Alignment.End) {
                Text(stamp, color = if (unread) mq.ink else mq.muted, fontSize = 12.5.sp, lineHeight = 16.sp, textAlign = TextAlign.End, maxLines = if (age) 2 else 1, softWrap = age, modifier = Modifier.padding(top = if (compact) 0.dp else 2.dp))
                if (clock != null && !compact) Text(clock, color = mq.muted, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.End, maxLines = 1)
                if (m.hasAttachments && !compact) {
                    val has = stringResource(R.string.has_attachments)
                    Ic("clip", mq.muted, 14.dp, Modifier.padding(top = 6.dp).semantics { contentDescription = has })
                }
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                if (compact) {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = mq.muted)) { append(who(item)) }
                            append(" · ")
                            withStyle(SpanStyle(fontFamily = if (quiet) FontFamily.Default else MailFont, color = ink)) { append(subject) }
                        },
                        fontSize = if (quiet) 14.sp else 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    return@Column
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(who(item).uppercase(), color = mq.muted, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (showAccount) Text("· ${item.account.label}", color = mq.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 96.dp))
                }
                val muted = mq.muted
                Text(
                    buildAnnotatedString {
                        append(subject)
                        if (density == Density.NORMAL && preview.isNotEmpty()) withStyle(SpanStyle(fontFamily = FontFamily.Default, fontSize = 13.5.sp, color = muted)) { append(" – $preview") }
                    },
                    color = ink, fontFamily = if (quiet) FontFamily.Default else MailFont, fontSize = if (quiet) 15.sp else 17.sp, lineHeight = if (quiet) 21.sp else 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (density == Density.FULL && preview.isNotEmpty()) Text(preview, color = muted, fontSize = if (quiet) 13.sp else 13.5.sp, lineHeight = 19.sp, maxLines = if (quiet) 1 else 2, overflow = TextOverflow.Ellipsis)
                if (item.kind == Kind.WAIT || item.kind == Kind.TASK || item.answerTo != null) Box(Modifier.padding(top = 5.dp)) { Tag(item) }
            }
        }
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
