package run.bespex.maillet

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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

/** The views behind the bottom bar. */
enum class Tab { FOCUS, BOXES, SEARCH, SETTINGS }

/** As in Tasqlet: two views left of the round button, search and settings right of it, a hairline above. */
@Composable
fun BottomBar(tab: Tab, select: (Tab) -> Unit, alert: Boolean, compose: () -> Unit) {
    val line = mq.line
    Row(
        Modifier.fillMaxWidth().background(mq.page)
            .drawBehind { drawLine(line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .navigationBarsPadding().padding(top = 8.dp, bottom = 8.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabButton(stringResource(R.string.nav_focus), tab == Tab.FOCUS, Modifier.weight(1f), ::focusIcon) { select(Tab.FOCUS) }
        TabButton(stringResource(R.string.nav_boxes), tab == Tab.BOXES, Modifier.weight(1f), ::boxesIcon) { select(Tab.BOXES) }
        NewMailButton(compose)
        TabButton(stringResource(R.string.search), tab == Tab.SEARCH, Modifier.weight(1f), ::searchIcon) { select(Tab.SEARCH) }
        // A dot on "Einstellungen" while an account cannot be read.
        val failed = stringResource(R.string.notice_account_failed)
        val dot = mq.accent
        TabButton(
            stringResource(R.string.settings), tab == Tab.SETTINGS,
            Modifier.weight(1f).then(
                if (!alert) Modifier
                else Modifier.semantics { stateDescription = failed }
                    .drawBehind { drawCircle(dot, 4.dp.toPx(), Offset(size.width / 2 + 15.dp.toPx(), 10.dp.toPx())) },
            ),
            ::settingsIcon,
        ) { select(Tab.SETTINGS) }
    }
}

/** The round "new mail" button in the middle: the look of Tasqlet's "+", with a drawn pencil. */
@Composable
private fun NewMailButton(onClick: () -> Unit) {
    val accent = mq.accent
    val press = remember { MutableInteractionSource() }
    val tick = rememberTick()
    val label = stringResource(R.string.new_mail)
    val onAccent = mq.onAccent
    Box(
        Modifier.springy(press).size(60.dp)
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

/** A tab: a drawn line icon with one detail in the accent; the open one has its word in the accent and a short stroke below. */
@Composable
private fun TabButton(
    text: String, on: Boolean, modifier: Modifier,
    icon: DrawScope.(ink: Color, mark: Color, stroke: Float) -> Unit,
    onClick: () -> Unit,
) {
    val ink = if (on) mq.ink else mq.muted
    val mark = if (on) mq.accent else mq.muted
    val press = remember { MutableInteractionSource() }
    val tick = rememberTick()
    val stroke by animateFloatAsState(if (on) 1f else 0f, tween(200), label = "stroke")
    Column(
        modifier.heightIn(min = 60.dp).springy(press)
            .clickable(interactionSource = press, indication = null, role = Role.Tab) { tick(); onClick() }
            .semantics { selected = on },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(24.dp)) { icon(ink, mark, 1.9.dp.toPx()) }
        BasicText(
            text, maxLines = 1, modifier = Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp),
            style = TextStyle(color = if (on) mq.accent else mq.muted, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center),
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
        )
        Box(Modifier.padding(top = 4.dp).size(width = 18.dp * stroke, height = 2.5.dp).clip(RoundedCornerShape(2.dp)).background(mq.accent))
    }
}

/** "Im Fokus": a ring with a dot in the accent. */
private fun focusIcon(scope: DrawScope, ink: Color, mark: Color, w: Float) = with(scope) {
    val u = size.width / 24f
    drawCircle(ink, 8.6f * u, Offset(12f * u, 12f * u), style = Stroke(w))
    drawCircle(mark, 3.2f * u, Offset(12f * u, 12f * u))
}

/** "Postfächer": a tray, its mouth in the accent. */
private fun boxesIcon(scope: DrawScope, ink: Color, mark: Color, w: Float) = with(scope) {
    val u = size.width / 24f
    val round = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawRoundRect(ink, Offset(3.5f * u, 4.5f * u), Size(17f * u, 15f * u), CornerRadius(3.5f * u), style = round)
    val mouth = Path().apply { moveTo(3.8f * u, 13.4f * u); lineTo(8.6f * u, 13.4f * u); lineTo(9.8f * u, 16.2f * u); lineTo(14.2f * u, 16.2f * u); lineTo(15.4f * u, 13.4f * u); lineTo(20.2f * u, 13.4f * u) }
    drawPath(mouth, mark, style = round)
}

/** "Suche": a magnifier, its handle in the accent. */
private fun searchIcon(scope: DrawScope, ink: Color, mark: Color, w: Float) = with(scope) {
    val u = size.width / 24f
    drawCircle(ink, 6.6f * u, Offset(10.4f * u, 10.4f * u), style = Stroke(w))
    drawLine(mark, Offset(15.4f * u, 15.4f * u), Offset(20.4f * u, 20.4f * u), w * 1.15f, StrokeCap.Round)
}

/** "Einstellungen": two sliders, their knobs in the accent. */
private fun settingsIcon(scope: DrawScope, ink: Color, mark: Color, w: Float) = with(scope) {
    val u = size.width / 24f
    fun line(x1: Float, x2: Float, y: Float) = drawLine(ink, Offset(x1 * u, y * u), Offset(x2 * u, y * u), w, StrokeCap.Round)
    line(3.5f, 13.4f, 7f); line(18.6f, 20.5f, 7f)
    line(3.5f, 5.4f, 17f); line(10.6f, 20.5f, 17f)
    drawCircle(mark, 2.5f * u, Offset(16f * u, 7f * u), style = Stroke(w))
    drawCircle(mark, 2.5f * u, Offset(8f * u, 17f * u), style = Stroke(w))
}
