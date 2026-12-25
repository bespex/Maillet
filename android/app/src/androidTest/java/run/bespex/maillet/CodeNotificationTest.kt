package run.bespex.maillet

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import run.bespex.maillet.core.AccountSettings
import run.bespex.maillet.core.Codes
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.MailSummary
import run.bespex.maillet.core.Outgoing
import run.bespex.maillet.core.Security
import run.bespex.maillet.core.ServerSettings

/** One-time codes in notifications. All but the first test need the GreenMail server of [MailCoreOnDeviceTest]. */
@RunWith(AndroidJUnit4::class)
class CodeNotificationTest {
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val settings = AccountSettings(
        imap = ServerSettings("10.0.2.2", 3993, Security.SSL), smtp = ServerSettings("10.0.2.2", 3465, Security.SSL),
        user = "me", password = "pw", address = "me@test.example", allowInvalidCerts = true,
    )
    private val account = Account("codes", "Test", settings)
    private val nm = app.getSystemService(NotificationManager::class.java)
    private var mine = false

    @After
    fun tearDown() {
        if (!mine) return
        AccountStore(app).save(emptyList())
        nm.cancelAll()
    }

    /** Android has other regular expressions than the JVM the unit tests run on. */
    @Test
    fun theSharedCasesOnAndroid() {
        val cases = JSONArray(InstrumentationRegistry.getInstrumentation().context.assets.open("code-cases.json").reader().readText())
        val wrong = (0 until cases.length()).map(cases::getJSONObject).mapNotNull { c ->
            val expected = if (c.isNull("code")) null else c.getString("code")
            val found = Codes.find(c.getString("subject"), c.getString("text"))
            if (found == expected) null else "${c.getString("name")}: $found instead of $expected"
        }
        assertEquals(emptyList<String>(), wrong)
        assertTrue(cases.length() > 100)
    }

    /** Sends a mail to the test server and reports it as the push service would. */
    private fun arrive(subject: String, text: String, change: (MailSummary) -> MailSummary = { it }): MailSummary {
        assumeTrue("no GreenMail on the host", runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress("10.0.2.2", 3993), 2000) } }.isSuccess)
        assumeTrue("accounts are set up", mine || AccountStore(app).load().isEmpty())
        mine = true
        AccountStore(app).save(listOf(account))
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val m = MailClient(settings).use { c ->
            val id = c.send(Outgoing(to = listOf("me@test.example"), subject = subject, text = text))
            c.list("INBOX").first { it.messageId == id }
        }
        Prefs(app).setLastUid(account.id, m.uid - 1)
        Notifier.report(app, account, listOf(change(m)))
        Thread.sleep(500)
        return m
    }
    private fun now(m: MailSummary): Notification? = nm.activeNotifications.firstOrNull { it.tag == Notifier.tag(account.id, m.folder, m.uid) }?.notification
    /** The first notification after the start of a phone may take a moment. */
    private fun shown(m: MailSummary): Notification {
        repeat(20) { now(m)?.let { return it }; Thread.sleep(500) }
        throw AssertionError("no notification for ${m.subject}")
    }

    @Test
    fun aCodeOfAnAsideMailIsShownAndCopied() {
        val m = arrive("Ihr Anmeldecode", "Guten Tag,\n\nIhr Code lautet:\n\n739 105\n\nEr ist 10 Minuten gültig.") { it.copy(bulk = true) }
        val n = shown(m)
        assertEquals("739105", n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(Notifier.CHANNEL_CODE, n.channelId)
        assertEquals("not on the lock screen", Notification.VISIBILITY_SECRET, n.visibility)
        n.actions[0].actionIntent.send()
        Thread.sleep(1500)
        assertNull("gone once copied", now(m))
    }

    @Test
    fun aMailWithoutACodeIsAnnouncedAsBefore() {
        val m = arrive("Ihre Rechnung 482913", "Bitte überweisen Sie 1.249,00 EUR. Der Sicherheitscode Ihrer Karte wird nicht benötigt.")
        assertEquals(Notifier.CHANNEL_MAIL, shown(m).channelId)
        val aside = arrive("Newsletter", "Sign in to read 1200 articles.") { it.copy(bulk = true) }
        assertNull("aside mail stays silent", now(aside))
    }

    @Test
    fun anOldCodeIsAnOrdinaryMail() {
        val m = arrive("Ihr Anmeldecode", "Ihr Code lautet 739105") { it.copy(date = java.time.Instant.now().minusSeconds(7200)) }
        assertEquals(Notifier.CHANNEL_MAIL, shown(m).channelId)
    }

    @Test
    fun aMailThatCannotBeReadIsStillAnnounced() {
        val m = arrive("Ihr Anmeldecode", "Ihr Code lautet 739105") { it.copy(validity = 1) }
        assertEquals(Notifier.CHANNEL_MAIL, shown(m).channelId)
    }

    /** Decided on another device while Maillet watches, without the app being opened. */
    @Test
    fun aNotificationGoesWhenTheMailIsDecidedElsewhere() {
        val read = arrive("Ihr Anmeldecode", "Ihr Code lautet 739105")
        val deleted = arrive("Hallo", "Bis morgen!")
        val waiting = arrive("Noch offen", "Bitte antworten.")
        listOf(read, deleted, waiting).forEach(::shown)
        val connected = java.util.concurrent.CountDownLatch(1)
        val w = run.bespex.maillet.core.IdleWatcher(
            MailClient(settings), onNew = {}, onState = { if (it is run.bespex.maillet.core.IdleWatcher.State.Connected) connected.countDown() },
            announced = { Notifier.announced(app, account.id) }, onDecided = { Notifier.decided(app, account.id, it) },
        )
        w.start()
        try {
            assertTrue(connected.await(20, java.util.concurrent.TimeUnit.SECONDS))
            MailClient(settings).use { c ->
                c.setSeen("INBOX", read.uid, true)
                repeat(20) { if (now(read) != null) Thread.sleep(500) }
                assertNull("read elsewhere", now(read))
                c.delete("INBOX", deleted.uid)
                repeat(20) { if (now(deleted) != null) Thread.sleep(500) }
                assertNull("deleted elsewhere", now(deleted))
            }
            assertEquals(setOf(waiting.uid), Notifier.announced(app, account.id))
            // The periodic check does the same.
            MailClient(settings).use { it.setSeen("INBOX", waiting.uid, true) }
        } finally {
            w.stop()
        }
        assertEquals(0, Notifier.checkAll(app))
        repeat(20) { if (now(waiting) != null) Thread.sleep(500) }
        assertNull("read elsewhere, found by the periodic check", now(waiting))
    }
}
