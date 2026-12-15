package run.bespex.maillet

import android.content.Intent
import android.graphics.Color as AColor
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.material3.HorizontalDivider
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
        runCatching { model.body(item) }.onSuccess { body = it; model.markSeen(item) }.onFailure { error = it.message ?: it.javaClass.simpleName }
    }
    val m = item.mail
    var kept by remember(item.key) { mutableStateOf(m.flagged) }
    val filing = remember(item.key) { mutableStateOf(false) }
    val keep: (Boolean) -> Unit = { model.keep(item, it); kept = it }
    Column(Modifier.fillMaxSize().background(mq.page).statusBarsPadding()) {
        // The same head as every sub view: arrow and logo lead back, the menu stands at the right (A36).
        HeadRow(onBack, Modifier.padding(start = 16.dp, end = 8.dp, bottom = 10.dp)) {
            Box(Modifier.weight(1f))
            Box(Modifier.heightIn(min = LOGO_BOX), contentAlignment = Alignment.Center) { MailMenu(model, item, kept, keep, { filing.value = true }, onCompose, onBack) }
        }
        Column(Modifier.padding(horizontal = 20.dp)) {
            if (item.kind == Kind.NEW || item.kind == Kind.TASK || item.kind == Kind.WAIT) Box(Modifier.padding(bottom = 8.dp)) { Tag(item) }
            Text(m.subject.ifBlank { stringResource(R.string.no_subject) }, fontFamily = MailFont, fontWeight = FontWeight.Bold, fontSize = 25.sp, lineHeight = 30.sp)
            val who = if (item.outgoing) stringResource(R.string.to_x, m.to.joinToString { it.display }) else stringResource(R.string.from_x, m.from?.let { "${it.display} <${it.address}>" } ?: "")
            Text("$who · ${whenText(ctx, m.date)} · ${item.account.label}", color = mq.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
            if (!item.outgoing) SenderMark(m)
            item.answerTo?.let {
                Text(stringResource(R.string.answer_to, it.subject), color = mq.accent, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp)).background(mq.accentSoft).padding(14.dp))
            }
        }
        val b = body
        when {
            error != null -> Column(Modifier.padding(horizontal = 20.dp)) { Notice(error!!) }
            b == null -> Text(stringResource(R.string.loading), color = mq.muted, modifier = Modifier.padding(20.dp))
            else -> {
                if (b.attachments.isNotEmpty()) Attachments(item.key, b.attachments) { a -> scope.launch { openAttachment(ctx, model, item, a) } }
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
                ActionBar(model, item, kept, keep, onBack, { onCompose(it) }, Modifier.navigationBarsPadding().padding(bottom = 4.dp), menu = false, filing = filing)
            }
        }
    }
}

/**
 * What the address book says about the sender (A49), when it is in use: a contact; or a warning when someone uses the name of a
 * contact under another address (phishing borrows known names); or, for a person not in the address book, the way to add them.
 */
@Composable
private fun SenderMark(m: run.bespex.maillet.core.MailSummary) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val contacts by Contacts.entries.collectAsState()
    val from = m.from ?: return
    if (contacts.isEmpty() || !Contacts.active(ctx)) return
    val twin = Contacts.lookalike(m)
    when {
        Contacts.knows(from.address) -> Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Ic("user", mq.ok, 18.dp)
            Text(stringResource(R.string.contact_known), color = mq.ok, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
        }
        twin != null -> Text(
            stringResource(R.string.contact_lookalike, twin.name, twin.address), color = mq.amber, fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp)).background(mq.surface2).padding(14.dp),
        )
        !Contacts.aside(m) && !run.bespex.maillet.core.isNoReply(from.address) -> Row(
            Modifier.padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).clickable { addContact(ctx, from.name, from.address) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ic("userplus", mq.accent, 18.dp)
            Text(stringResource(R.string.contact_unknown), color = mq.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
            Text(stringResource(R.string.contact_add), color = mq.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** Opens "Kontakt anlegen" of the contacts app; the app itself never writes to the address book. */
fun addContact(ctx: android.content.Context, name: String?, address: String) {
    runCatching { ctx.startActivity(Contacts.addIntent(name, address)) }
        .onFailure { android.widget.Toast.makeText(ctx, R.string.contact_no_app, android.widget.Toast.LENGTH_SHORT).show() }
}

private val REMOTE = Regex("(?i)(<img[^>]+src\\s*=\\s*[\"']?https?:|url\\(\\s*[\"']?https?:|<link[^>]+href\\s*=\\s*[\"']?https?:)")

/**
 * "Mehr" at the right of the head: every action on the mail with its name, in three groups (A38): what makes something new
 * (answer, forward), what takes the mail out of the inbox (done, file, delete), what changes it where it stays (star, focus).
 * The bar below repeats the common ones. What makes no sense here is missing: no "done" in the archive, no delete in the trash,
 * a draft only goes on or away. Every move can be taken back.
 */
@Composable
private fun MailMenu(model: MailModel, item: Item, kept: Boolean, onKeep: (Boolean) -> Unit, onFile: () -> Unit, onCompose: (Seed) -> Unit, onBack: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val role = roleOf(model, item)
    Box {
        ActionIcon("more", stringResource(R.string.act_more)) { open = true }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp), containerColor = mq.surface) {
            @Composable
            fun entry(icon: String, text: Int, run: () -> Unit) = DropdownMenuItem(
                text = { Text(stringResource(text), fontSize = 16.sp) }, onClick = { open = false; run() }, leadingIcon = { Ic(icon, mq.ink, 22.dp) },
                modifier = Modifier.heightIn(min = 52.dp),
            )
            @Composable
            fun gap() = HorizontalDivider(Modifier.padding(vertical = 4.dp), color = mq.line)
            val delete = mayDelete(model, item, role)
            if (item.draft) {
                entry("edit", R.string.act_edit_draft) { onCompose(Seed(Mode.DRAFT, item)) }
                if (delete) entry("trash", R.string.act_delete) { model.decide(item, Act.TRASH); onBack() }
                return@DropdownMenu
            }
            val waiting = item.kind == Kind.WAIT
            // Something new from the mail.
            if (waiting) entry("reply", R.string.act_chase) { onCompose(Seed(Mode.CHASE, item)) }
            else entry("reply", R.string.reply) { onCompose(Seed(Mode.REPLY, item)) }
            entry("fwd", R.string.forward) { onCompose(Seed(Mode.FORWARD, item)) }
            gap()
            // The mail leaves the inbox; "done" for a waiting mail ends the waiting and moves nothing.
            if (waiting) entry("check", R.string.act_stop_waiting) { model.endWaiting(item); onBack() }
            else if (role != FolderRole.ARCHIVE) entry("check", R.string.act_done) { model.decide(item, Act.DONE); onBack() }
            entry("folder", R.string.act_file, onFile)
            if (delete) entry("trash", R.string.act_delete) { model.decide(item, Act.TRASH); onBack() }
            // The mail stays where it is.
            val star = item.kind != Kind.TASK && !waiting && role != FolderRole.TRASH
            val focus = item.kind in setOf(Kind.NEW, Kind.NOISE, Kind.OLD, Kind.KEPT, Kind.TASK) && model.prefs.focusKey != item.key
            if (star || focus) gap()
            if (star) entry("mark", if (kept) R.string.act_unkeep else R.string.act_keep) { onKeep(!kept) }
            if (focus) entry("focus", R.string.act_focus) { model.takeIntoFocus(item); onBack() }
            // The sender into the address book (A13), when not in it yet.
            val from = item.mail.from
            if (!item.outgoing && from != null && from.address.isNotBlank() && !Contacts.knows(from.address)) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                gap()
                entry("userplus", R.string.act_add_contact) { addContact(ctx, from.name, from.address) }
            }
        }
    }
}

@Composable
fun IconTap(icon: String, description: String, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.padding(0.dp).clip(RoundedCornerShape(24.dp)).clickable(onClick = onClick).semantics { contentDescription = description }.padding(12.dp)) { Ic(icon, mq.ink, 24.dp) }
}

/**
 * The attachments as one quiet line under the head: how many, how large, "Zeigen" (A40). Opened, a list with type, name and size,
 * the first five and then "n weitere"; a long list scrolls in its own space so the text keeps room.
 */
@Composable
private fun Attachments(key: String, list: List<Attachment>, onTap: (Attachment) -> Unit) {
    var open by remember(key) { mutableStateOf(false) }
    var all by remember(key) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
        Row(
            Modifier.fillMaxWidth().clickable { open = !open; all = false }.heightIn(min = 44.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Ic("clip", mq.muted, 18.dp)
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold, color = mq.ink)) { append(pluralStringResource(R.plurals.n_attachments, list.size, list.size)) }
                    append(" · ${sizeText(list.sumOf { it.size })}")
                },
                color = mq.muted, fontSize = 14.sp, modifier = Modifier.weight(1f),
            )
            Text(stringResource(if (open) R.string.att_hide else R.string.att_show), color = mq.accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Ic("chev", mq.accent, 18.dp, Modifier.rotate(if (open) 180f else 0f))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
        if (open) {
            val shown = if (all) list else list.take(5)
            Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                shown.forEachIndexed { i, a ->
                    if (i > 0) Box(Modifier.padding(start = 66.dp, end = 20.dp).fillMaxWidth().height(1.dp).background(mq.line))
                    Row(
                        Modifier.fillMaxWidth().clickable { onTap(a) }.heightIn(min = 50.dp).padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TypeBadge(a)
                        Text(a.fileName, fontSize = 14.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(sizeText(a.size), color = mq.muted, fontSize = 12.5.sp)
                    }
                }
                if (shown.size < list.size) Text(
                    pluralStringResource(R.plurals.n_more_attachments, list.size - shown.size, list.size - shown.size), color = mq.accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().clickable { all = true }.padding(horizontal = 20.dp, vertical = 14.dp),
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(mq.line))
        }
    }
}

/** The kind of a file in a small tinted square: its extension (PDF, JPG …), the tint from the extension. */
@Composable
private fun TypeBadge(a: Attachment) {
    val ext = a.fileName.substringAfterLast('.', "").take(4).uppercase().ifEmpty { a.contentType.substringAfter('/').take(4).uppercase() }
    val hue = Math.floorMod(ext.hashCode(), 360).toFloat()
    val ground = if (mq.dark) androidx.compose.ui.graphics.Color.hsl(hue, 0.32f, 0.23f) else androidx.compose.ui.graphics.Color.hsl(hue, 0.55f, 0.90f)
    val ink = if (mq.dark) androidx.compose.ui.graphics.Color.hsl(hue, 0.55f, 0.82f) else androidx.compose.ui.graphics.Color.hsl(hue, 0.55f, 0.28f)
    Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(ground), contentAlignment = Alignment.Center) {
        Text(ext, color = ink, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp, maxLines = 1)
    }
}

internal fun sizeText(n: Int) = if (n < 1024) "$n B" else if (n < 1024 * 1024) "${n / 1024} kB" else "%.1f MB".format(n / 1048576.0)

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
    // The scheme the user chose in the app (A39), not the phone's: otherwise light text lands on the light page.
    val dark = mq.dark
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
