package run.bespex.maillet

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import run.bespex.maillet.core.Security
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** One mail service of the list in the repository `Data` (`mail-providers/v1/providers.json`). */
data class MailProvider(
    val id: String,
    val name: String,
    val domains: List<String>,
    val imapHost: String, val imapPort: Int, val imapSecurity: Security,
    val smtpHost: String, val smtpPort: Int, val smtpSecurity: Security,
    /** "password", "app-password" or "oauth2" (which Maillet cannot sign in with, A4). */
    val method: String,
    val usernameIsLocalPart: Boolean,
    val noteDe: String?, val noteEn: String?,
    val appPasswordLink: String?, val docsLink: String?,
    val archiveFolder: String?,
) {
    val signInSupported: Boolean get() = method != "oauth2"
    fun note(): String? = if (Locale.getDefault().language == "de") noteDe else noteEn
}

data class ProviderList(val updated: String, val providers: List<MailProvider>) {
    /** What "Add account" offers: services that take a password and are a goal of Maillet (A73). */
    val offered: List<MailProvider> get() = providers.filter { it.signInSupported && it.id !in LEFT_OUT }

    /** The entry for the domain of an address, if the list knows it; also one Maillet cannot sign in to, to say so. */
    fun find(address: String): MailProvider? {
        val domain = address.substringAfter('@', "").trim().lowercase()
        return providers.firstOrNull { domain in it.domains && it.id !in LEFT_OUT }
    }

    private companion object {
        /** In the shared list, but neither offered nor filled in; set up by hand such an account works. */
        val LEFT_OUT = setOf("icloud")
    }
}

/**
 * The list of providers: the file shipped with the app, a copy in the cache folder and the fresh one from the
 * `main` branch of `Data`. The newer valid one counts. Only the fixed address of the file is fetched, nothing
 * about the user (the lookup by domain happens here); a broken file is ignored.
 */
object MailProviders {
    private const val URL_RAW = "https://raw.githubusercontent.com/bespex/Data/main/mail-providers/v1/providers.json"
    private val HOST = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$")

    /** What is at hand without the network: the newer of the cache and the shipped file. */
    fun local(c: Context): ProviderList {
        val bundled = c.assets.open("mail-providers.json").use { parse(it.readBytes().decodeToString()) }
        val cached = cacheFile(c).takeIf { it.exists() }?.let { parse(it.readText()) }
        return listOfNotNull(bundled, cached).maxByOrNull { it.updated } ?: ProviderList("", emptyList())
    }

    /** Loads the list from the net; stores it when it is valid and newer. Returns the list that counts now. */
    fun refresh(c: Context): ProviderList {
        runCatching {
            val con = URL(URL_RAW).openConnection() as HttpURLConnection
            con.connectTimeout = 8000; con.readTimeout = 8000
            con.setRequestProperty("Accept", "application/json")
            con.setRequestProperty("User-Agent", "Maillet")
            val text = con.inputStream.use { it.readBytes().decodeToString() }
            if (parse(text) != null) cacheFile(c).writeText(text)
        }
        return local(c)
    }

    private fun cacheFile(c: Context) = File(c.cacheDir, "mail-providers.json")

    /** Checks like `providers.schema.json` and `providers.check.py` do; null when the file is not usable. */
    fun parse(text: String): ProviderList? = runCatching {
        val root = JSONObject(text)
        if (root.getInt("schema") != 1) return null
        val list = root.getJSONArray("providers")
        val out = mutableListOf<MailProvider>()
        val seen = mutableSetOf<String>()
        for (i in 0 until list.length()) {
            val p = list.getJSONObject(i)
            val auth = p.getJSONObject("auth")
            val method = auth.getString("method")
            // A way of signing in this version does not know: leave the entry out (the rest stays usable).
            if (method !in setOf("password", "app-password", "oauth2")) continue
            val imap = server(p.getJSONObject("imap")) ?: return null
            val smtp = server(p.getJSONObject("smtp")) ?: return null
            val domains = strings(p.getJSONArray("domains"))
            if (domains.isEmpty() || domains.any { !HOST.matches(it) || !seen.add(it) }) return null
            val links = p.optJSONObject("links")
            val appLink = links?.optString("app_password", "")?.takeIf { it.isNotEmpty() }
            val docsLink = links?.optString("docs", "")?.takeIf { it.isNotEmpty() }
            if (listOfNotNull(appLink, docsLink).any { !it.startsWith("https://") || it.any(Char::isWhitespace) }) return null
            val note = p.optJSONObject("note")
            out += MailProvider(
                id = p.getString("id"), name = p.getString("name"), domains = domains,
                imapHost = imap.host, imapPort = imap.port, imapSecurity = imap.security,
                smtpHost = smtp.host, smtpPort = smtp.port, smtpSecurity = smtp.security,
                method = method, usernameIsLocalPart = auth.getString("username") == "local-part",
                noteDe = note?.optString("de"), noteEn = note?.optString("en"),
                appPasswordLink = appLink, docsLink = docsLink,
                archiveFolder = p.optString("archive_folder", "").takeIf { it.isNotEmpty() },
            )
        }
        ProviderList(root.getString("updated"), out)
    }.getOrNull()

    private class Srv(val host: String, val port: Int, val security: Security)

    private fun server(o: JSONObject): Srv? {
        val host = o.getString("host")
        val port = o.getInt("port")
        val sec = when (o.getString("security")) { "ssl" -> Security.SSL; "starttls" -> Security.STARTTLS; else -> return null }
        return if (HOST.matches(host) && port in 1..65535) Srv(host, port, sec) else null
    }

    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
}
