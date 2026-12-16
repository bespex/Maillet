package run.bespex.maillet

import android.content.Context
import org.json.JSONObject
import run.bespex.maillet.core.FolderInfo
import run.bespex.maillet.core.FolderRole
import run.bespex.maillet.core.FolderRoles
import run.bespex.maillet.core.FolderRules
import run.bespex.maillet.core.RoleRule
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** The name of a folder on screen: its role in the language of the app, else its own path as "Projekte › Atlas" (A30). */
fun folderLabel(f: FolderInfo): String =
    f.role?.let { FolderRoles.display(it, Locale.getDefault().language) } ?: folderPath(f)

/** The path without the server's prefix and separators: never `INBOX.Projekte.Atlas`. */
fun folderPath(f: FolderInfo): String {
    val parts = f.name.split(f.separator).filter { it.isNotEmpty() }
    return (if (parts.size > 1 && parts.first().equals("INBOX", ignoreCase = true)) parts.drop(1) else parts).joinToString(" › ")
}

/**
 * The folder roles of the repository `Data` (`folder-roles/v1/roles.json`): the file shipped with the app, a copy in the cache
 * and the fresh one from the `main` branch; the newer valid one counts. Only the fixed address of the file is fetched, nothing
 * about the user. A broken file is ignored, the built-in rules stay.
 */
object FolderRolesData {
    private const val URL_RAW = "https://raw.githubusercontent.com/bespex/Data/main/folder-roles/v1/roles.json"
    private val ROLES = mapOf(
        "inbox" to FolderRole.INBOX, "sent" to FolderRole.SENT, "drafts" to FolderRole.DRAFTS,
        "archive" to FolderRole.ARCHIVE, "junk" to FolderRole.JUNK, "trash" to FolderRole.TRASH,
    )

    /** Installs what is at hand without the network. */
    fun install(c: Context) {
        val bundled = c.assets.open("folder-roles.json").use { parse(it.readBytes().decodeToString()) }
        val cached = cacheFile(c).takeIf { it.exists() }?.let { parse(it.readText()) }
        listOfNotNull(bundled, cached).maxByOrNull { it.first }?.let { FolderRoles.rules = it.second }
    }

    /** Loads the file from the net and installs it when it is valid and newer. */
    fun refresh(c: Context) {
        runCatching {
            val con = URL(URL_RAW).openConnection() as HttpURLConnection
            con.connectTimeout = 8000; con.readTimeout = 8000
            con.setRequestProperty("Accept", "application/json")
            con.setRequestProperty("User-Agent", "Maillet")
            val text = con.inputStream.use { it.readBytes().decodeToString() }
            if (parse(text) != null) cacheFile(c).writeText(text)
        }
        install(c)
    }

    private fun cacheFile(c: Context) = File(c.cacheDir, "folder-roles.json")

    /** Checks like `roles.schema.json` and `roles.check.py` do; null when the file is not usable. Returns the date and the rules. */
    fun parse(text: String): Pair<String, FolderRules>? = runCatching {
        val root = JSONObject(text)
        if (root.getInt("schema") != 1) return null
        val list = root.getJSONArray("roles")
        val roles = mutableListOf<RoleRule>()
        for (i in 0 until list.length()) {
            val r = list.getJSONObject(i)
            // A role this version does not know: leave it out, the rest stays usable.
            val role = ROLES[r.getString("id")] ?: continue
            val names = r.getJSONArray("names").let { a -> (0 until a.length()).map { a.getString(it).lowercase() } }.toSet()
            val flags = r.optJSONArray("flags")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
            if (names.isEmpty() || names.any { it.isBlank() } || flags.any { !it.startsWith("\\") }) return null
            val display = r.getJSONObject("display")
            roles += RoleRule(role, flags, names, display.getString("de"), display.getString("en"))
        }
        if (roles.none { it.role == FolderRole.INBOX }) return null
        val hidden = root.getJSONObject("hidden")
        fun strings(k: String) = hidden.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } }
        root.getString("updated") to FolderRules(roles, strings("flags").toSet(), strings("paths").map { it.lowercase() }.toSet())
    }.getOrNull()
}
