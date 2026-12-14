package run.bespex.maillet

import android.content.Intent
import android.graphics.Color as AColor
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.collectAsState
import run.bespex.maillet.core.Attachment
import run.bespex.maillet.core.FolderRole
import run.bespex.maillet.core.MailBody
import java.io.File

/** Reading one mail: head, then the text (plain, or HTML in a WebView without script and, unless allowed, without network). */
@Composable
fun ReaderScreen(model: MailModel, item: Item, onCompose: (Seed) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var body by remember(item.key) { mutableStateOf<MailBody?>(null) }
    var error by remember(item.key) { mutableStateOf<String?>(null) }
    var images by remember(item.key) { mutableStateOf(model.prefs.imagesAlways) }
    LaunchedEffect(item.key) {
        runCatching { model.body(item) }.onSuccess { body = it }.onFailure { error = it.message ?: it.javaClass.simpleName }
    }
    val m = item.mail
    var kept by remember(item.key) { mutableStateOf(m.flagged) }
    Column(Modifier.fillMaxSize().background(mq.page).statusBarsPadding()) {
        // The same head as every sub view: arrow and logo lead back, the menu stands at the right (A36).
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            BackLogo(onBack)
            Box(Modifier.weight(1f))
            MailMenu(model, item, onCompose, onBack)
        }
        Column(Modifier.padding(horizontal = 20.dp)) {
            if (item.kind == Kind.NEW || item.kind == Kind.TASK || item.kind == Kind.WAIT) Box(Modifier.padding(bottom = 8.dp)) { Tag(item) }
            Text(m.subject.ifBlank { stringResource(R.string.no_subject) }, fontFamily = MailFont, fontWeight = FontWeight.Bold, fontSize = 25.sp, lineHeight = 30.sp)
            val who = if (item.outgoing) stringResource(R.string.to_x, m.to.joinToString { it.display }) else stringResource(R.string.from_x, m.from?.let { "${it.display} <${it.address}>" } ?: "")
            Text("$who · ${whenText(ctx, m.date)} · ${item.account.label}", color = mq.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
            item.answerTo?.let {
                Text(stringResource(R.string.answer_to, it.subject), color = mq.accent, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp)).background(mq.accentSoft).padding(14.dp))
            }
        }
        val b = body
        when {
            error != null -> Column(Modifier.padding(horizontal = 20.dp)) { Notice(error!!) }
            b == null -> Text(stringResource(R.string.loading), color = mq.muted, modifier = Modifier.padding(20.dp))
            else -> {
                val hasRemote = b.html?.let { REMOTE.containsMatchIn(it) } == true
                if (hasRemote && !images) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(mq.surface2).padding(start = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ic("image", mq.muted, 20.dp)
                        Text(stringResource(R.string.images_blocked), color = mq.muted, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(10.dp))
                        Text(stringResource(R.string.load_images), color = mq.accent, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, modifier = Modifier.clickable { images = true }.padding(14.dp))
                    }
                }
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    if (b.html != null) HtmlBody(b.html!!, images) else Text(
                        b.text?.trim().orEmpty(), fontFamily = MailFont, fontSize = 17.sp, lineHeight = 25.sp,
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                    )
                }
                if (b.attachments.isNotEmpty()) AttachmentBar(b.attachments) { a ->
                    scope.launch { openAttachment(ctx, model, item, a) }
                }
                ActionBar(model, item, kept, { model.keep(item, it); kept = it }, onBack, { onCompose(it) }, Modifier.navigationBarsPadding().padding(bottom = 4.dp), menu = false)
            }
        }
    }
}

private val REMOTE = Regex("(?i)(<img[^>]+src\\s*=\\s*[\"']?https?:|url\\(\\s*[\"']?https?:|<link[^>]+href\\s*=\\s*[\"']?https?:)")

/**
 * "Mehr" at the right of the head: answer, forward, archive, delete (A36). What makes no sense here is missing: a mail in the
 * archive is not archived, one in the trash not deleted again, a draft only goes on or away. Both moves can be taken back.
 */
@Composable
private fun MailMenu(model: MailModel, item: Item, onCompose: (Seed) -> Unit, onBack: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val boxes by model.boxes.collectAsState()
    val role = boxes.folders[item.account.id]?.firstOrNull { it.name == item.mail.folder }?.role
    Box {
        ActionIcon("more", stringResource(R.string.act_more)) { open = true }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp), containerColor = mq.surface) {
            @Composable
            fun entry(icon: String, text: Int, run: () -> Unit) = DropdownMenuItem(
                text = { Text(stringResource(text), fontSize = 16.sp) }, onClick = { open = false; run() }, leadingIcon = { Ic(icon, mq.ink, 22.dp) },
                modifier = Modifier.heightIn(min = 52.dp),
            )
            if (item.draft) entry("edit", R.string.act_edit_draft) { onCompose(Seed(Mode.DRAFT, item)) }
            else {
                if (item.kind == Kind.WAIT) entry("reply", R.string.act_chase) { onCompose(Seed(Mode.CHASE, item)) }
                else entry("reply", R.string.reply) { onCompose(Seed(Mode.REPLY, item)) }
                entry("fwd", R.string.forward) { onCompose(Seed(Mode.FORWARD, item)) }
                // "Done" for a waiting mail ends the waiting and moves nothing.
                if (role != FolderRole.ARCHIVE && item.kind != Kind.WAIT) entry("box", R.string.act_archive) { model.decide(item, Act.DONE); onBack() }
            }
            if (role != FolderRole.TRASH) entry("trash", R.string.act_delete) { model.decide(item, Act.TRASH); onBack() }
        }
    }
}

@Composable
fun IconTap(icon: String, description: String, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.padding(0.dp).clip(RoundedCornerShape(24.dp)).clickable(onClick = onClick).semantics { contentDescription = description }.padding(12.dp)) { Ic(icon, mq.ink, 24.dp) }
}

@Composable
private fun AttachmentBar(list: List<Attachment>, onTap: (Attachment) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        list.forEach { a ->
            Row(Modifier.clip(RoundedCornerShape(16.dp)).background(mq.surface2).clickable { onTap(a) }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Ic("clip", mq.muted, 18.dp)
                Text("${a.fileName} · ${sizeText(a.size)}", fontSize = 14.sp)
            }
        }
    }
}

private fun sizeText(n: Int) = if (n < 1024) "$n B" else if (n < 1024 * 1024) "${n / 1024} kB" else "%.1f MB".format(n / 1048576.0)

/** Hands an attachment to the app that opens it; the file lives in the cache and is cleared with it. */
private suspend fun openAttachment(ctx: android.content.Context, model: MailModel, item: Item, a: Attachment) {
    val bytes = runCatching { model.attachment(item, a.partIndex) }.getOrNull() ?: return
    val file = withContext(Dispatchers.IO) {
        File(ctx.cacheDir, "attachments").apply { mkdirs() }.resolve(a.fileName.replace(Regex("[^\\w.\\- ]"), "_")).also { it.writeBytes(bytes) }
    }
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    // No app for this kind of file: nothing happens (a notice about it comes with the next etappe).
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, a.contentType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun HtmlBody(html: String, images: Boolean) {
    val dark = isSystemInDarkTheme()
    val ink = if (dark) "#f3f2ef" else "#16181c"
    val page = remember(html, dark) {
        "<html><head><meta name='viewport' content='width=device-width, initial-scale=1'><style>" +
            "body{margin:0;padding:16px 20px;font-family:serif;font-size:17px;line-height:1.5;color:$ink;overflow-wrap:anywhere}" +
            "img{max-width:100%;height:auto}table{max-width:100%}a{color:#0f7f73}</style></head><body>$html</body></html>"
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportZoom(false)
                setBackgroundColor(AColor.TRANSPARENT)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(request.url.toString())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        return true
                    }
                }
            }
        },
        update = { wv ->
            wv.settings.blockNetworkLoads = !images
            wv.settings.blockNetworkImage = !images
            wv.settings.isAlgorithmicDarkeningAllowed = dark
            val tag = "${page.hashCode()}/$images"
            if (wv.tag != tag) {
                wv.tag = tag
                wv.loadDataWithBaseURL(null, page, "text/html", "utf-8", null)
            }
        },
    )
}
