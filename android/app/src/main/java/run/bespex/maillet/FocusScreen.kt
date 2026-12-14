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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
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
 * on top as the focus card, the rest of the undecided mails after it ("Danach"), "Nebenbei" and the old inbox apart.
 */
data class InView(val news: List<Item>, val noise: List<Item>, val old: List<Item>)

fun inView(items: List<Item>, focusKey: String?): InView {
    // The wish may point at a mail that looks like noise: it goes to the front all the same.
    val wanted = items.firstOrNull { it.key == focusKey && (it.kind == Kind.NEW || it.kind == Kind.NOISE) }
    val news = items.filter { it.kind == Kind.NEW || it === wanted }
        .sortedWith(compareByDescending<Item> { it === wanted }.thenByDescending { it.answerTo != null }.thenBy { it.mail.date })
    return InView(news, items.filter { it.kind == Kind.NOISE && it !== wanted }.sortedByDescending { it.mail.date }, items.filter { it.kind == Kind.OLD }.sortedByDescending { it.mail.date })
}

/** "Im Blick": the focus card with the oldest undecided mail, "Danach" with the others; "Nebenbei" and the old inbox folded away at the foot (A30, A32). */
@Composable
fun FocusScreen(model: MailModel, onOpen: (Item) -> Unit, onCompose: (Seed) -> Unit, onAddAccount: () -> Unit) {
    val state by model.focus.collectAsState()
    val accounts by model.accounts.collectAsState()
    val wish by model.focusKey.collectAsState()
    val decided by model.decided.collectAsState()
    val oldOpen by model.oldOpen.collectAsState()
    val v = inView(state.items, wish)
    val news = v.news
    var noiseOpen by rememberSaveable { mutableStateOf(false) }
    val impulse = rememberImpulse()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val reduced = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    // The big moment is the step from some mails to none while the screen is open; a screen that opens on an empty inbox shows the tick at rest.
    val hadMails = remember { booleanArrayOf(false) }
    if (news.isNotEmpty()) hadMails[0] = true
    val empty = state.loaded && news.isEmpty() && state.errors.isEmpty() && state.more == 0
    val moment = empty && hadMails[0]
    LaunchedEffect(moment) { if (moment) impulse() }

    PullToRefreshBox(isRefreshing = state.loading, onRefresh = model::refresh, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp)) {
            Header(stringResource(R.string.nav_focus), null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (news.isNotEmpty()) Rolling(news.size) { n -> Text(pluralStringResource(R.plurals.n_open, n, n), color = mq.muted, fontSize = 13.sp) }
                    if (news.isNotEmpty() && decided > 0) Text(" · ", color = mq.muted, fontSize = 13.sp)
                    if (decided > 0) Text(stringResource(R.string.decided_today, decided), color = mq.muted, fontSize = 13.sp)
                }
            }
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
            if (empty) AllDecided(decided, animate = moment && !reduced)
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
            if (state.more > 0) Text(pluralStringResource(R.plurals.n_more, state.more, state.more), color = mq.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 24.dp, start = 6.dp))
            if (v.noise.isNotEmpty()) {
                // Machine mail, not current, counted nowhere: folded away until asked for.
                Fold(stringResource(R.string.label_noise, v.noise.size), noiseOpen) { noiseOpen = !noiseOpen }
                if (noiseOpen) {
                    v.noise.forEach { key(it.key) { SwipeMailRow(model, it) { onOpen(it) } } }
                    Text(
                        stringResource(R.string.aside_all), color = mq.accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 15.sp,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { model.clearAside() }.padding(horizontal = 6.dp, vertical = 14.dp),
                    )
                }
            }
            if (state.old > 0) {
                Fold(stringResource(R.string.label_old, state.old), oldOpen) { model.setOldOpen(!oldOpen) }
                if (oldOpen) v.old.forEach { key(it.key) { SwipeMailRow(model, it) { onOpen(it) } } }
            }
        }
    }
}

/** The line that folds a part of the screen away: its name and a chevron. */
@Composable
private fun Fold(label: String, open: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 30.dp).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            label.uppercase(), color = mq.muted, fontSize = 12.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f),
        )
        Ic("chev", mq.muted, 18.dp, Modifier.padding(end = 2.dp).rotate(if (open) 180f else 0f))
    }
}

/**
 * The empty inbox, the big moment (M6, M7): a ring and a tick drawn in 400 ms, "Alles entschieden." in the serif and, quietly, how many
 * were decided today. With nothing decided today the inbox was simply empty. No sound, no confetti. [animate] false: at rest.
 */
@Composable
private fun AllDecided(decided: Int, animate: Boolean) {
    val progress = remember { androidx.compose.animation.core.Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) { if (animate) progress.animateTo(1f, androidx.compose.animation.core.tween(400)) }
    Column(Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BigCheck(progress.value)
        Text(
            stringResource(if (decided > 0) R.string.all_decided else R.string.inbox_empty), fontFamily = MailFont, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            fontSize = 30.sp, modifier = Modifier.padding(top = 20.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (decided > 0) Text(stringResource(R.string.decided_today, decided), color = mq.muted, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

/** A mail under "Danach", "Nebenbei" or the old inbox: right takes it into focus, left keeps it. */
@Composable
fun SwipeMailRow(model: MailModel, item: Item, onOpen: () -> Unit) {
    SwipeRow(takeIntoFocus(model, item), keepAction(model, item)) { MailRow(item, onOpen, bare = true) }
}
