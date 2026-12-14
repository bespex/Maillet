package run.bespex.maillet

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import run.bespex.maillet.core.FolderInfo
import run.bespex.maillet.core.FolderRole
import run.bespex.maillet.core.MailBody
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.MailSummary
import run.bespex.maillet.core.Outgoing
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/**
 * Where a mail shows up: in the inbox without a decision ([NEW], or [NOISE] when it looks like bulk mail, shown as "Nebenbei"),
 * in the inbox but older than the cutoff chosen for the old inbox ([OLD], "Altbestand"), starred ([KEPT], "Gemerkt"),
 * in the old folder `Tasks` ([TASK], shown under "Gemerkt" until done), sent and waiting for an answer ([WAIT]: a starred
 * mail in "Gesendet", or one in the old folder `Wartet`), or only found by a folder view or search ([REST]).
 */
enum class Kind { NEW, NOISE, OLD, KEPT, TASK, WAIT, REST }

/** A mail with the account it belongs to and where it was found. [followed]: a waiting mail that is itself a nudge. */
data class Item(
    val account: Account, val mail: MailSummary, val kind: Kind, val answerTo: MailSummary? = null, val draft: Boolean = false,
    val followed: Boolean = false,
) {
    val key: String get() = "${account.id}/${mail.folder}/${mail.uid}"
}

data class FocusState(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val items: List<Item> = emptyList(),
    /** Per account id: what went wrong when reading it. */
    val errors: Map<String, String> = emptyMap(),
    /** Mails of the old inbox that are left lying and hidden (A32), and older ones of the inbox that are not loaded. */
    val old: Int = 0,
    val more: Int = 0,
)

/** The question about an old inbox (A32): [old] of [total] mails came before the day [cutoff] (days since 1970) and carry no star. */
data class Tidy(val account: Account, val total: Int, val old: Int, val days: Int, val cutoff: Long, val busy: Boolean = false, val moved: Int = 0)

/** The first day of the day number [day] (days since 1970) in the local time zone: what "before" means for the old inbox. */
fun dayStart(day: Long): java.util.Date =
    java.util.Date.from(java.time.LocalDate.ofEpochDay(day).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant())

/** The old task folder and the old folder of mails that wait for an answer: still read, no longer written (A30). */
const val TASK_FOLDER = "Tasks"
const val WAIT_FOLDER = "Wartet"

/** What can be decided about a mail. */
enum class Act { DONE, KEEP, FILE, TRASH, SEND }

/** The last decision, which can be taken back for a few seconds. */
data class Undo(val act: Act, val seconds: Int = 6, val text: String? = null, val run: () -> Unit)

class MailModel(app: Application) : AndroidViewModel(app) {
    val store = AccountStore(app)
    val prefs = Prefs(app)
    val accounts = MutableStateFlow(store.load())
    val focus = MutableStateFlow(FocusState())
    val undo = MutableStateFlow<Undo?>(null)
    val problem = MutableStateFlow<String?>(null)
    /** How many mails were decided today (A33); only on this phone. */
    val decided = MutableStateFlow(prefs.decidedToday())
    /** The question about the old inbox of an account, while it is asked. */
    val tidy = MutableStateFlow<Tidy?>(null)
    /** The old inbox at the foot of "Im Blick" is unfolded: its mails are loaded then. */
    val oldOpen = MutableStateFlow(false)
    @Volatile private var tidyStop = false
    private val tidyChecked = HashSet<String>()
    /** The mail the user took into focus (`Item.key`): the only thing that lives on the phone alone, and no loss if it is gone. */
    val focusKey = MutableStateFlow(prefs.focusKey)
    private val clients = HashMap<String, MailClient>()

    @Synchronized
    fun client(a: Account): MailClient = clients.getOrPut(a.id) { MailClient(a.settings) }

    private fun active() = accounts.value.filter { !it.disabled && it.settings.password.isNotEmpty() }

    fun saveAccount(a: Account) {
        store.upsert(a)
        synchronized(this) { clients.remove(a.id)?.close() }
        accounts.value = store.load()
        Background.apply(getApplication(), prefs, reload = true)
        refresh()
    }

    fun removeAccount(id: String) {
        store.remove(id)
        synchronized(this) { clients.remove(id)?.close() }
        accounts.value = store.load()
        Background.apply(getApplication(), prefs, reload = true)
        refresh()
    }

    /**
     * Reads the inbox (the newest mails, or, with an old inbox left lying, the ones since its cutoff), the starred mails (inbox and
     * sent) and the old task and wait folders of every account. "Im Blick" shows every undecided mail (A32): no days that count.
     */
    fun refresh() {
        if (focus.value.loading) return
        focus.update { it.copy(loading = true) }
        decided.value = prefs.decidedToday()
        viewModelScope.launch(Dispatchers.IO) {
            val showOld = oldOpen.value
            val results = active().map { a ->
                async {
                    runCatching {
                        val c = client(a)
                        val cut = prefs.oldBefore(a.id)
                        val inbox = if (cut != null) c.listFrom("INBOX", dayStart(cut), 200) else c.list("INBOX", 200)
                        val hidden = if (cut != null) c.countOld("INBOX", dayStart(cut)) else 0
                        val unloaded = if (cut == null) (c.count("INBOX") - inbox.size).coerceAtLeast(0) else 0
                        val older = if (cut != null && showOld) c.listBefore("INBOX", dayStart(cut), 100) else emptyList()
                        val kept = c.listFlagged("INBOX", 100)
                        val sent = c.folderFor(FolderRole.SENT)
                        val waiting = (sent?.let { c.listFlagged(it, 50) } ?: emptyList()) +
                            (c.resolveFolder(WAIT_FOLDER, false)?.let { c.list(it, 50) } ?: emptyList())
                        val tasks = c.resolveFolder(TASK_FOLDER, false)?.let { c.list(it, 100) } ?: emptyList()
                        val byId = waiting.mapNotNull { m -> m.messageId?.let { it.trim('<', '>') to m } }.toMap()
                        // A waiting mail that answers a mail of one's own in "Gesendet" is a nudge.
                        val nudges = waiting.filter { w -> w.folder == sent && w.inReplyTo != null && runCatching { c.findByMessageId(sent!!, w.inReplyTo!!) }.getOrNull() != null }.map { it.uid }.toSet()
                        val items = buildList {
                            inbox.filter { !it.flagged }.forEach { m ->
                                add(Item(a, m, if (m.bulk) Kind.NOISE else Kind.NEW, m.inReplyTo?.trim('<', '>')?.let(byId::get)))
                            }
                            kept.forEach { add(Item(a, it, Kind.KEPT)) }
                            tasks.forEach { add(Item(a, it, Kind.TASK)) }
                            waiting.forEach { add(Item(a, it, Kind.WAIT, followed = it.uid in nudges && it.folder == sent)) }
                            older.forEach { add(Item(a, it, Kind.OLD)) }
                        }
                        Triple(items, hidden, unloaded)
                    }.let { a.id to it }
                }
            }.awaitAll()
            val ok = results.mapNotNull { (_, r) -> r.getOrNull() }
            val errors = results.mapNotNull { (id, r) -> r.exceptionOrNull()?.let { id to (it.message ?: it.javaClass.simpleName) } }.toMap()
            focus.value = FocusState(loading = false, loaded = true, items = ok.flatMap { it.first }, errors = errors, old = ok.sumOf { it.second }, more = ok.sumOf { it.third })
            if (errors.isEmpty()) Notifier.sync(getApplication(), ok.flatMap { it.first })
            maybeTidy()
        }
    }

    /** What the user wrote down for a decision: the thing, not the place (M8); the subject is cut at about 40 characters. */
    private fun said(act: Act, m: MailSummary, id: Int, plain: Int): String {
        val app = getApplication<Application>()
        val subject = m.subject.trim().let { if (it.length > 40) it.take(40).trimEnd() + "…" else it }
        return if (subject.isBlank()) app.getString(plain) else app.getString(id, subject)
    }

    private fun counted(item: Item) = item.kind == Kind.NEW || item.kind == Kind.NOISE || item.kind == Kind.OLD

    /** A decision leaves "Im Blick" for good: today's number goes up, or down again with the undo (A33). */
    private fun countDecided(item: Item, delta: Int) {
        if (!counted(item)) return
        prefs.bumpDecided(delta)
        decided.value = prefs.decidedToday()
    }

    private fun setKind(item: Item, kind: Kind, flagged: Boolean) =
        focus.update { st -> st.copy(items = st.items.map { if (it.key == item.key) it.copy(kind = kind, mail = it.mail.copy(flagged = flagged)) else it }) }

    /**
     * Decides about a mail. Done = archive folder, file = a folder of choice, trash = the trash folder: the mail leaves the list at
     * once, loses its star and the server follows. Keep = the star (`\\Flagged`): the mail stays where it is and shows under "Gemerkt".
     * A mail with a `Message-ID` can be brought back.
     */
    fun decide(item: Item, act: Act, target: String? = null) {
        if (act == Act.KEEP) { keep(item, true); return }
        if (item.kind == Kind.WAIT && act == Act.DONE) { endWaiting(item); return }
        focus.update { st -> st.copy(items = st.items.filter { it.key != item.key }, old = if (item.kind == Kind.OLD) st.old - 1 else st.old) }
        if (act != Act.SEND) countDecided(item, 1)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val c = client(item.account)
                val dest = when (act) {
                    Act.DONE -> c.archiveFolder(item.account.archiveFolder)
                    Act.FILE -> requireNotNull(target)
                    Act.TRASH -> c.folderFor(FolderRole.TRASH) ?: error("No trash folder on the server")
                    else -> error("not a move")
                }
                val origin = item.mail.folder
                c.move(origin, item.mail.uid, dest, flagged = false)
                Notifier.cancel(getApplication(), item.account.id, item.mail.uid)
                // The answer to a mail that was waited for has been dealt with: the star on the sent mail ends.
                item.answerTo?.let { w -> runCatching { c.setFlagged(w.folder, w.uid, false) } }
                if (focusKey.value == item.key) setFocus(null)
                item.mail.messageId?.let { id ->
                    val text = when (act) {
                        Act.DONE -> said(act, item.mail, R.string.msg_done_x, R.string.msg_done)
                        Act.TRASH -> said(act, item.mail, R.string.msg_deleted_x, R.string.msg_deleted)
                        else -> null
                    }
                    undo.value = Undo(act, 6, text) {
                        countDecided(item, -1)
                        viewModelScope.launch(Dispatchers.IO) {
                            runCatching {
                                c.findByMessageId(dest, id)?.let { uid -> c.move(dest, uid, origin, markSeen = false, flagged = item.mail.flagged) }
                            }.onFailure { problem.value = it.message }
                            refresh()
                        }
                    }
                }
            }.onFailure { problem.value = it.message ?: it.javaClass.simpleName; refresh() }
        }
    }

    /** "Merken" sets the star, "Merken aufheben" takes it away; the mail stays in its folder. */
    fun keep(item: Item, on: Boolean) {
        if (item.kind == Kind.TASK || item.kind == Kind.WAIT) return
        setKind(item, if (on) Kind.KEPT else if (item.mail.bulk) Kind.NOISE else Kind.NEW, on)
        if (on && focusKey.value == item.key) setFocus(null)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { client(item.account).setFlagged(item.mail.folder, item.mail.uid, on) }.onFailure { problem.value = it.message; refresh() }
        }
        if (on) undo.value = Undo(Act.KEEP, 6, said(Act.KEEP, item.mail, R.string.msg_kept_x, R.string.msg_kept)) { keep(item.copy(kind = Kind.KEPT, mail = item.mail.copy(flagged = true)), false) }
    }

    /** "Nicht mehr erwarten": the star of a mail that waits for an answer ends; a mail of the old wait folder is done (A8). */
    fun endWaiting(item: Item) {
        if (item.kind != Kind.WAIT) return
        if (!item.mail.flagged) { focus.update { st -> st.copy(items = st.items.filter { it.key != item.key }) }; decideLegacyWait(item); return }
        focus.update { st -> st.copy(items = st.items.filter { it.key != item.key }) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { client(item.account).setFlagged(item.mail.folder, item.mail.uid, false) }.onFailure { problem.value = it.message; refresh() }
        }
        val who = item.mail.to.firstOrNull()?.display ?: ""
        undo.value = Undo(Act.DONE, 6, getApplication<Application>().getString(R.string.msg_not_expected, who)) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { client(item.account).setFlagged(item.mail.folder, item.mail.uid, true) }.onFailure { problem.value = it.message }
                refresh()
            }
        }
    }

    /** A mail of the old wait folder has no star to take away: it goes to the archive like any mail that is done. */
    private fun decideLegacyWait(item: Item) = decide(item.copy(kind = Kind.REST), Act.DONE)

    private fun setFocus(key: String?) {
        focusKey.value = key
        prefs.focusKey = key
    }

    /**
     * "In den Fokus nehmen": the mail becomes the top card. The phone only remembers which one; a starred mail loses its star on
     * the way, a mail of the old task folder goes back to the inbox.
     */
    fun takeIntoFocus(item: Item) {
        if (item.kind == Kind.WAIT) return
        setFocus(item.key)
        when (item.kind) {
            Kind.KEPT -> {
                setKind(item, Kind.NEW, false)
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching { client(item.account).setFlagged(item.mail.folder, item.mail.uid, false) }.onFailure { problem.value = it.message; refresh() }
                }
            }
            Kind.TASK -> viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    val c = client(item.account)
                    c.move(item.mail.folder, item.mail.uid, "INBOX", markSeen = false, flagged = false)
                    val uid = item.mail.messageId?.let { c.findByMessageId("INBOX", it) }
                    if (uid != null) setFocus("${item.account.id}/INBOX/$uid")
                }.onFailure { problem.value = it.message ?: it.javaClass.simpleName }
                refresh()
            }
            else -> {}
        }
    }

    // ---------------------------------------------------------------- the old inbox (A32)

    /**
     * Once per account, when more than 50 unstarred mails of the inbox are older than the cutoff (14 days, or what the user had
     * set before): asks what to do with them. A "later" or a closed dialog asks again at the next start; nothing is saved then.
     */
    private fun maybeTidy() {
        if (tidy.value != null) return
        viewModelScope.launch(Dispatchers.IO) {
            for (a in active()) {
                if (prefs.oldAsked(a.id) || !tidyChecked.add(a.id)) continue
                val days = prefs.legacyDays ?: 14
                val cutoff = java.time.LocalDate.now().minusDays(days.toLong()).toEpochDay()
                val found = runCatching { val c = client(a); c.count("INBOX") to c.countOld("INBOX", dayStart(cutoff)) }.getOrNull() ?: continue
                if (found.second > 50) { tidy.value = Tidy(a, found.first, found.second, days, cutoff); return@launch }
            }
        }
    }

    /** "Liegen lassen" and "Alles zeigen": nothing moves; the fixed cutoff is kept for the first, none for the second. */
    fun tidyChoose(hide: Boolean) {
        val t = tidy.value ?: return
        prefs.setOldChoice(t.account.id, if (hide) t.cutoff else null)
        tidy.value = null
        refresh()
    }

    /** "Später": the question comes again at the next start. */
    fun tidyLater() { tidy.value = null }

    /** Stops the move after the chunk in hand; what is moved stays moved, and the account counts as answered. */
    fun tidyStop() { tidyStop = true }

    /**
     * "Ins Archiv": every mail without a star that is older than the cutoff goes to the archive, in chunks of 100, read state untouched.
     * The cutoff is fixed when the question was asked. If the app is closed halfway the account stays unanswered: the next start asks again.
     */
    fun tidyArchive() {
        val t = tidy.value ?: return
        if (t.busy) return
        tidyStop = false
        tidy.value = t.copy(busy = true)
        viewModelScope.launch(Dispatchers.IO) {
            val moved = ArrayList<String>()
            var n = 0
            var failed: Throwable? = null
            val c = client(t.account)
            try {
                val dest = c.archiveFolder(t.account.archiveFolder)
                val uids = c.oldUids("INBOX", dayStart(t.cutoff))
                tidy.update { it?.copy(old = uids.size) }
                for (chunk in uids.chunked(100)) {
                    if (tidyStop) break
                    moved += c.moveMany("INBOX", chunk, dest)
                    n += chunk.size
                    tidy.update { it?.copy(moved = n) }
                }
                prefs.setOldChoice(t.account.id, null)
                if (moved.isNotEmpty()) {
                    val app = getApplication<Application>()
                    undo.value = Undo(Act.DONE, 120, app.getString(R.string.msg_tidied, n)) {
                        viewModelScope.launch(Dispatchers.IO) {
                            problem.value = app.getString(R.string.msg_tidy_back)
                            runCatching { c.moveBack(dest, "INBOX", moved) }.onSuccess { problem.value = null }.onFailure { problem.value = it.message }
                            refresh()
                        }
                    }
                }
            } catch (e: Exception) {
                failed = e
            }
            tidy.value = null
            failed?.let { problem.value = it.message ?: it.javaClass.simpleName }
            refresh()
        }
    }

    /** Unfolds or folds the old inbox at the foot of "Im Blick". */
    fun setOldOpen(open: Boolean) {
        oldOpen.value = open
        if (!open) focus.update { st -> st.copy(items = st.items.filter { it.kind != Kind.OLD }) } else refresh()
    }

    /**
     * "Alles erledigen" under "Nebenbei": every mail of it goes to the archive in one go. It is not counted as decided (A33) and can be taken back.
     */
    fun clearAside() {
        val aside = focus.value.items.filter { it.kind == Kind.NOISE }
        if (aside.isEmpty()) return
        focus.update { st -> st.copy(items = st.items.filter { it.kind != Kind.NOISE }) }
        viewModelScope.launch(Dispatchers.IO) {
            val moved = ArrayList<Pair<Account, List<String>>>()
            var failed: Throwable? = null
            for ((a, mails) in aside.groupBy { it.account }) {
                runCatching {
                    val c = client(a)
                    val dest = c.archiveFolder(a.archiveFolder)
                    val ids = mails.map { it.mail.uid }.chunked(100).flatMap { c.moveMany("INBOX", it, dest) }
                    moved += a to ids
                    mails.forEach { Notifier.cancel(getApplication(), a.id, it.mail.uid) }
                }.onFailure { failed = it }
            }
            failed?.let { problem.value = it.message ?: it.javaClass.simpleName }
            val app = getApplication<Application>()
            if (moved.isNotEmpty()) undo.value = Undo(Act.DONE, 6, app.getString(R.string.msg_aside_done, aside.size)) {
                viewModelScope.launch(Dispatchers.IO) {
                    moved.forEach { (a, ids) -> runCatching { val c = client(a); c.moveBack(c.archiveFolder(a.archiveFolder), "INBOX", ids) }.onFailure { problem.value = it.message } }
                    refresh()
                }
            }
            refresh()
        }
    }

    /** Mails whose subject or sender contains [text]: in one folder, or in the folders of every account (not spam, not trash). */
    suspend fun search(text: String, only: Pair<Account, String>?): List<Item> = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext emptyList()
        val targets = if (only != null) listOf(only.first to listOf(only.second)) else active().map { a ->
            a to runCatching {
                client(a).listFolders().filter { it.selectable && it.role != FolderRole.JUNK && it.role != FolderRole.TRASH }.take(25).map { it.name }
            }.getOrDefault(listOf("INBOX"))
        }
        targets.flatMap { (a, folders) ->
            folders.flatMap { f -> runCatching { client(a).search(f, text.trim(), 15) }.getOrDefault(emptyList()).map { Item(a, it, Kind.REST) } }
        }.sortedByDescending { it.mail.date }.take(60)
    }

    /**
     * Sends a mail. With a wait (settings) it is first kept as a draft on the server and goes out when the time is up,
     * unless "Undo" is tapped; so nothing is lost if the app is closed meanwhile. `finish` is the mail that is done once the answer has gone;
     * `chase` is the waiting mail that was nudged and loses its star once the nudge has gone.
     */
    fun send(account: Account, out: Outgoing, expectAnswer: Boolean, finish: Item?, draft: Pair<String, Long>?, chase: Item? = null) {
        val seconds = prefs.undoSendSeconds
        finish?.let { f -> focus.update { st -> st.copy(items = st.items.filter { it.key != f.key }) } }
        val job: Job = viewModelScope.launch(Dispatchers.IO) {
            val c = client(account)
            var kept = draft
            if (seconds > 0) {
                kept = runCatching { c.saveDraft(out) }.getOrNull()?.let { (f, u) -> if (u != null) f to u else null } ?: draft
                draft?.let { d -> if (kept != d) runCatching { c.delete(d.first, d.second) } }
                delay(seconds * 1000L)
            }
            runCatching {
                // "Antwort erwartet": the copy in "Gesendet" gets the star, and shows under "Gemerkt" as "Wartet auf Antwort".
                c.send(out, flagCopy = expectAnswer)
            }.onFailure {
                if (it is MailClient.CopyFailed) problem.value = it.message
                else { problem.value = it.message ?: it.javaClass.simpleName; refresh(); return@launch }
            }
            kept?.let { d -> runCatching { c.delete(d.first, d.second) } }
            // A nudge: the star moves from the old mail to the new one.
            chase?.let { w -> runCatching { c.setFlagged(w.mail.folder, w.mail.uid, false) } }
            finish?.let { decide(it, Act.DONE) }
            refresh()
        }
        if (seconds > 0) undo.value = Undo(Act.SEND, seconds) {
            job.cancel()
            problem.value = null
            refresh()
        }
    }

    /** Keeps an unfinished mail in the drafts folder (and replaces the draft it was started from). */
    fun saveDraft(account: Account, out: Outgoing, old: Pair<String, Long>?) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val c = client(account)
                c.saveDraft(out)
                old?.let { c.delete(it.first, it.second) }
            }.onFailure { android.util.Log.w("Maillet", "saving the draft failed", it); problem.value = it.message ?: it.javaClass.simpleName }
        }
    }

    fun discardDraft(account: Account, old: Pair<String, Long>) {
        viewModelScope.launch(Dispatchers.IO) { runCatching { client(account).delete(old.first, old.second) } }
    }

    suspend fun readDraft(item: Item): Outgoing = withContext(Dispatchers.IO) { client(item.account).readDraft(item.mail.folder, item.mail.uid) }

    suspend fun body(item: Item): MailBody = withContext(Dispatchers.IO) { client(item.account).read(item.mail.folder, item.mail.uid) }

    suspend fun attachment(item: Item, index: Int): ByteArray = withContext(Dispatchers.IO) {
        client(item.account).readAttachment(item.mail.folder, item.mail.uid, index)
    }

    /** Creates the folder [name] below [path] (the parts of the parent) among the folders [own] the user has; the server's prefix is kept. */
    suspend fun createFolder(a: Account, own: List<FolderInfo>, path: List<String>, name: String) = withContext(Dispatchers.IO) {
        val sample = own.firstOrNull()
        val sep = (sample?.separator ?: '/').toString()
        val prefixed = own.isNotEmpty() && own.count { it.name.startsWith("INBOX$sep", ignoreCase = true) } * 2 >= own.size
        val parent = (if (prefixed) listOf("INBOX") else emptyList()) + path
        client(a).ensureFolder((parent + name).joinToString(sep))
    }

    suspend fun folders(a: Account): List<FolderInfo> = withContext(Dispatchers.IO) { client(a).listFolders() }

    suspend fun mailsOf(a: Account, folder: String): List<MailSummary> = withContext(Dispatchers.IO) { client(a).list(folder, 100) }

    override fun onCleared() {
        synchronized(this) { clients.values.forEach { it.close() }; clients.clear() }
    }
}
