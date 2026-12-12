package run.bespex.maillet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** "Im Fokus": the new mails first (the first as a large card), then the tasks, then what waits for an answer. */
@Composable
fun FocusScreen(model: MailModel, onOpen: (Item) -> Unit, onCompose: (Seed) -> Unit, onAddAccount: () -> Unit) {
    val state by model.focus.collectAsState()
    val accounts by model.accounts.collectAsState()
    val news = state.items.filter { it.kind == Kind.NEW }.sortedWith(compareByDescending<Item> { it.answerTo != null }.thenByDescending { it.mail.date })
    val tasks = state.items.filter { it.kind == Kind.TASK }
    val waiting = state.items.filter { it.kind == Kind.WAIT }
    val rest = state.items.filter { it.kind == Kind.REST }
    val detail = listOfNotNull(
        news.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.n_new, it, it) },
        tasks.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.n_tasks, it, it) },
        waiting.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.n_waiting, it, it) },
    ).joinToString(" · ").ifEmpty { null }

    PullToRefreshBox(isRefreshing = state.loading, onRefresh = model::refresh, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 120.dp)) {
            Header(if (news.isNotEmpty()) stringResource(R.string.q_now) else stringResource(R.string.q_free), detail)
            if (accounts.isEmpty()) {
                Column(Modifier.padding(top = 40.dp)) {
                    Text(stringResource(R.string.no_account), color = mq.muted, fontSize = 17.sp)
                    PrimaryButton(stringResource(R.string.add_account), onAddAccount, Modifier.padding(top = 16.dp))
                }
                return@Column
            }
            state.errors.forEach { (id, msg) ->
                val label = accounts.firstOrNull { it.id == id }?.label ?: id
                Notice("$label: $msg")
            }
            if (state.loaded && state.items.isEmpty() && state.errors.isEmpty()) {
                Text(stringResource(R.string.all_decided), color = mq.muted, fontSize = 17.sp, modifier = Modifier.padding(top = 40.dp))
            }
            news.firstOrNull()?.let { h ->
                androidx.compose.runtime.key(h.key) {
                    MailHero(h, { onOpen(h) }) { ActionBar(model, h, h.mail.flagged, {}, {}, onCompose, Modifier.padding(top = 14.dp)) }
                }
            }
            if (news.size > 1) {
                Label(stringResource(R.string.label_next), news.size - 1)
                news.drop(1).forEach { androidx.compose.runtime.key(it.key) { SwipeRow(model, it) { onOpen(it) } } }
            }
            if (tasks.isNotEmpty()) {
                Label(stringResource(R.string.label_tasks), tasks.size)
                tasks.forEach { androidx.compose.runtime.key(it.key) { SwipeRow(model, it) { onOpen(it) } } }
            }
            if (waiting.isNotEmpty()) {
                Label(stringResource(R.string.label_waiting), waiting.size)
                waiting.forEach { MailRow(it) { onOpen(it) } }
            }
            if (rest.isNotEmpty()) {
                Label(stringResource(R.string.label_rest), rest.size)
                rest.forEach { androidx.compose.runtime.key(it.key) { SwipeRow(model, it) { onOpen(it) } } }
            }
        }
    }
}
