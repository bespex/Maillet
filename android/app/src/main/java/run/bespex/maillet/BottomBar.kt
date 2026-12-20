package run.bespex.maillet

import run.bespex.maillet.kit.MainRail
import run.bespex.maillet.kit.RailTab

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The views behind the bottom bar (A30); the search is the logo's, not a view of the bar. */
enum class Tab { FOCUS, KEPT, BOXES, SETTINGS }

/**
 * Two views left of the round button, two right of it, so it always stays in the middle: Im Blick, Gemerkt, the pencil,
 * Postfächer, Einstellungen; a hairline above.
 */
@Composable
fun BottomBar(tab: Tab, select: (Tab) -> Unit, alert: Boolean, compose: () -> Unit) {
    val line = mq.line
    Row(
        Modifier.fillMaxWidth().background(mq.page)
            .drawBehind { drawLine(line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .navigationBarsPadding().padding(top = 8.dp, bottom = 8.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabButton(stringResource(R.string.nav_focus), tab == Tab.FOCUS, Modifier.weight(1f), NavInView) { select(Tab.FOCUS) }
        TabButton(stringResource(R.string.nav_kept), tab == Tab.KEPT, Modifier.weight(1f), NavKept) { select(Tab.KEPT) }
        NewMailButton(compose)
        TabButton(stringResource(R.string.nav_boxes), tab == Tab.BOXES, Modifier.weight(1f), NavBoxes) { select(Tab.BOXES) }
        // A dot on "Einstellungen" while an account cannot be read.
        val failed = stringResource(R.string.notice_account_failed)
        val dot = mq.accent
        TabButton(
            stringResource(R.string.settings), tab == Tab.SETTINGS,
            Modifier.weight(1f).then(
                if (!alert) Modifier
                else Modifier.semantics { stateDescription = failed }
                    .drawBehind { drawCircle(dot, 4.dp.toPx(), Offset(size.width / 2 + 16.dp.toPx(), 10.dp.toPx())) },
            ),
            NavSettings,
        ) { select(Tab.SETTINGS) }
    }
}

/**
 * The bottom bar turned on its side for a wide window (A64, the kit's `MainRail`): the logo at the top (the search), a clear line,
 * then the same row standing up: Im Blick, Gemerkt, the pencil, Postfächer, Einstellungen.
 */
@Composable
fun SideRail(tab: Tab, select: (Tab) -> Unit, alert: Boolean, compose: () -> Unit) {
    val failed = stringResource(R.string.notice_account_failed)
    val dot = mq.accent
    MainRail(
        mark = { LogoMark(stringResource(R.string.search_open), name = true, onClick = LocalOpenSearch.current) },
        entries = listOf(
            { RailEntry(stringResource(R.string.nav_focus), tab == Tab.FOCUS, NavInView) { select(Tab.FOCUS) } },
            { RailEntry(stringResource(R.string.nav_kept), tab == Tab.KEPT, NavKept) { select(Tab.KEPT) } },
            { NewMailButton(compose, 52.dp) },
            { RailEntry(stringResource(R.string.nav_boxes), tab == Tab.BOXES, NavBoxes) { select(Tab.BOXES) } },
            {
                // A dot on "Einstellungen" while an account cannot be read.
                RailEntry(
                    stringResource(R.string.settings), tab == Tab.SETTINGS, NavSettings,
                    if (!alert) Modifier else Modifier.semantics { stateDescription = failed }
                        .drawBehind { drawCircle(dot, 4.dp.toPx(), Offset(size.width / 2 + 15.dp.toPx(), 7.dp.toPx())) },
                ) { select(Tab.SETTINGS) }
            },
        ),
    )
}

/** An entry of the rail: the kit's `RailTab` with the drawn symbol of the bar and its springy tap with a tick. */
@Composable
private fun RailEntry(text: String, on: Boolean, symbol: Symbol, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tick = rememberTick()
    val ink = if (on) mq.ink else mq.muted
    val mark = if (on) mq.accent else mq.muted
    RailTab(text, on, { SymbolIcon(symbol, ink, mark = mark, size = 26.dp, stroke = 1.7f) }, modifier, press = { Modifier.springy(it) }) { tick(); onClick() }
}

/** The round "new mail" button in the middle: the look of Tasqlet's "+", with a drawn pencil. */
@Composable
private fun NewMailButton(onClick: () -> Unit, size: androidx.compose.ui.unit.Dp = 60.dp) {
    val accent = mq.accent
    val press = remember { MutableInteractionSource() }
    val tick = rememberTick()
    val label = stringResource(R.string.new_mail)
    val onAccent = mq.onAccent
    Box(
        Modifier.springy(press).size(size)
            .drop(CircleShape, accent, accent.copy(alpha = 0.45f))
            .semantics { contentDescription = label }
            .clickable(interactionSource = press, indication = null, role = Role.Button) { tick(); onClick() },
        contentAlignment = Alignment.Center,
    ) { Canvas(Modifier.size(26.dp)) { pencil(onAccent, 2.6.dp.toPx()) } }
}

private fun DrawScope.pencil(color: Color, w: Float) {
    val u = size.width / 24f
    val round = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val body = Path().apply {
        moveTo(4f * u, 20f * u); lineTo(4.8f * u, 15.6f * u); lineTo(15.6f * u, 4.8f * u)
        quadraticTo(17f * u, 3.4f * u, 18.4f * u, 4.8f * u); lineTo(19.2f * u, 5.6f * u)
        quadraticTo(20.6f * u, 7f * u, 19.2f * u, 8.4f * u); lineTo(8.4f * u, 19.2f * u); close()
    }
    drawPath(body, color, style = round)
    drawLine(color, Offset(13.6f * u, 6.8f * u), Offset(17.2f * u, 10.4f * u), w, StrokeCap.Round)
}

/**
 * A tab: a drawn line symbol of 28 dp. Closed it is all grey; open, its line is dark and the one part that lives is in
 * the accent, with the word and the short stroke below it (A38 of Tasqlet, A30).
 */
@Composable
private fun TabButton(text: String, on: Boolean, modifier: Modifier, symbol: Symbol, onClick: () -> Unit) {
    val ink = if (on) mq.ink else mq.muted
    val mark = if (on) mq.accent else mq.muted
    val press = remember { MutableInteractionSource() }
    val tick = rememberTick()
    val stroke by animateFloatAsState(if (on) 1f else 0f, tween(200), label = "stroke")
    Column(
        modifier.heightIn(min = 64.dp).springy(press)
            .clickable(interactionSource = press, indication = null, role = Role.Tab) { tick(); onClick() }
            .semantics { selected = on },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        SymbolIcon(symbol, ink, mark = mark, size = 28.dp, stroke = 1.7f)
        BasicText(
            text, maxLines = 1, modifier = Modifier.padding(top = 3.dp, start = 2.dp, end = 2.dp),
            style = TextStyle(color = if (on) mq.accent else mq.muted, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center),
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
        )
        Box(Modifier.padding(top = 3.dp).size(width = 18.dp * stroke, height = 2.5.dp).clip(RoundedCornerShape(2.dp)).background(mq.accent))
    }
}
