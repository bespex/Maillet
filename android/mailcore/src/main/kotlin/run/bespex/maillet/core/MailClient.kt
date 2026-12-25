package run.bespex.maillet.core

import jakarta.mail.FetchProfile
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.Message
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.Session
import jakarta.mail.Store
import jakarta.mail.UIDFolder
import jakarta.mail.internet.ContentType
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeMultipart
import jakarta.mail.util.ByteArrayDataSource
import jakarta.mail.internet.MimePart
import jakarta.mail.internet.MimeUtility
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.protocol.BODY
import org.eclipse.angus.mail.imap.protocol.FetchResponse
import org.eclipse.angus.mail.imap.protocol.IMAPResponse
import org.eclipse.angus.mail.imap.protocol.UID
import org.eclipse.angus.mail.iap.ProtocolException
import java.util.Date
import java.util.Properties

/**
 * One account's mail access over IMAP and SMTP. Blocking, one connection that is opened on first use and
 * again after it dropped; call from a background thread. The state lives on the server (folders, flags).
 */
class MailClient(private val account: AccountSettings, private val trace: java.io.PrintStream? = null) : AutoCloseable {
    private var store: Store? = null

    // ---------------------------------------------------------------- connection

    /** How long to wait between two looks for a copy the service files itself; tests have nothing to wait for. */
    internal var copyWaitMs = 1200L

    /** When the connection was last known to work ([System.nanoTime]). */
    private var alive = 0L

    /** The open connection. Asking whether it still stands costs a round trip to the server: not again within [ALIVE_NANOS]. */
    @Synchronized
    private fun store(): Store {
        store?.takeIf { System.nanoTime() - alive < ALIVE_NANOS || it.isConnected }?.let { alive = System.nanoTime(); return it }
        store?.runCatching { close() }
        forget()
        return openStore(idle = false).also { store = it; alive = System.nanoTime() }
    }

    /** What was remembered of the server for the next reading. */
    private fun forget() { folders = null; known.clear(); knownValidity = -1 }

    /** A fresh connection; the IDLE watcher uses its own, without a read timeout. */
    internal fun openStore(idle: Boolean): Store {
        val protocol = imapProtocol()
        val session = Session.getInstance(imapProps(protocol, idle))
        trace?.let { session.setDebugOut(it); session.debug = true }
        return session.getStore(protocol).also { it.connect(account.imap.host, account.imap.port, account.user, account.password) }
    }

    private fun imapProtocol() = if (account.imap.security == Security.SSL) "imaps" else "imap"

    private fun imapProps(p: String, idle: Boolean) = Properties().apply {
        put("mail.$p.connectiontimeout", "15000")
        if (!idle) put("mail.$p.timeout", "30000")
        put("mail.$p.writetimeout", "30000")
        when (account.imap.security) {
            Security.SSL -> put("mail.$p.ssl.enable", "true")
            Security.STARTTLS -> { put("mail.$p.starttls.enable", "true"); put("mail.$p.starttls.required", "true") }
            Security.NONE -> {}
        }
        if (account.allowInvalidCerts) put("mail.$p.ssl.trust", "*")
        // Mail is never fetched whole when only its head is wanted.
        put("mail.$p.peek", "true")
    }

    /** Connects now if there is no open connection. */
    @Synchronized
    fun connect() { store() }

    /** Opens and closes a connection: tells whether host, port, security and login are right. */
    fun testConnection(): String {
        val s = store()
        return "Connected to ${account.imap.host} as ${account.user} (${s.defaultFolder.list("*").size} folders)"
    }

    /** Connects to the SMTP server and logs in, without sending: tells whether host, port, security and login are right. */
    fun testSmtp(): String {
        val protocol = if (account.smtp.security == Security.SSL) "smtps" else "smtp"
        val session = Session.getInstance(smtpProps(protocol))
        session.getTransport(protocol).use { it.connect(account.smtp.host, account.smtp.port, account.user, account.password) }
        return "Connected to ${account.smtp.host}"
    }

    private fun smtpProps(protocol: String) = Properties().apply {
        put("mail.$protocol.connectiontimeout", "15000")
        put("mail.$protocol.timeout", "30000")
        put("mail.$protocol.writetimeout", "30000")
        put("mail.$protocol.auth", "true")
        when (account.smtp.security) {
            Security.SSL -> put("mail.$protocol.ssl.enable", "true")
            Security.STARTTLS -> { put("mail.$protocol.starttls.enable", "true"); put("mail.$protocol.starttls.required", "true") }
            Security.NONE -> {}
        }
        if (account.allowInvalidCerts) put("mail.$protocol.ssl.trust", "*")
    }

    override fun close() {
        store?.runCatching { close() }
        store = null
        forget()
    }

    // ---------------------------------------------------------------- folders

    @Synchronized
    fun listFolders(): List<FolderInfo> = store().defaultFolder.list("*").mapNotNull { f ->
        val attrs = (f as? IMAPFolder)?.attributes?.toList() ?: emptyList()
        if (FolderRoles.hidden(f.fullName, attrs)) return@mapNotNull null
        val role = roleOf(f.fullName, attrs)
        val selectable = f.type and Folder.HOLDS_MESSAGES != 0
        FolderInfo(f.fullName, role, selectable, runCatching { f.separator }.getOrDefault('/'))
    }

    /** The folder that has [role], or null. Special-use flags win over names. */
    fun folderFor(role: FolderRole): String? = listFolders().firstOrNull { it.role == role && it.selectable }?.name

    @Synchronized
    fun ensureFolder(name: String) {
        folders = null
        val f = store().getFolder(name)
        if (!f.exists() && !f.create(Folder.HOLDS_MESSAGES)) error("Cannot create folder '$name'")
        runCatching { f.isSubscribed = true }
    }

    /**
     * The folder called [name]: by full path, else by its last name part (so "Tasks" also finds "Folders/Tasks"); with
     * [create] it is made on first use (Proton Mail Bridge only allows own folders below "Folders"). Same rules as the desktop.
     */
    @Synchronized
    fun resolveFolder(name: String, create: Boolean): String? {
        val all = store().defaultFolder.list("*").filter { it.type and Folder.HOLDS_MESSAGES != 0 }
        val wanted = name.lowercase()
        all.firstOrNull { it.fullName.lowercase() == wanted }?.let { return it.fullName }
        all.firstOrNull { it.name.lowercase() == wanted }?.let { return it.fullName }
        if (!create) return null
        val top = store().getFolder(name)
        if (top.exists() || runCatching { top.create(Folder.HOLDS_MESSAGES) }.getOrDefault(false)) return name
        val parent = store().defaultFolder.list("*").firstOrNull { it.fullName.equals("Folders", ignoreCase = true) }
            ?: throw IllegalStateException("Cannot create folder '$name'")
        val full = "${parent.fullName}${parent.separator}$name"
        check(store().getFolder(full).create(Folder.HOLDS_MESSAGES)) { "Cannot create folder '$full'" }
        return full
    }

    /** The subfolder [child] of [parent] (full name), created on request. */
    @Synchronized
    fun resolveChild(parent: String, child: String, create: Boolean): String? {
        val p = store().getFolder(parent)
        val full = "$parent${p.separator}$child"
        val f = store().getFolder(full)
        if (f.exists()) return full
        if (!create) return null
        check(f.create(Folder.HOLDS_MESSAGES)) { "Cannot create folder '$full'" }
        return full
    }

    /**
     * Where "done" goes: the folder [chosen] in the account (created if need be), else the one the server
     * marks as archive (Gmail: "All Mail"), else one named like it, else "Archive" is created.
     */
    fun archiveFolder(chosen: String = ""): String {
        if (chosen.isNotBlank()) return chosen.trim().also(::ensureFolder)
        folderFor(FolderRole.ARCHIVE)?.let { return it }
        runCatching { ensureFolder("Archive") }
            .onFailure { throw IllegalStateException("No archive folder found on the server and \"Archive\" cannot be created – choose the archive folder in the account settings", it) }
        return "Archive"
    }

    // ---------------------------------------------------------------- reading

    /** The newest [limit] mails of [folder], newest first. */
    @Synchronized
    fun list(folder: String, limit: Int = 50): List<MailSummary> = withFolder(folder, Folder.READ_ONLY) { f ->
        val count = f.messageCount
        if (count == 0) return@withFolder emptyList()
        val messages = f.getMessages(maxOf(1, count - limit + 1), count)
        f.fetch(messages, summaryProfile())
        messages.reversed().map { summarize(f, it) }
    }

    // ---------------------------------------------------------------- the main page

    /** The inbox as "Im Blick" shows it: the newest [mails], the starred ones, the old inbox, and how many of either are not among them. */
    class Inbox(val mails: List<MailSummary>, val kept: List<MailSummary>, val older: List<MailSummary>, val hidden: Int, val unloaded: Int)

    /** What waits elsewhere: the newest [drafts], [waiting] for an answer (in [sent] and the old wait folder), [tasks] of the old task folder, UIDs of the [nudges]. */
    class FollowUps(val sent: String?, val waiting: List<MailSummary>, val tasks: List<MailSummary>, val nudges: Set<Long>, val drafts: List<MailSummary> = emptyList())

    /** Mails of the inbox by UID, valid for [knownValidity]: what a mail says does not change, only its flags are asked for again. */
    private val known = HashMap<Long, MailSummary>()
    private var knownValidity = -1L

    /** The folders by full name with their role, and when they were read; gone with the connection. */
    private var folders: Pair<Long, List<FolderInfo>>? = null

    /**
     * Reads the inbox for the main page, opening it once. Without [cut] the newest [limit] mails, with it the ones since then
     * (the older ones are only counted, and listed on request: [withOlder]). The same answers as [list], [listFrom], [count],
     * [countOld], [listBefore] and [listFlagged] one after the other, with far fewer round trips.
     */
    @Synchronized
    fun inbox(cut: Date? = null, withOlder: Boolean = false, limit: Int = 200): Inbox = withFolder("INBOX", Folder.READ_ONLY) { f ->
        if (f.uidValidity != knownValidity) { known.clear(); knownValidity = f.uidValidity }
        val total = f.messageCount
        if (total == 0) { known.clear(); return@withFolder Inbox(emptyList(), emptyList(), emptyList(), 0, 0) }
        val star = jakarta.mail.search.FlagTerm(Flags(Flags.Flag.FLAGGED), true)
        fun newest(found: Array<Message>, n: Int) = found.sortedBy { it.messageNumber }.takeLast(n)
        val messages = if (cut == null) f.getMessages(maxOf(1, total - limit + 1), total).toList()
        else newest(f.search(jakarta.mail.search.ReceivedDateTerm(jakarta.mail.search.ComparisonTerm.GE, cut)), limit)
        val old = if (cut == null) emptyList() else newest(f.search(oldTerm(cut)), Int.MAX_VALUE)
        // With the whole inbox at hand its stars are known without a search.
        val starred = if (messages.size == total) null else newest(f.search(star), 100)
        val older = if (withOlder) old.takeLast(100) else emptyList()
        val byNumber = summaries(f, (messages + starred.orEmpty() + older).distinctBy { it.messageNumber })
        fun of(list: List<Message>) = list.reversed().mapNotNull { byNumber[it.messageNumber] }
        val mails = of(messages)
        Inbox(mails, if (starred == null) mails.filter { it.flagged }.take(100) else of(starred), of(older), old.size, if (cut == null) total - messages.size else 0)
    }

    /** The mails of the open inbox by message number: whole for those not seen before, only the flags for the others. */
    private fun summaries(f: IMAPFolder, messages: List<Message>): Map<Int, MailSummary> {
        if (messages.isEmpty()) return emptyMap()
        val fresh = if (known.isEmpty()) messages else {
            f.fetch(messages.toTypedArray(), FetchProfile().apply { add(FetchProfile.Item.FLAGS); add(UIDFolder.FetchProfileItem.UID) })
            messages.filter { f.getUID(it) !in known }
        }
        if (fresh.isNotEmpty()) f.fetch(fresh.toTypedArray(), summaryProfile())
        val isFresh = fresh.mapTo(HashSet()) { it.messageNumber }
        val out = messages.associate { m ->
            m.messageNumber to if (m.messageNumber in isFresh) summarize(f, m)
            else known.getValue(f.getUID(m)).copy(seen = m.isSet(Flags.Flag.SEEN), flagged = m.isSet(Flags.Flag.FLAGGED))
        }
        known.clear()
        out.values.associateByTo(known) { it.uid }
        return out
    }

    /**
     * Reads what waits outside the inbox: the starred mails of the sent folder and the old folders [waitFolder] and [taskFolder],
     * where there are any. The list of folders is read once and kept for [FOLDERS_NANOS].
     */
    @Synchronized
    fun followUps(waitFolder: String, taskFolder: String): FollowUps {
        val all = (folders?.takeIf { System.nanoTime() - it.first < FOLDERS_NANOS }?.second ?: listFolders().also { folders = System.nanoTime() to it }).filter { it.selectable }
        fun named(name: String) = all.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: all.firstOrNull { it.name.substringAfterLast(it.separator).equals(name, ignoreCase = true) }
        val sent = all.firstOrNull { it.role == FolderRole.SENT }?.name
        val nudges = HashSet<Long>()
        val starred = if (sent == null) emptyList() else withFolder(sent, Folder.READ_ONLY) { f ->
            val found = f.search(jakarta.mail.search.FlagTerm(Flags(Flags.Flag.FLAGGED), true)).sortedBy { it.messageNumber }.takeLast(50).toTypedArray()
            if (found.isEmpty()) return@withFolder emptyList()
            f.fetch(found, summaryProfile())
            found.reversed().map { summarize(f, it) }.onEach { w ->
                // It answers a mail of one's own in the same folder: a nudge.
                val id = w.inReplyTo?.trim()?.trim('<', '>') ?: return@onEach
                if (runCatching { f.search(jakarta.mail.search.HeaderTerm("Message-ID", id)).isNotEmpty() }.getOrDefault(false)) nudges += w.uid
            }
        }
        val waiting = starred + (named(waitFolder)?.let { list(it.name, 50) } ?: emptyList())
        val drafts = all.firstOrNull { it.role == FolderRole.DRAFTS }?.let { list(it.name, 50) } ?: emptyList()
        return FollowUps(sent, waiting, named(taskFolder)?.let { list(it.name, 100) } ?: emptyList(), nudges, drafts)
    }

    /** Before [before], without a star, not deleted: the old inbox. */
    private fun oldTerm(before: Date) = jakarta.mail.search.AndTerm(
        arrayOf(
            jakarta.mail.search.ReceivedDateTerm(jakarta.mail.search.ComparisonTerm.LT, before),
            jakarta.mail.search.FlagTerm(Flags(Flags.Flag.FLAGGED), false),
            jakarta.mail.search.FlagTerm(Flags(Flags.Flag.DELETED), false),
        ),
    )

    /** The starred mails of [folder] (`\\Flagged`), newest first (at most [limit]): "Gemerkt". */
    @Synchronized
    fun listFlagged(folder: String, limit: Int = 100): List<MailSummary> = withFolder(folder, Folder.READ_ONLY) { f ->
        val found = f.search(jakarta.mail.search.FlagTerm(Flags(Flags.Flag.FLAGGED), true))
        val messages = found.sortedBy { it.messageNumber }.takeLast(limit).toTypedArray()
        if (messages.isEmpty()) return@withFolder emptyList()
        f.fetch(messages, summaryProfile())
        messages.reversed().map { summarize(f, it) }
    }

    /**
     * The next [limit] mails of [folder] below the UID [beforeUid], newest first: what "load older" asks for. Found by the place
     * of that mail in the folder; if it is gone meanwhile, by the UIDs below it.
     */
    @Synchronized
    fun listOlder(folder: String, beforeUid: Long, limit: Int = 100): List<MailSummary> = withFolder(folder, Folder.READ_ONLY) { f ->
        if (beforeUid <= 1) return@withFolder emptyList()
        val anchor = f.getMessageByUID(beforeUid)
        val messages = if (anchor != null) {
            val last = anchor.messageNumber - 1
            if (last < 1) return@withFolder emptyList()
            f.getMessages(maxOf(1, last - limit + 1), last)
        } else f.getMessagesByUID(1, beforeUid - 1).filterNotNull().sortedBy { it.messageNumber }.takeLast(limit).toTypedArray()
        if (messages.isEmpty()) return@withFolder emptyList()
        f.fetch(messages, summaryProfile())
        messages.reversed().map { summarize(f, it) }
    }

    /**
     * Mails of [folder] whose subject, sender or recipients (To, Cc) contain [text], newest first (at most [limit]). With
     * [inText] the text of the mails is searched too, which some servers take long for: asked for on its own.
     */
    @Synchronized
    fun search(folder: String, text: String, limit: Int = 30, inText: Boolean = false): List<MailSummary> = withFolder(folder, Folder.READ_ONLY) { f ->
        // Plain searches instead of one OR: every server understands them. The subject must answer; a kind of search a server
        // refuses (GreenMail: FROM) is left out.
        val more = listOfNotNull(
            jakarta.mail.search.FromStringTerm(text),
            jakarta.mail.search.RecipientStringTerm(Message.RecipientType.TO, text),
            jakarta.mail.search.RecipientStringTerm(Message.RecipientType.CC, text),
            if (inText) jakarta.mail.search.BodyTerm(text) else null,
        )
        val found = (f.search(jakarta.mail.search.SubjectTerm(text)).toList() + more.flatMap { t -> runCatching { f.search(t).toList() }.getOrDefault(emptyList()) })
            .distinctBy { it.messageNumber }
        val messages = found.sortedBy { it.messageNumber }.takeLast(limit).toTypedArray()
        if (messages.isEmpty()) return@withFolder emptyList()
        f.fetch(messages, summaryProfile())
        messages.reversed().map { summarize(f, it) }
    }

    /** How many mails [folder] holds. */
    @Synchronized
    fun count(folder: String): Int = withFolder(folder, Folder.READ_ONLY) { it.messageCount }

    /** The numbers of [folders], asked for without opening them (`STATUS`); a folder the server does not answer for is left out. */
    @Synchronized
    fun counts(folders: List<String>): Map<String, FolderCount> = folders.mapNotNull { name ->
        val f = store().getFolder(name)
        // Both numbers come with one answer of the server.
        runCatching { FolderCount(f.messageCount, f.unreadMessageCount.coerceAtLeast(0)) }.getOrNull()?.takeIf { it.total >= 0 }?.let { name to it }
    }.toMap()

    /**
     * The beginning of the text of the mails [uids] of [folder], by UID. Reads only the first bytes of the text part, many mails with
     * one command, and leaves them unread. A mail without text is missing in the answer.
     */
    @Synchronized
    fun previews(folder: String, uids: List<Long>, validity: Long? = null): Map<Long, String> = withFolder(folder, Folder.READ_ONLY, validity) { f ->
        val messages = f.getMessagesByUID(uids.toLongArray()).filterNotNull().toTypedArray()
        if (messages.isEmpty()) return@withFolder emptyMap()
        f.fetch(messages, FetchProfile().apply { add(FetchProfile.Item.CONTENT_INFO); add(UIDFolder.FetchProfileItem.UID) })
        val spots = messages.mapNotNull { m -> runCatching { textSpot(m) }.getOrNull()?.let { f.getUID(m) to it } }.toMap()
        val out = HashMap<Long, String>()
        for ((where, group) in spots.entries.groupBy { it.value.section to it.value.html }) {
            val (section, html) = where
            // HTML starts with styles that are no text: read further.
            val size = if (html) 12288 else 1024
            val answers = f.doCommand { p ->
                val r = p.command("UID FETCH ${group.joinToString(",") { it.key.toString() }} (UID BODY.PEEK[$section]<0.$size>)", null)
                p.notifyResponseHandlers(r)
                p.handleResult(r.last())
                r
            } as Array<*>
            for (r in answers.filterIsInstance<FetchResponse>()) {
                val uid = r.getItem(UID::class.java)?.uid ?: continue
                val bytes = r.getItem(BODY::class.java)?.byteArray?.newBytes ?: continue
                val spot = spots[uid] ?: continue
                Preview.of(bytes, spot.encoding, spot.charset, html).takeIf { it.isNotEmpty() }?.let { out[uid] = it }
            }
        }
        out
    }

    /** Which of the mails [uids] of [folder] still wait for a decision: there, unread and without a star. */
    @Synchronized
    fun undecided(folder: String, uids: Set<Long>): Set<Long> = if (uids.isEmpty()) emptySet() else withFolder(folder, Folder.READ_ONLY) { undecided(it, uids) }

    /** The same over a folder that is open already; asks the server, whatever this side remembers of the mails. */
    internal fun undecided(f: IMAPFolder, uids: Set<Long>): Set<Long> {
        val out = HashSet<Long>()
        f.doCommand { p ->
            val r = p.command("UID SEARCH UID ${uids.sorted().joinToString(",")} UNSEEN UNFLAGGED UNDELETED", null)
            // Without a clear answer nothing may count as decided.
            if (!r.last().isOK) throw ProtocolException("UID SEARCH refused")
            for (i in r.indices) {
                val a = r[i] as? IMAPResponse ?: continue
                if (!a.keyEquals("SEARCH")) continue
                while (true) { val n = a.readLong(); if (n == -1L) break; out += n }
                r[i] = null
            }
            p.notifyResponseHandlers(r)
            null
        }
        return out intersect uids
    }

    /** Where the text of a mail stands: its IMAP section and how it is written. */
    private class TextSpot(val section: String, val html: Boolean, val encoding: String?, val charset: String?)

    /** The plain text of [root], else its HTML; attachments are no text. Reads only the structure, which is already fetched. */
    private fun textSpot(root: Part): TextSpot? {
        var html: TextSpot? = null
        fun find(p: Part, path: String): TextSpot? {
            if (p.isMimeType("multipart/*")) {
                val mp = p.content as Multipart
                for (i in 0 until mp.count) find(mp.getBodyPart(i), if (path.isEmpty()) "${i + 1}" else "$path.${i + 1}")?.let { return it }
                return null
            }
            if (Part.ATTACHMENT.equals(p.disposition, ignoreCase = true) || p.fileName != null) return null
            val isHtml = p.isMimeType("text/html")
            if (!isHtml && !p.isMimeType("text/plain")) return null
            val charset = runCatching { ContentType(p.contentType).getParameter("charset") }.getOrNull()
            val spot = TextSpot(path.ifEmpty { "1" }, isHtml, (p as? MimePart)?.encoding, charset)
            if (!isHtml) return spot
            if (html == null) html = spot
            return null
        }
        return find(root, "") ?: html
    }

    /** Mails received on or after [from], newest first (at most [limit]): what is in view when an old inbox is cut off. */
    @Synchronized
    fun listFrom(folder: String, from: Date, limit: Int = 200): List<MailSummary> = withFolder(folder, Folder.READ_ONLY) { f ->
        val found = f.search(jakarta.mail.search.ReceivedDateTerm(jakarta.mail.search.ComparisonTerm.GE, from))
        val messages = found.sortedBy { it.messageNumber }.takeLast(limit).toTypedArray()
        if (messages.isEmpty()) return@withFolder emptyList()
        f.fetch(messages, summaryProfile())
        messages.reversed().map { summarize(f, it) }
    }

    /** The UIDs of the mails of [folder] that came before [before] and carry no star, not deleted: the old inbox. Oldest first. */
    @Synchronized
    fun oldUids(folder: String, before: Date): List<Long> = withFolder(folder, Folder.READ_ONLY) { f ->
        val found = f.search(oldTerm(before)).sortedBy { it.messageNumber }.toTypedArray()
        if (found.isEmpty()) return@withFolder emptyList()
        f.fetch(found, FetchProfile().apply { add(UIDFolder.FetchProfileItem.UID) })
        found.map { f.getUID(it) }
    }

    /** How many mails of [folder] came before [before], without a star and not deleted (see [oldUids]); asks only for the number. */
    @Synchronized
    fun countOld(folder: String, before: Date): Int = withFolder(folder, Folder.READ_ONLY) { f ->
        f.search(
            jakarta.mail.search.AndTerm(
                arrayOf(
                    jakarta.mail.search.ReceivedDateTerm(jakarta.mail.search.ComparisonTerm.LT, before),
                    jakarta.mail.search.FlagTerm(Flags(Flags.Flag.FLAGGED), false),
                    jakarta.mail.search.FlagTerm(Flags(Flags.Flag.DELETED), false),
                ),
            ),
        ).size
    }

    /** The newest [limit] mails of [folder] that came before [before] and carry no star (the old inbox, to look at it). */
    @Synchronized
    fun listBefore(folder: String, before: Date, limit: Int = 100): List<MailSummary> = withFolder(folder, Folder.READ_ONLY) { f ->
        val term = jakarta.mail.search.AndTerm(
            jakarta.mail.search.ReceivedDateTerm(jakarta.mail.search.ComparisonTerm.LT, before),
            jakarta.mail.search.FlagTerm(Flags(Flags.Flag.FLAGGED), false),
        )
        val messages = f.search(term).sortedBy { it.messageNumber }.takeLast(limit).toTypedArray()
        if (messages.isEmpty()) return@withFolder emptyList()
        f.fetch(messages, summaryProfile())
        messages.reversed().map { summarize(f, it) }
    }

    /**
     * Moves many mails at once, as one step of a tidy-up: read state and stars stay as they are. Returns the `Message-ID`s
     * of what was moved (a mail without one cannot be brought back), so that the step can be undone.
     */
    @Synchronized
    fun moveMany(folder: String, uids: List<Long>, target: String, validity: Long? = null): List<String> {
        if (uids.isEmpty()) return emptyList()
        ensureFolder(target)
        return withFolder(folder, Folder.READ_WRITE, validity) { f ->
            val messages = f.getMessagesByUID(uids.toLongArray()).filterNotNull().toTypedArray()
            if (messages.isEmpty()) return@withFolder emptyList()
            val profile = FetchProfile().apply { add("Message-ID") }
            f.fetch(messages, profile)
            val ids = messages.mapNotNull { (it as MimeMessage).getHeader("Message-ID")?.firstOrNull()?.trim()?.trim('<', '>') }
            val dest = store().getFolder(target)
            val imap = store() as org.eclipse.angus.mail.imap.IMAPStore
            if (imap.hasCapability("MOVE")) {
                f.moveMessages(messages, dest)
            } else {
                f.copyMessages(messages, dest)
                messages.forEach { it.setFlag(Flags.Flag.DELETED, true) }
                if (imap.hasCapability("UIDPLUS")) f.expunge(messages) else f.expunge()
            }
            ids
        }
    }

    /**
     * Deletes every mail of [folder] for good ("Spam leeren", "Papierkorb leeren"): all are marked deleted and expunged. Mail that
     * arrives meanwhile is not marked and stays. Returns how many were deleted.
     */
    @Synchronized
    fun empty(folder: String): Int = withFolder(folder, Folder.READ_WRITE) { f ->
        val messages = f.messages
        if (messages.isEmpty()) return@withFolder 0
        f.setFlags(messages, Flags(Flags.Flag.DELETED), true)
        f.expunge()
        messages.size
    }

    /** Brings back what [moveMany] moved: each mail is found in [from] by its `Message-ID` and put into [to] again, untouched. Returns how many came back. */
    fun moveBack(from: String, to: String, messageIds: List<String>): Int {
        var back = 0
        for (id in messageIds) {
            val uid = findByMessageId(from, id) ?: continue
            move(from, uid, to, markSeen = false)
            back++
        }
        return back
    }

    /** Mails that arrived in the last [days] days, newest first (at most [limit]). */
    @Synchronized
    fun listSince(folder: String, days: Int, limit: Int = 200): List<MailSummary> = withFolder(folder, Folder.READ_ONLY) { f ->
        val from = Date(System.currentTimeMillis() - days * 86_400_000L)
        val found = f.search(jakarta.mail.search.ReceivedDateTerm(jakarta.mail.search.ComparisonTerm.GE, from))
        val messages = found.sortedBy { it.messageNumber }.takeLast(limit).toTypedArray()
        if (messages.isEmpty()) return@withFolder emptyList()
        f.fetch(messages, summaryProfile())
        messages.reversed().map { summarize(f, it) }
    }

    /** The one mail [uid] of [folder] as lists show it; null when it is not there (any more). */
    @Synchronized
    fun summary(folder: String, uid: Long): MailSummary? = withFolder(folder, Folder.READ_ONLY) { f ->
        val m = f.getMessageByUID(uid) ?: return@withFolder null
        f.fetch(arrayOf(m), summaryProfile())
        if (m.isSet(Flags.Flag.DELETED)) null else summarize(f, m)
    }

    @Synchronized
    fun read(folder: String, uid: Long, validity: Long? = null): MailBody = withFolder(folder, Folder.READ_ONLY, validity) { f ->
        val m = f.getMessageByUID(uid) ?: throw MailGone(folder, uid)
        val parts = collect(m)
        MailBody(
            text = parts.text,
            html = parts.html,
            attachments = parts.attachments.mapIndexed { i, p ->
                Attachment(decodeName(p.fileName) ?: "attachment-${i + 1}", p.contentType.substringBefore(';').trim(), p.size, i)
            },
            invite = runCatching { calendarPart(m)?.inputStream?.use { Invite.parse(it.readBytes()) } }.getOrNull(),
        )
    }

    @Synchronized
    fun readAttachment(folder: String, uid: Long, partIndex: Int, validity: Long? = null): ByteArray = withFolder(folder, Folder.READ_ONLY, validity) { f ->
        val m = f.getMessageByUID(uid) ?: throw MailGone(folder, uid)
        collect(m).attachments[partIndex].inputStream.use { it.readBytes() }
    }

    // ---------------------------------------------------------------- actions

    @Synchronized
    fun setSeen(folder: String, uid: Long, seen: Boolean, validity: Long? = null) = withFolder(folder, Folder.READ_WRITE, validity) { f ->
        f.getMessageByUID(uid)?.setFlag(Flags.Flag.SEEN, seen)
    }

    /** Stars a mail ("Gemerkt") or takes the star away. */
    @Synchronized
    fun setFlagged(folder: String, uid: Long, flagged: Boolean, validity: Long? = null) = withFolder(folder, Folder.READ_WRITE, validity) { f ->
        f.getMessageByUID(uid)?.setFlag(Flags.Flag.FLAGGED, flagged)
    }

    /**
     * Moves a mail; a server without MOVE gets copy, delete and expunge. A mail that leaves the folder has been dealt with: read.
     * With [flagged] the star is set or taken away on the way (a mail that is done loses its star).
     */
    @Synchronized
    fun move(folder: String, uid: Long, target: String, markSeen: Boolean = true, flagged: Boolean? = null, validity: Long? = null) {
        ensureFolder(target)
        withFolder(folder, Folder.READ_WRITE, validity) { f ->
            val m = f.getMessageByUID(uid) ?: throw MailGone(folder, uid)
            if (markSeen) m.setFlag(Flags.Flag.SEEN, true)
            if (flagged != null) m.setFlag(Flags.Flag.FLAGGED, flagged)
            val dest = store().getFolder(target)
            val imap = store() as org.eclipse.angus.mail.imap.IMAPStore
            if (imap.hasCapability("MOVE")) {
                f.moveMessages(arrayOf(m), dest)
            } else {
                f.copyMessages(arrayOf(m), dest)
                m.setFlag(Flags.Flag.DELETED, true)
                if (imap.hasCapability("UIDPLUS")) f.expunge(arrayOf(m)) else f.expunge()
            }
        }
    }

    /** Finds a mail by its `Message-ID` (its UID belongs to one folder; e.g. to undo a move). */
    @Synchronized
    fun findByMessageId(folder: String, messageId: String): Long? = withFolder(folder, Folder.READ_ONLY) { f ->
        val id = messageId.trim().trim('<', '>')
        f.search(jakarta.mail.search.HeaderTerm("Message-ID", id)).maxOfOrNull { f.getUID(it) }
    }

    // ---------------------------------------------------------------- sending

    /**
     * Sends through SMTP and keeps a copy in the sent folder; a service that files sent mail itself (Gmail) gets no second one.
     * With [flagCopy] the copy gets the star ("Wartet auf Antwort"): it is flagged on the way in; if the service files it
     * itself ([saveCopy] false), the copy is looked for by its `Message-ID` for a short while and starred when it shows up.
     * Returns the `Message-ID` of the mail sent.
     */
    fun send(out: Outgoing, saveCopy: Boolean = true, extraCopy: String? = null, flagCopy: Boolean = false): String {
        val protocol = if (account.smtp.security == Security.SSL) "smtps" else "smtp"
        val msg = build(out, Session.getInstance(smtpProps(protocol)))
        Session.getInstance(smtpProps(protocol)).getTransport(protocol).use { t ->
            t.connect(account.smtp.host, account.smtp.port, account.user, account.password)
            msg.saveChanges()
            t.sendMessage(msg, msg.allRecipients)
        }
        if (saveCopy) runCatching { fileSentCopy(msg, flagCopy) }.onFailure { throw CopyFailed(msg.messageID, it) }
        else if (flagCopy) runCatching { flagSentCopy(msg.messageID) }
        if (extraCopy != null) runCatching { appendTo(extraCopy, msg, seen = true) }.onFailure { throw CopyFailed(msg.messageID, it) }
        return msg.messageID
    }

    private fun build(out: Outgoing, session: Session) = MimeMessage(session).apply {
        setFrom(InternetAddress(account.address, account.displayName.ifBlank { null }, "UTF-8"))
        if (out.to.isNotEmpty()) setRecipients(Message.RecipientType.TO, out.to.map { InternetAddress(it, true) }.toTypedArray())
        if (out.cc.isNotEmpty()) setRecipients(Message.RecipientType.CC, out.cc.map { InternetAddress(it, true) }.toTypedArray())
        // SMTP leaves the Bcc header out of what goes over the wire; the copy in "Gesendet" and drafts keep it.
        if (out.bcc.isNotEmpty()) setRecipients(Message.RecipientType.BCC, out.bcc.map { InternetAddress(it, true) }.toTypedArray())
        setSubject(out.subject, "UTF-8")
        sentDate = Date()
        if (out.attachments.isEmpty()) setText(out.text, "UTF-8")
        else setContent(MimeMultipart("mixed").apply {
            addBodyPart(MimeBodyPart().apply { setText(out.text, "UTF-8") })
            out.attachments.forEach { a ->
                addBodyPart(MimeBodyPart().apply {
                    dataHandler = jakarta.activation.DataHandler(ByteArrayDataSource(a.data, a.type.ifBlank { "application/octet-stream" }))
                    fileName = a.name
                    disposition = Part.ATTACHMENT
                })
            }
        })
        out.inReplyTo?.let { setHeader("In-Reply-To", bracket(it)) }
        val refs = (out.references + listOfNotNull(out.inReplyTo)).map(::bracket).distinct()
        if (refs.isNotEmpty()) setHeader("References", refs.joinToString(" "))
    }

    /** Puts an unfinished mail into the drafts folder (it can be written on, or taken for safekeeping while a send waits). Returns the folder and UID. */
    @Synchronized
    fun saveDraft(out: Outgoing): Pair<String, Long?> {
        val msg = build(out, Session.getInstance(smtpProps("smtp")))
        msg.saveChanges()
        val name = folderFor(FolderRole.DRAFTS) ?: "Drafts".also(::ensureFolder)
        msg.setFlag(Flags.Flag.DRAFT, true)
        appendTo(name, msg, seen = true)
        return name to findByMessageId(name, msg.messageID)
    }

    /** Removes a mail for good (a draft that has been sent or discarded); with Gmail it goes to the trash, see [gmailTrash]. */
    @Synchronized
    fun delete(folder: String, uid: Long, validity: Long? = null) {
        val trash = gmailTrash(folder)
        withFolder(folder, Folder.READ_WRITE, validity) { f ->
            val m = f.getMessageByUID(uid) ?: return@withFolder
            if (trash != null) f.moveMessages(arrayOf(m), store().getFolder(trash))
            else { m.setFlag(Flags.Flag.DELETED, true); f.expunge(arrayOf(m)) }
        }
    }

    /**
     * The trash of a Gmail account, null anywhere else. Gmail has labels, not folders: a mail expunged from one stays in "All
     * Mail" for ever. Only from the trash does it go away (after 30 days). A draft and the mail sent from it are two mails here
     * (each is built with a `Message-ID` of its own), so the sent one is not touched.
     */
    private fun gmailTrash(folder: String): String? =
        if ((store() as org.eclipse.angus.mail.imap.IMAPStore).hasCapability("X-GM-EXT-1")) folderFor(FolderRole.TRASH)?.takeIf { it != folder } else null

    /** Reads a draft back into something that can be edited. */
    @Synchronized
    fun readDraft(folder: String, uid: Long, validity: Long? = null): Outgoing = withFolder(folder, Folder.READ_ONLY, validity) { f ->
        val m = f.getMessageByUID(uid) as? MimeMessage ?: throw MailGone(folder, uid)
        fun list(t: Message.RecipientType) = (m.getRecipients(t) ?: emptyArray()).map { (it as InternetAddress).address }
        Outgoing(
            to = list(Message.RecipientType.TO), cc = list(Message.RecipientType.CC), bcc = list(Message.RecipientType.BCC), subject = m.subject ?: "",
            text = collect(m).text ?: "", inReplyTo = m.getHeader("In-Reply-To")?.firstOrNull()?.trim('<', '>', ' '),
            references = m.getHeader("References")?.firstOrNull()?.split(Regex("\\s+"))?.map { it.trim('<', '>') }?.filter { it.isNotEmpty() } ?: emptyList(),
            attachments = enclosures(m),
        )
    }

    /** The files of a mail with their content, to send them along when it is forwarded. */
    @Synchronized
    fun attachmentsOf(folder: String, uid: Long, validity: Long? = null): List<Enclosure> = withFolder(folder, Folder.READ_ONLY, validity) { f ->
        (f.getMessageByUID(uid) as? MimeMessage)?.let(::enclosures) ?: emptyList()
    }

    /** The files of a mail with their content, so that a draft keeps them when it is written on. */
    private fun enclosures(p: Part): List<Enclosure> = when {
        p.isMimeType("multipart/*") -> (p.content as Multipart).let { mp -> (0 until mp.count).flatMap { enclosures(mp.getBodyPart(it)) } }
        Part.ATTACHMENT.equals(p.disposition, ignoreCase = true) || p.fileName != null ->
            listOf(Enclosure(decodeName(p.fileName) ?: "file", runCatching { ContentType(p.contentType).baseType }.getOrDefault("application/octet-stream"), p.inputStream.use { it.readBytes() }))
        else -> emptyList()
    }

    /** The mail is not in the folder (any more). */
    class MailGone(folder: String, uid: Long) : IllegalStateException("No mail with UID $uid in $folder")

    /** The server gave the mails of the folder new numbers: the ones at hand mean other mails now, so nothing was done. */
    class Renumbered(folder: String) : IllegalStateException("The mails of $folder have new numbers")

    /** The mail went out, but its copy in the sent folder could not be written. */
    class CopyFailed(val messageId: String, cause: Throwable) : Exception("Sent, but the copy in the sent folder failed: ${cause.message}", cause)

    /**
     * Looks a short while for a copy the service filed by itself (by `Message-ID`, as the desktop does) and only stars it if
     * asked to; else the copy is written. A search that fails counts as "not there": better two copies than none.
     */
    internal fun fileSentCopy(msg: MimeMessage, flagged: Boolean, tries: Int = 3, waitMs: Long = copyWaitMs) {
        val sent = folderFor(FolderRole.SENT) ?: "Sent".also(::ensureFolder)
        repeat(tries) { attempt ->
            if (attempt > 0) Thread.sleep(waitMs)
            val filed = runCatching { findByMessageId(sent, msg.messageID) }.getOrNull()
            if (filed != null) {
                if (flagged) setFlagged(sent, filed, true)
                return
            }
        }
        appendTo(sent, msg, seen = true, flagged = flagged)
    }

    /** Waits a little for a copy that the service files itself and stars it. True when it was found. */
    fun flagSentCopy(messageId: String, tries: Int = 6, waitMs: Long = 2000): Boolean {
        val sent = folderFor(FolderRole.SENT) ?: return false
        repeat(tries) {
            Thread.sleep(waitMs)
            findByMessageId(sent, messageId)?.let { setFlagged(sent, it, true); return true }
        }
        return false
    }

    @Synchronized
    private fun appendTo(name: String, msg: MimeMessage, seen: Boolean, flagged: Boolean = false) {
        if (seen) msg.setFlag(Flags.Flag.SEEN, true)
        if (flagged) msg.setFlag(Flags.Flag.FLAGGED, true)
        store().getFolder(name).appendMessages(arrayOf(msg))
    }

    // ---------------------------------------------------------------- shared settings (A61)

    @Volatile private var settingsFolder: String? = null

    /**
     * A short mark of the folder "Maillet" that changes whenever a settings mail is written or deleted there: UIDVALIDITY,
     * UIDNEXT and the number of mails, from one STATUS command, without opening the folder. "none" while there is no folder.
     */
    @Synchronized
    fun settingsMark(): String {
        val name = settingsFolder ?: resolveFolder(SharedSettings.FOLDER, false)?.also { settingsFolder = it } ?: return "none"
        val folder = store().getFolder(name) as IMAPFolder
        val st = runCatching {
            folder.doCommand { p -> p.status(name, arrayOf("MESSAGES", "UIDNEXT", "UIDVALIDITY")) } as org.eclipse.angus.mail.imap.protocol.Status
        }.getOrElse { settingsFolder = null; throw it }
        return "${st.uidvalidity}:${st.uidnext}:${st.total}"
    }

    /** The settings mails of [scope] in the folder "Maillet": UID and the text of their JSON attachment. */
    @Synchronized
    fun readSettings(scope: String): List<Pair<Long, String>> {
        val folder = resolveFolder(SharedSettings.FOLDER, false) ?: return emptyList()
        return withFolder(folder, Folder.READ_ONLY) { f ->
            val msgs = f.messages
            f.fetch(msgs, FetchProfile().apply { add(UIDFolder.FetchProfileItem.UID); add(SharedSettings.HEADER) })
            msgs.filter { !it.isSet(Flags.Flag.DELETED) && it.getHeader(SharedSettings.HEADER)?.firstOrNull()?.trim() == scope }
                .mapNotNull { m -> settingsText(m)?.let { f.getUID(m) to it } }
        }
    }

    private fun settingsText(p: Part): String? {
        if (p.isMimeType("multipart/*")) {
            val mp = p.content as Multipart
            for (i in 0 until mp.count) settingsText(mp.getBodyPart(i))?.let { return it }
            return null
        }
        if (p.fileName == SharedSettings.FILE || p.isMimeType("application/json")) return p.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
        return null
    }

    /** Stores a settings mail of [scope] in the folder "Maillet" (made if missing), read, from and to the account itself. */
    @Synchronized
    fun appendSettings(scope: String, subject: String, note: String, json: String) {
        val folder = resolveFolder(SharedSettings.FOLDER, true) ?: error("Cannot create folder '${SharedSettings.FOLDER}'")
        val me = InternetAddress(account.address.ifBlank { account.user }, "Maillet", "UTF-8")
        val msg = MimeMessage(Session.getInstance(Properties())).apply {
            setFrom(me); setRecipient(Message.RecipientType.TO, me)
            setSubject(subject, "UTF-8"); sentDate = Date()
            setHeader(SharedSettings.HEADER, scope)
            setContent(MimeMultipart().apply {
                addBodyPart(MimeBodyPart().apply { setText(note, "UTF-8") })
                addBodyPart(MimeBodyPart().apply {
                    setDataHandler(jakarta.activation.DataHandler(ByteArrayDataSource(json.toByteArray(Charsets.UTF_8), "application/json; charset=utf-8")))
                    fileName = SharedSettings.FILE
                    disposition = Part.ATTACHMENT
                    setHeader("Content-Transfer-Encoding", "base64")
                })
            })
            saveChanges()
        }
        appendTo(folder, msg, seen = true)
    }

    /** Deletes the settings mails with these UIDs for good; with Gmail they go to the trash, see [gmailTrash]. */
    @Synchronized
    fun deleteSettings(uids: List<Long>) {
        if (uids.isEmpty()) return
        val folder = resolveFolder(SharedSettings.FOLDER, false) ?: return
        val trash = gmailTrash(folder)
        withFolder(folder, Folder.READ_WRITE) { f ->
            val msgs = uids.mapNotNull { f.getMessageByUID(it) }.toTypedArray()
            if (msgs.isEmpty()) return@withFolder
            if (trash != null) { f.moveMessages(msgs, store().getFolder(trash)); return@withFolder }
            f.setFlags(msgs, Flags(Flags.Flag.DELETED), true)
            runCatching { f.expunge(msgs) }.onFailure { f.expunge() }
        }
    }

    // ---------------------------------------------------------------- helpers

    /** [validity]: the UIDVALIDITY under which the caller was given the UIDs it names ([MailSummary.validity]); under another one they mean other mails. */
    private fun <T> withFolder(name: String, mode: Int, validity: Long? = null, block: (IMAPFolder) -> T): T {
        val f = openFolder(name, mode)
        try {
            if (validity != null && validity != f.uidValidity) throw Renumbered(name)
            return block(f)
        } finally {
            runCatching { f.close(false) }
            alive = System.nanoTime()
        }
    }

    /** Opens a folder; a connection that broke unnoticed is replaced once. Nothing has been done by then, so trying again is safe. */
    private fun openFolder(name: String, mode: Int): IMAPFolder {
        try {
            return (store().getFolder(name) as IMAPFolder).also { it.open(mode) }
        } catch (e: Exception) {
            if (e is jakarta.mail.FolderNotFoundException || e is jakarta.mail.AuthenticationFailedException || store?.isConnected == true) throw e
            alive = 0
        }
        return (store().getFolder(name) as IMAPFolder).also { it.open(mode) }
    }

    internal fun summaryProfile() = FetchProfile().apply {
        add(FetchProfile.Item.ENVELOPE)
        add(FetchProfile.Item.FLAGS)
        add(FetchProfile.Item.CONTENT_INFO)
        add(UIDFolder.FetchProfileItem.UID)
        listOf("Message-ID", "In-Reply-To", "References", "List-Unsubscribe", "List-Id", "Precedence", "Auto-Submitted", "Reply-To", "List-Unsubscribe-Post", "Authentication-Results").forEach(::add)
    }

    internal fun summarize(f: IMAPFolder, m: Message): MailSummary {
        val mm = m as MimeMessage
        fun header(n: String) = mm.getHeader(n)?.firstOrNull()?.trim()
        val from = (mm.from?.firstOrNull() as? InternetAddress)?.let { Person(it.personal, it.address ?: "") }
        val why = classifyBulk(
            from = from?.address,
            listUnsubscribe = header("List-Unsubscribe"),
            listId = header("List-Id"),
            precedence = header("Precedence"),
            autoSubmitted = header("Auto-Submitted"),
        )
        return MailSummary(
            folder = f.fullName,
            uid = f.getUID(m),
            messageId = header("Message-ID"),
            inReplyTo = header("In-Reply-To"),
            references = header("References")?.split(Regex("\\s+"))?.filter { it.isNotBlank() } ?: emptyList(),
            from = from,
            to = (mm.getRecipients(Message.RecipientType.TO) ?: emptyArray()).filterIsInstance<InternetAddress>().map { Person(it.personal, it.address ?: "") },
            subject = mm.subject ?: "",
            date = (mm.sentDate ?: mm.receivedDate)?.toInstant(),
            seen = m.isSet(Flags.Flag.SEEN),
            flagged = m.isSet(Flags.Flag.FLAGGED),
            bulk = why != null,
            why = why,
            // Of several findings the topmost is the one the own provider wrote.
            unsubscribe = header("List-Unsubscribe")?.let { Unsubscribe.offer(from?.address.orEmpty(), it, header("List-Unsubscribe-Post"), header("Authentication-Results")) },
            hasAttachments = runCatching { mm.isMimeType("multipart/mixed") }.getOrDefault(false),
            cc = (mm.getRecipients(Message.RecipientType.CC) ?: emptyArray()).filterIsInstance<InternetAddress>().map { Person(it.personal, it.address ?: "") },
            replyTo = runCatching { mm.getHeader("Reply-To")?.let { mm.replyTo.toList() } }.getOrNull().orEmpty()
                .filterIsInstance<InternetAddress>().map { Person(it.personal, it.address ?: "") },
            validity = f.uidValidity,
            // The parts and their heads are known from the structure the server sent; nothing more is read.
            invite = runCatching { calendarPart(mm)?.let { p -> Invite.method(ContentType(p.contentType).getParameter("method")) } }.getOrNull(),
        )
    }

    /** The calendar file of a mail, wherever it stands in it. */
    private fun calendarPart(p: Part): Part? = when {
        p.isMimeType("multipart/*") -> (p.content as Multipart).let { mp -> (0 until mp.count).firstNotNullOfOrNull { calendarPart(mp.getBodyPart(it)) } }
        p.isMimeType("text/calendar") || p.isMimeType("application/ics") || decodeName(p.fileName)?.endsWith(".ics", ignoreCase = true) == true -> p
        else -> null
    }

    private class Collected(var text: String? = null, var html: String? = null, val attachments: MutableList<Part> = mutableListOf())

    private fun collect(root: Part): Collected = Collected().also { walk(root, it) }

    private fun walk(p: Part, out: Collected) {
        val attachment = Part.ATTACHMENT.equals(p.disposition, ignoreCase = true) || (p.fileName != null && !p.isMimeType("multipart/*"))
        when {
            p.isMimeType("multipart/*") -> {
                val mp = p.content as Multipart
                for (i in 0 until mp.count) walk(mp.getBodyPart(i), out)
            }
            attachment -> out.attachments += p
            p.isMimeType("text/plain") && out.text == null -> out.text = textOf(p)
            p.isMimeType("text/html") && out.html == null -> out.html = textOf(p)
            p.isMimeType("message/rfc822") -> out.attachments += p
            !p.isMimeType("text/*") -> out.attachments += p
        }
    }

    private fun textOf(p: Part): String = try {
        p.content as? String ?: ""
    } catch (_: java.io.UnsupportedEncodingException) {
        p.inputStream.use { String(it.readBytes(), Charsets.ISO_8859_1) }
    }

    private fun decodeName(n: String?) = n?.let { runCatching { MimeUtility.decodeText(it) }.getOrDefault(it) }
    private fun bracket(id: String) = "<${id.trim().trim('<', '>')}>"

    internal companion object {
        const val ALIVE_NANOS = 5_000_000_000L
        const val FOLDERS_NANOS = 600_000_000_000L
        val NOREPLY = Regex("(no[-_.]?reply|do[-_.]?not[-_.]?reply|mailer-daemon|bounce.*)")

        /** The role of a folder: see [FolderRoles]. */
        fun roleOf(fullName: String, attributes: List<String>): FolderRole? = FolderRoles.roleOf(fullName, attributes)

        /** Why a mail counts as bulk/automatic (`newsletter`, `list`, `bulk`, `auto`, `noreply`) or `null` for a person. */
        fun classifyBulk(
            from: String?,
            listUnsubscribe: String?,
            listId: String?,
            precedence: String?,
            autoSubmitted: String?,
        ): String? {
            val prec = precedence?.trim()?.lowercase()
            val auto = autoSubmitted?.trim()?.lowercase()
            return when {
                listUnsubscribe != null -> "newsletter"
                listId != null || prec == "list" -> "list"
                prec == "bulk" || prec == "junk" -> "bulk"
                auto != null && auto != "no" -> "auto"
                isNoReply(from) -> "noreply"
                else -> null
            }
        }
    }
}

/** Whether the address is one nobody reads (noreply, bounces, the mailer daemon): such mail stays aside even from a contact. */
fun isNoReply(address: String?): Boolean = address?.substringBefore('@')?.lowercase()?.let { MailClient.NOREPLY.matches(it) } == true
