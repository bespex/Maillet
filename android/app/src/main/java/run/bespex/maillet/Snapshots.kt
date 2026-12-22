package run.bespex.maillet

import android.content.Context
import run.bespex.maillet.core.Snapshot
import java.io.File

/** The last reading of each account ([Snapshot]), one small file each in `last/` of the app's private folder; never part of a backup. */
class SnapshotStore(context: Context) {
    private val dir = File(context.filesDir, "last")
    private val written = HashMap<String, Snapshot>()

    private fun file(account: String) = File(dir, account.replace(Regex("[^A-Za-z0-9-]"), "_") + ".json")

    @Synchronized
    fun load(account: String): Snapshot? = runCatching { file(account).takeIf { it.exists() }?.readText()?.let(Snapshot::fromJson) }.getOrNull()?.also { written[account] = it }

    /** Writes only what changed. */
    @Synchronized
    fun save(account: String, s: Snapshot) {
        if (written[account] == s) return
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, file(account).name + ".tmp")
            tmp.writeText(s.toJson())
            check(tmp.renameTo(file(account)))
            written[account] = s
        }.onFailure { android.util.Log.w("Maillet", "keeping the last reading failed: ${it.javaClass.simpleName}") }
    }

    @Synchronized
    fun remove(account: String) { written.remove(account); file(account).delete() }
}
