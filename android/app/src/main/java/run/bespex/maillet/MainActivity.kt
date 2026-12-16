package run.bespex.maillet

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first

/** What is on top of the two main places. */
private sealed interface Layer {
    data class Reader(val item: Item) : Layer
    data class Compose(val seed: Seed) : Layer
    data class Folder(val place: Place) : Layer
    data class Setup(val account: Account?) : Layer
}

class MainActivity : ComponentActivity() {
    private val model: MailModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        FolderRolesData.install(this)
        setContent {
            val theme by model.theme.collectAsState()
            val dark = isDark(theme)
            // The icons of the status and navigation bar follow the chosen scheme, not only the phone's.
            androidx.compose.runtime.LaunchedEffect(dark) {
                val t = android.graphics.Color.TRANSPARENT
                val style = if (dark) androidx.activity.SystemBarStyle.dark(t) else androidx.activity.SystemBarStyle.light(t, t)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            // A mail begun by another app opens straight in writing; closing it goes back to that app.
            val outside = remember { prefillOf(intent) }
            MailletTheme(theme) { App(model, outside) { finish() } }
        }
    }

    override fun onStart() {
        super.onStart()
        model.refresh()
        Background.apply(this, model.prefs)
        // The folder names and the sayings of the empty inbox come from the shared data; a newer copy is fetched in the background.
        Thread { FolderRolesData.refresh(applicationContext); EmptyMoments.refresh(applicationContext) }.start()
    }
}

/** What another app hands over: a `mailto:` link, or text and files shared (T43). Null for an ordinary start. */
internal fun prefillOf(intent: android.content.Intent?): Prefill? {
    intent ?: return null
    fun list(key: String) = intent.getStringArrayExtra(key)?.toList().orEmpty()
    fun split(s: String?) = s?.split(',', ';')?.map { android.net.Uri.decode(it).trim() }?.filter { it.contains('@') }.orEmpty()
    return when (intent.action) {
        android.content.Intent.ACTION_SENDTO, android.content.Intent.ACTION_VIEW -> {
            val data = intent.data?.toString()?.takeIf { android.net.MailTo.isMailTo(it) } ?: return null
            val m = runCatching { android.net.MailTo.parse(data) }.getOrNull() ?: return null
            Prefill(
                to = split(m.to) + list(android.content.Intent.EXTRA_EMAIL),
                cc = split(m.cc) + list(android.content.Intent.EXTRA_CC),
                bcc = split(m.headers["bcc"]) + list(android.content.Intent.EXTRA_BCC),
                subject = m.subject ?: intent.getStringExtra(android.content.Intent.EXTRA_SUBJECT).orEmpty(),
                text = m.body ?: intent.getStringExtra(android.content.Intent.EXTRA_TEXT).orEmpty(),
            )
        }
        android.content.Intent.ACTION_SEND, android.content.Intent.ACTION_SEND_MULTIPLE -> {
            val files = if (intent.action == android.content.Intent.ACTION_SEND)
                listOfNotNull(androidx.core.content.IntentCompat.getParcelableExtra(intent, android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java))
            else androidx.core.content.IntentCompat.getParcelableArrayListExtra(intent, android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java).orEmpty()
            Prefill(
                to = list(android.content.Intent.EXTRA_EMAIL), cc = list(android.content.Intent.EXTRA_CC), bcc = list(android.content.Intent.EXTRA_BCC),
                subject = intent.getStringExtra(android.content.Intent.EXTRA_SUBJECT).orEmpty(),
                text = intent.getCharSequenceExtra(android.content.Intent.EXTRA_TEXT)?.toString().orEmpty(),
                files = files,
            )
        }
        else -> null
    }
}

@Composable
private fun App(model: MailModel, outside: Prefill? = null, leave: () -> Unit = {}) {
    var tab by remember { mutableStateOf(Tab.FOCUS) }
    var layers by remember { mutableStateOf(listOf<Layer>()) }
    // Opened for another app: writing comes first; without an account, setting one up.
    var fromOutside by remember { mutableStateOf(outside != null) }
    // Written for another app and closed: Maillet shows the note with "Undo" and goes back once the mail is out (or kept as a draft).
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(closing) {
        if (!closing) return@LaunchedEffect
        kotlinx.coroutines.flow.combine(model.undo, model.pending) { u, p -> u == null && p == 0 }.first { it }
        leave()
    }
    LaunchedEffect(outside) {
        if (outside == null) return@LaunchedEffect
        layers = listOf(if (model.accounts.value.isNotEmpty()) Layer.Compose(Seed(Mode.NEW, prefill = outside)) else Layer.Setup(null))
    }
    // The open page of the settings; kept here so that the back key closes it before it leaves the tab.
    var settingsPage by remember { mutableStateOf<SettingsPage?>(null) }
    // The logo in every head opens the search over the area of what is on screen (A30).
    var scope by remember { mutableStateOf<Scope?>(null) }
    val focus by model.focus.collectAsState()
    fun push(l: Layer) { layers = layers + l }
    fun pop() { layers = layers.dropLast(1) }
    val warn = focus.errors.isNotEmpty()
    val context = androidx.compose.ui.platform.LocalContext.current
    val openSearch = {
        scope = when (val top = layers.lastOrNull()) {
            is Layer.Folder -> Scope.InFolder(top.place, placeName(context, top.place))
            else -> when (tab) { Tab.FOCUS -> Scope.InView; Tab.KEPT -> Scope.Kept; else -> Scope.Everywhere }
        }
    }
    // The logo is not known as a field: say so once.
    LaunchedEffect(Unit) {
        if (!model.prefs.searchHintShown) { model.prefs.searchHintShown = true; model.problem.value = context.getString(R.string.search_hint_first) }
    }

    Box(Modifier.fillMaxSize().background(mq.page)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.weight(1f)) {
                androidx.compose.runtime.CompositionLocalProvider(LocalOpenSearch provides openSearch) {
                    when (tab) {
                        Tab.FOCUS -> FocusScreen(model, onOpen = { push(Layer.Reader(it)) }, onCompose = { push(Layer.Compose(it)) }, onAddAccount = { push(Layer.Setup(null)) })
                        Tab.KEPT -> KeptScreen(model, onOpen = { push(Layer.Reader(it)) }, onAddAccount = { push(Layer.Setup(null)) })
                        Tab.BOXES -> BoxesScreen(model, covered = layers.isNotEmpty(), onFolder = { push(Layer.Folder(it)) }, onAddAccount = { push(Layer.Setup(null)) })
                        Tab.SETTINGS -> SettingsScreen(model, settingsPage, { settingsPage = it }, onEditAccount = { push(Layer.Setup(it)) })
                    }
                }
            }
            BottomBar(tab, { if (it == Tab.SETTINGS && tab == Tab.SETTINGS) settingsPage = null; tab = it }, alert = warn) { if (model.accounts.value.isNotEmpty()) push(Layer.Compose(Seed(Mode.NEW))) else push(Layer.Setup(null)) }
        }
        androidx.activity.compose.BackHandler(enabled = layers.isEmpty() && tab != Tab.FOCUS) { if (tab == Tab.SETTINGS && settingsPage != null) settingsPage = null else tab = Tab.FOCUS }
        TidyDialog(model)
        // The search lies under the layers: a hit opens in the reader and the search stays behind it.
        scope?.let { sc -> SearchScreen(model, sc, { push(Layer.Reader(it)) }) { scope = null } }
        androidx.compose.runtime.CompositionLocalProvider(LocalOpenSearch provides openSearch) {
            when (val top = layers.lastOrNull()) {
                is Layer.Reader -> ReaderScreen(model, top.item, { layers = layers.dropLast(1) + Layer.Compose(it) }, ::pop)
                is Layer.Compose -> ComposeScreen(model, top.seed) { pop(); if (fromOutside && top.seed.prefill != null) { fromOutside = false; closing = true } }
                is Layer.Folder -> FolderScreen(model, top.place, { push(Layer.Reader(it)) }, ::pop)
                is Layer.Setup -> SetupScreen(model, top.account, ::pop)
                null -> {}
            }
        }
        // Above an open folder too, but never over a mail that is read or written.
        UndoBar(model, visible = layers.lastOrNull().let { it == null || it is Layer.Folder })
    }
}

/** The note after a decision, with "Undo" for a few seconds; also where a failed action is reported. The time runs on while it is not [visible]. */
@Composable
private fun UndoBar(model: MailModel, visible: Boolean) {
    val undo by model.undo.collectAsState()
    val problem by model.problem.collectAsState()
    LaunchedEffect(undo) { val u = undo; if (u != null) { kotlinx.coroutines.delay(u.seconds * 1000L); if (model.undo.value === u) model.undo.value = null } }
    LaunchedEffect(problem) { if (problem != null) { kotlinx.coroutines.delay(6000); model.problem.value = null } }
    if (visible) Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 96.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.BottomCenter) {
        val u = undo
        val msg = problem
        if (msg != null) Text(msg, color = mq.amber, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().shadow(14.dp, RoundedCornerShape(20.dp), ambientColor = mq.shadow, spotColor = mq.shadow).clip(RoundedCornerShape(20.dp)).background(mq.surface).padding(16.dp))
        else if (u != null) androidx.compose.runtime.key(u) {
            // The time left runs out as a thin line along the foot of the note.
            val left = remember { androidx.compose.animation.core.Animatable(1f) }
            LaunchedEffect(Unit) { left.animateTo(0f, androidx.compose.animation.core.tween(u.seconds * 1000, easing = androidx.compose.animation.core.LinearEasing)) }
            val icon = when (u.act) { Act.DONE -> "check"; Act.KEEP -> "star"; Act.FILE -> "folder"; Act.TRASH -> "trash"; Act.SEND -> "send"; Act.RESTORE -> "back" }
            // A card of its own colour, lifted, with the accent where the eye goes: the sign of the action and "Undo" (A57).
            Column(Modifier.fillMaxWidth().shadow(14.dp, RoundedCornerShape(20.dp), ambientColor = mq.shadow, spotColor = mq.shadow).clip(RoundedCornerShape(20.dp)).background(mq.surface)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).clip(androidx.compose.foundation.shape.CircleShape).background(mq.accentSoft), contentAlignment = Alignment.Center) { Ic(icon, mq.accent, 18.dp) }
                    Text(
                        u.text ?: stringResource(when (u.act) { Act.DONE -> R.string.msg_done; Act.KEEP -> R.string.msg_kept; Act.FILE -> R.string.msg_filed; Act.TRASH -> R.string.msg_deleted; Act.SEND -> R.string.msg_sending; Act.RESTORE -> R.string.msg_restored }),
                        color = mq.ink, fontSize = 15.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    )
                    Text(
                        stringResource(R.string.undo), color = mq.accent, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { model.undo.value = null; u.run() }.padding(horizontal = 14.dp, vertical = 16.dp),
                    )
                }
                Box(Modifier.fillMaxWidth(left.value).height(3.dp).background(mq.accent))
            }
        }
    }
}
