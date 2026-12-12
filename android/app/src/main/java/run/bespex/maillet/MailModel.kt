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

/** Why a mail is in "Im Fokus": new in the inbox, a task, or sent and waiting for an answer. */
enum class Kind { NEW, TASK, WAIT, REST }

/** A mail with the account it belongs to and where it was found. */
data class Item(val account: Account, val mail: MailSummary, val kind: Kind, val answerTo: MailSummary? = null) {
    val key: String get() = "${account.id}/${mail.folder}/${mail.uid}"
}

data class FocusState(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val items: List<Item> = emptyList(),
    /** Per account id: what went wrong when reading it. */
    val errors: Map<String, String> = emptyMap(),
)

/** Task folder and the folder of mails that wait for an answer, as on the desktop and in A15 of the concept. */
const val TASK_FOLDER = "Tasks"
const val WAIT_FOLDER = "Wartet"

/** What can be decided about a mail. */
enum class Act { DONE, TASK, FILE, TRASH }

/** The last decision, which can be taken back for a few seconds. */
data class Undo(val act: Act, val run: () -> Unit)

class MailModel(app: Application) : AndroidViewModel(app) {
    val store = AccountStore(app)
    val prefs = Prefs(app)
    val accounts = MutableStateFlow(store.load())
    val focus = MutableStateFlow(FocusState())
    val undo = MutableStateFlow<Undo?>(null)
    val problem = MutableStateFlow<String?>(null)
    private val clients = HashMap<String, MailClient>()

    @Synchronized
    fun client(a: Account): MailClient = clients.getOrPut(a.id) { MailClient(a.settings) }

    private fun active() = accounts.value.filter { !it.disabled && it.settings.password.isNotEmpty() }

    fun saveAccount(a: Account) {
        store.upsert(a)
        synchronized(this) { clients.remove(a.id)?.close() }
        accounts.value = store.load()
        refresh()
    }

    fun removeAccount(id: String) {
        store.remove(id)
        synchronized(this) { clients.remove(id)?.close() }
        accounts.value = store.load()
        refresh()
    }

    /** Reads the inbox, the tasks and the mails that wait for an answer of every account. */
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
                        val tasks = c.resolveFolder(TASK_FOLDER, false)?.let { c.list(it, 100) } ?: emptyList()
                        val waiting = c.resolveFolder(WAIT_FOLDER, false)?.let { c.list(it, 50) } ?: emptyList()
                        val byId = waiting.mapNotNull { m -> m.messageId?.let { it.trim('<', '>') to m } }.toMap()
                        buildList {
                            inbox.forEach { m -> add(Item(a, m, Kind.NEW, m.inReplyTo?.trim('<', '>')?.let(byId::get))) }
                            tasks.forEach { add(Item(a, it, Kind.TASK)) }
                            waiting.forEach { add(Item(a, it, Kind.WAIT)) }
                            older.forEach { add(Item(a, it, Kind.REST)) }
                        }
                    }.let { a.id to it }
                }
            }.awaitAll()
            val items = results.flatMap { (_, r) -> r.getOrDefault(emptyList()) }
            val errors = results.mapNotNull { (id, r) -> r.exceptionOrNull()?.let { id to (it.message ?: it.javaClass.simpleName) } }.toMap()
            focus.value = FocusState(loading = false, loaded = true, items = items, errors = errors)
        }
    }

    /**
     * Decides about a mail: it leaves the list at once, the server follows. Done = archive folder, task = `Tasks`,
     * file = a folder of choice, trash = the trash folder. A mail with a `Message-ID` can be brought back.
     */
    fun decide(item: Item, act: Act, target: String? = null) {
        focus.update { st -> st.copy(items = st.items.filter { it.key != item.key }) }
        viewModelScope.launch(Dispatchers.IO) {
            var refreshAfter = false
            runCatching {
                val c = client(item.account)
                val dest = when (act) {
                    Act.DONE -> c.archiveFolder(item.account.archiveFolder)
                    Act.TASK -> c.resolveFolder(TASK_FOLDER, true) ?: TASK_FOLDER
                    Act.FILE -> requireNotNull(target)
                    Act.TRASH -> c.folderFor(FolderRole.TRASH) ?: error("No trash folder on the server")
                }
                val origin = item.mail.folder
                c.move(origin, item.mail.uid, dest)
                if (act == Act.TASK) refreshAfter = true
                item.mail.messageId?.let { id ->
                    undo.value = Undo(act) {
                        viewModelScope.launch(Dispatchers.IO) {
                            runCatching {
                                c.findByMessageId(dest, id)?.let { uid -> c.move(dest, uid, origin, markSeen = false) }
                            }.onFailure { problem.value = it.message }
                            refresh()
                        }
                    }
                }
            }.onFailure { problem.value = it.message ?: it.javaClass.simpleName; refresh() }
            if (refreshAfter) { focus.update { it.copy(loading = false) }; refresh() }
        }
    }

    /** Pins a mail (the star on the server) or takes the pin away. */
    fun pin(item: Item, on: Boolean) {
        focus.update { st -> st.copy(items = st.items.map { if (it.key == item.key) it.copy(mail = it.mail.copy(flagged = on)) else it }) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { client(item.account).setFlagged(item.mail.folder, item.mail.uid, on) }.onFailure { problem.value = it.message }
        }
    }

    suspend fun body(item: Item): MailBody = withContext(Dispatchers.IO) { client(item.account).read(item.mail.folder, item.mail.uid) }

    suspend fun attachment(item: Item, index: Int): ByteArray = withContext(Dispatchers.IO) {
        client(item.account).readAttachment(item.mail.folder, item.mail.uid, index)
    }

    suspend fun folders(a: Account): List<FolderInfo> = withContext(Dispatchers.IO) { client(a).listFolders() }

    suspend fun mailsOf(a: Account, folder: String): List<MailSummary> = withContext(Dispatchers.IO) { client(a).list(folder, 100) }

    override fun onCleared() {
        synchronized(this) { clients.values.forEach { it.close() }; clients.clear() }
    }
}
