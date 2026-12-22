package run.bespex.maillet

import run.bespex.maillet.kit.LocalInRail
import run.bespex.maillet.kit.LocalWide

import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp

// The app's own style, as in Tasqlet (A12): what people wrote (subjects, text) in a serif, what the app says in the
// system sans; the head's title light.

/** Font of what people wrote: subjects and mail text. */
val MailFont: FontFamily = FontFamily.Serif

/** Opens the search from the logo; provided by the app, so every head can carry the logo (A30). */
val LocalOpenSearch = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }

/**
 * The head of a view: the logo on the left, which is the search field; on the right a [title] and a line of [detail].
 * With [onBack] (a sub view) the logo shows an angle instead of the magnifier, and a tap on it goes back instead of opening
 * the search. The title stands on the same line as the name in the logo, on every view.
 */
@Composable
fun Header(title: String, detail: String?, onBack: (() -> Unit)? = null, extra: (@Composable () -> Unit)? = null, below: (@Composable () -> Unit)? = null) {
    if (LocalWide.current) { WideHeader(title, detail, onBack, extra, below); return }
    // [below]: a line too long for the space beside the logo, right-aligned under the whole head.
    if (below != null) Column(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalAlignment = Alignment.End) {
        HeadRow(onBack, Modifier.padding(end = 4.dp)) { HeadTitle(title, extra, detail) }
        Box(Modifier.padding(end = 4.dp, top = 2.dp)) { below() }
    } else HeadRow(onBack, Modifier.padding(end = 4.dp, bottom = 18.dp)) { HeadTitle(title, extra, detail) }
}

@Composable
private fun RowScope.HeadTitle(title: String, extra: (@Composable () -> Unit)?, detail: String?) {
    run {
        Column(Modifier.weight(1f).padding(start = 12.dp), horizontalAlignment = Alignment.End) {
            // As large as the name in the logo beside it: the same height of the capitals (A41).
            Text(title, fontWeight = FontWeight.Light, fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = (-0.2).sp, textAlign = TextAlign.End,
                modifier = Modifier.paddingFromBaseline(top = LOGO_BASELINE))
            if (extra != null) Box(Modifier.padding(top = 4.dp)) { extra() }
            else if (detail != null) Text(detail, color = mq.muted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.End, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** A hint under the whole head, over the full width: for a sentence too long for the space beside the logo. */
@Composable
fun HeadHint(text: String) {
    Text(text, color = mq.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.fillMaxWidth().padding(start = 4.dp))
}

/**
 * The row every head is built on, so the logo stands at the same place on every view and nothing jumps when one view
 * follows another: [HEAD_TOP] below the status bar, the logo first (searching, or with [onBack] leading back), then
 * [content], whose top is level with the top of the logo's tap area. The view gives the row only its horizontal padding.
 */
@Composable
fun HeadRow(onBack: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    // Wide (A64), the logo lives in the rail at the left: a main view's head has none, a sub view's only the angle.
    if (LocalWide.current) {
        Row(modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) LogoMark(androidx.compose.ui.res.stringResource(R.string.back), back = true, onClick = onBack)
            content()
        }
        return
    }
    Row(modifier.fillMaxWidth().padding(top = HEAD_TOP)) {
        if (onBack != null) Logo("MAILLET", androidx.compose.ui.res.stringResource(R.string.back), back = true, onClick = onBack)
        else Logo("MAILLET", androidx.compose.ui.res.stringResource(R.string.search_open), onClick = LocalOpenSearch.current)
        content()
    }
}

/** The way back of a sub view in a rail: the angle of the logo, without the name. */
@Composable
fun BackMark(onBack: () -> Unit) = LogoMark(androidx.compose.ui.res.stringResource(R.string.back), back = true, onClick = onBack)

/**
 * A sub view (a folder, setting up an account …), A64: narrow just [content], whose head carries the way back; wide the kit's rail
 * with the angle, the [title] and, under the line, what [rail] adds, as in reading and writing.
 */
@Composable
fun SubFrame(title: String, onBack: () -> Unit, rail: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? = null, content: @Composable () -> Unit) =
    run.bespex.maillet.kit.SubFrame({ BackMark(onBack) }, title, rail, content)

/** The rail of a sub view with the angle back (A64, the kit's `SubRail`). */
@Composable
fun SubRail(title: String?, onBack: () -> Unit, modifier: Modifier = Modifier, rail: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? = null) =
    run.bespex.maillet.kit.SubRail({ BackMark(onBack) }, title, modifier, rail)

/**
 * The head when the window is wide (A64): one slim line that scrolls away with the view; the title on the left, beside the
 * angle when it is a sub view, and what it says about the view on the right.
 */
@Composable
private fun WideHeader(title: String, detail: String?, onBack: (() -> Unit)?, extra: (@Composable () -> Unit)?, below: (@Composable () -> Unit)?) {
    // In a sub view the rail carries the way back and the title (A64): here only what the view says about itself, if anything.
    if (LocalInRail.current) {
        val side = extra ?: below ?: detail?.let { d -> @Composable { Text(d, color = mq.muted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.End) } }
        if (side == null) { Box(Modifier.height(12.dp)); return }
        Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp, end = 4.dp).heightIn(min = 32.dp), contentAlignment = Alignment.CenterEnd) { side() }
        if (below != null && (extra != null || detail != null)) Box(Modifier.padding(start = 4.dp, bottom = 12.dp)) { below() }
        return
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp, end = 4.dp).heightIn(min = LOGO_BOX), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) LogoMark(androidx.compose.ui.res.stringResource(R.string.back), back = true, onClick = onBack)
        Text(title, fontWeight = FontWeight.Light, fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = (-0.2).sp, maxLines = 1,
            modifier = Modifier.padding(start = if (onBack != null) 2.dp else 4.dp, end = 16.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            when {
                extra != null -> extra()
                detail != null -> Text(detail, color = mq.muted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.End)
                below != null -> below()
            }
        }
    }
    // A hint too long for the line goes under it, as in the narrow head.
    if (below != null && (extra != null || detail != null)) Box(Modifier.padding(start = 4.dp, bottom = 12.dp)) { below() }
}

/** Space between the status bar and the head. */
val HEAD_TOP = 8.dp

/** A section head: small, spaced capitals, the count on the right. */
@Composable
fun Label(text: String, count: Int? = null, top: androidx.compose.ui.unit.Dp = 30.dp, extra: (@Composable () -> Unit)? = null) {
    // With something to tap on the right the row is higher by itself.
    val pad = if (extra == null) Modifier.padding(start = 6.dp, end = 6.dp, top = top, bottom = 12.dp) else Modifier.padding(start = 6.dp, top = (top - 14.dp).coerceAtLeast(0.dp), bottom = 6.dp)
    Row(Modifier.fillMaxWidth().then(pad), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), color = mq.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f))
        if (count != null) Text(count.toString(), color = mq.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = if (extra != null) 8.dp else 0.dp))
        extra?.invoke()
    }
}

/** A number that rolls when it changes: down counts upwards out of sight, up the other way (M6). */
@Composable
fun Rolling(value: Int, content: @Composable (Int) -> Unit) {
    androidx.compose.animation.AnimatedContent(
        value,
        transitionSpec = {
            val down = targetState < initialState
            (androidx.compose.animation.slideInVertically(tween(220)) { if (down) -it else it } + androidx.compose.animation.fadeIn(tween(220))) togetherWith
                (androidx.compose.animation.slideOutVertically(tween(220)) { if (down) it else -it } + androidx.compose.animation.fadeOut(tween(160)))
        },
        label = "roll",
    ) { content(it) }
}

/** "Stand 14:03" for a list that comes from an earlier reading; with the day when that was not today. */
@Composable
fun asOf(t: java.time.Instant): String {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val time = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date.from(t))
    val today = android.text.format.DateUtils.isToday(t.toEpochMilli())
    return androidx.compose.ui.res.stringResource(R.string.as_of, if (today) time else android.text.format.DateFormat.getDateFormat(ctx).format(java.util.Date.from(t)) + " " + time)
}
