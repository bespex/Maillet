package run.bespex.maillet

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** What a swipe does: the word and symbol on the ground that shows behind the row, and the action. */
class SwipeAction(val label: String, val symbol: Symbol, val ground: Color, val ink: Color, val run: () -> Unit)

@Composable
fun keepAction(model: MailModel, item: Item) =
    SwipeAction(stringResource(R.string.act_keep), KeepMark, mq.amberSoft, mq.amber) { model.decide(item, Act.KEEP) }

/** Moves the mail to the trash; in the alarm colour of the theme. */
@Composable
fun trashAction(model: MailModel, item: Item) =
    SwipeAction(stringResource(R.string.act_delete), TrashMark, mq.danger, mq.onDanger) { model.decide(item, Act.TRASH) }

/** Brings a mail back into the inbox: from the archive or an own folder, out of spam ("Kein Spam"), out of the trash. */
@Composable
fun restoreAction(model: MailModel, item: Item, label: Int) =
    SwipeAction(stringResource(label), InboxMark, mq.accent, mq.onAccent) { model.decide(item, Act.RESTORE) }

@Composable
fun endWaitAction(model: MailModel, item: Item) =
    SwipeAction(stringResource(R.string.act_stop_waiting), TickMark, mq.ok, mq.onOk) { model.endWaiting(item) }

/**
 * Lets the row around a button glide away before the decision runs (M6): given the direction (1 = right, -1 = left) and what to do
 * afterwards. Without a swipe row around, the decision runs at once.
 */
val LocalGlide = androidx.compose.runtime.staticCompositionLocalOf<(Float, () -> Unit) -> Unit> { { _, then -> then() } }

@Composable
fun doneAction(model: MailModel, item: Item) =
    SwipeAction(stringResource(R.string.act_done), TickMark, mq.ok, mq.onOk) { model.decide(item, Act.DONE) }

/**
 * A row that can be swiped sideways: right brings forward, left puts away (A30). A swipe past the threshold slides the row
 * out and runs the action once; the row then springs back, whatever the action does with the list. A side without an action
 * does not move. A [plain] row brings its own card; a [joined] one is part of a card that holds several rows.
 */
@Composable
fun SwipeRow(
    right: SwipeAction?, left: SwipeAction?, shape: Shape = RoundedCornerShape(22.dp), plain: Boolean = false, joined: Boolean = false,
    content: @Composable () -> Unit,
) {
    // The drag sets the offset directly; only the release animates, so no late drag event can cancel the slide-out first.
    var x by remember { mutableFloatStateOf(0f) }
    val threshold = with(LocalDensity.current) { 110.dp.toPx() }
    var width by remember { mutableStateOf(0) }
    val rightNow by rememberUpdatedState(right)
    val leftNow by rememberUpdatedState(left)
    val impulse = rememberImpulse()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val glide = remember { { dir: Float, then: () -> Unit ->
        scope.launch { animate(x, dir * width, animationSpec = tween(200)) { now, _ -> x = now }; then(); x = 0f }
        Unit
    } }
    androidx.compose.runtime.CompositionLocalProvider(LocalGlide provides glide) {
    Box(Modifier.padding(bottom = if (joined) 0.dp else 10.dp).fillMaxWidth().onSizeChanged { width = it.width }) {
        val shown = if (x > 0) right else if (x < 0) left else null
        if (shown != null) {
            Box(
                Modifier.matchParentSize().then(if (joined) Modifier else Modifier.clip(shape)).background(shown.ground).padding(horizontal = 24.dp),
                contentAlignment = if (x > 0) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (x > 0) SymbolIcon(shown.symbol, shown.ink, size = 24.dp, stroke = 1.9f)
                    Text(shown.label, color = shown.ink, fontWeight = FontWeight.Bold)
                    if (x < 0) SymbolIcon(shown.symbol, shown.ink, size = 24.dp, stroke = 1.9f)
                }
            }
        }
        Box(
            Modifier.offset { IntOffset(x.roundToInt(), 0) }.then(if (plain) Modifier else if (joined) Modifier.background(mq.surface) else Modifier.card(shape)).draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta ->
                    val next = x + delta
                    x = when {
                        next > 0 && rightNow == null -> 0f
                        next < 0 && leftNow == null -> 0f
                        else -> next
                    }
                },
                onDragStopped = {
                    val v = x
                    val action = when {
                        v > threshold -> rightNow
                        v < -threshold -> leftNow
                        else -> null
                    }
                    if (action != null) {
                        impulse()
                        animate(v, if (v > 0) width.toFloat() else -width.toFloat(), animationSpec = tween(200)) { now, _ -> x = now }
                        action.run()
                        x = 0f
                    } else {
                        animate(v, 0f, animationSpec = spring()) { now, _ -> x = now }
                    }
                },
            ),
        ) { content() }
    }
    }
}
