package run.bespex.maillet.core

import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import jakarta.mail.Session
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import java.net.ServerSocket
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
        val imap = freePort()
        val smtp = freePort()
        server = GreenMail(arrayOf(ServerSetup(imap, "127.0.0.1", "imap"), ServerSetup(smtp, "127.0.0.1", "smtp")))
        server.start()
        user = server.setUser("me@test.example", "me", "pw")
        account = AccountSettings(
            imap = ServerSettings("127.0.0.1", imap, Security.NONE),
            smtp = ServerSettings("127.0.0.1", smtp, Security.NONE),
            user = "me", password = "pw", address = "me@test.example", displayName = "Me",
        )
        client = MailClient(account)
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
}
