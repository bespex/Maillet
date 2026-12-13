package run.bespex.maillet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What the inbox shows, in the order of the screen: the mail taken into focus (else the one with an answer, else the oldest)
 * on top as the focus card, the rest of the new mails after it ("Danach"), the noise apart.
 */
data class InView(val news: List<Item>, val noise: List<Item>, val rest: List<Item>)

fun inView(items: List<Item>, focusKey: String?): InView {
    // The wish may point at a mail that looks like noise: it goes to the front all the same.
    val wanted = items.firstOrNull { it.key == focusKey && (it.kind == Kind.NEW || it.kind == Kind.NOISE) }
    val news = items.filter { it.kind == Kind.NEW || it === wanted }
        .sortedWith(compareByDescending<Item> { it === wanted }.thenByDescending { it.answerTo != null }.thenBy { it.mail.date })
    return InView(news, items.filter { it.kind == Kind.NOISE && it !== wanted }.sortedByDescending { it.mail.date }, items.filter { it.kind == Kind.REST })
}

/** "Im Blick": the focus card with the oldest new mail, "Danach" with the others, the noise folded away at the foot (A30). */
@Composable
fun FocusScreen(model: MailModel, onOpen: (Item) -> Unit, onCompose: (Seed) -> Unit, onAddAccount: () -> Unit) {
    val state by model.focus.collectAsState()
    val accounts by model.accounts.collectAsState()
    val wish by model.focusKey.collectAsState()
    val v = inView(state.items, wish)
    val news = v.news
    var noiseOpen by rememberSaveable { mutableStateOf(false) }
    val detail = if (news.isNotEmpty()) pluralStringResource(R.plurals.n_open, news.size, news.size) else null

    PullToRefreshBox(isRefreshing = state.loading, onRefresh = model::refresh, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp)) {
            Header(stringResource(R.string.nav_focus), detail)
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
            if (state.loaded && news.isEmpty() && state.errors.isEmpty()) {
                Text(stringResource(R.string.all_decided), color = mq.muted, fontSize = 17.sp, modifier = Modifier.padding(top = 40.dp))
            }
            news.firstOrNull()?.let { h ->
                key(h.key) {
                    // Right brings it forward: done. Left puts it away: keep.
                    SwipeRow(doneAction(model, h), keepAction(model, h), RoundedCornerShape(28.dp), plain = true) {
                        MailHero(h, { onOpen(h) }) { ActionBar(model, h, false, { model.decide(h, Act.KEEP) }, {}, onCompose, Modifier.padding(top = 14.dp)) }
                    }
                }
            }
            if (news.size > 1) {
                Label(stringResource(R.string.label_next), news.size - 1)
                news.drop(1).forEach { key(it.key) { SwipeMailRow(model, it) { onOpen(it) } } }
            }
            if (v.rest.isNotEmpty()) {
                Label(stringResource(R.string.label_rest), v.rest.size)
                v.rest.forEach { key(it.key) { SwipeMailRow(model, it) { onOpen(it) } } }
            }
            if (v.noise.isNotEmpty()) {
                // Machine mail, not current, counted nowhere: folded away until asked for.
                Row(
                    Modifier.fillMaxWidth().padding(top = 30.dp).clickable { noiseOpen = !noiseOpen }.padding(horizontal = 6.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.label_noise, v.noise.size).uppercase(), color = mq.muted, fontSize = 12.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f),
                    )
                    Ic("chev", mq.muted, 18.dp, Modifier.padding(end = 2.dp).rotate(if (noiseOpen) 180f else 0f))
                }
                if (noiseOpen) v.noise.forEach { key(it.key) { SwipeMailRow(model, it) { onOpen(it) } } }
            }
        }
    }
}

/** A mail under "Danach", "Rest" or "Rauschen": right takes it into focus, left keeps it. */
@Composable
fun SwipeMailRow(model: MailModel, item: Item, onOpen: () -> Unit) {
    SwipeRow(takeIntoFocus(model, item), keepAction(model, item)) { MailRow(item, onOpen, bare = true) }
}
