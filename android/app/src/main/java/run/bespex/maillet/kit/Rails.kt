// Generated from be spex kit, android/src/Rails.kt (kit android 1.1.0). Do not edit: change it in the kit and run android/sync.sh.
package run.bespex.maillet.kit

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The rails of a wide window (kit/docs/bedienkonzept/BREITE-FENSTER.md): the main rail with the app's mark and the row of the bottom
// bar, and the rail of a sub view. The app gives its marks, symbols and colours; the kit gives place, order and spacing.

/** The colours a rail needs, taken from the app's palette and provided once with [LocalRailColors]. */
@Immutable
data class RailColors(val page: Color, val line: Color, val ink: Color, val muted: Color, val accent: Color)

val LocalRailColors = staticCompositionLocalOf {
    RailColors(Color(0xFFECEAE3), Color(0xFFE3E0D8), Color(0xFF16181C), Color(0xFF5D6168), Color(0xFF0F7F73))
}

/** Width of the main rail. */
val MAIN_RAIL: Dp = 84.dp

/** Width of the rail of a sub view. */
val SUB_RAIL: Dp = 76.dp

/** The line that sets the mark or the way back apart from the buttons below it (rule 2): clear, nearly the rail's width. */
@Composable
fun RailDivider(modifier: Modifier = Modifier) {
    val c = LocalRailColors.current
    Box(modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(c.muted.copy(alpha = 0.4f)))
}

/**
 * The bottom bar turned on its side (rule 2, 6–8): [mark] at the top (the app's sign and name, which opens the search), a clear line,
 * then [entries] in the order of the bottom bar, the drop in the middle. On a low window they stand over the whole height, the first
 * under the line and the last at the foot; on a tall one they keep together in the middle; on a very low one the rail scrolls.
 */
@Composable
fun MainRail(mark: @Composable () -> Unit, entries: List<@Composable () -> Unit>, modifier: Modifier = Modifier, width: Dp = MAIN_RAIL) {
    val c = LocalRailColors.current
    BoxWithConstraints(
        modifier.fillMaxHeight().width(width).background(c.page)
            .drawBehind { drawLine(c.line, Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx()) },
    ) {
        val room = maxHeight
        // The last entry (Einstellungen) sits right at the foot, the others spread evenly over the whole height above it (rule 7);
        // no room is kept for the gesture bar, its handle may lie over the foot of the rail.
        Column(
            Modifier.verticalScroll(rememberScrollState()).heightIn(min = room).padding(top = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            mark()
            RailDivider(Modifier.padding(top = 10.dp))
            Column(Modifier.weight(1f).fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
                entries.forEach { it() }
            }
        }
    }
}

/**
 * An entry of the main rail (rule 7): [symbol] and the word below it; open, the word in the accent and a short stroke at its left
 * instead of below. [press] adds the app's feedback to the tap (a springy scale, a tick) on the given interaction source.
 */
@Composable
fun RailTab(
    text: String, on: Boolean, symbol: @Composable (on: Boolean) -> Unit, modifier: Modifier = Modifier, width: Dp = MAIN_RAIL,
    press: @Composable (MutableInteractionSource) -> Modifier = { Modifier }, onClick: () -> Unit,
) {
    val c = LocalRailColors.current
    val source = remember { MutableInteractionSource() }
    val stroke by animateFloatAsState(if (on) 1f else 0f, tween(200), label = "stroke")
    Column(
        modifier.width(width).heightIn(min = 50.dp).then(press(source))
            .clickable(interactionSource = source, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { selected = on }
            .drawBehind {
                val h = 18.dp.toPx() * stroke
                if (h > 0f) drawRoundRect(c.accent, Offset(2.dp.toPx(), (size.height - h) / 2), Size(2.5.dp.toPx(), h), CornerRadius(2.dp.toPx()))
            }
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        symbol(on)
        BasicText(
            text, maxLines = 1, modifier = Modifier.padding(top = 2.dp, start = 6.dp, end = 4.dp),
            style = TextStyle(color = if (on) c.accent else c.muted, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center),
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.5.sp, stepSize = 0.5.sp),
        )
    }
}

/**
 * The rail of a sub view (rule 9): [back] at the top (the angle), the [title] small below it, a clear line, then [buttons] (the
 * view's own, spread over the height with weights, the menu "…" at the foot); a hairline at its right.
 */
@Composable
fun SubRail(back: @Composable () -> Unit, title: String?, modifier: Modifier = Modifier, buttons: (@Composable ColumnScope.() -> Unit)? = null) {
    val c = LocalRailColors.current
    Column(
        modifier.width(SUB_RAIL).fillMaxHeight().background(c.page)
            .drawBehind { drawLine(c.line, Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx()) }
            .statusBarsPadding().navigationBarsPadding().padding(top = 4.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        back()
        if (title != null) BasicText(
            title, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp),
            style = TextStyle(color = c.ink, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.5.sp, stepSize = 0.5.sp),
        )
        if (buttons != null) {
            RailDivider(Modifier.padding(top = 10.dp, bottom = 6.dp))
            buttons()
        }
    }
}

/**
 * A sub view (rule 9): narrow it is [content] alone, whose head carries the way back; wide a [SubRail] at the left, and [content]
 * beside it with [LocalInRail], so that its head leaves the way back and the title to the rail.
 */
@Composable
fun SubFrame(back: @Composable () -> Unit, title: String?, buttons: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable () -> Unit) {
    if (!LocalWide.current) { content(); return }
    Row(Modifier.fillMaxSize().background(LocalRailColors.current.page)) {
        SubRail(back, title, buttons = buttons)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            CompositionLocalProvider(LocalInRail provides true) { content() }
        }
    }
}
