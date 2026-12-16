package run.bespex.maillet.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Settings that every device of the user shares, kept as a mail in the folder "Maillet" of the accounts (T37, A53, A61;
 * `docs/EINSTELLUNGEN-AUF-DEM-SERVER.md`). The desktop has the same rules in `src-tauri/src/base/shared.rs`; both are
 * checked against `settings-merge-cases.json`.
 *
 * Values are what org.json gives: [JSONObject], [JSONArray], [String], a whole [Number], [Boolean], or null.
 */
object SharedSettings {
    const val FORMAT = "maillet-settings"
    const val VERSION = 1
    const val FOLDER = "Maillet"
    const val HEADER = "X-Maillet-Settings"
    const val FILE = "maillet-settings.json"
    /** The time of values that were there before the first exchange: anything already on the server wins over them. */
    const val EPOCH = "1970-01-01T00:00:00.000Z"
    /** The id of the settings account's mailbox, in the shared settings. */
    const val HOME = "home"
    /** Its address, for people; set with "home". */
    const val HOME_LABEL = "home.label"
    /** The id of a mailbox, in its own account settings. */
    const val ID = "id"
    /** The mail taken into focus by hand: `{"id": Message-ID without <>, "from": sender}`. */
    const val FOCUS = "focus"

    enum class Scope(val id: String) { GLOBAL("global"), ACCOUNT("account") }

    data class Entry(val v: Any?, val t: String)

    /** One settings mail as read: its entries, or none when it comes from a newer version that this one must not touch. */
    data class Doc(val version: Int, val scope: String, val entries: Map<String, Entry>) {
        val readable get() = version <= VERSION
    }

    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    fun now(clock: Instant = Instant.now()): String = STAMP.format(clock)

    // ---------------------------------------------------------------- values

    /** The value in canonical form: no spaces, object keys sorted, only `"`, `\` and control characters escaped. */
    fun canonical(v: Any?): String = StringBuilder().also { write(it, v) }.toString()

    private fun write(out: StringBuilder, v: Any?) {
        when (v) {
            null, JSONObject.NULL -> out.append("null")
            is Boolean -> out.append(v)
            is Double, is Float -> (v as Number).toDouble().let { d -> if (d % 1.0 == 0.0) out.append(d.toLong()) else out.append(d) }
            is java.math.BigDecimal -> out.append(v.stripTrailingZeros().toPlainString())
            is Number -> out.append(v.toString())
            is String -> quote(out, v)
            is JSONObject -> {
                out.append('{')
                v.keys().asSequence().toList().sorted().forEachIndexed { i, k -> if (i > 0) out.append(','); quote(out, k); out.append(':'); write(out, v.opt(k)) }
                out.append('}')
            }
            is Map<*, *> -> write(out, JSONObject(v))
            is JSONArray -> {
                out.append('[')
                for (i in 0 until v.length()) { if (i > 0) out.append(','); write(out, v.opt(i)) }
                out.append(']')
            }
            is Collection<*> -> write(out, JSONArray(v))
            else -> quote(out, v.toString())
        }
    }

    private fun quote(out: StringBuilder, s: String) {
        out.append('"')
        for (c in s) when {
            c == '"' -> out.append("\\\"")
            c == '\\' -> out.append("\\\\")
            c < ' ' -> out.append("\\u%04x".format(c.code))
            else -> out.append(c)
        }
        out.append('"')
    }

    fun sameValue(a: Any?, b: Any?) = canonical(a) == canonical(b)

    // ---------------------------------------------------------------- merging

    /** The entry that wins: the later time, on a tie the larger value in canonical form. */
    fun winner(a: Entry, b: Entry): Entry = when {
        a.t != b.t -> if (a.t > b.t) a else b
        else -> if (canonical(a.v) >= canonical(b.v)) a else b
    }

    fun merge(vararg states: Map<String, Entry>): Map<String, Entry> = merge(states.toList())

    fun merge(states: List<Map<String, Entry>>): Map<String, Entry> {
        val out = sortedMapOf<String, Entry>()
        for (s in states) for ((k, e) in s) out[k] = out[k]?.let { winner(it, e) } ?: e
        return out
    }

    fun sameEntries(a: Map<String, Entry>, b: Map<String, Entry>) =
        a.keys == b.keys && a.all { (k, e) -> b[k]!!.t == e.t && sameValue(b[k]!!.v, e.v) }

    /**
     * The known entries with the device's changes: a [current] value that differs from what is known gets the time [now], a
     * key that the device [manages] and no longer has becomes null. Without [known] (the first exchange of this scope) the
     * present values get [EPOCH], so that what is on the server already wins.
     */
    fun track(known: Map<String, Entry>?, current: Map<String, Any?>, manages: (String) -> Boolean, now: String): Map<String, Entry> {
        val out = sortedMapOf<String, Entry>().apply { known?.let { putAll(it) } }
        val stamp = if (known == null) EPOCH else now
        for ((k, v) in current) if (v != null && (out[k]?.let { !sameValue(it.v, v) } != false)) out[k] = Entry(v, stamp)
        if (known != null) for ((k, e) in known) if (manages(k) && e.v != null && current[k] == null) out[k] = Entry(null, now)
        return out
    }

    // ---------------------------------------------------------------- the focus

    /**
     * The mail taken into focus by hand, as all devices share it; none when its sender was put under "Nebenbei" after it
     * was chosen: the later decision wins (A61).
     */
    fun focus(global: Map<String, Entry>): JSONObject? {
        val e = global[FOCUS] ?: return null
        val v = e.v as? JSONObject ?: return null
        if (v.optString("id").isEmpty()) return null
        val s = global["sender/addr:" + v.optString("from").lowercase()]
        if (s != null && (s.v as? JSONObject)?.optString("box") == "aside" && s.t >= e.t) return null
        return v
    }

    // ---------------------------------------------------------------- JSON

    fun entriesToJson(entries: Map<String, Entry>): JSONObject = JSONObject().apply {
        for ((k, e) in entries) put(k, JSONObject().put("v", e.v ?: JSONObject.NULL).put("t", e.t))
    }

    fun entriesFromJson(o: JSONObject?): Map<String, Entry> {
        if (o == null) return emptyMap()
        val out = sortedMapOf<String, Entry>()
        for (k in o.keys()) {
            val e = o.optJSONObject(k) ?: continue
            val t = e.optString("t").takeIf { it.isNotEmpty() } ?: continue
            out[k] = Entry(e.opt("v").takeIf { it != JSONObject.NULL }, t)
        }
        return out
    }

    fun toText(scope: Scope, entries: Map<String, Entry>): String =
        JSONObject().put("format", FORMAT).put("version", VERSION).put("scope", scope.id).put("entries", entriesToJson(entries)).toString(1)

    /** A settings document, or null when the text is not one. */
    fun parse(text: String): Doc? {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (o.optString("format") != FORMAT) return null
        val version = o.optInt("version", 0).takeIf { it > 0 } ?: return null
        return Doc(version, o.optString("scope"), if (version <= VERSION) entriesFromJson(o.optJSONObject("entries")) else emptyMap())
    }
}

/** Where one account keeps its settings mails. */
interface SettingsStore {
    /** The device's own id of the account: the key of what the device knows about it. */
    val local: String
    /** The address of the account, for people: shown where the settings account is named. */
    val label: String
    /** The settings mails of [scope] in the folder "Maillet", by an id that [delete] understands. */
    fun read(scope: SharedSettings.Scope): List<Pair<Long, SharedSettings.Doc>>
    /** A short mark of the folder "Maillet" that changes with every settings mail written or deleted there. */
    fun mark(): String
    fun write(scope: SharedSettings.Scope, entries: Map<String, SharedSettings.Entry>)
    fun delete(scope: SharedSettings.Scope, ids: List<Long>)
}

/**
 * One exchange of the settings of all accounts (the order of `docs/EINSTELLUNGEN-AUF-DEM-SERVER.md`, "Abgleich" and
 * "Das Einstellungs-Konto"). Pure apart from the [SettingsStore]s; errors of one account leave that account's known state.
 *
 * A mailbox is known by the id in its own account settings ([SharedSettings.ID]), made once by the first device: the same
 * on every device whatever address, server or login it is set up with. "home" names the settings account by that id.
 */
object SettingsSync {
    data class Known(
        val global: Map<String, SharedSettings.Entry>? = null,
        /** By the device's own account id. */
        val accounts: Map<String, Map<String, SharedSettings.Entry>> = emptyMap(),
        /** The mailbox where the device last saw the shared settings. */
        val seen: String? = null,
        /** The [SettingsStore.mark] of each account after the last exchange, by the device's own account id. */
        val marks: Map<String, String> = emptyMap(),
    )

    /** The device's values; [accounts] by its own account id, "home" in [global] as the id of a mailbox. */
    data class Current(
        val global: Map<String, Any?>,
        val accounts: Map<String, Map<String, Any?>>,
        /** "home" was chosen by hand just now: it wins, also when it names the account the device had before. */
        val chosen: Boolean = false,
    )

    data class Result(
        val global: Map<String, SharedSettings.Entry>,
        val accounts: Map<String, Map<String, SharedSettings.Entry>>,
        /** The mailbox id of the settings account. */
        val home: String?,
        /** The device's account that is the settings account. */
        val homeAccount: String?,
        /** The address of the settings account, for people. */
        val homeLabel: String?,
        /** The settings account is not set up on this device: nothing shared was written. */
        val homeMissing: Boolean,
        /** The mailbox id of each account, by the device's own account id. */
        val ids: Map<String, String>,
        val errors: Map<String, String>,
        /** The mailbox where the shared settings were seen or written now; keep it in [Known.seen]. */
        val seen: String? = null,
    ) {
        fun known(before: Known) = Known(global, before.accounts + accounts, seen, before.marks)
    }

    /**
     * Whether the device has changes of its own that the last exchange did not carry: then an exchange is due even when no
     * folder "Maillet" changed. Without a known state it always is.
     */
    fun pending(known: Known, current: Current, managesGlobal: (String) -> Boolean, managesAccount: (String) -> Boolean): Boolean {
        val g = known.global ?: return true
        if (current.chosen) return true
        val stamp = "9999-12-31T23:59:59.999Z"
        if (!SharedSettings.sameEntries(g, SharedSettings.track(g, current.global, { managesGlobal(it) && it != SharedSettings.HOME && it != SharedSettings.HOME_LABEL }, stamp))) return true
        return current.accounts.any { (id, values) ->
            val k = known.accounts[id] ?: return@any true
            !SharedSettings.sameEntries(k, SharedSettings.track(k, values, { managesAccount(it) && it != SharedSettings.ID }, stamp))
        }
    }

    fun run(
        known: Known, current: Current, stores: List<SettingsStore>,
        managesGlobal: (String) -> Boolean, managesAccount: (String) -> Boolean, now: String = SharedSettings.now(),
        newId: () -> String = { java.util.UUID.randomUUID().toString() },
    ): Result {
        val errors = LinkedHashMap<String, String>()
        val accounts = LinkedHashMap<String, Map<String, SharedSettings.Entry>>()
        val ids = LinkedHashMap<String, String>()
        fun fail(s: SettingsStore, e: Throwable) { errors[s.local] = e.message ?: e.javaClass.simpleName }
        for (s in stores) {
            val tracked = SharedSettings.track(known.accounts[s.local], current.accounts[s.local].orEmpty(), { managesAccount(it) && it != SharedSettings.ID }, now)
            accounts[s.local] = tracked
            runCatching { accounts[s.local] = exchange(s, SharedSettings.Scope.ACCOUNT, tracked, known.accounts[s.local] == null, newId) }.onFailure { fail(s, it) }
            (accounts[s.local]!![SharedSettings.ID]?.v as? String)?.let { ids[s.local] = it }
        }
        // "home" changes only by a new choice, never by its absence; its label goes with it.
        var global = SharedSettings.track(known.global, current.global, { managesGlobal(it) && it != SharedSettings.HOME && it != SharedSettings.HOME_LABEL }, now)
        if (current.chosen) current.global[SharedSettings.HOME]?.let { global = global + (SharedSettings.HOME to SharedSettings.Entry(it, now)) }
        val chosen = global[SharedSettings.HOME]?.t == now
        val found = stores.mapNotNull { s ->
            runCatching { s.read(SharedSettings.Scope.GLOBAL) }.onFailure { fail(s, it) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { s to it }
        }
        fun label(g: Map<String, SharedSettings.Entry>) = g[SharedSettings.HOME_LABEL]?.v as? String
        if (found.any { (_, docs) -> docs.any { !it.second.readable } }) return Result(global, accounts, homeOf(global), null, label(global), false, ids, errors, known.seen)
        global = combine(global, found.flatMap { (_, docs) -> docs.map { it.second.entries } }, first = known.global == null)
        val named = homeOf(global)
        // Before mailbox ids, "home" held the address of the account.
        fun names(s: SettingsStore, n: String) = ids[s.local] == n || (n.contains('@') && s.label.equals(n, ignoreCase = true))
        val target = when {
            // An address the device does not know: the account where the mail lies is meant.
            named != null -> stores.firstOrNull { names(it, named) } ?: if (named.contains('@')) found.firstOrNull()?.first else null
            else -> found.firstOrNull()?.first ?: stores.firstOrNull { ids[it.local] != null }
        }
        if (target == null) return Result(global, accounts, named, null, label(global) ?: named, named != null, ids, errors, known.seen)
        val id = ids[target.local]
        if (id == null || errors.containsKey(target.local)) return Result(global, accounts, named, target.local, target.label, false, ids, errors, known.seen)
        // The mail was here and is gone: another device moved it to an account this one does not have. Making it anew would
        // undo that again and again; only a choice made here does (A61).
        if (found.isEmpty() && !chosen && known.seen == id) return Result(global, accounts, named, null, null, true, ids, errors, known.seen)
        // A choice made by itself (no settings account yet) is as old as can be, so that any choice made by hand wins.
        if (named != id) global = global + (SharedSettings.HOME to SharedSettings.Entry(id, if (named == null) SharedSettings.EPOCH else now))
        if (named != id || chosen || label(global) == null) global = global + (SharedSettings.HOME_LABEL to SharedSettings.Entry(target.label, now))
        val only = found.singleOrNull()?.takeIf { (s, docs) -> s === target && docs.size == 1 }
        var seen = if (only != null) id else known.seen
        if (only == null || !SharedSettings.sameEntries(only.second.single().second.entries, global)) {
            runCatching {
                target.write(SharedSettings.Scope.GLOBAL, global)
                seen = id
                for ((s, docs) in found) runCatching { s.delete(SharedSettings.Scope.GLOBAL, docs.map { it.first }) }
            }.onFailure { fail(target, it) }
        }
        return Result(global, accounts, id, target.local, label(global), false, ids, errors, seen)
    }

    /**
     * Merges the device's entries with those read. At a device's first exchange of a scope what is on the server wins for
     * every key it has, whatever the times say: two devices that start with their own values should not end up with a mix.
     */
    private fun combine(tracked: Map<String, SharedSettings.Entry>, read: List<Map<String, SharedSettings.Entry>>, first: Boolean): Map<String, SharedSettings.Entry> {
        val server = SharedSettings.merge(read)
        if (!first || read.isEmpty()) return SharedSettings.merge(listOf(tracked) + read)
        return SharedSettings.merge(server, tracked.filterKeys { it !in server })
    }

    private fun homeOf(global: Map<String, SharedSettings.Entry>) = global[SharedSettings.HOME]?.v as? String

    /**
     * Reads, merges and writes back one scope of one account; returns the merged entries. The account settings always get
     * the mailbox id: made here with the time [SharedSettings.EPOCH], so that two devices that make one at once agree on
     * the same one at their next exchange.
     */
    private fun exchange(s: SettingsStore, scope: SharedSettings.Scope, tracked: Map<String, SharedSettings.Entry>, first: Boolean, newId: () -> String): Map<String, SharedSettings.Entry> {
        val docs = s.read(scope)
        if (docs.any { !it.second.readable }) return tracked
        var merged = combine(tracked, docs.map { it.second.entries }, first)
        if (scope == SharedSettings.Scope.ACCOUNT && merged[SharedSettings.ID]?.v !is String) merged = merged + (SharedSettings.ID to SharedSettings.Entry(newId(), SharedSettings.EPOCH))
        if (docs.isEmpty() && merged.isEmpty()) return merged
        if (docs.size != 1 || !SharedSettings.sameEntries(docs.single().second.entries, merged)) {
            s.write(scope, merged)
            if (docs.isNotEmpty()) s.delete(scope, docs.map { it.first })
        }
        return merged
    }
}

/** The settings mails of one IMAP account; [subject] names a mail of a scope in the language of the app. */
class ImapSettingsStore(
    private val client: MailClient,
    override val local: String,
    override val label: String,
    private val subject: (SharedSettings.Scope) -> String,
    private val note: String,
) : SettingsStore {

    override fun mark() = client.settingsMark()

    override fun read(scope: SharedSettings.Scope) =
        client.readSettings(scope.id).mapNotNull { (uid, text) -> SharedSettings.parse(text)?.takeIf { it.scope == scope.id }?.let { uid to it } }

    override fun write(scope: SharedSettings.Scope, entries: Map<String, SharedSettings.Entry>) =
        client.appendSettings(scope.id, subject(scope), note, SharedSettings.toText(scope, entries))

    override fun delete(scope: SharedSettings.Scope, ids: List<Long>) = client.deleteSettings(ids)
}
