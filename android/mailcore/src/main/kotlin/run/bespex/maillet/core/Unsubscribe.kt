package run.bespex.maillet.core

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL

/**
 * Leaving a newsletter by what its header offers (RFC 2369, RFC 8058): a request that needs no page, a mail, or a page in the
 * browser. Nothing here runs without the user asking for it. The cases are shared with the desktop app (`unsubscribe.rs`,
 * `tools/check-shared.sh`).
 */
object Unsubscribe {
    /** [oneClick] leaves with one request, only if the mail provider vouched for the sender; [web] is a page to finish on. */
    data class Offer(val oneClick: String? = null, val mail: LeaveMail? = null, val web: String? = null)
    data class LeaveMail(val to: String, val subject: String, val body: String)

    sealed interface Outcome {
        /** The request or the mail has left; whether the sender obeys is theirs. */
        data object Sent : Outcome
        /** To be finished on this page. */
        data class Page(val url: String) : Outcome
    }

    private const val TIMEOUT = 20_000
    private val ENTRY = Regex("<([^<>]*)>")
    private val BLANK = Regex("\\s+")
    private val DKIM_PASS = Regex("(?:^|[;\\s])dkim\\s*=\\s*pass\\b([^;]*)", RegexOption.IGNORE_CASE)
    private val DMARC_PASS = Regex("(?:^|[;\\s])dmarc\\s*=\\s*pass\\b", RegexOption.IGNORE_CASE)
    private val SIGNER = Regex("header\\.[di]\\s*=\\s*(?:[^\\s;@]*@)?([a-z0-9.-]+)", RegexOption.IGNORE_CASE)
    private val INSIDE = listOf(".local", ".localhost", ".internal", ".lan", ".home", ".home.arpa", ".fritz.box")

    /**
     * Reads the headers `List-Unsubscribe`, `List-Unsubscribe-Post` and the topmost `Authentication-Results` (the one the own
     * mail provider wrote). Null if there is no way out.
     */
    fun offer(from: String, unsubscribe: String, post: String?, results: String?): Offer? {
        val entries = ENTRY.findAll(unsubscribe).map { it.groupValues[1].replace(BLANK, "") }.toList().ifEmpty { unsubscribe.split(',').map(String::trim) }
        val web = entries.firstOrNull { publicHost(it) != null }
        val mail = entries.firstNotNullOfOrNull(::leaveMail)
        if (web == null && mail == null) return null
        val announced = post?.trim().equals("List-Unsubscribe=One-Click", ignoreCase = true)
        val oneClick = if (announced && results != null && vouched(from, results)) entries.firstOrNull { it.startsWith("https://", true) && publicHost(it) != null } else null
        return Offer(oneClick, mail, web)
    }

    /** Whether the provider found the mail signed by the sender's own domain. */
    private fun vouched(from: String, results: String): Boolean {
        val domain = from.substringAfterLast('@').lowercase()
        fun same(signer: String): Boolean {
            val d = signer.trim('.').lowercase()
            return '.' in d && (d == domain || domain.endsWith(".$d") || d.endsWith(".$domain"))
        }
        return domain.isNotEmpty() && (DMARC_PASS.containsMatchIn(results) || DKIM_PASS.findAll(results).any { m -> SIGNER.findAll(m.groupValues[1]).any { same(it.groupValues[1]) } })
    }

    /** Host of an http(s) address out in the internet; null for anything that could point into the own network. */
    private fun publicHost(url: String): String? {
        val u = runCatching { URI(url) }.getOrNull() ?: runCatching { URL(url).let { URI(it.protocol, it.authority, null, null, null) } }.getOrNull() ?: return null
        val host = u.host?.trimEnd('.')?.lowercase() ?: return null
        val named = '.' in host && !host.startsWith("[") && INSIDE.none(host::endsWith) && !host.all { it.isDigit() || it == '.' }
        return host.takeIf { (u.scheme.equals("http", true) || u.scheme.equals("https", true)) && u.rawUserInfo == null && named }
    }

    internal fun isPublic(ip: InetAddress): Boolean {
        val b = ip.address.map { it.toInt() and 0xff }
        if (ip.isAnyLocalAddress || ip.isLoopbackAddress || ip.isLinkLocalAddress || ip.isSiteLocalAddress || ip.isMulticastAddress) return false
        return if (b.size == 4) b[0] != 0 && !(b[0] == 100 && b[1] in 64..127) && b.any { it != 255 } else (b[0] and 0xfe) != 0xfc
    }

    private fun leaveMail(url: String): LeaveMail? {
        if (!url.startsWith("mailto:", true)) return null
        val rest = url.drop(7)
        val to = decode(rest.substringBefore('?'))
        if (to.count { it == '@' } != 1 || to.startsWith('@') || to.endsWith('@') || to.any { it.isWhitespace() || it.isISOControl() || it in ",;<>\"" }) return null
        val fields = rest.substringAfter('?', "").split('&').filter { '=' in it }
        fun field(name: String) = fields.firstOrNull { it.substringBefore('=').equals(name, true) }?.let { decode(it.substringAfter('=')).take(2000) }
        return LeaveMail(to, field("subject")?.replace(BLANK, " ")?.trim()?.ifEmpty { null } ?: "unsubscribe", field("body")?.ifBlank { null } ?: "unsubscribe")
    }

    /** Percent signs only: a plus is a plus here. */
    private fun decode(s: String): String {
        val raw = s.toByteArray()
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < raw.size) {
            val v = if (raw[i] == '%'.code.toByte() && i + 2 < raw.size) String(raw, i + 1, 2, Charsets.US_ASCII).takeIf { h -> h.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' } }?.toInt(16) else null
            if (v != null) { out.write(v); i += 3 } else out.write(raw[i++].toInt())
        }
        return out.toString("UTF-8")
    }

    /** Takes the simplest way that works; a page is the last one. [send] hands a mail to the account's server. Blocks. */
    fun leave(offer: Offer, send: (Outgoing) -> Unit): Outcome {
        var failed: Exception? = null
        offer.oneClick?.let { url -> try { request(url); return Outcome.Sent } catch (e: Exception) { failed = e } }
        offer.mail?.let { m -> try { send(Outgoing(to = listOf(m.to), subject = m.subject, text = m.body)); return Outcome.Sent } catch (e: Exception) { failed = e } }
        offer.web?.takeIf { publicHost(it) != null }?.let { return Outcome.Page(it) }
        throw failed ?: IllegalStateException("no way to unsubscribe")
    }

    /** The request of RFC 8058, to an address out in the internet only. */
    private fun request(url: String) {
        val host = requireNotNull(publicHost(url)) { "not a public address" }
        require(url.startsWith("https://", true))
        val all = InetAddress.getAllByName(host)
        check(all.isNotEmpty() && all.all(::isPublic)) { "$host is not out in the internet" }
        post(url)
    }

    /** Without cookies, and without following a redirect: a sender must not answer with one. */
    internal fun post(url: String) {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.connectTimeout = TIMEOUT; c.readTimeout = TIMEOUT
            c.requestMethod = "POST"; c.doOutput = true
            // Android would name the phone's model otherwise.
            c.setRequestProperty("User-Agent", "Mozilla/5.0")
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write("List-Unsubscribe=One-Click".toByteArray()) }
            check(c.responseCode in 200..299) { "the server answered ${c.responseCode}" }
        } finally {
            c.disconnect()
        }
    }
}
