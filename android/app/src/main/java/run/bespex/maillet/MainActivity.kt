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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What is on top of the two main places. */
private sealed interface Layer {
    data class Reader(val item: Item) : Layer
    data class Compose(val seed: Seed) : Layer
    data class Folder(val account: Account, val folder: String) : Layer
    data class Setup(val account: Account?) : Layer
    data object Settings : Layer
    data object Probe : Layer
}

class MainActivity : ComponentActivity() {
    private val model: MailModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MailletTheme { App(model) } }
    }

    override fun onStart() {
        super.onStart()
        model.refresh()
        Background.apply(this, model.prefs)
    }
}

@Composable
private fun App(model: MailModel) {
    var tab by remember { mutableStateOf("focus") }
    var layers by remember { mutableStateOf(listOf<Layer>()) }
    val focus by model.focus.collectAsState()
    fun push(l: Layer) { layers = layers + l }
    fun pop() { layers = layers.dropLast(1) }
    val warn = focus.errors.isNotEmpty()

    Box(Modifier.fillMaxSize().background(mq.page)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                Box { IconTap("gear", stringResource(R.string.settings)) { push(Layer.Settings) }; if (warn) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(11.dp).clip(androidx.compose.foundation.shape.CircleShape).background(mq.accent)) }
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    "focus" -> FocusScreen(model, onOpen = { push(Layer.Reader(it)) }, onCompose = { push(Layer.Compose(it)) }, onAddAccount = { push(Layer.Setup(null)) })
                    else -> BoxesScreen(model, onFolder = { a, f -> push(Layer.Folder(a, f)) }, onAddAccount = { push(Layer.Setup(null)) })
                }
            }
        }
        BottomBar(tab, onTab = { tab = it }, onNew = { if (model.accounts.value.isNotEmpty()) push(Layer.Compose(Seed(Mode.NEW))) else push(Layer.Setup(null)) })
        UndoBar(model)
        when (val top = layers.lastOrNull()) {
            is Layer.Reader -> ReaderScreen(model, top.item, { layers = layers.dropLast(1) + Layer.Compose(it) }, ::pop)
            is Layer.Compose -> ComposeScreen(model, top.seed, ::pop)
            is Layer.Folder -> FolderScreen(model, top.account, top.folder, { push(Layer.Reader(it)) }, ::pop)
            is Layer.Setup -> SetupScreen(model, top.account, ::pop)
            Layer.Settings -> SettingsScreen(model, onEditAccount = { push(Layer.Setup(it)) }, onProbe = { push(Layer.Probe) }, onBack = ::pop)
            Layer.Probe -> androidx.compose.material3.MaterialTheme { Box(Modifier.fillMaxSize().background(mq.page)) { ProbeScreen() } }
            null -> {}
        }
    }
}

@Composable
private fun BottomBar(tab: String, onTab: (String) -> Unit, onNew: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, mq.page, mq.page))).navigationBarsPadding().padding(top = 18.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavTab("focus", "focus", stringResource(R.string.nav_focus), tab, onTab, Modifier.weight(1f))
            Box(
                Modifier.size(68.dp).clip(RoundedCornerShape(24.dp)).drop(RoundedCornerShape(24.dp), mq.accent, mq.accent.copy(alpha = 0.35f)).clickable(onClick = onNew),
                contentAlignment = Alignment.Center,
            ) { Ic("edit", mq.onAccent, 30.dp) }
            NavTab("boxes", "inbox", stringResource(R.string.nav_boxes), tab, onTab, Modifier.weight(1f))
        }
    }
}

@Composable
private fun NavTab(id: String, icon: String, label: String, current: String, onTab: (String) -> Unit, modifier: Modifier) {
    val on = id == current
    Column(modifier.clickable { onTab(id) }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Ic(icon, if (on) mq.accent else mq.muted, 24.dp)
        Text(label, color = if (on) mq.accent else mq.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The note after a decision, with "Undo" for a few seconds; also where a failed action is reported. */
@Composable
private fun UndoBar(model: MailModel) {
    val undo by model.undo.collectAsState()
    val problem by model.problem.collectAsState()
    LaunchedEffect(undo) { val u = undo; if (u != null) { kotlinx.coroutines.delay(u.seconds * 1000L); if (model.undo.value === u) model.undo.value = null } }
    LaunchedEffect(problem) { if (problem != null) { kotlinx.coroutines.delay(6000); model.problem.value = null } }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 96.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.BottomCenter) {
        val u = undo
        val msg = problem
        if (msg != null) Text(msg, color = mq.onAccent, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(mq.ink).padding(16.dp))
        else if (u != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(mq.ink).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(when (u.act) { Act.DONE -> R.string.msg_done; Act.TASK -> R.string.msg_task; Act.FILE -> R.string.msg_filed; Act.TRASH -> R.string.msg_deleted; Act.SEND -> R.string.msg_sending }),
                color = mq.page, fontSize = 15.sp, modifier = Modifier.weight(1f),
            )
            Text(stringResource(R.string.undo), color = mq.accentSoft, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, modifier = Modifier.clickable { model.undo.value = null; u.run() }.padding(18.dp))
        }
    }
}
