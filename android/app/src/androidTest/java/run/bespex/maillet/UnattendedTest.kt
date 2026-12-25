package run.bespex.maillet

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import run.bespex.maillet.core.AccountSettings
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.MailSummary
import run.bespex.maillet.core.Outgoing
import run.bespex.maillet.core.Person
import run.bespex.maillet.core.Security
import run.bespex.maillet.core.ServerSettings

/**
 * What Maillet does while it is not open: sending a mail whose time to undo is over, and the buttons of a notification. Against the
 * GreenMail server of [MailCoreOnDeviceTest]; skipped without it, and on a phone that has accounts set up.
 */
@RunWith(AndroidJUnit4::class)
class UnattendedTest {
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val settings = AccountSettings(
        imap = ServerSettings("10.0.2.2", 3993, Security.SSL), smtp = ServerSettings("10.0.2.2", 3465, Security.SSL),
        user = "me", password = "pw", address = "me@test.example", allowInvalidCerts = true,
    )
    private val account = Account("unattended", "Test", settings)
    private val queue = SendQueue(app)
    private val nm = app.getSystemService(NotificationManager::class.java)
    private val run = java.util.UUID.randomUUID().toString()
    private var mine = false

    @Before
    fun setUp() {
        assumeTrue("no GreenMail on the host", runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress("10.0.2.2", 3993), 2000) } }.isSuccess)
        assumeTrue("accounts are set up", AccountStore(app).load().isEmpty())
        mine = true
        AccountStore(app).save(listOf(account))
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        nm.cancelAll()
    }

    @After
    fun tearDown() {
        if (!mine) return
        AccountStore(app).save(emptyList())
        queue.all().forEach { queue.drop(it.id) }
        nm.cancelAll()
    }

    private fun <T> server(block: (MailClient) -> T): T = MailClient(settings).use(block)
    private fun inbox() = server { c -> c.list("INBOX").filter { it.subject == run } }
    private fun until(what: String, seconds: Int = 40, ok: () -> Boolean) {
        repeat(seconds * 2) { if (ok()) return; Thread.sleep(500) }
        throw AssertionError("not in time: $what")
    }
    private fun problem() = nm.activeNotifications.map { it.notification }.firstOrNull { it.channelId == Notifier.CHANNEL_PROBLEM && it.extras.getString(Notification.EXTRA_TITLE) == run }

    /** A mail that waits as a draft, as the app leaves it behind when it is closed. */
    private fun waiting(finish: MailRef? = null): Queued = server { c ->
        val (folder, uid) = c.saveDraft(Outgoing(to = listOf("me@test.example"), subject = run, text = "sent by the worker"))
        Queued(run, account.id, MailRef(folder, uid!!, c.summary(folder, uid)!!.validity), run, finish = finish).also(queue::put)
    }
    private fun draftLeft(q: Queued) = server { it.summary(q.draft.folder, q.draft.uid) } != null

    @Test
    fun aMailLeavesOnceWithTheAppClosed() {
        val answered = server { c ->
            val id = c.send(Outgoing(to = listOf("me@test.example"), subject = "answered $run", text = "question"))
            MailRef.of(c.list("INBOX").first { it.messageId == id })
        }
        val q = waiting(finish = answered)
        SendQueue.schedule(app, q.id, 0, grace = 0)
        until("sent") { queue.get(q.id) == null }
        assertEquals(1, inbox().size)
        assertTrue("the draft is gone", !draftLeft(q))
        assertNull("the answered mail is done", server { it.summary("INBOX", answered.uid) })
        // Asked once more: nothing is left to send.
        SendQueue.schedule(app, q.id, 0, grace = 0)
        Thread.sleep(3000)
        assertEquals(1, inbox().size)
        assertNull(problem())
    }

    @Test
    fun aMailTakenBackDoesNotLeave() {
        val q = waiting()
        assertEquals(SendQueue.Claim.MINE, queue.claim(q.id))
        assertEquals("nobody else gets it", SendQueue.Claim.BUSY, SendQueue(app).claim(q.id))
        queue.drop(q.id)
        SendQueue.schedule(app, q.id, 0, grace = 0)
        Thread.sleep(3000)
        assertEquals(0, inbox().size)
        assertTrue(draftLeft(q))
    }

    @Test
    fun aDraftBeingWrittenOnDoesNotLeave() {
        val q = waiting()
        queue.hold(q.account, q.draft.folder, q.draft.uid)
        assertEquals(SendQueue.Claim.GONE, queue.claim(q.id))
    }

    /** The app ended in the middle of sending: the mail may be out, so it is not sent again but told. */
    @Test
    fun aMailThatMayHaveLeftIsToldNotSentAgain() {
        val q = waiting().copy(claimed = true)
        queue.put(q)
        SendQueue.schedule(app, q.id, 0, grace = 0)
        until("told") { problem() != null }
        assertEquals(app.getString(R.string.send_maybe), problem()!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(0, inbox().size)
        assertTrue(draftLeft(q))
        assertNull(queue.get(q.id))
    }

    private fun announced(): Pair<MailSummary, String> {
        val mail = server { c -> c.send(Outgoing(to = listOf("me@test.example"), subject = run, text = "x")).let { id -> c.list("INBOX").first { it.messageId == id } } }
        Prefs(app).setLastUid(account.id, mail.uid - 1)
        Notifier.report(app, account, listOf(mail.copy(seen = false, from = Person("Ada", "ada@test.example"))))
        val tag = Notifier.tag(account.id, "INBOX", mail.uid)
        until("announced") { shown(tag) != null }
        return mail to tag
    }
    private fun shown(tag: String) = nm.activeNotifications.firstOrNull { it.tag == tag }?.notification

    @Test
    fun doneTakesTheNotificationAwayOnceItIsDone() {
        val (mail, tag) = announced()
        shown(tag)!!.actions[0].actionIntent.send()
        until("done") { shown(tag) == null }
        assertNull(server { it.summary("INBOX", mail.uid) })
    }

    @Test
    fun doneThatFailsBringsTheNotificationBack() {
        val (mail, tag) = announced()
        // The server cannot be reached.
        AccountStore(app).save(listOf(account.copy(settings = settings.copy(imap = settings.imap.copy(port = 3994)))))
        shown(tag)!!.actions[0].actionIntent.send()
        val expected = app.getString(R.string.act_not_done, app.getString(R.string.err_no_network))
        until("told") { shown(tag)?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() == expected }
        val n = shown(tag)!!
        assertEquals("the buttons are back", 2, n.actions.size)
        assertTrue(n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString().contains(run))
        assertNotNull(server { it.summary("INBOX", mail.uid) })
        // With the server back, the same button works.
        AccountStore(app).save(listOf(account))
        n.actions[0].actionIntent.send()
        until("done") { shown(tag) == null }
        assertNull(server { it.summary("INBOX", mail.uid) })
    }

    /** "Im Blick" and what "all done" under "Nebenbei" takes along: exactly what is listed there. */
    @Test
    fun anExpectedAnswerIsNoAsideMail() {
        fun mail(uid: Long) = MailSummary("INBOX", uid, "<$uid@x>", null, emptyList(), null, emptyList(), "s$uid", null, seen = false, flagged = false, bulk = true, hasAttachments = false)
        val news = Item(account, mail(1), Kind.NOISE)
        val answer = Item(account, mail(2), Kind.NOISE, answerTo = mail(9))
        val focus = Item(account, mail(3), Kind.NOISE)
        val person = Item(account, mail(4), Kind.NEW)
        val v = inView(listOf(news, answer, focus, person), focus.key)
        assertEquals(listOf(focus, answer, person), v.news)
        assertEquals(listOf(news), v.noise)
    }
}
