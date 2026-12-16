package run.bespex.maillet

import android.content.Context
import org.json.JSONObject
import run.bespex.maillet.core.ImapSettingsStore
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.SettingsSync
import run.bespex.maillet.core.SharedSettings
import java.io.File

/** Senders the user put under "Nebenbei" or "Im Blick" by hand (A61); read by [Contacts.aside]. */
object SenderBoxes {
    @Volatile var map: Map<String, String> = emptyMap()
    fun box(address: String?): String? = address?.trim()?.lowercase()?.let(map::get)
}

/**
 * How the shared settings stand, for the settings pages: [account] is the phone's account that holds them, [label] the
 * address of the settings account, [missing] says it is not set up here; [ids] has the mailbox id of each account.
 */
data class SharedStatus(val account: String? = null, val label: String? = null, val missing: Boolean = false, val ids: Map<String, String> = emptyMap())

/** The address of an account, for people. */
fun Account.key(): String = settings.address.ifBlank { settings.user }.trim().lowercase()

/**
 * The phone's side of the shared settings (T37, A61; `docs/EINSTELLUNGEN-AUF-DEM-SERVER.md`): what the phone knows of them
 * lives in `shared-settings.json`; [run] exchanges them with the accounts and applies the result to [Prefs] and the accounts.
 */
class SharedExchange(private val context: Context, private val prefs: Prefs, private val store: AccountStore) {
    private val file = File(context.filesDir, "shared-settings.json")

    private fun managesGlobal(k: String) = k == "delete.inbox" || k == "send.wait" || k == SharedSettings.FOCUS || k.startsWith(SENDER)
    private fun managesAccount(k: String) = k == "archive.folder" || k == "old"

    init { SenderBoxes.map = prefs.senderBoxes }

    /**
     * One exchange. With [onlyIfChanged] it first asks each folder "Maillet" for its mark (one short command per account)
     * and stops when none changed and the phone has nothing new of its own: null then, nothing was read.
     */
    @Synchronized
    fun run(accounts: List<Account>, client: (Account) -> MailClient, chosen: Boolean = false, onlyIfChanged: Boolean = false): SharedStatus? {
        val usable = accounts
        val known = load()
        val subject = { s: SharedSettings.Scope -> context.getString(if (s == SharedSettings.Scope.GLOBAL) R.string.settings_mail_global else R.string.settings_mail_account) }
        val note = context.getString(R.string.settings_mail_note)
        val stores = usable.map { ImapSettingsStore(client(it), it.id, it.key(), subject, note) }
        val current = current(usable).copy(chosen = chosen)
        if (onlyIfChanged && !SettingsSync.pending(known, current, ::managesGlobal, ::managesAccount) &&
            stores.all { s -> runCatching { s.mark() }.getOrNull().let { it != null && it == known.marks[s.local] } }) return null
        val r = SettingsSync.run(known, current, stores, ::managesGlobal, ::managesAccount)
        apply(r, usable)
        // The marks after the exchange, with what it wrote itself: the next check compares with them.
        val marks = stores.mapNotNull { s -> runCatching { s.mark() }.getOrNull()?.let { s.local to it } }.toMap()
        save(r.known(known).copy(marks = marks))
        return SharedStatus(r.homeAccount, r.homeLabel, r.homeMissing, r.ids)
    }

    private fun current(accounts: List<Account>): SettingsSync.Current {
        val global = buildMap<String, Any?> {
            if (prefs.deleteSet) put("delete.inbox", prefs.deleteOffered)
            if (prefs.undoSendSet) put("send.wait", prefs.undoSendSeconds)
            prefs.senderBoxes.forEach { (a, box) -> put(SENDER + a, JSONObject().put("box", box)) }
            prefs.settingsHome?.let { put(SharedSettings.HOME, it) }
            // Only a wish by Message-ID is shared; one by the phone's own key (a mail without one) stays here.
            val wish = prefs.focusKey
            val from = prefs.focusFrom
            if (wish != null && from != null) put(SharedSettings.FOCUS, JSONObject().put("id", wish).put("from", from))
        }
        val perAccount = accounts.associate { a ->
            a.id to buildMap<String, Any?> {
                if (a.archiveFolder.isNotBlank()) put("archive.folder", a.archiveFolder)
                if (prefs.oldAsked(a.id)) put("old", JSONObject().put("before", prefs.oldBefore(a.id) ?: JSONObject.NULL))
            }
        }
        return SettingsSync.Current(global, perAccount)
    }

    private fun apply(r: SettingsSync.Result, accounts: List<Account>) {
        val g = r.global
        when (val v = g["delete.inbox"]?.v) { is Boolean -> if (!prefs.deleteSet || prefs.deleteOffered != v) prefs.deleteOffered = v; null -> if (g.containsKey("delete.inbox")) prefs.clearDelete() }
        when (val v = g["send.wait"]?.v) { is Number -> if (!prefs.undoSendSet || prefs.undoSendSeconds != v.toInt()) prefs.undoSendSeconds = v.toInt(); null -> if (g.containsKey("send.wait")) prefs.clearUndoSend() }
        val boxes = g.filterKeys { it.startsWith(SENDER) }.mapNotNull { (k, e) -> (e.v as? JSONObject)?.optString("box")?.takeIf { it == "aside" || it == "view" }?.let { k.removePrefix(SENDER) to it } }.toMap()
        if (boxes != prefs.senderBoxes) prefs.senderBoxes = boxes
        if (g.containsKey(SharedSettings.FOCUS) && (prefs.focusFrom != null || prefs.focusKey == null)) {
            val f = SharedSettings.focus(g)
            prefs.focusKey = f?.optString("id")
            prefs.focusFrom = f?.optString("from")
        }
        SenderBoxes.map = boxes
        if (!r.homeMissing) r.home?.let { if (it != prefs.settingsHome) prefs.settingsHome = it }
        for (a in accounts) {
            val e = r.accounts[a.id] ?: continue
            val archive = e["archive.folder"]?.v as? String ?: ""
            if (e.containsKey("archive.folder") && archive != a.archiveFolder) store.upsert(a.copy(archiveFolder = archive))
            val old = e["old"]
            if (old != null) {
                val o = old.v as? JSONObject
                if (o == null) prefs.clearOldChoice(a.id)
                else {
                    val before = o.opt("before").takeIf { it != JSONObject.NULL }?.let { (it as? Number)?.toLong() }
                    if (!prefs.oldAsked(a.id) || prefs.oldBefore(a.id) != before) prefs.setOldChoice(a.id, before)
                }
            }
        }
    }

    private fun load(): SettingsSync.Known {
        if (!file.exists()) return SettingsSync.Known()
        val o = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return SettingsSync.Known()
        val accounts = o.optJSONObject("accounts")?.let { a -> a.keys().asSequence().associateWith { SharedSettings.entriesFromJson(a.optJSONObject(it)) } }.orEmpty()
        val marks = o.optJSONObject("marks")?.let { m -> m.keys().asSequence().associateWith { m.getString(it) } }.orEmpty()
        return SettingsSync.Known(o.optJSONObject("global")?.let(SharedSettings::entriesFromJson), accounts, o.optString("seen").ifEmpty { null }, marks)
    }

    private fun save(k: SettingsSync.Known) {
        val o = JSONObject()
        k.global?.let { o.put("global", SharedSettings.entriesToJson(it)) }
        k.seen?.let { o.put("seen", it) }
        o.put("marks", JSONObject(k.marks))
        o.put("accounts", JSONObject().apply { k.accounts.forEach { (a, e) -> put(a, SharedSettings.entriesToJson(e)) } })
        val tmp = File(file.parentFile, "shared-settings.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(file)
    }

    private companion object { const val SENDER = "sender/addr:" }
}
