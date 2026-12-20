package run.bespex.maillet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Where a search looks first (A30): the view it was opened from, or one folder; "Überall" widens it. */
sealed interface Scope {
    data object InView : Scope
    data object Kept : Scope
    data class InFolder(val place: Place, val label: String) : Scope
    data object Everywhere : Scope
}

/**
 * The search, opened by the logo. "Im Blick" and "Gemerkt" look at the mails already on the screen; a folder and "Überall"
 * ask the servers (subject, sender and recipients; the text of the mails as a second step, "Auch im Text suchen"). The chip "Überall" widens the area.
 */
@Composable
fun SearchScreen(model: MailModel, scope: Scope, onOpen: (Item) -> Unit, close: () -> Unit) {
    BackHandler(onBack = close)
    var query by rememberSaveable { mutableStateOf("") }
    var everywhere by rememberSaveable { mutableStateOf(scope == Scope.Everywhere) }
    val state by model.focus.collectAsState()
    var found by remember { mutableStateOf(MailModel.Found()) }
    var busy by remember { mutableStateOf(false) }
    // "Weitere Treffer" asks for more of every folder; "Auch im Text suchen" is a second step, because it can take long.
    var pages by rememberSaveable { mutableStateOf(1) }
    var inText by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    val accounts by model.accounts.collectAsState()
    val narrow = !everywhere && scope != Scope.Everywhere
    val local = narrow && (scope == Scope.InView || scope == Scope.Kept)
    val q = query.trim()

    val hits: List<Item> = if (q.isEmpty()) emptyList() else if (local) {
        val kinds = if (scope == Scope.InView) setOf(Kind.NEW, Kind.NOISE, Kind.OLD, Kind.REST) else setOf(Kind.KEPT, Kind.TASK, Kind.WAIT)
        state.items.filter { it.kind in kinds && (it.mail.subject.contains(q, true) || (it.mail.from?.display ?: "").contains(q, true) || (it.mail.from?.address ?: "").contains(q, true)) }
            .sortedByDescending { it.mail.date }
    } else found.items

    // Another word or area starts small again, without the text.
    LaunchedEffect(q, everywhere) { pages = 1; inText = false }
    LaunchedEffect(q, everywhere, pages, inText) {
        failed = null
        if (local || q.isEmpty()) { found = MailModel.Found(); busy = false; return@LaunchedEffect }
        busy = true
        delay(400)
        runCatching { model.search(q, (scope as? Scope.InFolder)?.takeIf { narrow }?.place, pages, inText) }
            .onSuccess { found = it }
            // A search that failed is no empty result.
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; found = MailModel.Found(); failed = model.why(it) }
        busy = false
    }
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(Modifier.fillMaxSize().background(mq.page).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap("back", stringResource(R.string.back)) { keyboard.clearFocus(); close() }
            Row(
                Modifier.weight(1f).card(RoundedCornerShape(20.dp), lift = 4.dp).heightIn(min = 56.dp).padding(start = 20.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = query, onValueChange = { query = it.replace("\n", "") }, singleLine = true,
                    textStyle = TextStyle(fontSize = 18.sp, color = mq.ink), cursorBrush = SolidColor(mq.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard.clearFocus() }),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    decorationBox = { inner ->
                        Box {
                            if (query.isEmpty()) Text(stringResource(R.string.search_hint), color = mq.muted, fontSize = 18.sp)
                            inner()
                        }
                    },
                )
                val clear = stringResource(R.string.search_clear)
                if (query.isNotEmpty()) Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable { query = "" }.semantics { contentDescription = clear },
                    contentAlignment = Alignment.Center,
                ) { Ic("x", mq.muted, 20.dp) }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val name = when (scope) {
                Scope.InView -> stringResource(R.string.nav_focus)
                Scope.Kept -> stringResource(R.string.nav_kept)
                is Scope.InFolder -> scope.label
                Scope.Everywhere -> null
            }
            if (name != null) Pill(name, !everywhere) { everywhere = false }
            Pill(stringResource(R.string.search_all), everywhere || scope == Scope.Everywhere) { everywhere = true }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            // What went wrong stands above whatever was found: an account that did not answer is no "nothing found".
            failed?.let { Box(Modifier.padding(top = 12.dp)) { Notice(stringResource(R.string.search_failed, it)) } }
            found.errors.takeIf { !local && q.isNotEmpty() }?.forEach { (id, msg) ->
                Box(Modifier.padding(top = 12.dp)) { Notice(stringResource(R.string.search_failed, "${accounts.firstOrNull { it.id == id }?.label ?: id}: $msg")) }
            }
            val broken = failed != null || (!local && found.errors.isNotEmpty())
            when {
                q.isEmpty() -> Text(stringResource(R.string.search_start), color = mq.muted, fontSize = 17.sp, modifier = Modifier.padding(top = 24.dp))
                busy && hits.isEmpty() -> Text(stringResource(R.string.loading), color = mq.muted, modifier = Modifier.padding(top = 24.dp))
                hits.isEmpty() -> if (!broken) Text(stringResource(R.string.search_none), color = mq.muted, fontSize = 17.sp, modifier = Modifier.padding(top = 24.dp))
                else -> MailList(model, hits, { keyboard.clearFocus(); onOpen(it) }, Modifier.padding(top = 8.dp))
            }
            // The servers were asked: more of the same, and the text of the mails as a second step.
            if (!local && q.isNotEmpty() && failed == null && !(busy && hits.isEmpty())) {
                if (found.more) SecondaryButton(stringResource(if (busy) R.string.loading else R.string.search_more), { if (!busy) pages++ }, Modifier.padding(top = 18.dp))
                if (!inText) Text(
                    stringResource(R.string.search_in_text), color = mq.accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 15.sp,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).clickable(enabled = !busy) { inText = true }.padding(horizontal = 6.dp, vertical = 14.dp),
                )
            }
        }
    }
}
