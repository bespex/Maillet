package run.bespex.maillet.core

import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import jakarta.mail.Session
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import java.net.ServerSocket
import java.util.Date
import java.util.Properties
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MailClientTest {
    private fun freePort() = ServerSocket(0).use { it.localPort }

    private lateinit var server: GreenMail
    private lateinit var user: com.icegreen.greenmail.user.GreenMailUser
    private lateinit var account: AccountSettings
    private lateinit var client: MailClient

    @BeforeTest
    fun start() {
        // On a busy CI runner the server may need longer than GreenMail's default two seconds, or a free port may be taken
        // in between: more time, and fresh ports on a second try.
        var imap = 0
        var smtp = 0
        for (attempt in 1..3) {
            imap = freePort()
            smtp = freePort()
            val setups = arrayOf(ServerSetup(imap, "127.0.0.1", "imap"), ServerSetup(smtp, "127.0.0.1", "smtp"))
            setups.forEach { it.serverStartupTimeout = 15_000 }
            server = GreenMail(setups)
            try {
                server.start()
                break
            } catch (e: IllegalStateException) {
                server.stop()
                if (attempt == 3) throw e
            }
        }
        user = server.setUser("me@test.example", "me", "pw")
        account = AccountSettings(
            imap = ServerSettings("127.0.0.1", imap, Security.NONE),
            smtp = ServerSettings("127.0.0.1", smtp, Security.NONE),
            user = "me", password = "pw", address = "me@test.example", displayName = "Me",
        )
        client = MailClient(account).apply { copyWaitMs = 1 }
    }

    @AfterTest
    fun stop() {
        client.close()
        server.stop()
    }

    private fun deliver(from: String, subject: String, body: String, vararg headers: Pair<String, String>) {
        val msg = MimeMessage(Session.getInstance(Properties())).apply {
            setFrom(InternetAddress(from, "Someone"))
            setRecipient(jakarta.mail.Message.RecipientType.TO, InternetAddress("me@test.example"))
            setSubject(subject)
            setText(body)
            headers.forEach { (k, v) -> setHeader(k, v) }
        }
        user.deliver(msg)
    }

    @Test
    fun connectsAndFindsTheInbox() {
        assertTrue(client.testConnection().startsWith("Connected"))
        assertTrue(client.testSmtp().startsWith("Connected"))
        val inbox = client.listFolders().single { it.name == "INBOX" }
        assertEquals(FolderRole.INBOX, inbox.role)
    }

    @Test
    fun listsMailsNewestFirstWithTheirHeaders() {
        deliver("a@x.example", "First", "one")
        deliver("noreply@bahn.example", "Second", "two", "In-Reply-To" to "<abc@x>", "List-Unsubscribe" to "<mailto:u@x>")
        val mails = client.list("INBOX")
        assertEquals(listOf("Second", "First"), mails.map { it.subject })
        val second = mails[0]
        assertEquals("<abc@x>", second.inReplyTo)
        assertTrue(second.bulk, "List-Unsubscribe and noreply mark bulk mail")
        assertTrue(!mails[1].bulk)
        assertEquals("Someone", mails[1].from?.name)
        assertTrue(!second.seen)
    }

    @Test
    fun aMailingListIsBulkLikeOnTheDesktop() {
        deliver("club@verein.example", "Training", "Dienstag", "List-Id" to "<mitglieder.verein.example>")
        assertTrue(client.list("INBOX").single().bulk, "List-Id marks bulk mail")
        assertEquals("list", client.list("INBOX").single().why)
    }

    @Test
    fun aNewsletterTellsHowToLeaveIt() {
        // The second line came with the mail: only the one the own provider put above it counts.
        fun mail(first: String, second: String) = deliverRaw("""
            Authentication-Results: mx.home.example; dkim=$first header.d=shop.example
            Authentication-Results: mx.home.example; dkim=$second header.d=shop.example
            From: News <news@shop.example>
            Subject: $first
            List-Unsubscribe: <https://shop.example/u>,
             <mailto:me@test.example?subject=off>
            List-Unsubscribe-Post: List-Unsubscribe=One-Click

            Hello
        """)
        mail("pass", "fail"); mail("fail", "pass")
        val (failed, passed) = client.list("INBOX").sortedBy { it.subject }
        assertEquals("newsletter", passed.why)
        assertEquals("https://shop.example/u", passed.unsubscribe?.oneClick)
        assertEquals(null, failed.unsubscribe?.oneClick)
        assertEquals(Unsubscribe.Outcome.Sent, Unsubscribe.leave(failed.unsubscribe!!) { client.send(it, saveCopy = false) })
        assertEquals("unsubscribe", client.read("INBOX", client.list("INBOX").single { it.subject == "off" }.uid).text?.trim())
        assertTrue(client.listFolders().none { it.role == FolderRole.SENT }, "no copy is kept")
    }

    @Test
    fun anInvitationAndTheDraftThatAnswersIt() {
        fun mail(id: String, method: String) = deliverRaw("""
            Message-ID: <$id@x.example>
            From: Mira <mira@x.example>
            Subject: $id
            MIME-Version: 1.0
            Content-Type: multipart/alternative; boundary=b

            --b
            Content-Type: text/plain

            Hello
            --b
            Content-Type: text/calendar; charset=utf-8; method=$method

            BEGIN:VCALENDAR
            METHOD:$method
            BEGIN:VEVENT
            DTSTART:20270112T173000Z
            SUMMARY:Elternabend
            END:VEVENT
            END:VCALENDAR
            --b--
        """)
        mail("asked", "REQUEST"); mail("answered", "REPLY")
        val mails = client.list("INBOX").associateBy { it.subject }
        assertEquals("request", mails.getValue("asked").invite)
        assertEquals(null, mails.getValue("answered").invite)
        val body = client.read("INBOX", mails.getValue("asked").uid)
        assertEquals("Elternabend", body.invite?.title)
        assertEquals("Hello", body.text?.trim())
        client.saveDraft(Outgoing(to = listOf("mira@x.example"), subject = "Re: asked", text = "Gern", inReplyTo = mails.getValue("asked").messageId))
        assertEquals("<asked@x.example>", client.followUps("Wartet", "Tasks").drafts.single().inReplyTo)
    }

    private fun deliverRaw(text: String) =
        user.deliver(MimeMessage(Session.getInstance(Properties()), text.trimIndent().replace("\n", "\r\n").byteInputStream()))

    @Test
    fun previewsShowTheBeginningOfTheTextAndLeaveMailsUnread() {
        deliver("a@x.example", "Plain", "Hallo Grüße,\n\n> quoted\nsee https://x.example/long now")
        deliverRaw("""
            From: b@x.example
            Subject: Nested
            MIME-Version: 1.0
            Content-Type: multipart/mixed; boundary=m

            --m
            Content-Type: multipart/alternative; boundary=a

            --a
            Content-Type: text/plain; charset=iso-8859-1
            Content-Transfer-Encoding: quoted-printable

            Sch=F6ne Gr=FC=DFe
            --a
            Content-Type: text/html; charset=utf-8

            <p>not this</p>
            --a--
            --m
            Content-Type: text/plain; name=note.txt
            Content-Disposition: attachment; filename=note.txt

            nor this
            --m--
        """)
        deliverRaw("""
            From: c@x.example
            Subject: Html
            MIME-Version: 1.0
            Content-Type: text/html; charset=utf-8

            <html><head><style>p{color:red}</style></head><body><p>Nur&nbsp;heute: <b>20 %</b> &amp; mehr</p></body></html>
        """)
        val mails = client.list("INBOX")
        val texts = client.previews("INBOX", mails.map { it.uid })
        fun of(subject: String) = texts[mails.single { it.subject == subject }.uid]
        assertEquals("Hallo Grüße, see now", of("Plain"))
        assertEquals("Schöne Grüße", of("Nested"))
        assertEquals("Nur heute: 20 % & mehr", of("Html"))
        assertTrue(client.list("INBOX").none { it.seen })
        assertEquals(emptyMap(), client.previews("INBOX", listOf(4711L)))
    }

    @Test
    fun previewsOfTextThatIsCutOff() {
        val text = "Grüße ".repeat(100)
        val b64 = java.util.Base64.getMimeEncoder().encode(text.toByteArray())
        for (n in 300..320) {
            val p = Preview.of(b64.copyOf(n), "base64", "utf-8", false)
            assertTrue(p.startsWith("Grüße Grüße") && '\uFFFD' !in p && p.length <= 200, p)
        }
        assertEquals("", Preview.of("<head><style>p{".toByteArray(), null, null, true))
        assertEquals("a", Preview.of("a".toByteArray(), "x-unknown", "x-unknown", false))
    }

    @Test
    fun countsFoldersWithoutOpeningThem() {
        deliver("a@x.example", "One", "1")
        deliver("a@x.example", "Two", "2")
        client.setSeen("INBOX", client.list("INBOX").first().uid, true)
        client.ensureFolder("Empty")
        assertEquals(mapOf("INBOX" to FolderCount(2, 1), "Empty" to FolderCount(0, 0)), client.counts(listOf("INBOX", "Empty", "Missing")))
    }

    @Test
    fun readsTheText() {
        deliver("a@x.example", "Hello", "the body")
        val m = client.list("INBOX").single()
        assertEquals("the body", client.read("INBOX", m.uid).text?.trim())
    }

    @Test
    fun setsSeen() {
        deliver("a@x.example", "Hello", "x")
        val m = client.list("INBOX").single()
        client.setSeen("INBOX", m.uid, true)
        assertTrue(client.list("INBOX").single().seen)
        client.setSeen("INBOX", m.uid, false)
        assertTrue(!client.list("INBOX").single().seen)
    }

    @Test
    fun archivesIntoACreatedFolderAndMarksReadThenFindsItAgain() {
        deliver("a@x.example", "Done", "x")
        val m = client.list("INBOX").single()
        val archive = client.archiveFolder()
        assertEquals("Archive", archive)
        client.move("INBOX", m.uid, archive)
        assertTrue(client.list("INBOX").isEmpty())
        val moved = client.list("Archive").single()
        assertTrue(moved.seen, "a mail that leaves the inbox has been dealt with")
        val uid = assertNotNull(client.findByMessageId("Archive", moved.messageId!!))
        client.move("Archive", uid, "INBOX", markSeen = false)
        assertEquals(1, client.list("INBOX").size)
    }

    @Test
    fun aChosenArchiveFolderWins() {
        assertEquals("Ablage", client.archiveFolder("Ablage"))
        assertTrue(client.listFolders().any { it.name == "Ablage" })
    }

    @Test
    fun resolvesAndCreatesFoldersLikeTheDesktop() {
        assertNull(client.resolveFolder("Tasks", create = false))
        assertEquals("Tasks", client.resolveFolder("Tasks", create = true))
        assertEquals("Tasks", client.resolveFolder("tasks", create = false), "found again, whatever the case")
        val child = client.resolveChild("Tasks", "Done", create = true)
        assertTrue(child!!.startsWith("Tasks") && child.endsWith("Done"))
        assertEquals(child, client.resolveChild("Tasks", "Done", create = false))
        assertEquals(child, client.resolveFolder("Tasks/Done", create = false).takeIf { it != null } ?: child)
    }

    @Test
    fun listsTheLastDaysAndPins() {
        deliver("a@x.example", "Recent", "x")
        val mails = client.listSince("INBOX", days = 7)
        assertEquals(listOf("Recent"), mails.map { it.subject })
        assertTrue(!mails[0].flagged)
        client.setFlagged("INBOX", mails[0].uid, true)
        assertTrue(client.listSince("INBOX", 7)[0].flagged)
        assertTrue(client.listSince("INBOX", 0).size <= 1)
    }

    @Test
    fun guessesRolesFromNames() {
        assertEquals(FolderRole.SENT, MailClient.roleOf("Gesendet", emptyList()))
        assertEquals(FolderRole.ARCHIVE, MailClient.roleOf("INBOX/Archiv", emptyList()))
        assertEquals(FolderRole.TRASH, MailClient.roleOf("Weird", listOf("\\Trash")))
        assertNull(MailClient.roleOf("Rechnungen", emptyList()))
    }

    @Test
    fun knowsTheNamesOfCommonServices() {
        assertEquals(FolderRole.SENT, MailClient.roleOf("Sent Messages", emptyList()), "iCloud")
        assertEquals(FolderRole.TRASH, MailClient.roleOf("Deleted Messages", emptyList()), "iCloud")
        assertEquals(FolderRole.TRASH, MailClient.roleOf("Deleted Items", emptyList()), "Outlook")
        assertEquals(FolderRole.JUNK, MailClient.roleOf("Junk Email", emptyList()), "Outlook")
        assertEquals(FolderRole.JUNK, MailClient.roleOf("Bulk Mail", emptyList()), "Yahoo")
        assertEquals(FolderRole.SENT, MailClient.roleOf("INBOX.Gesendete Objekte", emptyList()), "Dovecot with a dot")
        assertEquals(FolderRole.ARCHIVE, MailClient.roleOf("[Gmail]/All Mail", listOf("\\All")), "Gmail by flag")
        assertEquals(FolderRole.TRASH, MailClient.roleOf("[Gmail]/Papierkorb", listOf("\\Trash")))
        assertEquals(FolderRole.SENT, MailClient.roleOf("Elements envoyés", listOf("\\Sent")), "the flag wins over any language")
        assertEquals(FolderRole.INBOX, MailClient.roleOf("inbox", emptyList()))
    }

    @Test
    fun hidesGmailsVirtualFoldersAndNamesTheRolesPerLanguage() {
        assertTrue(FolderRoles.hidden("[Gmail]/Starred", listOf("\\Flagged")))
        assertTrue(FolderRoles.hidden("[Google Mail]/Wichtig", emptyList()))
        assertTrue(!FolderRoles.hidden("Wichtig", emptyList()), "a folder of the user's own with that name stays")
        assertEquals("Gesendet", FolderRoles.display(FolderRole.SENT, "de"))
        assertEquals("Sent", FolderRoles.display(FolderRole.SENT, "en"))
        assertEquals("Spam", FolderRoles.display(FolderRole.JUNK, "de"))
        assertEquals("Trash", FolderRoles.display(FolderRole.TRASH, "fr"), "any other language gets English")
    }

    @Test
    fun listsStarredMailsAndSearches() {
        deliver("anna@x.example", "Invoice March", "x")
        deliver("bob@x.example", "Lunch", "y")
        val all = client.list("INBOX")
        client.setFlagged("INBOX", all.first { it.subject == "Lunch" }.uid, true)
        assertEquals(listOf("Lunch"), client.listFlagged("INBOX").map { it.subject })
        assertEquals(listOf("Invoice March"), client.search("INBOX", "invoice").map { it.subject })
        // The sender part of the search is not checked here: GreenMail does not answer a FROM search.
        assertTrue(client.search("INBOX", "nothing").isEmpty())
    }

    @Test
    fun searchesRecipientsAndOnRequestTheText() {
        deliver("anna@x.example", "Invoice March", "The gardener was here")
        deliver("bob@x.example", "Lunch", "y")
        // Mail of one's own: the recipient is what one remembers.
        client.send(Outgoing(to = listOf("carla@there.example"), cc = listOf("dora@there.example"), subject = "Plan", text = "Tomorrow"))
        // GreenMail only finds a recipient by the whole address; real servers also by a part of it or of the name.
        assertEquals(listOf("Plan"), client.search("Sent", "carla@there.example").map { it.subject })
        assertEquals(listOf("Plan"), client.search("Sent", "dora@there.example").map { it.subject })
        assertTrue(client.search("INBOX", "gardener").isEmpty(), "the text is only searched on request")
        assertEquals(listOf("Invoice March"), client.search("INBOX", "gardener", inText = true).map { it.subject })
        // A hit in several fields counts once; the limit keeps the newest.
        deliver("anna@x.example", "Lunch again", "lunch")
        assertEquals(listOf("Lunch again", "Lunch"), client.search("INBOX", "lunch", inText = true).map { it.subject })
        assertEquals(listOf("Lunch again"), client.search("INBOX", "lunch", limit = 1).map { it.subject })
    }

    @Test
    fun loadsOlderMailsPageByPage() {
        (1..7).forEach { deliver("anna@x.example", "Mail $it", "x") }
        val first = client.list("INBOX", 3)
        assertEquals(listOf("Mail 7", "Mail 6", "Mail 5"), first.map { it.subject })
        val second = client.listOlder("INBOX", first.last().uid, 3)
        assertEquals(listOf("Mail 4", "Mail 3", "Mail 2"), second.map { it.subject })
        val third = client.listOlder("INBOX", second.last().uid, 3)
        assertEquals(listOf("Mail 1"), third.map { it.subject })
        assertTrue(client.listOlder("INBOX", third.last().uid, 3).isEmpty(), "nothing below the oldest mail")
        // The mail the page hangs on is gone meanwhile (decided elsewhere): the page still comes.
        val anchor = first.last().uid
        client.delete("INBOX", anchor)
        assertEquals(listOf("Mail 4", "Mail 3"), client.listOlder("INBOX", anchor, 2).map { it.subject })
    }

    @Test
    fun sendsUnderTheSendersNameEncoded() {
        val named = MailClient(account.copy(displayName = "Müller, Jörg"))
        named.use { it.send(Outgoing(to = listOf("you@test.example"), subject = "Name", text = "x")) }
        val got = server.receivedMessages.first { it.subject == "Name" }
        val raw = got.getHeader("From").single()
        assertTrue(raw.all { it.code < 128 }, "the header is plain ASCII: $raw")
        assertTrue(raw.contains("=?UTF-8?"), "the name is an encoded word: $raw")
        val from = got.from.single() as InternetAddress
        assertEquals("Müller, Jörg", from.personal)
        assertEquals("me@test.example", from.address)
        // A plain name with a comma is quoted, so that it stays one sender.
        MailClient(account.copy(displayName = "Miller, Joe")).use { it.send(Outgoing(to = listOf("you@test.example"), subject = "Plain", text = "x")) }
        val plain = server.receivedMessages.first { it.subject == "Plain" }
        assertEquals(1, plain.from.size)
        assertEquals("Miller, Joe", (plain.from.single() as InternetAddress).personal)
        // Without a name the address stands alone.
        MailClient(account.copy(displayName = " ")).use { it.send(Outgoing(to = listOf("you@test.example"), subject = "Bare", text = "x")) }
        assertEquals("me@test.example", server.receivedMessages.first { it.subject == "Bare" }.getHeader("From").single())
    }

    @Test
    fun doneMailLosesItsStarOnTheWayAndTheUndoGivesItBack() {
        deliver("a@x.example", "Keep me", "x")
        val uid = client.list("INBOX").single().uid
        client.setFlagged("INBOX", uid, true)
        client.move("INBOX", uid, "Archive", flagged = false)
        val archived = client.list("Archive").single()
        assertTrue(!archived.flagged)
        client.move("Archive", archived.uid, "INBOX", markSeen = false, flagged = true)
        assertTrue(client.list("INBOX").single().flagged)
    }

    @Test
    fun sendsAndStarsTheCopyThatWaitsForAnAnswer() {
        client.send(Outgoing(to = listOf("you@test.example"), subject = "Ask", text = "?"), flagCopy = true)
        val sent = client.list("Sent").single()
        assertTrue(sent.flagged && sent.seen)
        client.send(Outgoing(to = listOf("you@test.example"), subject = "Tell", text = "!"))
        assertEquals(listOf("Ask"), client.listFlagged("Sent").map { it.subject })
    }

    @Test
    fun findsACopyByMessageIdAndStarsItLater() {
        // For a service that files sent mail itself the copy is looked for by Message-ID; here the copy is the one the client kept.
        val id = client.send(Outgoing(to = listOf("you@test.example"), subject = "Later", text = "?"))
        assertTrue(!client.list("Sent").single().flagged)
        assertTrue(client.flagSentCopy(id, tries = 2, waitMs = 10))
        assertTrue(client.list("Sent").single().flagged)
        assertTrue(!client.flagSentCopy("<unknown@x>", tries = 1, waitMs = 10), "nothing to star when no copy shows up")
    }

    @Test
    fun sendsAnswerWithThreadHeadersAndKeepsACopy() {
        val id = client.send(Outgoing(to = listOf("you@test.example"), subject = "Re: Hi", text = "Fine.", inReplyTo = "orig@x", references = listOf("<first@x>")))
        assertTrue(id.startsWith("<"))
        val received = server.receivedMessages.first { it.subject == "Re: Hi" }
        assertEquals("Re: Hi", received.subject)
        assertEquals("<orig@x>", received.getHeader("In-Reply-To")?.first())
        assertEquals("<first@x> <orig@x>", received.getHeader("References")?.first())
        val sent = client.list("Sent").single()
        assertEquals(id, sent.messageId)
        assertTrue(sent.seen)
    }

    @Test
    fun keepsADraftEditsItAndDeletesIt() {
        val (folder, uid) = client.saveDraft(Outgoing(to = listOf("you@test.example"), cc = listOf("c@test.example"), subject = "Plan", text = "Half a mail", inReplyTo = "o@x"))
        assertNotNull(uid)
        val back = client.readDraft(folder, uid)
        assertEquals(listOf("you@test.example"), back.to)
        assertEquals(listOf("c@test.example"), back.cc)
        assertEquals("Plan", back.subject)
        assertEquals("o@x", back.inReplyTo)
        assertTrue(back.text.startsWith("Half a mail"))
        client.delete(folder, uid)
        assertTrue(client.list(folder).isEmpty())
    }

    /** Passes everything on to the test server, but says it is Gmail. */
    private fun asGmail(): MailClient {
        val door = ServerSocket(0)
        Thread {
            while (true) {
                val inner = runCatching { door.accept() }.getOrNull() ?: break
                val outer = java.net.Socket("127.0.0.1", account.imap.port)
                Thread { runCatching { inner.getInputStream().copyTo(outer.getOutputStream()) }; outer.close() }.apply { isDaemon = true }.start()
                Thread {
                    runCatching {
                        val from = outer.getInputStream().buffered()
                        val to = inner.getOutputStream()
                        val line = java.io.ByteArrayOutputStream()
                        while (true) {
                            val b = from.read()
                            if (b < 0) break
                            line.write(b)
                            if (b != '\n'.code) continue
                            val text = line.toString(Charsets.ISO_8859_1.name())
                            to.write((if (text.startsWith("* CAPABILITY")) text.trimEnd() + " X-GM-EXT-1\r\n" else text).toByteArray(Charsets.ISO_8859_1))
                            to.flush()
                            line.reset()
                        }
                    }
                    inner.close()
                }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
        return MailClient(account.copy(imap = account.imap.copy(port = door.localPort)))
    }

    @Test
    fun gmailGetsDeletedDraftsAndSettingsInTheTrash() {
        client.ensureFolder("Trash")
        asGmail().use { gmail ->
            val (drafts, uid) = gmail.saveDraft(Outgoing(to = listOf("you@test.example"), subject = "Dropped", text = "x"))
            gmail.delete(drafts, uid!!)
            assertTrue(client.list(drafts).isEmpty())
            assertEquals(listOf("Dropped"), client.list("Trash").map { it.subject })
            gmail.empty("Trash")
            assertTrue(client.list("Trash").isEmpty(), "emptying the trash still deletes")

            client.ensureFolder(SharedSettings.FOLDER)
            repeat(2) { client.saveDraft(Outgoing(to = listOf("you@test.example"), subject = "s$it", text = "x")) }
            client.moveMany(drafts, client.list(drafts).map { it.uid }, SharedSettings.FOLDER)
            gmail.deleteSettings(listOf(client.list(SharedSettings.FOLDER).first { it.subject == "s0" }.uid))
            assertEquals(listOf("s1"), client.list(SharedSettings.FOLDER).map { it.subject })
            assertEquals(listOf("s0"), client.list("Trash").map { it.subject })
        }
        // Any other server deletes for good.
        client.deleteSettings(client.list(SharedSettings.FOLDER).map { it.uid })
        assertEquals(listOf("s0"), client.list("Trash").map { it.subject })
    }

    @Test
    fun aSearchShowsEachMailOnce() {
        val folders = listOf("Invoices" to null, "[Gmail]/All Mail" to FolderRole.ARCHIVE, "[Gmail]/Sent" to FolderRole.SENT, "INBOX" to FolderRole.INBOX, "[Gmail]/Drafts" to FolderRole.DRAFTS)
        val ranked = Copies.ranked(folders.map { (n, r) -> FolderInfo(n, r) }).map { it.name }
        assertEquals(listOf("INBOX", "[Gmail]/Drafts", "[Gmail]/Sent", "[Gmail]/All Mail", "Invoices"), ranked)
        val hits = listOf("INBOX" to "a@x", "All" to "<a@x>", "All" to "b@x", "Invoices" to "b@x", "All" to null, "Invoices" to null)
        assertEquals(listOf("INBOX" to "a@x", "All" to "b@x", "All" to null, "Invoices" to null), Copies.once(hits) { it.second })
    }

    @Test
    fun sendsAttachmentsAndADraftKeepsThem() {
        val file = Enclosure("Angebot Gärtnerei.pdf", "application/pdf", ByteArray(3000) { (it % 251).toByte() })
        val out = Outgoing(to = listOf("you@test.example"), subject = "Mit Anhang", text = "Siehe Anhang", attachments = listOf(file))
        client.send(out)
        val got = server.receivedMessages.first { it.subject == "Mit Anhang" }
        val parts = got.content as jakarta.mail.Multipart
        assertEquals(2, parts.count)
        val att = parts.getBodyPart(1)
        assertEquals("Angebot Gärtnerei.pdf", jakarta.mail.internet.MimeUtility.decodeText(att.fileName))
        assertTrue(att.inputStream.readBytes().contentEquals(file.data))
        val (folder, uid) = client.saveDraft(out)
        val back = client.readDraft(folder, uid!!)
        assertEquals(listOf("Angebot Gärtnerei.pdf"), back.attachments.map { it.name })
        assertTrue(back.attachments.single().data.contentEquals(file.data))
        assertTrue(back.text.startsWith("Siehe Anhang"))
    }

    @Test
    fun blindCopiesGetTheMailWithoutTheOthersSeeingThem() {
        client.send(Outgoing(to = listOf("you@test.example"), subject = "Blind", text = "x", bcc = listOf("hidden@test.example")))
        // GreenMail counts the copy put into "Gesendet" as received too: that one keeps the Bcc, the two delivered do not.
        val got = server.receivedMessages.filter { it.subject == "Blind" }
        assertEquals(2, got.count { it.getHeader("Bcc") == null }, "recipient and blind copy get it, without a Bcc header")
        assertEquals(1, got.count { it.getHeader("Bcc") != null }, "one's own copy shows the blind copy")
        val sent = client.list("Sent").single { it.subject == "Blind" }
        val (folder, uid) = client.saveDraft(Outgoing(to = listOf("you@test.example"), subject = "Blind draft", text = "x", bcc = listOf("hidden@test.example")))
        assertEquals(listOf("hidden@test.example"), client.readDraft(folder, uid!!).bcc, "a draft keeps its blind copies")
        assertEquals("Blind", sent.subject)
    }

    @Test
    fun knowsCopiesAndReplyToForAnsweringAll() {
        deliver("lena@x.example", "Runde", "x", "Cc" to "Jonas <jonas@x.example>, me@test.example", "Reply-To" to "team@x.example")
        val m = client.list("INBOX").single { it.subject == "Runde" }
        assertEquals(listOf("jonas@x.example", "me@test.example"), m.cc.map { it.address })
        assertEquals(listOf("team@x.example"), m.replyTo.map { it.address })
        deliver("lena@x.example", "Ohne", "x")
        assertEquals(emptyList(), client.list("INBOX").single { it.subject == "Ohne" }.replyTo, "no Reply-To, nothing invented")
    }

    @Test
    fun aForwardTakesTheFilesAlong() {
        val file = Enclosure("Plan.pdf", "application/pdf", ByteArray(1200) { it.toByte() })
        client.send(Outgoing(to = listOf("me@test.example"), subject = "Mit Plan", text = "x", attachments = listOf(file)))
        val m = client.list("INBOX").single { it.subject == "Mit Plan" }
        val files = client.attachmentsOf(m.folder, m.uid)
        assertEquals(listOf("Plan.pdf"), files.map { it.name })
        assertTrue(files.single().data.contentEquals(file.data))
    }

    @Test
    fun sendsAWaitingCopyIntoTheGivenFolder() {
        client.send(Outgoing(to = listOf("you@test.example"), subject = "Ask", text = "?"), extraCopy = "Wartet".also(client::ensureFolder))
        assertEquals(listOf("Ask"), client.list("Wartet").map { it.subject })
        assertEquals(listOf("Ask"), client.list("Sent").map { it.subject })
    }

    @Test
    fun reportsANewMailThroughIdleAndComesBackAfterADrop() {
        val got = CountDownLatch(1)
        val subjects = mutableListOf<String>()
        val watcher = IdleWatcher(client, onNew = { mails -> subjects += mails.map { it.subject }; got.countDown() })
        watcher.start()
        try {
            Thread.sleep(500)
            deliver("a@x.example", "Fresh", "x")
            assertTrue(got.await(10, TimeUnit.SECONDS), "IDLE reports the new mail")
            assertEquals(listOf("Fresh"), subjects)
        } finally {
            watcher.stop()
        }
    }

    @Test
    fun tellsWhichAnnouncedMailsWereDecidedElsewhere() {
        listOf("read", "deleted", "starred", "read later", "waiting").forEach { deliver("a@x.example", it, "x") }
        val uid = client.list("INBOX").associate { it.subject to it.uid }
        val told = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>().apply { addAll(uid.values) }
        val gone = java.util.concurrent.LinkedBlockingQueue<Set<Long>>()
        val connected = CountDownLatch(1)
        val watcher = IdleWatcher(
            client, askSeconds = 1, onNew = {}, onState = { if (it is IdleWatcher.State.Connected) connected.countDown() },
            announced = { told.toSet() }, onDecided = { told -= it; gone += it },
        )
        // Decided while there was no connection.
        client.setSeen("INBOX", uid.getValue("read"), true)
        watcher.start()
        try {
            assertTrue(connected.await(10, TimeUnit.SECONDS))
            assertEquals(setOf(uid.getValue("read")), gone.poll(10, TimeUnit.SECONDS))
            // While it waits in IDLE, by another client.
            MailClient(account).use { other ->
                other.delete("INBOX", uid.getValue("deleted"))
                assertEquals(setOf(uid.getValue("deleted")), gone.poll(10, TimeUnit.SECONDS))
                other.setFlagged("INBOX", uid.getValue("starred"), true)
                assertEquals(setOf(uid.getValue("starred")), gone.poll(10, TimeUnit.SECONDS))
                // Long after the last event: GreenMail tells of this only when asked.
                Thread.sleep(2500)
                other.setSeen("INBOX", uid.getValue("read later"), true)
                assertEquals(setOf(uid.getValue("read later")), gone.poll(10, TimeUnit.SECONDS))
            }
            assertNull(gone.poll(1500, TimeUnit.MILLISECONDS), "the waiting mail keeps its notification")
            assertEquals(setOf(uid.getValue("waiting")), client.undecided("INBOX", uid.values.toSet()))
        } finally {
            watcher.stop()
        }
    }

    @Test
    fun catchesUpOnConnectAndAnswersAPing() {
        deliver("a@x.example", "While away", "x")
        val got = CountDownLatch(1)
        val subjects = mutableListOf<String>()
        val watcher = IdleWatcher(client, catchUp = 5, onNew = { mails -> subjects += mails.map { it.subject }; got.countDown() })
        assertTrue(!watcher.ping(), "no connection yet, no answer")
        watcher.start()
        try {
            assertTrue(got.await(10, TimeUnit.SECONDS), "the mail that came before the connection is reported")
            assertEquals(listOf("While away"), subjects)
            assertTrue(watcher.ping(), "an open connection answers")
        } finally {
            watcher.stop()
        }
    }

    @Test
    fun tidiesTheOldInboxInChunksLeavesStarsAndReadStateAndCanUndo() {
        repeat(6) { deliver("a@x.example", "Old $it", "x") }
        val all = client.list("INBOX")
        // One starred mail stays; one read mail stays read on the way.
        client.setFlagged("INBOX", all.first { it.subject == "Old 0" }.uid, true)
        client.setSeen("INBOX", all.first { it.subject == "Old 1" }.uid, true)
        val tomorrow = Date(System.currentTimeMillis() + 86_400_000L)
        val yesterday = Date(System.currentTimeMillis() - 86_400_000L)
        assertEquals(0, client.oldUids("INBOX", yesterday).size, "nothing came before yesterday")
        val old = client.oldUids("INBOX", tomorrow)
        assertEquals(5, old.size, "the starred mail is not old")
        assertEquals(6, client.count("INBOX"))
        val ids = old.chunked(2).flatMap { client.moveMany("INBOX", it, "Archive") }
        assertEquals(5, ids.size)
        assertEquals(listOf("Old 0"), client.list("INBOX").map { it.subject })
        val archived = client.list("Archive")
        assertEquals(5, archived.size)
        assertTrue(archived.single { it.subject == "Old 1" }.seen, "read stays read")
        assertTrue(archived.filter { it.subject != "Old 1" }.none { it.seen }, "unread stays unread")
        assertEquals(5, client.moveBack("Archive", "INBOX", ids))
        assertEquals(6, client.list("INBOX").size)
        assertTrue(client.list("INBOX").single { it.subject == "Old 1" }.seen)
        assertEquals(5, client.listBefore("INBOX", tomorrow).size)
        assertEquals(6, client.listFrom("INBOX", yesterday).size)
    }

    @Test
    fun emptiesAFolderForGood() {
        deliver("a@x.example", "One", "1")
        deliver("b@x.example", "Two", "2")
        assertEquals(2, client.count("INBOX"))
        assertEquals(2, client.empty("INBOX"))
        assertEquals(0, client.count("INBOX"))
        assertEquals(0, client.empty("INBOX"))
    }

    @Test
    fun settingsMailsAreWrittenReadAndDeletedInTheirOwnHiddenFolder() {
        val store = ImapSettingsStore(client, "acc", "me@test.example", { "Maillet: ${it.id}" }, "Diese Mail gehört zu Maillet.")
        assertTrue(store.read(SharedSettings.Scope.GLOBAL).isEmpty(), "no folder yet: nothing to read")
        assertEquals("none", store.mark())
        val e = mapOf("category/c1" to SharedSettings.Entry(org.json.JSONObject().put("name", "Belege äöü"), "2026-12-16T08:00:00.000Z"))
        store.write(SharedSettings.Scope.GLOBAL, e)
        store.write(SharedSettings.Scope.ACCOUNT, mapOf("archive.folder" to SharedSettings.Entry("Done", "2026-12-16T08:00:00.000Z")))
        val before = store.mark()
        val read = store.read(SharedSettings.Scope.GLOBAL)
        assertEquals(before, store.mark(), "reading changes nothing")
        assertEquals(1, read.size)
        assertTrue(SharedSettings.sameEntries(e, read.single().second.entries))
        assertEquals(1, store.read(SharedSettings.Scope.ACCOUNT).size)
        assertTrue(client.listFolders().none { it.name.endsWith("Maillet") }, "the folder does not show among the mailboxes")
        store.delete(SharedSettings.Scope.GLOBAL, read.map { it.first })
        assertTrue(store.mark() != before, "a deletion shows in the mark")
        assertTrue(store.read(SharedSettings.Scope.GLOBAL).isEmpty())
        assertEquals(1, store.read(SharedSettings.Scope.ACCOUNT).size)
    }

    @Test
    fun aCopyTheServiceFiledItselfIsNotWrittenAgain() {
        val msg = jakarta.mail.internet.MimeMessage(jakarta.mail.Session.getInstance(java.util.Properties())).apply {
            setFrom("me@test.example")
            setRecipients(jakarta.mail.Message.RecipientType.TO, "you@test.example")
            subject = "filed once"
            setText("x")
            saveChanges()
        }
        // The first call writes the copy, as the service would have; the second one finds it.
        client.fileSentCopy(msg, flagged = false, tries = 1, waitMs = 10)
        client.fileSentCopy(msg, flagged = true, tries = 2, waitMs = 10)
        val sent = client.list(client.folderFor(FolderRole.SENT) ?: "Sent")
        assertEquals(1, sent.count { it.subject == "filed once" })
        assertTrue(sent.single { it.subject == "filed once" }.flagged, "the copy found gets the star")
    }

    @Test
    fun readsTheHeadOfOneMail() {
        deliver("Ann <ann@example.com>", "just this one", "hello")
        val listed = client.list("INBOX").first()
        assertEquals("just this one", client.summary("INBOX", listed.uid)?.subject)
        client.move("INBOX", listed.uid, "Archive")
        assertEquals(null, client.summary("INBOX", listed.uid), "a mail that left the folder is gone")
    }

    /** What [block] sends to the server, by the name of the command. */
    private fun commands(c: MailClient, out: java.io.ByteArrayOutputStream, block: (MailClient) -> Unit): List<String> {
        out.reset()
        block(c)
        return Regex("(?m)^[A-Z]+\\d+ (?:UID )?([A-Z]+)").findAll(out.toString()).map { it.groupValues[1] }.filter { it !in setOf("OK", "NO", "BAD") }.toList()
    }

    @Test
    fun theMainPageAnswersLikeTheSingleReadingsWithFewCommands() {
        repeat(5) { deliver("Ann <ann@example.com>", "mail $it", "hello") }
        client.ensureFolder("Sent")
        client.setFlagged("INBOX", client.list("INBOX")[1].uid, true)
        val out = java.io.ByteArrayOutputStream()
        MailClient(account, java.io.PrintStream(out, true)).use { c ->
            c.connect()
            var inbox: MailClient.Inbox? = null
            val first = commands(c, out) { inbox = it.inbox() }
            assertEquals(client.list("INBOX", 200), inbox!!.mails)
            assertEquals(client.listFlagged("INBOX"), inbox!!.kept)
            assertEquals(0, inbox!!.unloaded)
            assertTrue("FETCH" in first && first.size <= 3, "open, fetch, close: $first")
            // Few enough to be cut: the rest is counted, a star outside the cut is still found.
            val cut = c.inbox(limit = 2)
            assertEquals(client.list("INBOX", 2), cut.mails)
            assertEquals(3, cut.unloaded)
            val follow = commands(c, out) { it.followUps("Wartet", "Tasks") }
            assertTrue("LIST" in follow && follow.size <= 4, "folders, open, search, close: $follow")
            val again = commands(c, out) { it.followUps("Wartet", "Tasks") }
            assertTrue("SEARCH" in again && "LIST" !in again, "the folders are known: $again")
        }
    }

    @Test
    fun aNumberFromBeforeTheMailboxWasRenumberedTouchesNoOtherMail() {
        deliver("Ann <ann@example.com>", "one", "hello")
        val m = client.inbox().mails.single()
        val old = m.validity!! - 1
        fun refused(what: () -> Unit) { kotlin.test.assertFailsWith<MailClient.Renumbered> { what() } }
        // Also right after a new reading: what counts is when the number was handed out.
        refused { client.move("INBOX", m.uid, "Archive", validity = old) }
        refused { client.moveMany("INBOX", listOf(m.uid), "Archive", old) }
        refused { client.setFlagged("INBOX", m.uid, true, old) }
        refused { client.setSeen("INBOX", m.uid, true, old) }
        refused { client.read("INBOX", m.uid, old) }
        refused { client.previews("INBOX", listOf(m.uid), old) }
        assertEquals(m, client.list("INBOX").single())
        client.move("INBOX", m.uid, "Archive", validity = m.validity)
        assertEquals(0, client.list("INBOX").size)
        kotlin.test.assertFailsWith<MailClient.MailGone> { client.move("INBOX", m.uid, "Archive", validity = m.validity) }
    }

    @Test
    fun aSecondReadingSeesChangesMadeElsewhere() {
        repeat(3) { deliver("Ann <ann@example.com>", "mail $it", "hello") }
        MailClient(account).use { c ->
            val before = c.inbox().mails
            client.setSeen("INBOX", before[0].uid, true)
            client.setFlagged("INBOX", before[1].uid, true)
            client.move("INBOX", before[2].uid, "Archive")
            deliver("Bob <bob@example.com>", "new one", "hello")
            val after = c.inbox()
            assertEquals(client.list("INBOX", 200), after.mails)
            assertEquals(listOf(before[1].uid), after.kept.map { it.uid })
            assertTrue(after.mails.single { it.uid == before[0].uid }.seen)
            assertEquals("new one", after.mails.first().subject)
        }
    }

    @Test
    fun theOldInboxIsCountedAndListedOnRequest() {
        repeat(3) { deliver("Ann <ann@example.com>", "mail $it", "hello") }
        val tomorrow = java.util.Date(System.currentTimeMillis() + 2 * 86_400_000L)
        val hidden = client.inbox(tomorrow)
        assertEquals(client.listFrom("INBOX", tomorrow), hidden.mails)
        assertEquals(client.countOld("INBOX", tomorrow), hidden.hidden)
        assertEquals(emptyList(), hidden.older)
        assertEquals(client.listBefore("INBOX", tomorrow), client.inbox(tomorrow, withOlder = true).older)
    }

    @Test
    fun followUpsFindWaitingMailsNudgesAndTasks() {
        val id = client.send(Outgoing(to = listOf("you@test.example"), subject = "question", text = "x"), flagCopy = true)
        client.send(Outgoing(to = listOf("you@test.example"), subject = "nudge", text = "x", inReplyTo = id), flagCopy = true)
        client.ensureFolder("Tasks")
        deliver("Ann <ann@example.com>", "task", "hello")
        client.move("INBOX", client.list("INBOX").first { it.subject == "task" }.uid, "Tasks")
        val f = client.followUps("Wartet", "Tasks")
        assertEquals(setOf("question", "nudge"), f.waiting.map { it.subject }.toSet())
        assertEquals(setOf(f.waiting.single { it.subject == "nudge" }.uid), f.nudges)
        assertEquals(listOf("task"), f.tasks.map { it.subject })
    }
}
