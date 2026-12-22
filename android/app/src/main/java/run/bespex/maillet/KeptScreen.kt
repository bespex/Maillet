package run.bespex.maillet

import run.bespex.maillet.kit.SideBySide

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The mails of "Gemerkt", oldest first so that nothing goes stale: starred mails and the old task folder, then what waits for an answer. */
data class KeptView(val toDo: List<Item>, val waiting: List<Item>)

fun keptView(items: List<Item>): KeptView {
    // A sent mail whose answer has arrived shows as "Antwort da" in "Im Blick", not here.
    val answered = items.mapNotNull { it.answerTo?.let { w -> "${it.account.id}/${w.folder}/${w.uid}" } }.toSet()
    return KeptView(
        toDo = items.filter { it.kind == Kind.KEPT || it.kind == Kind.TASK }.sortedBy { it.mail.date },
        waiting = items.filter { it.kind == Kind.WAIT && it.key !in answered }.sortedBy { it.mail.date },
    )
}

/**
 * "Gemerkt" (A30): what was kept with the star. Open it, answer it, finish it; right is done (A43). Below, in
 * a quieter look, the sent mails that wait for an answer.
 */
@Composable
fun KeptScreen(model: MailModel, onOpen: (Item) -> Unit, onAddAccount: () -> Unit) {
    val state by model.focus.collectAsState()
    val accounts by model.accounts.collectAsState()
    val v = keptView(state.items)
    val detail = if (v.toDo.isNotEmpty()) pluralStringResource(R.plurals.n_kept, v.toDo.size, v.toDo.size) else null
    val old = state.asOf?.let { asOf(it) }
    PullToRefreshBox(isRefreshing = state.loading, onRefresh = model::refresh, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen = maxHeight
        var headHeight by remember { mutableStateOf(0.dp) }
        val density = androidx.compose.ui.platform.LocalDensity.current
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Box(Modifier.onSizeChanged { headHeight = with(density) { it.height.toDp() } }) { Header(stringResource(R.string.nav_kept), listOfNotNull(detail, old).joinToString(" · ").ifEmpty { null }) }
            if (accounts.isEmpty()) {
                Text(stringResource(R.string.no_account), color = mq.muted, fontSize = 17.sp)
                PrimaryButton(stringResource(R.string.add_account), onAddAccount, Modifier.padding(top = 16.dp))
                return@Column
            }
            if (state.loaded && v.toDo.isEmpty() && v.waiting.isEmpty()) {
                // As on the desktop: a leaf and one line, centred on the screen below the head.
                Column(
                    Modifier.fillMaxWidth().heightIn(min = (screen - headHeight - 24.dp).coerceAtLeast(0.dp)),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("\uD83C\uDF3F", fontSize = 40.sp)
                    Text(stringResource(R.string.kept_empty), color = mq.muted, fontSize = 17.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
                }
            }
            val toDo = @androidx.compose.runtime.Composable {
                Label(stringResource(R.string.label_to_do), v.toDo.size) { DensitySwitch(model) }
                MailList(model, v.toDo, onOpen, age = true) { Swipes(right = doneAction(model, it)) }
            }
            val waiting = @androidx.compose.runtime.Composable {
                Label(stringResource(R.string.label_waiting), v.waiting.size, extra = if (v.toDo.isEmpty()) ({ DensitySwitch(model) }) else null)
                MailList(model, v.waiting, onOpen, most = Density.NORMAL) { Swipes(right = endWaitAction(model, it)) }
            }
            // Wide (A64), both lists stand side by side; alone, a list uses the whole width (in two columns of its own).
            if (v.toDo.isNotEmpty() && v.waiting.isNotEmpty()) SideBySide(left = toDo, right = waiting)
            else {
                if (v.toDo.isNotEmpty()) toDo()
                if (v.waiting.isNotEmpty()) waiting()
            }
        }
        }
    }
}
