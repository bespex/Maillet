package run.bespex.maillet.core

import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class UnsubscribeTest {
    private fun JSONObject.text(k: String) = if (isNull(k)) null else getString(k)

    /** The same headers as in `unsubscribe.rs`. */
    @Test
    fun theCasesSharedWithTheDesktop() {
        val cases = JSONArray(javaClass.getResource("/unsubscribe-cases.json")!!.readText())
        for (c in (0 until cases.length()).map(cases::getJSONObject)) {
            val mail = c.optJSONObject("mail")?.let { Unsubscribe.LeaveMail(it.getString("to"), it.getString("subject"), it.getString("body")) }
            val found = Unsubscribe.offer(c.getString("from"), c.getString("unsubscribe"), c.text("post"), c.text("results")) ?: Unsubscribe.Offer()
            assertEquals(Unsubscribe.Offer(c.text("one_click"), mail, c.text("web")), found, c.getString("name"))
        }
    }

    @Test
    fun addressesOfTheOwnNetworkAreNotPublic() {
        for (ip in listOf("10.0.0.1", "192.168.0.1", "127.0.0.1", "169.254.1.1", "100.64.0.1", "0.0.0.0", "::1", "fd00::1", "fe80::1", "::ffff:10.0.0.1")) assertTrue(!Unsubscribe.isPublic(InetAddress.getByName(ip)), ip)
        assertTrue(Unsubscribe.isPublic(InetAddress.getByName("93.184.216.34")) && Unsubscribe.isPublic(InetAddress.getByName("2606:2800:220:1::1")))
    }

    @Test
    fun theRequest() {
        val asked = ArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        for ((path, status) in listOf("/ok" to 200, "/moved" to 302, "/gone" to 404)) server.createContext(path) { x ->
            asked += "${x.requestMethod} ${x.requestURI} ${x.requestHeaders.getFirst("Content-Type")} ${String(x.requestBody.readBytes())}"
            if (status == 302) x.responseHeaders.add("Location", "/ok")
            x.sendResponseHeaders(status, -1); x.close()
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            Unsubscribe.post("$base/ok?id=1")
            assertEquals(listOf("POST /ok?id=1 application/x-www-form-urlencoded List-Unsubscribe=One-Click"), asked)
            assertFails { Unsubscribe.post("$base/moved") }
            assertFails { Unsubscribe.post("$base/gone") }
            assertEquals(3, asked.size, "a redirect is not followed")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun aMailBeforeAPageAndAPageWhenNothingElseWorks() {
        val mail = Unsubscribe.LeaveMail("off@x.example", "off", "please")
        val sent = ArrayList<Outgoing>()
        val both = Unsubscribe.Offer(mail = mail, web = "https://shop.example/u")
        assertEquals(Unsubscribe.Outcome.Sent, Unsubscribe.leave(both) { sent += it })
        assertEquals(listOf(Outgoing(to = listOf("off@x.example"), subject = "off", text = "please")), sent)
        assertEquals(Unsubscribe.Outcome.Page("https://shop.example/u"), Unsubscribe.leave(both) { error("no SMTP") })
        assertFails { Unsubscribe.leave(Unsubscribe.Offer(mail = mail)) { error("no SMTP") } }
    }
}
