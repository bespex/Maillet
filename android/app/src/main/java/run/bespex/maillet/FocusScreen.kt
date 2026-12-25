package run.bespex.maillet

import run.bespex.maillet.kit.LocalWide

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.onSizeChanged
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
    // An answer that was waited for is never bulk mail, even if a ticket system or a noreply address sent it (as on the desktop).
    fun aside(i: Item) = i.kind == Kind.NOISE && i.answerTo == null
    // The wish may point at a mail that looks like noise: it goes to the front all the same.
    val wanted = items.firstOrNull { it.isWish(focusKey) && (it.kind == Kind.NEW || it.kind == Kind.NOISE) }
    val news = items.filter { it.kind == Kind.NEW || it === wanted || (it.kind == Kind.NOISE && !aside(it)) }
        .sortedWith(compareByDescending<Item> { it === wanted }.thenByDescending { it.answerTo != null }.thenBy { it.mail.date })
    return InView(news, items.filter { aside(it) && it !== wanted }.sortedByDescending { it.mail.date }, items.filter { it.kind == Kind.OLD }.sortedByDescending { it.mail.date })
}

/**
 * "Im Blick": the focus card with the oldest undecided mail, "Danach" with the others, then "Nebenbei", always open and short (A43);
 * the old inbox folded away at the foot (A30, A32). "Im Blick" is empty only when "Nebenbei" is empty too. When only "Nebenbei" is
 * left there is no card: a quiet note, "clear all" as the main button, and the list in the chosen density.
 */
@Composable
fun FocusScreen(
    model: MailModel,
    onOpen: (Item) -> Unit,
    onCompose: (Seed) -> Unit,
    onAddAccount: () -> Unit,
    onOlder: () -> Unit = {},
    onEditAccount: (Account) -> Unit = {},
) {
    val state by model.focus.collectAsState()
    val accounts by model.accounts.collectAsState()
    val wish by model.focusKey.collectAsState()
    val decided by model.decided.collectAsState()
    // What the last reading said, and what the push service cannot reach.
    val errors by model.accountErrors.collectAsState()
    val oldOpen by model.oldOpen.collectAsState()
    val v = inView(state.items, wish)
    val news = v.news
    val impulse = rememberImpulse()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val reduced = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    // The big moment is the step from some mails to none while the screen is open; a screen that opens on an empty inbox shows the tick at rest.
    val hadMails = remember { booleanArrayOf(false) }
    if (news.isNotEmpty() || v.noise.isNotEmpty()) hadMails[0] = true
    val empty = state.loaded && news.isEmpty() && v.noise.isEmpty() && state.errors.isEmpty() && state.more == 0
    val onlyAside = state.loaded && news.isEmpty() && v.noise.isNotEmpty()
    val moment = empty && hadMails[0]
    LaunchedEffect(moment) { if (moment) impulse() }

    PullToRefreshBox(isRefreshing = state.loading, onRefresh = model::refresh, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen = maxHeight
        var headHeight by remember { mutableStateOf(0.dp) }
        val density = androidx.compose.ui.platform.LocalDensity.current
        val side = LocalWide.current && accounts.isNotEmpty() && !onlyAside && (v.noise.isNotEmpty() || state.old > 0)
        val asidePart = @androidx.compose.runtime.Composable {
            if (v.noise.isNotEmpty()) {
                val clearAll = pluralStringResource(R.plurals.aside_all, v.noise.size, v.noise.size)
                if (onlyAside) {
                    AsideNote()
                    SecondaryButton(clearAll, model::clearAside)
                    Label(stringResource(R.string.label_aside), v.noise.size)
                    AsideList(model, v.noise, onOpen, Density.FULL)
                } else {
                    // Next to mail from people it stays short: one line each.
                    Label(stringResource(R.string.label_aside), v.noise.size)
                    AsideList(model, v.noise, onOpen, Density.COMPACT)
                    Text(
                        clearAll, color = mq.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { model.clearAside() }.padding(horizontal = 6.dp, vertical = 14.dp),
                    )
                }
            }
        }
        val oldPart = @androidx.compose.runtime.Composable {
            if (state.old > 0) {
                Fold(stringResource(R.string.label_old, state.old), oldOpen) { model.setOldOpen(!oldOpen) }
                if (oldOpen) MailList(model, v.old, onOpen) { rowSwipes(model, it) }
            }
        }
        Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Box(Modifier.onSizeChanged { headHeight = with(density) { it.height.toDp() } }) {
            Header(stringResource(R.string.nav_focus), null, below = {
                // One line: the mails from people in full ink, "Nebenbei" and today's decisions quietly beside them.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    var first = true
                    @androidx.compose.runtime.Composable
                    fun dot() { if (!first) Text(" · ", color = mq.muted, fontSize = 13.sp); first = false }
                    if (news.isNotEmpty()) { dot(); Rolling(news.size) { n -> Text(pluralStringResource(R.plurals.n_open, n, n), color = mq.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1) } }
                    if (v.noise.isNotEmpty()) { dot(); Text(pluralStringResource(R.plurals.n_aside, v.noise.size, v.noise.size), color = mq.muted, fontSize = 13.sp, maxLines = 1) }
                    // While the server has not answered, or cannot be reached: how old this is.
                    state.asOf?.let { t -> dot(); Text(asOf(t), color = mq.muted, fontSize = 13.sp, maxLines = 1) }
                    if (decided > 0 && state.asOf == null) { dot(); Text(stringResource(R.string.decided_today, decided), color = mq.muted, fontSize = 13.sp, maxLines = 1) }
                }
            })
            }
            if (accounts.isEmpty()) {
                Column(Modifier.padding(top = 40.dp)) {
                    Text(stringResource(R.string.no_account), color = mq.muted, fontSize = 17.sp)
                    PrimaryButton(stringResource(R.string.add_account), onAddAccount, Modifier.padding(top = 16.dp))
                }
                return@Column
            }
            errors.forEach { (id, msg) ->
                val acc = accounts.firstOrNull { it.id == id }
                val label = acc?.label ?: id
                Box(Modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = acc != null) { acc?.let(onEditAccount) }) {
                    Notice("$label: $msg")
                }
            }
            // Centred on the screen below the head, also vertically.
            if (empty) EmptyInbox(remember { EmptyMoments.pick(ctx, model.prefs) }, animate = moment && !reduced, modifier = Modifier.heightIn(min = (screen - headHeight - 24.dp).coerceAtLeast(0.dp)))
            news.firstOrNull()?.let { h ->
                key(h.key) {
                    val filing = remember { mutableStateOf(false) }
                    val previews by model.previews.collectAsState()
                    LaunchedEffect(h.key) { model.loadPreviews(listOf(h)) }
                    val chip = chipOf(h, null, previews[h.key].orEmpty())
                    // Right brings it forward: done. Left puts it away: keep.
                    SwipeRow(doneAction(model, h), keepAction(model, h), RoundedCornerShape(28.dp), plain = true) {
                        MailHero(
                            h, previews[h.key].orEmpty(), { onOpen(h) },
                            menu = { MailMenu(model, h, false, { model.decide(h, Act.KEEP) }, { filing.value = true }, onCompose, {}, inFocus = true) },
                            chip = chip?.let { c -> ({ FindingChip(model, h, c) }) },
                        ) { ActionBar(model, h, false, { model.decide(h, Act.KEEP) }, {}, onCompose, Modifier.padding(top = 14.dp), filing) }
                    }
                }
            }
            if (news.size > 1) {
                Label(stringResource(R.string.label_next), news.size - 1)
                MailList(model, news.drop(1), onOpen) { rowSwipes(model, it) }
            }
            // The older mails of the inbox are not loaded here: the inbox under "Postfächer" shows them, page by page.
            if (state.more > 0) Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    append(pluralStringResource(R.plurals.n_more, state.more, state.more))
                    append(" ")
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = mq.accent, fontWeight = FontWeight.Bold))
                    append(stringResource(R.string.more_in_inbox))
                },
                color = mq.muted, fontSize = 13.sp, lineHeight = 19.sp,
                modifier = Modifier.padding(top = 14.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onOlder).padding(horizontal = 6.dp, vertical = 12.dp),
            )
            if (!side) { asidePart(); oldPart() }
        }
        // Wide (A64): "Nebenbei" and the old inbox stand in a column of their own beside the mails from people.
        if (side) Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(end = 16.dp).padding(bottom = 24.dp)) { asidePart(); oldPart() }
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
 * The note when only "Nebenbei" is left: no card, so that it is not taken for a mail; air above and below, a plain tick and
 * one general sentence.
 */
@Composable
private fun AsideNote() {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SymbolIcon(TickMark, mq.ok, size = 44.dp, stroke = 2f)
        Text(stringResource(R.string.aside_only_title), fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
        Text(stringResource(R.string.aside_only_text), color = mq.muted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
    }
}

/**
 * "Nebenbei" (A43): always by day, newest first, in the quiet look; the day heads carry a hairline to their right. Only the
 * density changes with the situation, never the shape.
 */
@Composable
private fun AsideList(model: MailModel, items: List<Item>, onOpen: (Item) -> Unit, most: Density) {
    items.groupBy { dayGroup(it.mail.date) }.entries.forEachIndexed { i, (day, part) ->
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = if (i == 0) 2.dp else 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(day).uppercase(), color = mq.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            Box(Modifier.padding(start = 10.dp).weight(1f).height(1.dp).background(mq.line))
        }
        MailList(model, part, onOpen, most = most, byDay = true, quiet = true) { asideSwipes(model, it) }
    }
}

/** A mail in a list of "Im Blick": right is done, left keeps it (A43). */
@Composable
private fun rowSwipes(model: MailModel, item: Item) = Swipes(doneAction(model, item), keepAction(model, item))

/**
 * A mail under "Nebenbei": right is done as everywhere; left deletes it, since a newsletter is hardly ever kept (A43). Only when
 * delete is offered (A13); otherwise left keeps it, as in the other lists.
 */
@Composable
private fun asideSwipes(model: MailModel, item: Item) =
    Swipes(doneAction(model, item), if (model.prefs.deleteOffered) trashAction(model, item) else keepAction(model, item))
