// Generated from be spex kit, android/src/Wide.kt (kit android 0.3.0). Do not edit: change it in the kit and run android/sync.sh.
package run.bespex.maillet.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Wide windows, the rules of kit/docs/bedienkonzept/BREITE-FENSTER.md as values and helpers. The numbers in the comments are the
// rules of that document.

/** From this width a window is wide (rule 4): a phone on its side, a tablet either way, a folded-out phone, a split screen. */
val WIDE_FROM: Dp = 600.dp

/** From this width of the content a list stands in two columns (rule 5). */
val TWO_COLUMNS: Dp = 680.dp

/** From this width of the content a list can show the open item beside it (rule 5). */
val LIST_DETAIL: Dp = 840.dp

/** Running text is at most this wide, about 70 characters (rule 12). */
val READ_WIDTH: Dp = 640.dp

/** Forms and pages of settings are at most this wide (rule 13). */
val FORM_WIDTH: Dp = 600.dp

/** Sheets from below are at most this wide (rule 15); pass it as `sheetMaxWidth`. */
val SHEET_WIDTH: Dp = 560.dp

/** Notes ("Rückgängig") are at most this wide (rule 15). */
val NOTE_WIDTH: Dp = 520.dp


/** Whether the window is wide; provided once at the root of the app with [isWideWindow]. */
val LocalWide = staticCompositionLocalOf { false }

/** Inside a sub view with its own rail: the head leaves the way back and the title to the rail (rule 9, 11). */
val LocalInRail = staticCompositionLocalOf { false }

/** Whether the window is wide now (rule 4); read at the root, then handed down as [LocalWide]. */
@Composable
fun isWideWindow(): Boolean = LocalConfiguration.current.screenWidthDp >= WIDE_FROM.value

/**
 * The camera cut-out and a system bar at the side kept clear (rule 6), for the root of a wide window; it consumes them, so the
 * views inside need not care. Nothing when [wide] is false: there the views keep their own insets.
 */
@Composable
fun Modifier.sideInsets(wide: Boolean): Modifier =
    if (!wide) this
    else windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal))

/** Running text no wider than [READ_WIDTH] (rule 12); the rest of the width stays margin or goes to a column on the right. */
fun Modifier.readWidth(): Modifier = widthIn(max = READ_WIDTH)

/** A form no wider than [FORM_WIDTH] (rule 13). Put it before `fillMaxSize`/`fillMaxWidth`, which would fill the whole width. */
fun Modifier.formWidth(): Modifier = widthIn(max = FORM_WIDTH)

/**
 * Two things side by side when the window is wide and there is room for both (rule 3, 14), else one under the other. Each side is a
 * column of its own; whether it scrolls is up to the caller (things that belong together scroll together, rule 14).
 */
@Composable
fun SideBySide(
    modifier: Modifier = Modifier, gap: Dp = 24.dp, from: Dp = TWO_COLUMNS,
    left: @Composable () -> Unit, right: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (LocalWide.current && maxWidth >= from) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Column(Modifier.weight(1f)) { left() }
            Column(Modifier.weight(1f)) { right() }
        } else Column(Modifier.fillMaxWidth()) { left(); right() }
    }
}

/**
 * Items in two columns when the window is wide and the list has room (rule 5, 14), read left to right, then down; else one column.
 * [between] draws what separates an item from the one above it (a hairline), [item] the item.
 */
@Composable
fun <T> TwoColumnList(
    items: List<T>, modifier: Modifier = Modifier, gap: Dp = 24.dp,
    between: @Composable () -> Unit = {}, item: @Composable (T) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (!LocalWide.current || maxWidth < TWO_COLUMNS) Column(Modifier.fillMaxWidth()) {
            items.forEachIndexed { i, it -> if (i > 0) between(); item(it) }
        } else Column(Modifier.fillMaxWidth()) {
            items.chunked(2).forEachIndexed { r, pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    pair.forEach { Column(Modifier.weight(1f)) { if (r > 0) between(); item(it) } }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
    }
}
