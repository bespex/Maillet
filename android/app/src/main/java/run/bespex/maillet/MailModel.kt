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
 * Where a mail shows up: new in the inbox ([NEW], or [NOISE] when it looks like bulk mail), starred ([KEPT], "Gemerkt"),
 * in the old folder `Tasks` ([TASK], shown under "Gemerkt" until done), sent and waiting for an answer ([WAIT]: a starred
 * mail in "Gesendet", or one in the old folder `Wartet`), or only found by a folder view or search ([REST]).
 */
enum class Kind { NEW, NOISE, KEPT, TASK, WAIT, REST }

/** A mail with the account it belongs to and where it was found. */
data class Item(val account: Account, val mail: MailSummary, val kind: Kind, val answerTo: MailSummary? = null, val draft: Boolean = false) {
    val key: String get() = "${account.id}/${mail.folder}/${mail.uid}"
}

data class FocusState(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val items: List<Item> = emptyList(),
    /** Per account id: what went wrong when reading it. */
    val errors: Map<String, String> = emptyMap(),
)

/** The old task folder and the old folder of mails that wait for an answer: still read, no longer written (A30). */
const val TASK_FOLDER = "Tasks"
const val WAIT_FOLDER = "Wartet"

/** What can be decided about a mail. */
enum class Act { DONE, KEEP, FILE, TRASH, SEND }

/** The last decision, which can be taken back for a few seconds. */
data class Undo(val act: Act, val seconds: Int = 6, val run: () -> Unit)

class MailModel(app: Application) : AndroidViewModel(app) {
    val store = AccountStore(app)
    val prefs = Prefs(app)
    val accounts = MutableStateFlow(store.load())
    val focus = MutableStateFlow(FocusState())
    val undo = MutableStateFlow<Undo?>(null)
    val problem = MutableStateFlow<String?>(null)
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

    /** Reads the inbox, the starred mails (inbox and sent) and the old task and wait folders of every account. */
    fun refresh() {
        if (focus.value.loading) return
        focus.update { it.copy(loading = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val days = prefs.inboxDays
            val rest = prefs.showRest
            val results = active().map { a ->
                async {
                    runCatching {
                        val c = client(a)
                        val inbox = c.listSince("INBOX", days)
                        val older = if (rest) c.list("INBOX", 100).filter { m -> inbox.none { it.uid == m.uid } } else emptyList()
                        val kept = c.listFlagged("INBOX", 100)
                        val sent = c.folderFor(FolderRole.SENT)
                        val waiting = (sent?.let { c.listFlagged(it, 50) } ?: emptyList()) +
                            (c.resolveFolder(WAIT_FOLDER, false)?.let { c.list(it, 50) } ?: emptyList())
                        val tasks = c.resolveFolder(TASK_FOLDER, false)?.let { c.list(it, 100) } ?: emptyList()
                        val byId = waiting.mapNotNull { m -> m.messageId?.let { it.trim('<', '>') to m } }.toMap()
                        buildList {
                            inbox.filter { !it.flagged }.forEach { m ->
                                add(Item(a, m, if (m.bulk) Kind.NOISE else Kind.NEW, m.inReplyTo?.trim('<', '>')?.let(byId::get)))
                            }
                            kept.forEach { add(Item(a, it, Kind.KEPT)) }
                            tasks.forEach { add(Item(a, it, Kind.TASK)) }
                            waiting.forEach { add(Item(a, it, Kind.WAIT)) }
                            older.filter { !it.flagged }.forEach { add(Item(a, it, Kind.REST)) }
                        }
                    }.let { a.id to it }
                }
            }.awaitAll()
            val items = results.flatMap { (_, r) -> r.getOrDefault(emptyList()) }
            val errors = results.mapNotNull { (id, r) -> r.exceptionOrNull()?.let { id to (it.message ?: it.javaClass.simpleName) } }.toMap()
            focus.value = FocusState(loading = false, loaded = true, items = items, errors = errors)
        }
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
        focus.update { st -> st.copy(items = st.items.filter { it.key != item.key }) }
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
                    undo.value = Undo(act, 6) {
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
        if (on) undo.value = Undo(Act.KEEP, 6) { keep(item.copy(kind = Kind.KEPT, mail = item.mail.copy(flagged = true)), false) }
    }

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
     * unless "Undo" is tapped; so nothing is lost if the app is closed meanwhile. `finish` is the mail that is done once the answer has gone.
     */
    fun send(account: Account, out: Outgoing, expectAnswer: Boolean, finish: Item?, draft: Pair<String, Long>?) {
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
