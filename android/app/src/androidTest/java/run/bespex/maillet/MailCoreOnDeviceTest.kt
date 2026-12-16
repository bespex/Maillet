package run.bespex.maillet

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import run.bespex.maillet.core.AccountSettings
import run.bespex.maillet.core.IdleWatcher
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.Outgoing
import run.bespex.maillet.core.Security
import run.bespex.maillet.core.ServerSettings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The mail core on a real Android runtime (E2): Jakarta Mail, TLS and IDLE against a GreenMail standalone server on the
 * host (`java -Dgreenmail.setup.test.all -Dgreenmail.hostname=0.0.0.0 -Dgreenmail.users=me:pw@test.example -jar greenmail-standalone.jar`),
 * which the emulator reaches as 10.0.2.2. Skipped when that server is not there.
 */
@RunWith(AndroidJUnit4::class)
class MailCoreOnDeviceTest {
    private val account = AccountSettings(
        imap = ServerSettings("10.0.2.2", 3993, Security.SSL),
        smtp = ServerSettings("10.0.2.2", 3465, Security.SSL),
        user = "me", password = "pw", address = "me@test.example", allowInvalidCerts = true,
    )

    private fun serverThere() = runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress("10.0.2.2", 3993), 2000) } }.isSuccess

    @Test
    fun readsSendsMovesOverTls() {
        org.junit.Assume.assumeTrue("no GreenMail on the host", serverThere())
        MailClient(account).use { c ->
            assertTrue(c.testConnection().startsWith("Connected"))
            val id = c.send(Outgoing(to = listOf("me@test.example"), subject = "device test", text = "hello from the phone"))
            val mail = c.list("INBOX").first { it.messageId == id }
            assertEquals("device test", mail.subject)
            assertEquals("hello from the phone", c.read("INBOX", mail.uid).text?.trim())
            assertTrue(c.list("Sent").any { it.messageId == id })
            c.move("INBOX", mail.uid, c.archiveFolder())
            assertTrue(c.list("INBOX").none { it.messageId == id })
        }
    }

    @Test
    fun idleReportsANewMail() {
        org.junit.Assume.assumeTrue("no GreenMail on the host", serverThere())
        val got = CountDownLatch(1)
        MailClient(account).use { c ->
            val w = IdleWatcher(c, onNew = { got.countDown() })
            w.start()
            try {
                Thread.sleep(1500)
                MailClient(account).use { it.send(Outgoing(to = listOf("me@test.example"), subject = "idle test", text = "x"), saveCopy = false) }
                assertTrue("IDLE reports the mail", got.await(15, TimeUnit.SECONDS))
            } finally {
                w.stop()
            }
        }
    }
}
