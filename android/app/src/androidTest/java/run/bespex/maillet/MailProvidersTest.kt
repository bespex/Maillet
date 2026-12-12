package run.bespex.maillet

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import run.bespex.maillet.core.Security

/** The provider list: the shipped file is valid and finds what it should; broken or foreign entries are handled as agreed. */
@RunWith(AndroidJUnit4::class)
class MailProvidersTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun shippedListFindsProvidersByAddress() {
        val list = MailProviders.local(ctx)
        val mb = list.find("Me@Mailbox.org")!!
        assertEquals("imap.mailbox.org", mb.imapHost)
        assertEquals(Security.SSL, mb.smtpSecurity)
        assertEquals("app-password", mb.method)
        assertEquals("Archive", mb.archiveFolder)
        assertEquals(Security.STARTTLS, list.find("a@web.de")!!.smtpSecurity)
        assertFalse(list.find("x@outlook.com")!!.signInSupported)
        assertTrue(list.find("x@gmail.com")!!.appPasswordLink!!.startsWith("https://"))
        assertNull(list.find("x@unknown.example"))
    }

    @Test
    fun brokenFilesAreRejectedAndUnknownWaysAreSkipped() {
        val good = ctx.assets.open("mail-providers.json").use { it.readBytes().decodeToString() }
        assertNotNull(MailProviders.parse(good))
        assertNull(MailProviders.parse(good.replace("https://myaccount.google.com", "http://myaccount.google.com")))
        assertNull(MailProviders.parse(good.replace("imap.mailbox.org", "imap.mailbox.org/evil")))
        assertNull(MailProviders.parse(good.replace("\"port\": 993", "\"port\": 99999")))
        assertNull(MailProviders.parse("{\"schema\":2,\"updated\":\"2026-01-01\",\"providers\":[]}"))
        val withNew = MailProviders.parse(good.replace("\"method\": \"oauth2\"", "\"method\": \"passkey\""))!!
        assertNull(withNew.find("x@outlook.com"))
        assertNotNull(withNew.find("x@gmx.de"))
    }
}
