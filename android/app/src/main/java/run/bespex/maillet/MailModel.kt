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
import run.bespex.maillet.core.Copies
import run.bespex.maillet.core.FolderCount
import run.bespex.maillet.core.FolderInfo
import run.bespex.maillet.core.FolderRole
import run.bespex.maillet.core.MailBody
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.MailSummary
import run.bespex.maillet.core.Outgoing
import run.bespex.maillet.core.Unsubscribe
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive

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
    val followed: Boolean = false, val sent: Boolean = false,
    /** The answer to it that was begun and lies in the drafts. */
    val begun: MailSummary? = null,
) {
    /** Written by the user: lists name the recipient. */
    val outgoing: Boolean get() = sent || draft || kind == Kind.WAIT

    val key: String get() = "${account.id}/${mail.folder}/${mail.uid}"
    /** The Message-ID without <>, by which all devices know the mail. */
    val mailId: String? get() = mail.messageId?.trim()?.trim('<', '>')?.ifEmpty { null }
    /** Whether [wish] (the focus wish) means this mail: by Message-ID, or by the phone's own key. */
    fun isWish(wish: String?) = wish != null && (wish == key || wish == mailId)
}

data class FocusState(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val items: List<Item> = emptyList(),
    /** Per account id: what went wrong when reading it. */
    val errors: Map<String, String> = emptyMap(),
    /** By account id: also how many mails of the old inbox are left lying and hidden (A32), and how many older ones of the inbox are not loaded. */
    val reads: Map<String, Read> = emptyMap(),
    /** When the accounts were last read. */
    val checked: java.time.Instant? = null,
) {
    val old: Int get() = reads.values.sumOf { it.hidden }
    val more: Int get() = reads.values.sumOf { it.unloaded }
    /** What is shown comes, at least for one account, from an earlier reading: the time of the oldest one. Null when all is fresh. */
    val asOf: java.time.Instant? get() = reads.values.filter { !it.fresh }.minOfOrNull { it.at }
}

/** The reading of one account that is shown: when it was, how much it left out, and whether it is the latest one asked for. */
data class Read(val at: java.time.Instant, val hidden: Int, val unloaded: Int, val fresh: Boolean)

/** A folder of one account, or the folders with the same [role] of several accounts together (A35). */
data class Place(val targets: List<Pair<Account, FolderInfo>>, val role: FolderRole? = targets.first().second.role)

/** What "Postfächer" shows: the folders by account id, what went wrong by account id, and the numbers by `account/folder`. */
data class BoxesState(
    val folders: Map<String, List<FolderInfo>> = emptyMap(),
    val errors: Map<String, String> = emptyMap(),
    val counts: Map<String, FolderCount> = emptyMap(),
) {
    fun count(a: Account, folder: String): FolderCount? = counts["${a.id}/$folder"]
    /** The numbers of a place together; null until every folder of it has answered. */
    fun count(p: Place): FolderCount? = p.targets.map { (a, f) -> count(a, f.name) ?: return null }.let { l -> FolderCount(l.sumOf { it.total }, l.sumOf { it.unread }) }
}

/** The question about an old inbox (A32): [old] of [total] mails came before the day [cutoff] (days since 1970) and carry no star. */
data class Tidy(val account: Account, val total: Int, val old: Int, val days: Int, val cutoff: Long, val busy: Boolean = false, val moved: Int = 0)

/** The first day of the day number [day] (days since 1970) in the local time zone: what "before" means for the old inbox. */
fun dayStart(day: Long): java.util.Date =
    java.util.Date.from(java.time.LocalDate.ofEpochDay(day).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant())

/** The old task folder and the old folder of mails that wait for an answer: still read, no longer written (A30). */
const val TASK_FOLDER = "Tasks"
const val WAIT_FOLDER = "Wartet"

/** What can be decided about a mail. */
enum class Act { DONE, KEEP, FILE, TRASH, SEND, RESTORE }

/** The last decision, which can be taken back for a few seconds. */
data class Undo(val act: Act, val seconds: Int = 6, val text: String? = null, val run: () -> Unit)

/** How many mails a folder view loads at a time. */
const val PAGE = 100

class MailModel(app: Application) : AndroidViewModel(app) {
    val store = AccountStore(app)
    val prefs = Prefs(app)
    val accounts = MutableStateFlow(store.load())
    /** The last reading of each account, shown at the start until the server has answered (A65). */
    private val snapshots = SnapshotStore(app)
    val focus = MutableStateFlow(lastState())
    val undo = MutableStateFlow<Undo?>(null)
    val problem = MutableStateFlow<String?>(null)
    /** How many mails were decided today (A33); only on this phone. */
    val decided = MutableStateFlow(prefs.decidedToday())
    /** The question about the old inbox of an account, while it is asked. */
    val tidy = MutableStateFlow<Tidy?>(null)
    /** The old inbox at the foot of "Im Blick" is unfolded: its mails are loaded then. */
    val oldOpen = MutableStateFlow(false)
    /** The shared settings on the server (A61) and how they stand. */
    private val shared = SharedExchange(app, prefs, store)
    val sharedStatus = MutableStateFlow(SharedStatus())
    private var sharedJob: Job? = null
    @Volatile private var tidyStop = false
    private val tidyChecked = HashSet<String>()
    /** The mail the user took into focus (`Item.key`): the only thing that lives on the phone alone, and no loss if it is gone. */
    val focusKey = MutableStateFlow(prefs.apply { dropLocalFocusOnce() }.focusKey)
    private val clients = HashMap<String, MailClient>()
    val density = MutableStateFlow(prefs.density)
    val theme = MutableStateFlow(prefs.theme)
    /** The beginning of the text of mails by `Item.key`; only in memory, empty for a mail without text. */
    val previews = MutableStateFlow<Map<String, String>>(emptyMap())
    private val previewsAsked = HashSet<String>()
    val boxes = MutableStateFlow(BoxesState())
    private var boxesJob: Job? = null
    /** Mails (`Item.key`) that are on their way out: a folder read meanwhile does not show them again. */
    private val leaving: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Mails written or on their way out that the server does not have yet, kept on the phone. */
    val unsent = UnsentStore(app)
    /** Mails that lie on the server as drafts and leave when the time to undo is over, whether the app lives until then or not. */
    private val queue = SendQueue(app)
    /** Mails queued locally while offline (T14, T24); sent by [OutboxWorker] once network returns. */
    val outboxStore = OutboxStore(app)
    val outbox = MutableStateFlow(outboxStore.all())
    /**
     * What is open on top of the main places. Kept here so that it outlives a turn of the screen and a change of the scheme; a
     * mail left unsent by an earlier run opens in writing again.
     */
    internal val layers = MutableStateFlow<List<Layer>>(unsent.all().map { Layer.Compose(Seed(Mode.NEW), restored(it)) })
    /** The mail a notification was tapped for: account id, folder and UID; taken by the screen once. */
    val openRequest = MutableStateFlow<Triple<String, String, Long>?>(null)
    /** Tells the screen to show "Im Blick": a notification was tapped. */
    val toFocus = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** The app was started by another app to write one mail: closing that mail goes back there. */
    var outside = false
    /** The first account was just set up: ask once how new mail is to be announced. */
    val askNotify = MutableStateFlow(false)
    /** What is wrong with an account, by its id: what the last reading said, else what the push service reports. */
    val accountErrors = kotlinx.coroutines.flow.combine(focus, IdleStatus.errors) { f, push ->
        f.errors + push.filterKeys { it !in f.errors }.mapValues { (_, msg) -> app.getString(R.string.push_failed, msg) }
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyMap())

    private fun restored(u: Unsent) = Writing(u.id).apply {
        account = accounts.value.firstOrNull { it.id == u.account }
        to = u.to.joinToString(", "); cc = u.cc.joinToString(", "); bcc = u.bcc.joinToString(", "); showCc = u.cc.isNotEmpty() || u.bcc.isNotEmpty()
        subject = u.subject; tv = androidx.compose.ui.text.input.TextFieldValue(u.text)
        inReplyTo = u.inReplyTo; references = u.references
        note = getApplication<Application>().getString(if (u.sending) R.string.unsent_maybe_sent else R.string.unsent_restored)
        ready = true; seeded = true
    }

    /** What the last run saw. An account without a snapshot leaves the page "not loaded": nothing may look empty that is only unknown. */
    private fun lastState(): FocusState {
        val from = Timing.now()
        val found = active().associateWith { snapshots.load(it.id) }
        val known = found.mapNotNull { (a, s) -> s?.let { a to it } }
        val items = known.flatMap { (a, s) ->
            s.entries.mapNotNull { e -> Kind.entries.firstOrNull { it.name == e.kind }?.let { Item(a, e.mail, it, e.answerTo, followed = e.followed) } }
        }
        Timing.log("last state", from)
        return FocusState(loaded = found.isNotEmpty() && known.size == found.size, items = items, reads = known.associate { (a, s) -> a.id to Read(s.read, s.hidden, s.unloaded, fresh = false) })
    }

    /** Keeps what is shown for the next start, without the unfolded old inbox. */
    private fun keepState(st: FocusState) {
        val byAccount = st.items.filter { it.kind != Kind.OLD }.groupBy { it.account.id }
        active().forEach { a ->
            val r = st.reads[a.id] ?: return@forEach
            snapshots.save(a.id, run.bespex.maillet.core.Snapshot(java.time.Instant.ofEpochMilli(r.at.toEpochMilli()), r.hidden, r.unloaded,
                byAccount[a.id].orEmpty().map { run.bespex.maillet.core.Snapshot.Entry(it.mail, it.kind.name, it.answerTo, it.followed) }))
        }
    }

    /** The mail as it is on the page now: what [putBack] needs when the server does not follow. */
    private fun onPage(item: Item) = focus.value.items.firstOrNull { it.key == item.key }

    /** The server did not follow a decision: the mail stands where it stood, also when it cannot be read again (no connection). */
    private fun putBack(was: Item?, e: Throwable) {
        // Gone or renumbered: the list was out of date, only a new reading knows better.
        if (was == null || e is MailClient.MailGone || e is MailClient.Renumbered) return
        focus.update { st -> st.copy(items = st.items.filter { it.key != was.key } + was) }
    }

    init {
        // Decisions are kept too, or a mail already dealt with would show up again at the next start.
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        viewModelScope.launch(Dispatchers.IO) { focus.debounce(500).collect { if (!it.loading) keepState(it) } }
        // New mail found in the background: read again once a reading under way is done.
        viewModelScope.launch {
            MailEvents.arrived.collect {
                focus.first { !it.loading }
                delay(500)
                refresh()
            }
        }
        if (outbox.value.any { !it.stuck }) OutboxStore.schedule(app)
    }

    /**
     * Opens the mail a notification was tapped for, over "Im Blick". A mail the last reading knows shows at once; then, and
     * for a mail it does not know yet, this one mail is read on a connection of its own, without waiting for the reading of
     * all accounts. No longer there: it says so, closes it and the notification goes. A mail being written stays below.
     */
    fun open(account: String, folder: String, uid: Long) {
        opening?.cancel()
        opening = viewModelScope.launch {
            fun find() = focus.value.items.firstOrNull { it.account.id == account && it.mail.folder == folder && it.mail.uid == uid }
            fun show(item: Item) = layers.update { open -> open.filter { it is Layer.Compose } + Layer.Reader(item) }
            showFocus()
            val known = find()?.also(::show)
            val a = active().firstOrNull { it.id == account }
            val read = withContext(Dispatchers.IO) {
                runCatching {
                    Contacts.ensure(getApplication())
                    a?.let { MailClient(it.settings).use { c -> c.summary(folder, uid) } }
                }
            }
            // Not to be asked: what is shown stays.
            read.onFailure { if (known == null) problem.value = why(it); return@launch }
            val mail = read.getOrNull()
            if (a == null || mail == null) {
                val key = "$account/$folder/$uid"
                layers.update { open -> open.filterNot { it is Layer.Reader && it.item.key == key } }
                focus.update { st -> st.copy(items = st.items.filter { it.key != key }) }
                Notifier.cancel(getApplication(), account, folder, uid)
                problem.value = getApplication<Application>().getString(R.string.mail_gone)
                return@launch
            }
            if (known != null) return@launch
            val item = Item(a, mail, if (mail.flagged) Kind.KEPT else if (Contacts.aside(mail)) Kind.NOISE else Kind.NEW)
            show(item)
            // The reading of all accounts knows more (does this answer a waiting mail?): the open mail takes that over.
            refresh()
            val full = kotlinx.coroutines.withTimeoutOrNull(60_000) { focus.first { find() != null } }?.let { find() } ?: return@launch
            layers.update { open -> open.map { if (it is Layer.Reader && it.item.key == full.key) it.copy(item = full) else it } }
        }
    }

    /** "Im Blick", with nothing but a mail being written over it: the tap on the note that gathers several mails. */
    fun showFocus() {
        toFocus.tryEmit(Unit)
        layers.update { open -> open.filter { it is Layer.Compose } }
    }

    private var opening: Job? = null

    @Synchronized
    fun client(a: Account): MailClient = clients.getOrPut(a.id) { MailClient(a.settings) }

    fun active() = accounts.value.filter { !it.disabled && it.settings.password.isNotEmpty() }

    fun saveAccount(a: Account) {
        // The first account: the app announces nothing by itself, so the question is put once (A9).
        if (accounts.value.isEmpty() && prefs.notifyMode == "off" && !prefs.notifyAsked) { prefs.notifyAsked = true; askNotify.value = true }
        val before = accounts.value.firstOrNull { it.id == a.id }?.settings
        if (before != null && (before.imap.host != a.settings.imap.host || before.user != a.settings.user)) dropState(a.id)
        store.upsert(a)
        synchronized(this) { clients.remove(a.id)?.close() }
        accounts.value = store.load()
        Background.apply(getApplication(), prefs, reload = true)
        refresh()
        syncSettings()
    }

    /** Another mailbox, or none: nothing of the old one is shown or kept. */
    private fun dropState(id: String) {
        focus.update { st -> st.copy(items = st.items.filter { it.account.id != id }, reads = st.reads - id) }
        snapshots.remove(id)
    }

    /** The account that takes over the shared settings when [a] goes: the next one with a known mailbox, not the same mailbox. */
    fun successor(a: Account): Account? = sharedStatus.value.ids.let { ids -> active().filter { it.id != a.id && ids[it.id] != null && ids[it.id] != ids[a.id] } }.let { rest ->
        val all = accounts.value
        rest.minByOrNull { (all.indexOf(it) - all.indexOf(a)).let { d -> if (d < 0) d + all.size else d } }
    }

    fun isHome(a: Account) = a.id == sharedStatus.value.account

    /**
     * Removes the account. If it holds the shared settings, they move to [successor] first, while the account can still be
     * reached (A61); its own account settings stay on the server.
     */
    fun removeAccount(id: String) {
        val gone = accounts.value.firstOrNull { it.id == id }
        viewModelScope.launch(Dispatchers.IO) {
            if (gone != null && isHome(gone)) successor(gone)?.let { next ->
                prefs.settingsHome = sharedStatus.value.ids[next.id]
                runCatching { shared.run(active(), ::client, chosen = true)?.let { sharedStatus.value = it } }
            }
            store.remove(id)
            synchronized(this@MailModel) { clients.remove(id)?.close() }
            accounts.value = store.load()
            dropState(id)
            Background.apply(getApplication(), prefs, reload = true)
            refresh()
        }
    }

    /** Makes [a] the account that holds the shared settings: they move there (A61). */
    fun makeHome(a: Account) {
        val id = sharedStatus.value.ids[a.id] ?: return
        prefs.settingsHome = id
        sharedStatus.value = sharedStatus.value.copy(account = a.id, missing = false)
        syncSettings(chosen = true)
    }

    /**
     * Exchanges the shared settings with the server (A61), one exchange at a time; a change of the settings or the senders
     * shows at once. Called after every change of a shared setting and after every reading
     * of the main page ([onlyIfChanged]: only when a folder "Maillet" changed); not before, it would hold up the page.
     */
    fun syncSettings(chosen: Boolean = false, onlyIfChanged: Boolean = false) {
        if (sharedJob?.isActive == true && (!chosen || onlyIfChanged)) return
        val before = sharedJob
        sharedJob = viewModelScope.launch(Dispatchers.IO) {
            before?.join()
            val boxes = SenderBoxes.map
            val list = active()
            if (list.isEmpty()) return@launch
            runCatching { shared.run(list, ::client, chosen, onlyIfChanged) }
                .onSuccess { if (it != null) sharedStatus.value = it }
                .onFailure { android.util.Log.w("Maillet", "shared settings: ${it.message}") }
            val now = store.load()
            if (now != accounts.value) accounts.value = now
            if (focusKey.value != prefs.focusKey) focusKey.value = prefs.focusKey
            if (SenderBoxes.map != boxes) refresh()
        }
    }

    /**
     * Reads the inbox (the newest mails, or, with an old inbox left lying, the ones since its cutoff), the starred mails (inbox and
     * sent) and the old task and wait folders of every account. "Im Blick" shows every undecided mail (A32): no days that count.
     * The inbox of an account shows as soon as it is read; what waits elsewhere and the other accounts follow.
     */
    fun refresh() {
        // Called from several threads: only one of them starts the reading.
        if (focus.getAndUpdate { it.copy(loading = true) }.loading) return
        decided.value = prefs.decidedToday()
        viewModelScope.launch(Dispatchers.IO) {
            Contacts.ensure(getApplication())
            val showOld = oldOpen.value
            // Marked unread before this reading began: what it finds is newer.
            val unread = seenNow.value.filterValues { !it }.keys
            val begun = Timing.now()
            val results = active().mapIndexed { n, a ->
                async {
                    runCatching {
                        val c = client(a)
                        Timing.step(n, "connect") { c.connect() }
                        val inbox = Timing.step(n, "inbox") { c.inbox(prefs.oldBefore(a.id)?.let(::dayStart), showOld) }
                        fun items(waiting: Map<String, MailSummary>, begun: Map<String, MailSummary>) = buildList {
                            inbox.mails.filter { !it.flagged }.forEach { m ->
                                add(Item(a, m, if (Contacts.aside(m)) Kind.NOISE else Kind.NEW, m.inReplyTo?.trim('<', '>')?.let(waiting::get), begun = m.begunIn(begun)))
                            }
                            inbox.kept.forEach { add(Item(a, it, Kind.KEPT, begun = it.begunIn(begun))) }
                            inbox.older.forEach { add(Item(a, it, Kind.OLD)) }
                        }
                        focus.update { st ->
                            val (rest, own) = st.items.partition { it.account.id != a.id || it.kind == Kind.WAIT || it.kind == Kind.TASK }
                            val answered = own.mapNotNull { it.answerTo } + rest.filter { it.account.id == a.id && it.kind == Kind.WAIT }.map { it.mail }
                            st.copy(items = rest + items(byId(answered), byAnswered(a, own.mapNotNull { it.begun })).filter { it.key !in leaving })
                        }
                        Timing.log("account $n inbox shown", begun)
                        val more = Timing.step(n, "follow-ups") { c.followUps(WAIT_FOLDER, TASK_FOLDER) }
                        val items = items(byId(more.waiting), byAnswered(a, more.drafts)) + more.tasks.map { Item(a, it, Kind.TASK) } +
                            more.waiting.map { Item(a, it, Kind.WAIT, followed = it.uid in more.nudges && it.folder == more.sent) }
                        items to Read(java.time.Instant.now(), inbox.hidden, inbox.unloaded, fresh = true)
                    }.let { a.id to it }
                }
            }.awaitAll()
            val ok = results.mapNotNull { (id, r) -> r.getOrNull()?.let { id to it } }.toMap()
            val found = ok.values.flatMap { it.first }
            val errors = results.mapNotNull { (id, r) -> r.exceptionOrNull()?.let { id to why(it, id) } }.toMap()
            // An account that could not be read keeps what an earlier reading found.
            val failed = active().filter { it.id in errors }.associateBy { it.id }
            focus.update { st ->
                val left = st.items.mapNotNull { i -> failed[i.account.id]?.let { i.copy(account = it) } }
                FocusState(
                    loading = false, loaded = true, items = (found + left).filter { it.key !in leaving }, errors = errors,
                    reads = ok.mapValues { it.value.second } + st.reads.filterKeys { it in failed }.mapValues { it.value.copy(fresh = false) }, checked = java.time.Instant.now(),
                )
            }
            seenNow.update { now -> now.filter { (key, seen) -> seen || key !in unread } }
            Timing.log("all shown", begun)
            if (errors.isEmpty()) Notifier.sync(getApplication(), found)
            // Every reading asks whether the settings changed elsewhere (one short command per account), the first one exchanges
            // them. After the mails: both use the same connection.
            syncSettings(onlyIfChanged = settingsRead)
            if (ok.isNotEmpty()) settingsRead = true
            maybeTidy()
        }
    }

    /** The settings were exchanged once in this run. */
    @Volatile private var settingsRead = false

    /** The begun answers by the mail they answer, without those that are being sent or thrown away. */
    private fun byAnswered(a: Account, drafts: List<MailSummary>): Map<String, MailSummary> {
        val going = queue.all().map { it.draft.folder to it.draft.uid }
        // The newest first: it is the one to go on with.
        return drafts.filter { (it.folder to it.uid) !in going && Item(a, it, Kind.REST, draft = true).key !in leaving }.reversed()
            .mapNotNull { d -> d.inReplyTo?.trim()?.trim('<', '>')?.let { it to d } }.toMap()
    }

    private fun MailSummary.begunIn(drafts: Map<String, MailSummary>) = messageId?.trim()?.trim('<', '>')?.let(drafts::get)

    /**
     * The mail to go on with once [item] is done: the one below it in its part of "Im Blick", at the end the first one left.
     * Mail from people does not lead on into "Nebenbei": opening counts as read, and nobody asked for those.
     */
    fun nextAfter(item: Item): Item? {
        val v = inView(focus.value.items, focusKey.value)
        val list = listOf(v.news, v.noise, v.old).firstOrNull { l -> l.any { it.key == item.key } } ?: return null
        return list.getOrNull(list.indexOfFirst { it.key == item.key } + 1) ?: list.firstOrNull { it.key != item.key }
    }

    /** Opens a begun answer to write on. */
    fun writeOn(item: Item) {
        val d = item.begun ?: return
        layers.update { open -> open.filterNot { it is Layer.Reader } + Layer.Compose(Seed(Mode.DRAFT, Item(item.account, d, Kind.REST, draft = true))) }
    }

    /** Throws a begun answer away, with undo; the mail it answers stays. */
    fun dropDraft(item: Item) {
        val d = item.begun ?: return
        focus.update { st -> st.copy(items = st.items.map { if (it.key == item.key) it.copy(begun = null) else it }) }
        decide(Item(item.account, d, Kind.REST, draft = true), Act.TRASH)
    }

    private fun byId(mails: List<MailSummary>) = mails.mapNotNull { m -> m.messageId?.let { it.trim('<', '>') to m } }.toMap()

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

    /**
     * "Absender immer unter „Nebenbei“ / „Im Blick“": the user's word about the sender, shared with the other devices (A61).
     * The sender's mails move at once; one taken into focus leaves it when put aside. [box] null goes back to automatic.
     */
    fun setSenderBox(item: Item, box: String?) {
        val addr = item.mail.from?.address?.trim()?.lowercase()?.ifEmpty { null } ?: return
        val before = prefs.senderBoxes[addr]
        fun put(b: String?) {
            val map = if (b == null) prefs.senderBoxes - addr else prefs.senderBoxes + (addr to b)
            prefs.senderBoxes = map
            SenderBoxes.map = map
            focus.update { st ->
                st.copy(items = st.items.map {
                    if ((it.kind == Kind.NEW || it.kind == Kind.NOISE) && it.mail.from?.address?.lowercase() == addr)
                        it.copy(kind = if (Contacts.aside(it.mail)) Kind.NOISE else Kind.NEW) else it
                })
            }
            syncSettings()
        }
        put(box)
        if (box == "aside" && item.isWish(focusKey.value)) setFocus(null)
        val app = getApplication<Application>()
        undo.value = Undo(Act.RESTORE, 6, app.getString(if (box == "aside") R.string.msg_sender_aside else R.string.msg_sender_view, addr)) { put(before) }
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
        val was = onPage(item)
        fun hidden(by: Int) = focus.update { st -> if (item.kind != Kind.OLD) st else st.copy(reads = st.reads.mapValues { (id, r) -> if (id == item.account.id) r.copy(hidden = r.hidden + by) else r }) }
        focus.update { st -> st.copy(items = st.items.filter { it.key != item.key }) }
        hidden(-1)
        leaving += item.key
        if (act != Act.SEND) countDecided(item, 1)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val c = client(item.account)
                val dest = when (act) {
                    Act.DONE -> c.archiveFolder(item.account.archiveFolder)
                    Act.FILE -> requireNotNull(target)
                    Act.TRASH -> c.folderFor(FolderRole.TRASH) ?: throw NoTrashFolder()
                    Act.RESTORE -> "INBOX"
                    else -> error("not a move")
                }
                val origin = item.mail.folder
                // Back into the inbox it comes as it was: read or not.
                c.move(origin, item.mail.uid, dest, markSeen = act != Act.RESTORE, flagged = false, validity = item.mail.validity)
                Notifier.cancel(getApplication(), item.account.id, item.mail.folder, item.mail.uid)
                // The answer to a mail that was waited for has been dealt with: the star on the sent mail ends.
                item.answerTo?.let { w -> runCatching { c.setFlagged(w.folder, w.uid, false, w.validity) } }
                if (item.isWish(focusKey.value)) setFocus(null)
                item.mail.messageId?.let { id ->
                    val text = when (act) {
                        Act.DONE -> said(act, item.mail, R.string.msg_done_x, R.string.msg_done)
                        Act.TRASH -> said(act, item.mail, R.string.msg_deleted_x, R.string.msg_deleted)
                        Act.RESTORE -> said(act, item.mail, R.string.msg_restored_x, R.string.msg_restored)
                        else -> null
                    }
                    undo.value = Undo(act, 6, text) {
                        countDecided(item, -1)
                        viewModelScope.launch(Dispatchers.IO) {
                            runCatching {
                                c.findByMessageId(dest, id)?.let { uid -> c.move(dest, uid, origin, markSeen = false, flagged = item.mail.flagged) }
                            }.onFailure { problem.value = why(it) }
                            refresh()
                        }
                    }
                }
            }.onFailure {
                leaving -= item.key
                putBack(was, it); hidden(1)
                if (act != Act.SEND) countDecided(item, -1)
                problem.value = why(it)
                refresh()
            }
        }
    }

    /** "Merken" sets the star, "Merken aufheben" takes it away; the mail stays in its folder. */
    fun keep(item: Item, on: Boolean) {
        if (item.kind == Kind.TASK || item.kind == Kind.WAIT) return
        val was = onPage(item)
        setKind(item, if (on) Kind.KEPT else if (Contacts.aside(item.mail)) Kind.NOISE else Kind.NEW, on)
        if (on && item.isWish(focusKey.value)) setFocus(null)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { client(item.account).setFlagged(item.mail.folder, item.mail.uid, on, item.mail.validity) }.onFailure { putBack(was, it); problem.value = why(it); refresh() }
        }
        if (on) undo.value = Undo(Act.KEEP, 6, said(Act.KEEP, item.mail, R.string.msg_kept_x, R.string.msg_kept)) { keep(item.copy(kind = Kind.KEPT, mail = item.mail.copy(flagged = true)), false) }
    }

    /** "Nicht mehr erwarten": the star of a mail that waits for an answer ends; a mail of the old wait folder is done (A8). */
    fun endWaiting(item: Item) {
        if (item.kind != Kind.WAIT) return
        if (!item.mail.flagged) { decideLegacyWait(item); return }
        val was = onPage(item)
        focus.update { st -> st.copy(items = st.items.filter { it.key != item.key }) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { client(item.account).setFlagged(item.mail.folder, item.mail.uid, false, item.mail.validity) }.onFailure { putBack(was, it); problem.value = why(it); refresh() }
        }
        val who = item.mail.to.firstOrNull()?.display ?: ""
        undo.value = Undo(Act.DONE, 6, getApplication<Application>().getString(R.string.msg_not_expected, who)) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { client(item.account).setFlagged(item.mail.folder, item.mail.uid, true, item.mail.validity) }.onFailure { problem.value = why(it) }
                refresh()
            }
        }
    }

    /** A mail of the old wait folder has no star to take away: it goes to the archive like any mail that is done. */
    private fun decideLegacyWait(item: Item) = decide(item.copy(kind = Kind.REST), Act.DONE)

    /** Sets the focus wish: the Message-ID with the sender, shared with the other devices (A61), or the key alone. */
    private fun setFocus(key: String?, from: String? = null) {
        focusKey.value = key
        prefs.focusKey = key
        prefs.focusFrom = from?.lowercase()
        syncSettings()
    }

    private fun setFocus(item: Item) = item.mailId?.let { setFocus(it, item.mail.from?.address ?: "") } ?: setFocus(item.key)

    /**
     * "In den Fokus nehmen": the mail becomes the top card. The phone only remembers which one; a starred mail loses its star on
     * the way, a mail of the old task folder goes back to the inbox.
     */
    fun takeIntoFocus(item: Item) {
        if (item.kind == Kind.WAIT) return
        setFocus(item)
        when (item.kind) {
            Kind.KEPT -> {
                val was = onPage(item)
                setKind(item, Kind.NEW, false)
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching { client(item.account).setFlagged(item.mail.folder, item.mail.uid, false, item.mail.validity) }.onFailure { putBack(was, it); problem.value = why(it); refresh() }
                }
            }
            Kind.TASK -> viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    val c = client(item.account)
                    c.move(item.mail.folder, item.mail.uid, "INBOX", markSeen = false, flagged = false, validity = item.mail.validity)
                    val uid = item.mail.messageId?.let { c.findByMessageId("INBOX", it) }
                    if (uid != null && item.mailId == null) setFocus("${item.account.id}/INBOX/$uid")
                }.onFailure { problem.value = why(it) }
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
        syncSettings()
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
                syncSettings()
                if (moved.isNotEmpty()) {
                    val app = getApplication<Application>()
                    undo.value = Undo(Act.DONE, 120, app.getString(R.string.msg_tidied, n)) {
                        viewModelScope.launch(Dispatchers.IO) {
                            problem.value = app.getString(R.string.msg_tidy_back)
                            runCatching { c.moveBack(dest, "INBOX", moved) }.onSuccess { problem.value = null }.onFailure { problem.value = why(it) }
                            refresh()
                        }
                    }
                }
            } catch (e: Exception) {
                failed = e
            }
            tidy.value = null
            failed?.let { problem.value = why(it) }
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
        // What stands under "Nebenbei", no more: not the one taken into focus, no answer that was waited for.
        clear(inView(focus.value.items, focusKey.value).noise)
    }

    /** The mails of the same sender under "Nebenbei", this one included. */
    fun asideFrom(item: Item): List<Item> {
        val from = item.mail.from?.address?.lowercase()?.ifBlank { null } ?: return emptyList()
        return inView(focus.value.items, focusKey.value).noise.filter { it.mail.from?.address?.lowercase() == from }
    }

    /** All of them are done, with "Undo"; the keys of the mails that go. */
    fun clearFrom(item: Item): Set<String> = asideFrom(item).also(::clear).map { it.key }.toSet()

    /** What came of [unsubscribe]: [page] is still to be finished in the browser, [mails] of the sender lie under "Nebenbei". */
    data class Left(val item: Item, val page: String?, val mails: Int)
    val left = MutableStateFlow<Left?>(null)
    private val leavingSenders = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Leaves the newsletter by the simplest way its mail offers (A69). Only ever on a tap. */
    fun unsubscribe(item: Item) {
        val offer = item.mail.unsubscribe ?: return
        val from = item.mail.from?.address?.lowercase().orEmpty()
        if (!leavingSenders.add(from)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val outcome = Unsubscribe.leave(offer) { client(item.account).send(it, saveCopy = false) }
                val page = (outcome as? Unsubscribe.Outcome.Page)?.url
                if (page == null) prefs.unsubscribed = prefs.unsubscribed + (from to System.currentTimeMillis())
                left.value = Left(item, page, asideFrom(item).size)
            } catch (e: Exception) {
                val app = getApplication<Application>()
                val text = app.getString(R.string.unsub_failed, why(e))
                problem.value = text
                // The note at the foot does not show over an open mail.
                kotlinx.coroutines.withContext(Dispatchers.Main) { if (layers.value.isNotEmpty()) android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_LONG).show() }
            } finally {
                leavingSenders.remove(from)
            }
        }
    }

    private fun clear(aside: List<Item>) {
        if (aside.isEmpty()) return
        val gone = aside.map { it.key }.toSet()
        focus.update { st -> st.copy(items = st.items.filter { it.key !in gone }) }
        viewModelScope.launch(Dispatchers.IO) {
            val moved = ArrayList<Pair<Account, List<String>>>()
            var failed: Throwable? = null
            for ((a, mails) in aside.groupBy { it.account }) {
                runCatching {
                    val c = client(a)
                    val dest = c.archiveFolder(a.archiveFolder)
                    val ids = mails.groupBy { it.mail.validity }.flatMap { (v, l) -> l.map { it.mail.uid }.chunked(100).flatMap { c.moveMany("INBOX", it, dest, v) } }
                    moved += a to ids
                    mails.forEach { Notifier.cancel(getApplication(), a.id, it.mail.folder, it.mail.uid) }
                }.onFailure { e -> failed = e; mails.forEach { putBack(it, e) } }
            }
            failed?.let { problem.value = why(it) }
            val app = getApplication<Application>()
            if (moved.isNotEmpty()) undo.value = Undo(Act.DONE, 6, app.getString(R.string.msg_aside_done, aside.size)) {
                viewModelScope.launch(Dispatchers.IO) {
                    moved.forEach { (a, ids) -> runCatching { val c = client(a); c.moveBack(c.archiveFolder(a.archiveFolder), "INBOX", ids) }.onFailure { problem.value = why(it) } }
                    refresh()
                }
            }
            refresh()
        }
    }

    /** What a search on the servers found: the hits, whether there may be more than were asked for, and what went wrong by account id. */
    data class Found(val items: List<Item> = emptyList(), val more: Boolean = false, val errors: Map<String, String> = emptyMap())

    /**
     * Mails whose subject, sender or recipients contain [text], with [inText] also their text: in one place, or in the folders of
     * every account (not spam, not trash), each mail once. [pages] widens every limit: so many times 15 hits a folder, 25 folders an account, 60 hits.
     */
    suspend fun search(text: String, only: Place?, pages: Int = 1, inText: Boolean = false): Found = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext Found()
        val errors = java.util.concurrent.ConcurrentHashMap<String, String>()
        val cut = java.util.concurrent.atomic.AtomicBoolean(false)
        fun failed(a: Account, e: Throwable) { errors[a.id] = why(e, a.id) }
        val targets = if (only != null) only.targets.map { (a, f) -> a to listOf(f) } else active().map { a ->
            a to runCatching {
                client(a).listFolders().filter { it.selectable && it.role != FolderRole.JUNK && it.role != FolderRole.TRASH }
                    .let(Copies::ranked).let { all -> if (all.size > 25 * pages) cut.set(true); all.take(25 * pages) }
            }.onFailure { failed(a, it) }.getOrDefault(emptyList())
        }
        val each = (if (only != null) 60 else 15) * pages
        val hits = targets.map { (a, folders) ->
            async {
                folders.flatMap { f ->
                    runCatching { client(a).search(f.name, text.trim(), each, inText) }.onFailure { failed(a, it) }.getOrDefault(emptyList())
                        .also { if (it.size >= each) cut.set(true) }.map { itemOf(a, f, it) }
                }.let { found -> if (only != null) found else Copies.once(found) { it.mail.messageId } }
            }
        }.awaitAll().flatten().sortedByDescending { it.mail.date }
        Found(hits.take(60 * pages), cut.get() || hits.size > 60 * pages, errors)
    }

    /**
     * Sends a mail. With a wait (settings) it is first kept as a draft on the server and goes out when the time is up,
     * unless "Undo" is tapped; so nothing is lost if the app is closed meanwhile. `finish` is the mail that is done once the answer has gone;
     * `chase` is the waiting mail that was nudged and loses its star once the nudge has gone.
     */
    /** Sends and drafts on their way to the server; the app opened for another app closes only when this is zero. */
    val pending = MutableStateFlow(0)

    /**
     * [origin] is the writing the mail comes from: if it does not go out (the send fails, or "Undo"), writing opens again with
     * everything in it, and says why. Until the server has the mail, or a draft of it, the text is also kept on the phone ([unsent]).
     */
    /** A failure in words the person can act on (see [Errors]); [account]: the id of the account it happened with. */
    fun why(e: Throwable, account: String? = null): String = Errors.text(getApplication(), e, active().firstOrNull { it.id == account }?.settings?.imap?.host)

    internal fun send(account: Account, out: Outgoing, expectAnswer: Boolean, finish: Item?, draft: Pair<String, Long>?, chase: Item? = null, origin: Layer.Compose? = null) {
        val seconds = prefs.undoSendSeconds
        val answered = finish?.let(::onPage)
        fun notSent() { answered?.let { a -> focus.update { st -> if (st.items.any { it.key == a.key }) st else st.copy(items = st.items + a) } } }
        finish?.let { f -> focus.update { st -> st.copy(items = st.items.filter { it.key != f.key }) } }
        pending.update { it + 1 }
        val id = origin?.writing?.id ?: java.util.UUID.randomUUID().toString()
        unsent.save(Unsent.of(id, account, out, sending = seconds == 0))
        val kept = java.util.concurrent.atomic.AtomicReference(draft)
        val sent = java.util.concurrent.atomic.AtomicBoolean(false)
        val queued = java.util.concurrent.atomic.AtomicReference<Queued?>(null)
        fun unqueue() { if (queued.get() != null) { queue.drop(id); SendQueue.unschedule(getApplication(), id) } }
        val returned = java.util.concurrent.atomic.AtomicBoolean(false)
        // Back into writing, once. A draft made here holds the mail as it is: only a change needs saving again.
        fun back(error: String?) {
            if (origin == null) { error?.let { problem.value = it }; return }
            if (!returned.compareAndSet(false, true)) return
            val d = kept.get()
            val fresh = d != null && d != draft
            origin.writing.apply { this.draft = d; initial = if (fresh) out else null; note = error }
            layers.update { it + origin }
        }
        val job: Job = viewModelScope.launch(Dispatchers.IO) { try {
            val c = client(account)
            if (seconds > 0) {
                runCatching { c.saveDraft(out) }.getOrNull()?.let { (f, u) -> if (u != null) f to u else null }?.let { saved ->
                    kept.set(saved)
                    draft?.let { d -> runCatching { c.delete(d.first, d.second) } }
                    runCatching {
                        val at = MailRef(saved.first, saved.second, c.summary(saved.first, saved.second)?.validity)
                        val ends = listOfNotNull(chase?.mail, finish?.answerTo).map(MailRef::of)
                        val q = Queued(id, account.id, at, out.subject, expectAnswer, finish?.mail?.let(MailRef::of), ends)
                        queue.put(q)
                        queued.set(q)
                        SendQueue.schedule(getApplication(), id, seconds.toLong())
                    }.onFailure { android.util.Log.w("Maillet", "the mail leaves only with the app open: ${it.javaClass.simpleName}") }
                    unsent.remove(id)
                }
                delay(seconds * 1000L)
                // Without a draft on the server the text on the phone is all there is: from here on it may have left.
                if (queued.get() == null) { if (kept.get() == draft) unsent.save(Unsent.of(id, account, out, sending = true)) }
                // The phone may have put the app to sleep in between: then the worker has sent it.
                else if (queue.claim(id) != SendQueue.Claim.MINE) { sent.set(true); refresh(); return@launch }
            }
            // "Antwort erwartet": the copy in "Gesendet" gets the star, and shows under "Gemerkt" as "Wartet auf Antwort".
            val failure = runCatching { c.send(out, flagCopy = expectAnswer) }.exceptionOrNull()
            if (failure != null && failure !is MailClient.CopyFailed) {
                unqueue()
                if (isNetworkError(failure)) {
                    val ends = listOfNotNull(chase?.mail, finish?.answerTo).map(MailRef::of)
                    val draftRef = kept.get()?.let { (f, u) -> MailRef(f, u, null) }
                    outboxStore.enqueue(id, account.id, out, expectAnswer, finish?.mail?.let(MailRef::of), ends, draftRef)
                    unsent.remove(id)
                    OutboxStore.schedule(getApplication())
                    refreshOutbox()
                    notSent()
                    problem.value = getApplication<Application>().getString(R.string.send_queued_offline)
                    return@launch
                }
                // The app was closed while it was sending: nobody is there to see it open in writing again.
                if (!viewModelScope.isActive) {
                    if (kept.get() != null) Problems.tell(getApplication(), out.subject, getApplication<Application>().getString(R.string.send_failed, why(failure)))
                    return@launch
                }
                notSent()
                back(why(failure, account.id))
                refresh()
                return@launch
            }
            sent.set(true)
            unsent.remove(id)
            if (failure != null) problem.value = failure.message
            if (!viewModelScope.isActive) {
                queued.get()?.let { SendWorker.tidyUp(getApplication(), c, account, it) }
                unqueue()
                return@launch
            }
            unqueue()
            kept.get()?.let { d -> runCatching { c.delete(d.first, d.second) } }
            // A nudge: the star moves from the old mail to the new one.
            chase?.let { w -> runCatching { c.setFlagged(w.mail.folder, w.mail.uid, false, w.mail.validity) } }
            finish?.let { decide(it, Act.DONE) }
            refresh()
        } finally { pending.update { it - 1 } } }
        if (seconds > 0) undo.value = Undo(Act.SEND, seconds) {
            // Counted as on its way until it is clear whether the mail still went out: an app opened for another app waits for that.
            pending.update { it + 1 }
            viewModelScope.launch {
                try {
                    job.cancelAndJoin()
                    problem.value = null
                    // Taken back only if nobody else has it in hand.
                    if (!sent.get() && !returned.get() && queued.get() != null) {
                        if (withContext(Dispatchers.IO) { queue.claim(id) } == SendQueue.Claim.MINE) unqueue() else sent.set(true)
                    }
                    if (sent.get()) problem.value = getApplication<Application>().getString(R.string.msg_sent_already) else { notSent(); back(null) }
                    refresh()
                } finally { pending.update { it - 1 } }
            }
        }
    }

    fun refreshOutbox() {
        outbox.value = outboxStore.all()
    }

    fun retryOutbox(id: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            outboxStore.resetStuck(id)
            OutboxStore.schedule(getApplication())
            refreshOutbox()
        }
    }

    fun deleteOutbox(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            outboxStore.remove(id)
            refreshOutbox()
        }
    }

    fun editOutbox(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val item = outboxStore.get(id) ?: return@launch
            val files = runCatching { outboxStore.loadEnclosures(item) }.getOrDefault(emptyList())
            outboxStore.remove(id)
            refreshOutbox()
            val w = Writing(item.id).apply {
                account = accounts.value.firstOrNull { it.id == item.account }
                to = item.to.joinToString(", "); cc = item.cc.joinToString(", "); bcc = item.bcc.joinToString(", ")
                showCc = item.cc.isNotEmpty() || item.bcc.isNotEmpty()
                subject = item.subject; tv = androidx.compose.ui.text.input.TextFieldValue(item.text)
                inReplyTo = item.inReplyTo; references = item.references
                expect = item.expect; this.files = files
                note = item.error
                ready = true; seeded = true
            }
            layers.update { it + Layer.Compose(Seed(Mode.NEW), w) }
        }
    }

    /**
     * Keeps an unfinished mail in the drafts folder (and replaces the draft it was started from). Until the server has it, the
     * text stays on the phone under [id]: if saving fails it opens in writing again at the next start.
     */
    fun saveDraft(account: Account, out: Outgoing, old: Pair<String, Long>?, id: String = java.util.UUID.randomUUID().toString()) {
        pending.update { it + 1 }
        unsent.save(Unsent.of(id, account, out, sending = false))
        viewModelScope.launch(Dispatchers.IO) {
            try {
            runCatching {
                val c = client(account)
                c.saveDraft(out)
                old?.let { c.delete(it.first, it.second) }
            }.onSuccess { unsent.remove(id); refresh() }.onFailure {
                android.util.Log.w("Maillet", "saving the draft failed", it)
                problem.value = getApplication<Application>().getString(R.string.draft_kept_here, why(it))
            }
            } finally { pending.update { it - 1 } }
        }
    }

    /** A draft is opened to write on: if it was about to leave, it stays now. */
    fun holdBack(item: Item) {
        queue.hold(item.account.id, item.mail.folder, item.mail.uid)
        if (undo.value?.act == Act.SEND) undo.value = null
    }

    fun discardDraft(account: Account, old: Pair<String, Long>) {
        viewModelScope.launch(Dispatchers.IO) { runCatching { client(account).delete(old.first, old.second) }.onSuccess { refresh() } }
    }

    suspend fun readDraft(item: Item): Outgoing = withContext(Dispatchers.IO) { client(item.account).readDraft(item.mail.folder, item.mail.uid, item.mail.validity) }

    /** The files of a mail, to forward them along. */
    suspend fun attachments(item: Item): List<run.bespex.maillet.core.Enclosure> = withContext(Dispatchers.IO) { client(item.account).attachmentsOf(item.mail.folder, item.mail.uid, item.mail.validity) }

    suspend fun body(item: Item): MailBody = withContext(Dispatchers.IO) { client(item.account).read(item.mail.folder, item.mail.uid, item.mail.validity) }

    /** Mails marked as read (true) or unread (false) in this run, so that the lists show it before the next look at the server. */
    val seenNow = MutableStateFlow<Map<String, Boolean>>(emptyMap())

    /** An opened mail counts as read: `\Seen` on the server (reading itself only peeks). Undone in the lists if it fails. */
    fun markSeen(item: Item) {
        if (item.outgoing || seenNow.value[item.key] ?: item.mail.seen) return
        setSeen(item, true)
    }

    fun markUnread(item: Item) = setSeen(item, false)

    private fun setSeen(item: Item, seen: Boolean) {
        val before = seenNow.value[item.key]
        seenNow.update { it + (item.key to seen) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { client(item.account).setSeen(item.mail.folder, item.mail.uid, seen, item.mail.validity) }
                .onSuccess {
                    // The mail itself says so now; "unread" is not held against a device that reads it later.
                    focus.update { st -> st.copy(items = st.items.map { if (it.key == item.key) it.copy(mail = it.mail.copy(seen = seen)) else it }) }
                }
                .onFailure { e -> seenNow.update { if (before == null) it - item.key else it + (item.key to before) }; problem.value = why(e) }
        }
    }

    suspend fun attachment(item: Item, index: Int): ByteArray = withContext(Dispatchers.IO) {
        client(item.account).readAttachment(item.mail.folder, item.mail.uid, index, item.mail.validity)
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

    /** A mail found in a folder; when "Im Blick" or "Gemerkt" knows it, with what it is there (answer, waiting). */
    private fun itemOf(a: Account, f: FolderInfo, m: MailSummary): Item {
        val item = Item(a, m, Kind.REST, draft = f.role == FolderRole.DRAFTS, sent = f.role == FolderRole.SENT)
        return focus.value.items.firstOrNull { it.key == item.key }?.copy(mail = m, sent = item.sent) ?: item
    }

    /** The newest [limit] mails of every folder of [place], newest first, and what went wrong by account id. */
    suspend fun mailsOf(place: Place, limit: Int = PAGE): Pair<List<Item>, Map<String, String>> = withContext(Dispatchers.IO) {
        val results = place.targets.map { (a, f) -> async { a.id to runCatching { client(a).list(f.name, limit).map { itemOf(a, f, it) } } } }.awaitAll()
        results.flatMap { it.second.getOrDefault(emptyList()) }.filter { it.key !in leaving }.sortedByDescending { it.mail.date } to
            results.mapNotNull { (id, r) -> r.exceptionOrNull()?.let { id to why(it, id) } }.toMap()
    }

    /**
     * "Ältere laden": the next [PAGE] mails of every folder of [place] below what is [loaded] of it, newest first. Empty when
     * there is nothing older; a folder that cannot be read throws.
     */
    suspend fun olderOf(place: Place, loaded: List<Item>): List<Item> = withContext(Dispatchers.IO) {
        place.targets.map { (a, f) ->
            async {
                val lowest = loaded.filter { it.account.id == a.id && it.mail.folder == f.name }.minOfOrNull { it.mail.uid } ?: return@async emptyList()
                client(a).listOlder(f.name, lowest, PAGE).map { itemOf(a, f, it) }
            }
        }.awaitAll().flatten().filter { it.key !in leaving }.sortedByDescending { it.mail.date }
    }

    fun setDensity(d: Density) { prefs.density = d; density.value = d }
    fun setTheme(t: String) { prefs.theme = t; theme.value = t }

    /** Asks for the preview texts of [items] that are not known yet, in pieces so that other requests get their turn. */
    fun loadPreviews(items: List<Item>) {
        val missing = synchronized(previewsAsked) { items.filter { previewsAsked.add(it.key) } }
        if (missing.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            for (group in missing.groupBy { Triple(it.account, it.mail.folder, it.mail.validity) }.values) for (part in group.chunked(40)) {
                runCatching { client(part.first().account).previews(part.first().mail.folder, part.map { it.mail.uid }, part.first().mail.validity) }
                    .onSuccess { texts -> previews.update { all -> all + part.associate { it.key to texts[it.mail.uid].orEmpty() } } }
                    // Without the texts the list is still complete; the next look asks again.
                    .onFailure { synchronized(previewsAsked) { part.forEach { previewsAsked.remove(it.key) } } }
            }
        }
    }

    /** Reads the folders of every account, then the numbers of those with a role; the archive shows none (A35). */
    fun loadBoxes() {
        if (boxesJob?.isActive == true) return
        boxesJob = viewModelScope.launch(Dispatchers.IO) {
            active().map { a ->
                async {
                    runCatching { client(a).listFolders() }
                        .onSuccess { list ->
                            boxes.update { it.copy(folders = it.folders + (a.id to list), errors = it.errors - a.id) }
                            countFolders(a, list.filter { it.selectable && it.role != null && it.role != FolderRole.ARCHIVE }.map { it.name })
                        }
                        .onFailure { e -> boxes.update { it.copy(errors = it.errors + (a.id to why(e, a.id))) } }
                }
            }.awaitAll()
        }
    }

    /** Asks for the numbers of [folders] in small pieces, so that they appear one after the other. */
    /** Deletes every mail of the folders of [place] for good (spam, trash); returns how many, and what went wrong. */
    suspend fun emptyPlace(place: Place): Pair<Int, String?> = withContext(Dispatchers.IO) {
        var n = 0
        var failed: String? = null
        place.targets.forEach { (a, f) -> runCatching { n += client(a).empty(f.name) }.onFailure { failed = why(it) } }
        place.targets.forEach { (a, f) -> countFolders(a, listOf(f.name)) }
        n to failed
    }

    suspend fun countFolders(a: Account, folders: List<String>) = withContext(Dispatchers.IO) {
        for (part in folders.chunked(10)) {
            val found = runCatching { client(a).counts(part) }.getOrNull() ?: return@withContext
            boxes.update { st -> st.copy(counts = st.counts + found.mapKeys { "${a.id}/${it.key}" }) }
        }
    }

    override fun onCleared() {
        synchronized(this) { clients.values.forEach { it.close() }; clients.clear() }
    }
}
