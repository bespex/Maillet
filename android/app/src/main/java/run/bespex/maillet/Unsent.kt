package run.bespex.maillet

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import run.bespex.maillet.core.Outgoing
import java.io.File

/**
 * A mail that is being written or on its way out and not yet safe on the server: kept on the phone so that the text outlives
 * a failed send and the end of the app. Without its files (they can be large); the account by its id, never its password.
 * [sending]: it was handed over to be sent, so it may have gone out after all.
 */
data class Unsent(
    val id: String, val account: String, val to: List<String>, val cc: List<String>, val bcc: List<String>, val subject: String, val text: String,
    val inReplyTo: String?, val references: List<String>, val sending: Boolean,
) {
    companion object {
        fun of(id: String, account: Account, out: Outgoing, sending: Boolean) =
            Unsent(id, account.id, out.to, out.cc, out.bcc, out.subject, out.text, out.inReplyTo, out.references, sending)
    }
}

/** The unsent mails, one small JSON file each in `unsent/` of the app's private folder; gone once the server has the mail or a draft of it. */
class UnsentStore(context: Context) {
    private val dir = File(context.filesDir, "unsent")

    private fun file(id: String) = File(dir, id.replace(Regex("[^A-Za-z0-9-]"), "_") + ".json")

    @Synchronized
    fun save(u: Unsent) {
        live += u.id
        runCatching {
            dir.mkdirs()
            val json = JSONObject().apply {
                put("id", u.id); put("account", u.account); put("to", JSONArray(u.to)); put("cc", JSONArray(u.cc)); put("bcc", JSONArray(u.bcc))
                put("subject", u.subject); put("text", u.text); put("inReplyTo", u.inReplyTo ?: JSONObject.NULL); put("references", JSONArray(u.references))
                put("sending", u.sending)
            }
            val tmp = File(dir, file(u.id).name + ".tmp")
            tmp.writeText(json.toString())
            tmp.renameTo(file(u.id))
        }.onFailure { android.util.Log.w("Maillet", "keeping the unsent mail failed: ${it.javaClass.simpleName}") }
    }

    @Synchronized
    fun remove(id: String) { runCatching { file(id).delete() } }

    /**
     * What is left from an earlier run, oldest first; a file that cannot be read is dropped. A mail that this run already has in
     * hand (open in writing in another window of the app) is not handed out a second time.
     */
    @Synchronized
    fun all(): List<Unsent> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedBy { it.lastModified() }.mapNotNull { f ->
        runCatching {
            val o = JSONObject(f.readText())
            fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            Unsent(
                o.getString("id"), o.optString("account"), list("to"), list("cc"), list("bcc"), o.optString("subject"), o.optString("text"),
                if (o.isNull("inReplyTo")) null else o.optString("inReplyTo"), list("references"), o.optBoolean("sending"),
            )
        }.onFailure { f.delete() }.getOrNull()
    }.filter { live.add(it.id) }

    private companion object {
        /** The ids this run of the app has written or handed out. */
        val live: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    }
}
