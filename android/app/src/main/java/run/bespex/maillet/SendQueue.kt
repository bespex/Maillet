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
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.MailSummary
import java.io.File
import java.util.concurrent.TimeUnit

/** A mail by its place on the server. */
data class MailRef(val folder: String, val uid: Long, val validity: Long?) {
    companion object {
        fun of(m: MailSummary) = MailRef(m.folder, m.uid, m.validity)
    }
}

/**
 * A mail that lies on the server as a draft ([draft]) and leaves once the time to undo is over. [expect]: its copy gets the star;
 * [finish] is the mail that is done then, [ends] are waiting mails that lose their star. [claimed]: someone began to send it.
 */
data class Queued(
    val id: String, val account: String, val draft: MailRef, val subject: String, val expect: Boolean = false,
    val finish: MailRef? = null, val ends: List<MailRef> = emptyList(), val at: Long = System.currentTimeMillis(), val claimed: Boolean = false,
)

/**
 * The mails waiting to leave, one small JSON file each, so that they leave even if the app is closed meanwhile: the open app sends
 * them itself, else [SendWorker] does a little later. Whoever wants to send must [claim] the mail first, so it leaves only once.
 */
class SendQueue(context: Context) {
    private val dir = File(context.filesDir, "sending")

    enum class Claim {
        /** The caller sends it. */
        MINE,
        /** Someone in this run of the app is sending it. */
        BUSY,
        /** An earlier run of the app ended while sending it: it may have left. */
        LOST,
        /** Sent, taken back or thrown away. */
        GONE,
    }

    private fun file(id: String) = File(dir, id.replace(Regex("[^A-Za-z0-9-]"), "_") + ".json")

    fun put(q: Queued) = synchronized(lock) {
        dir.mkdirs()
        fun ref(r: MailRef) = JSONObject().put("folder", r.folder).put("uid", r.uid).put("validity", r.validity ?: JSONObject.NULL)
        val json = JSONObject().put("id", q.id).put("account", q.account).put("draft", ref(q.draft)).put("subject", q.subject).put("expect", q.expect)
            .put("finish", q.finish?.let(::ref) ?: JSONObject.NULL).put("ends", org.json.JSONArray(q.ends.map(::ref))).put("at", q.at).put("claimed", q.claimed)
        val tmp = File(dir, file(q.id).name + ".tmp")
        tmp.writeText(json.toString())
        check(tmp.renameTo(file(q.id))) { "the waiting mail could not be written down" }
    }

    fun get(id: String): Queued? = synchronized(lock) { read(file(id)) }

    fun all(): List<Queued> = synchronized(lock) { dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull(::read) }

    private fun read(f: File): Queued? = if (!f.exists()) null else runCatching {
        val o = JSONObject(f.readText())
        fun ref(r: JSONObject) = MailRef(r.getString("folder"), r.getLong("uid"), if (r.isNull("validity")) null else r.getLong("validity"))
        val ends = o.getJSONArray("ends")
        Queued(
            o.getString("id"), o.getString("account"), ref(o.getJSONObject("draft")), o.getString("subject"), o.getBoolean("expect"),
            o.optJSONObject("finish")?.let(::ref), (0 until ends.length()).map { ref(ends.getJSONObject(it)) }, o.getLong("at"), o.getBoolean("claimed"),
        )
    }.getOrNull()

    fun claim(id: String): Claim = synchronized(lock) {
        val q = get(id) ?: return Claim.GONE
        if (q.claimed) return if (id in mine) Claim.BUSY else Claim.LOST
        // Written down first: if the app ends from here on, nobody sends it a second time.
        put(q.copy(claimed = true))
        mine += id
        Claim.MINE
    }

    fun drop(id: String) = synchronized(lock) { file(id).delete(); mine -= id; Unit }

    /** The draft is being written on or thrown away: it no longer leaves by itself. */
    fun hold(account: String, folder: String, uid: Long) = synchronized(lock) {
        all().filter { !it.claimed && it.account == account && it.draft.folder == folder && it.draft.uid == uid }.forEach { drop(it.id) }
    }

    companion object {
        /** The open app and the worker have a queue of their own each, on the same files. */
        private val lock = Any()
        /** What this run of the app has claimed. */
        private val mine = HashSet<String>()
        /** How long after the time to undo the worker looks: the open app goes first. */
        private const val GRACE = 20L

        private fun work(id: String) = "send-$id"

        /** The way out for the case that the app does not live until then. */
        fun schedule(c: Context, id: String, seconds: Long, grace: Long = GRACE) {
            val req = OneTimeWorkRequestBuilder<SendWorker>().setInputData(workDataOf("id" to id)).setInitialDelay(seconds + grace, TimeUnit.SECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS).build()
            WorkManager.getInstance(c).enqueueUniqueWork(work(id), ExistingWorkPolicy.REPLACE, req)
        }

        fun unschedule(c: Context, id: String) { WorkManager.getInstance(c).cancelUniqueWork(work(id)) }
    }
}

/** Sends a waiting mail when the app was closed before its time was over. */
class SendWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        val queue = SendQueue(app)
        val q = inputData.getString("id")?.let(queue::get) ?: return@withContext Result.success()
        fun giveUp(text: String): Result { queue.drop(q.id); Problems.tell(app, q.subject, text); return Result.success() }
        if (q.claimed) return@withContext when (queue.claim(q.id)) {
            SendQueue.Claim.LOST -> giveUp(app.getString(R.string.send_maybe))
            // Still being sent: look again later, in case that ends without a word.
            SendQueue.Claim.BUSY -> Result.retry()
            else -> Result.success()
        }
        val account = AccountStore(app).load().firstOrNull { it.id == q.account && !it.disabled }
            ?: return@withContext giveUp(app.getString(R.string.send_failed, app.getString(R.string.send_no_account)))
        // Out of the blue, days later, a mail is no longer what was meant.
        if (System.currentTimeMillis() - q.at > TimeUnit.HOURS.toMillis(24)) return@withContext giveUp(app.getString(R.string.send_too_late))
        MailClient(account.settings).use { c ->
            val out = try {
                c.readDraft(q.draft.folder, q.draft.uid, q.draft.validity)
            } catch (e: Exception) {
                // Changed, sent or thrown away on another device: that was the later decision.
                if (e is MailClient.MailGone) { queue.drop(q.id); return@withContext Result.success() }
                if (e is MailClient.Renumbered || generateSequence<Throwable>(e) { it.cause }.take(8).any { it is jakarta.mail.AuthenticationFailedException })
                    return@withContext giveUp(app.getString(R.string.send_failed, Errors.text(app, e, account.settings.imap.host)))
                return@withContext Result.retry()
            }
            if (queue.claim(q.id) != SendQueue.Claim.MINE) return@withContext Result.success()
            val failure = runCatching { c.send(out, flagCopy = q.expect) }.exceptionOrNull()
            if (failure != null && failure !is MailClient.CopyFailed) return@withContext giveUp(app.getString(R.string.send_failed, Errors.text(app, failure, account.settings.imap.host)))
            // It is out: the copy, the draft and the rest can fail without that being a failed send.
            tidyUp(app, c, account, q)
            queue.drop(q.id)
            MailEvents.arrived.tryEmit(Unit)
            Result.success()
        }
    }

    companion object {
        /** What follows a sent mail: its draft goes, the answered mail is done, what was waited for ends. */
        fun tidyUp(app: Context, c: MailClient, account: Account, q: Queued) {
            fun log(e: Throwable) { android.util.Log.w("Maillet", "after sending: ${e.javaClass.simpleName}") }
            runCatching { c.delete(q.draft.folder, q.draft.uid, q.draft.validity) }.onFailure(::log)
            q.ends.forEach { r -> runCatching { c.setFlagged(r.folder, r.uid, false, r.validity) }.onFailure(::log) }
            q.finish?.let { r ->
                runCatching {
                    c.move(r.folder, r.uid, c.archiveFolder(account.archiveFolder), flagged = false, validity = r.validity)
                    Notifier.cancel(app, account.id, r.folder, r.uid)
                }.onFailure(::log)
            }
        }
    }
}

/**
 * What went wrong while nobody was looking: as a notification, or, where those are not allowed, said by the app as soon as it is
 * on screen.
 */
object Problems {
    private fun prefs(c: Context) = c.getSharedPreferences("problems", Context.MODE_PRIVATE)
    /** Goes up with every problem the app has to say itself. */
    val told = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun tell(c: Context, subject: String, text: String) {
        val title = subject.ifBlank { c.getString(R.string.no_subject) }
        if (Notifier.problem(c, title, text)) return
        synchronized(this) {
            val all = prefs(c).getStringSet("texts", emptySet()).orEmpty()
            prefs(c).edit().putStringSet("texts", all + "„$title“: $text").commit()
        }
        told.value++
    }

    /** What is still to be said, once. */
    fun take(c: Context): String? = synchronized(this) {
        val all = prefs(c).getStringSet("texts", emptySet()).orEmpty()
        if (all.isEmpty()) return null
        prefs(c).edit().remove("texts").commit()
        all.joinToString("\n")
    }
}
