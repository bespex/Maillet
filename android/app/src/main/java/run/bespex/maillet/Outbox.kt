package run.bespex.maillet

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import run.bespex.maillet.core.Enclosure
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.Outgoing
import java.io.File
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** A file stored alongside a queued offline mail. */
data class OutboxAttachment(val name: String, val type: String, val size: Int, val file: String)

/**
 * A mail waiting in the local offline outbox (T14, T24): kept on the phone until the network returns and [OutboxWorker] sends it.
 * If the server refuses it permanently, [stuck] is true and it stays here for the user to retry, edit or delete.
 */
data class OutboxItem(
    val id: String,
    val account: String,
    val to: List<String>,
    val cc: List<String>,
    val bcc: List<String>,
    val subject: String,
    val text: String,
    val inReplyTo: String?,
    val references: List<String>,
    val expect: Boolean,
    val finish: MailRef?,
    val ends: List<MailRef>,
    val draft: MailRef?,
    val attachments: List<OutboxAttachment>,
    val at: Long,
    val error: String? = null,
    val stuck: Boolean = false,
)

/** Emits whenever the local offline outbox changes so the UI refreshes immediately. */
object OutboxEvents {
    val changed = MutableStateFlow(0)
    fun notifyChanged() { changed.value++ }
}

/** True when [e] is a network/connectivity problem rather than a permanent refusal by the server. */
fun isNetworkError(e: Throwable): Boolean {
    var t: Throwable? = e
    var depth = 0
    while (t != null && depth++ < 8) {
        when (t) {
            is UnknownHostException, is ConnectException, is NoRouteToHostException,
            is SocketException, is SocketTimeoutException -> return true
        }
        t = t.cause?.takeIf { it !== t }
    }
    return false
}

/** Persistent local outbox under `filesDir/outbox/`. Never stores account passwords. */
class OutboxStore(context: Context) {
    private val dir = File(context.filesDir, "outbox")

    private fun safeId(id: String) = id.replace(Regex("[^A-Za-z0-9-]"), "_")
    private fun jsonFile(id: String) = File(dir, "${safeId(id)}.json")
    private fun attDir(id: String) = File(dir, safeId(id))

    private fun writeMeta(item: OutboxItem) {
        dir.mkdirs()
        fun ref(r: MailRef) = JSONObject().put("folder", r.folder).put("uid", r.uid).put("validity", r.validity ?: JSONObject.NULL)
        val atts = JSONArray(item.attachments.map { a ->
            JSONObject().put("name", a.name).put("type", a.type).put("size", a.size).put("file", a.file)
        })
        val json = JSONObject()
            .put("id", item.id).put("account", item.account)
            .put("to", JSONArray(item.to)).put("cc", JSONArray(item.cc)).put("bcc", JSONArray(item.bcc))
            .put("subject", item.subject).put("text", item.text)
            .put("inReplyTo", item.inReplyTo ?: JSONObject.NULL).put("references", JSONArray(item.references))
            .put("expect", item.expect)
            .put("finish", item.finish?.let(::ref) ?: JSONObject.NULL)
            .put("ends", JSONArray(item.ends.map(::ref)))
            .put("draft", item.draft?.let(::ref) ?: JSONObject.NULL)
            .put("attachments", atts)
            .put("at", item.at)
            .put("error", item.error ?: JSONObject.NULL)
            .put("stuck", item.stuck)
        val target = jsonFile(item.id)
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(json.toString())
        check(tmp.renameTo(target)) { "the outbox mail could not be written" }
    }

    fun enqueue(
        id: String, accountId: String, out: Outgoing, expect: Boolean,
        finish: MailRef?, ends: List<MailRef>, draft: MailRef?,
    ): OutboxItem = synchronized(lock) {
        dir.mkdirs()
        val stored = mutableListOf<OutboxAttachment>()
        if (out.attachments.isNotEmpty()) {
            val ad = attDir(id)
            ad.mkdirs()
            out.attachments.forEachIndexed { i, enc ->
                val fname = "att-$i"
                File(ad, fname).writeBytes(enc.data)
                stored += OutboxAttachment(enc.name, enc.type, enc.size, fname)
            }
        }
        val item = OutboxItem(
            id = id, account = accountId, to = out.to, cc = out.cc, bcc = out.bcc,
            subject = out.subject, text = out.text, inReplyTo = out.inReplyTo, references = out.references,
            expect = expect, finish = finish, ends = ends, draft = draft,
            attachments = stored, at = System.currentTimeMillis(),
        )
        writeMeta(item)
        OutboxEvents.notifyChanged()
        item
    }

    fun all(): List<OutboxItem> = synchronized(lock) {
        dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull(::read).sortedBy { it.at }
    }

    fun get(id: String): OutboxItem? = synchronized(lock) { read(jsonFile(id)) }

    private fun read(f: File): OutboxItem? = if (!f.exists()) null else runCatching {
        val o = JSONObject(f.readText())
        fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        fun ref(r: JSONObject) = MailRef(r.getString("folder"), r.getLong("uid"), if (r.isNull("validity")) null else r.getLong("validity"))
        val endsArr = o.optJSONArray("ends")
        val ends = if (endsArr == null) emptyList() else (0 until endsArr.length()).map { ref(endsArr.getJSONObject(it)) }
        val attsArr = o.optJSONArray("attachments")
        val atts = if (attsArr == null) emptyList() else (0 until attsArr.length()).map {
            val a = attsArr.getJSONObject(it)
            OutboxAttachment(a.getString("name"), a.getString("type"), a.getInt("size"), a.getString("file"))
        }
        OutboxItem(
            id = o.getString("id"), account = o.getString("account"),
            to = list("to"), cc = list("cc"), bcc = list("bcc"),
            subject = o.optString("subject"), text = o.optString("text"),
            inReplyTo = if (o.isNull("inReplyTo")) null else o.optString("inReplyTo"),
            references = list("references"), expect = o.optBoolean("expect"),
            finish = o.optJSONObject("finish")?.let(::ref), ends = ends,
            draft = o.optJSONObject("draft")?.let(::ref), attachments = atts,
            at = o.optLong("at"), error = if (o.isNull("error")) null else o.optString("error"),
            stuck = o.optBoolean("stuck"),
        )
    }.getOrNull()

    fun loadEnclosures(item: OutboxItem): List<Enclosure> = synchronized(lock) {
        val ad = attDir(item.id)
        item.attachments.map { a -> Enclosure(a.name, a.type, File(ad, a.file).readBytes()) }
    }

    fun markError(id: String, error: String, stuck: Boolean) = synchronized(lock) {
        val item = get(id) ?: return@synchronized
        writeMeta(item.copy(error = error, stuck = stuck))
        OutboxEvents.notifyChanged()
    }

    fun resetStuck(id: String? = null) = synchronized(lock) {
        all().filter { id == null || it.id == id }.forEach {
            writeMeta(it.copy(error = null, stuck = false))
        }
        OutboxEvents.notifyChanged()
    }

    fun remove(id: String) = synchronized(lock) {
        jsonFile(id).delete()
        attDir(id).deleteRecursively()
        OutboxEvents.notifyChanged()
    }

    companion object {
        private val lock = Any()
        private const val WORK = "outbox-flush"

        /** Schedules [OutboxWorker] to flush waiting mails as soon as network is available. */
        fun schedule(c: Context) {
            val req = OneTimeWorkRequestBuilder<OutboxWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(c).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req)
        }
    }
}

/** Sends mails waiting in the local offline outbox once network returns. */
class OutboxWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        val store = OutboxStore(app)
        val items = store.all().filter { !it.stuck }
        if (items.isEmpty()) return@withContext Result.success()
        val accounts = AccountStore(app).load()
        var retry = false
        var sentAny = false
        for (item in items) {
            val account = accounts.firstOrNull { it.id == item.account && !it.disabled }
            if (account == null) {
                val msg = app.getString(R.string.send_no_account)
                store.markError(item.id, msg, stuck = true)
                Problems.tell(app, item.subject, app.getString(R.string.send_failed, msg))
                continue
            }
            val files = runCatching { store.loadEnclosures(item) }.getOrElse { e ->
                val msg = Errors.text(app, e, account.settings.imap.host)
                store.markError(item.id, msg, stuck = true)
                Problems.tell(app, item.subject, app.getString(R.string.send_failed, msg))
                continue
            }
            val out = Outgoing(
                to = item.to, cc = item.cc, bcc = item.bcc, subject = item.subject, text = item.text,
                inReplyTo = item.inReplyTo, references = item.references, attachments = files,
            )
            MailClient(account.settings).use { c ->
                val failure = runCatching { c.send(out, flagCopy = item.expect) }.exceptionOrNull()
                if (failure != null && failure !is MailClient.CopyFailed) {
                    val msg = Errors.text(app, failure, account.settings.imap.host)
                    if (isNetworkError(failure)) {
                        store.markError(item.id, msg, stuck = false)
                        retry = true
                    } else {
                        store.markError(item.id, msg, stuck = true)
                        Problems.tell(app, item.subject, app.getString(R.string.send_failed, msg))
                    }
                    return@use
                }
                // Sent: tidy draft, waiting stars, and answered mail.
                fun log(e: Throwable) { android.util.Log.w("Maillet", "after outbox send: ${e.javaClass.simpleName}") }
                item.draft?.let { r -> runCatching { c.delete(r.folder, r.uid, r.validity) }.onFailure(::log) }
                item.ends.forEach { r -> runCatching { c.setFlagged(r.folder, r.uid, false, r.validity) }.onFailure(::log) }
                item.finish?.let { r ->
                    runCatching {
                        c.move(r.folder, r.uid, c.archiveFolder(account.archiveFolder), flagged = false, validity = r.validity)
                        Notifier.cancel(app, account.id, r.folder, r.uid)
                    }.onFailure(::log)
                }
                store.remove(item.id)
                sentAny = true
            }
        }
        if (sentAny) MailEvents.arrived.tryEmit(Unit)
        if (retry) Result.retry() else Result.success()
    }
}
