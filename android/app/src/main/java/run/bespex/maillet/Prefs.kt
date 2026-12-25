package run.bespex.maillet

import android.content.Context

/** The settings of the app (the ones that are no account). */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Use the address book of the phone (A49): suggestions when writing, contacts come into view, marks; default off. */
    var useContacts: Boolean
        get() = p.getBoolean("useContacts", false)
        set(v) = p.edit().putBoolean("useContacts", v).apply()

    /** Whether the offer to use the address book, shown when writing, was put away. */
    var contactsOfferDone: Boolean
        get() = p.getBoolean("contactsOfferDone", false)
        set(v) = p.edit().putBoolean("contactsOfferDone", v).apply()

    /** Load pictures from the net in mails (A7); default off. */
    var imagesAlways: Boolean
        get() = p.getBoolean("imagesAlways", false)
        set(v) = p.edit().putBoolean("imagesAlways", v).apply()

    /**
     * The days the user had set under "Days that count as new" before "Im Blick" showed every undecided mail (A32). Only read once,
     * as the first cutoff offered when an old inbox is tidied; null when it was never changed.
     */
    val legacyDays: Int? get() = if (p.contains("inboxDays")) p.getInt("inboxDays", 14).coerceIn(1, 60) else null

    /** Whether the question about the old inbox of an account has been answered (A32), and the fixed cutoff (a day number) when it was left lying. */
    fun oldAsked(account: String): Boolean = p.getBoolean("oldAsked-$account", false)
    fun oldBefore(account: String): Long? = if (p.contains("oldBefore-$account")) p.getLong("oldBefore-$account", 0) else null
    fun setOldChoice(account: String, before: Long?) = p.edit().apply {
        putBoolean("oldAsked-$account", true)
        if (before == null) remove("oldBefore-$account") else putLong("oldBefore-$account", before)
    }.apply()
    fun clearOldChoice(account: String) = p.edit().remove("oldAsked-$account").remove("oldBefore-$account").apply()

    /** How many mails were decided today on this phone (A33): lives here only and starts again at midnight. */
    fun decidedToday(): Int = if (p.getString("decidedDay", null) == java.time.LocalDate.now().toString()) p.getInt("decidedCount", 0) else 0
    fun bumpDecided(delta: Int) = p.edit().putString("decidedDay", java.time.LocalDate.now().toString()).putInt("decidedCount", (decidedToday() + delta).coerceAtLeast(0)).apply()

    /** The sayings of the empty inbox already shown on this phone, oldest first. */
    var momentsSeen: List<String>
        get() = p.getString("momentsSeen", null)?.split(' ')?.filter { it.isNotEmpty() }.orEmpty()
        set(v) = p.edit().putString("momentsSeen", v.joinToString(" ")).apply()

    /** The saying chosen for the empty inbox, as `<day> <id>`; it stays for that day. */
    var momentToday: String?
        get() = p.getString("momentToday", null)
        set(v) = p.edit().putString("momentToday", v).apply()

    /** The mail taken into focus (`Item.key`); lives on this phone only and may be lost without harm (A30). */
    var focusKey: String?
        get() = p.getString("focusKey", null)
        set(v) = p.edit().apply { if (v == null) remove("focusKey") else putString("focusKey", v) }.apply()
    /**
     * Before the wish was shared it was the phone's own key alone; such a wish is dropped once, so that it does not come
     * back as a new choice on the other devices (A61).
     */
    fun dropLocalFocusOnce() {
        if (p.getBoolean("focusShared", false)) return
        p.edit().putBoolean("focusShared", true).apply { if (!p.contains("focusFrom")) remove("focusKey") }.apply()
    }

    /** The sender of the mail in [focusKey], when that is a Message-ID: then the wish is shared with the other devices. */
    var focusFrom: String?
        get() = p.getString("focusFrom", null)
        set(v) = p.edit().apply { if (v == null) remove("focusFrom") else putString("focusFrom", v) }.apply()

    /** How much the lists show of a mail (A35). */
    var density: Density
        get() = Density.entries.firstOrNull { it.name == p.getString("density", null) } ?: Density.FULL
        set(v) = p.edit().putString("density", v.name).apply()

    /** The colour scheme: "system" (follows the phone), "light" or "dark". */
    var theme: String
        get() = p.getString("theme", "system") ?: "system"
        set(v) = p.edit().putString("theme", v).apply()

    /** The search hint of the logo has been shown. */
    var searchHintShown: Boolean
        get() = p.getBoolean("searchHint", false)
        set(v) = p.edit().putBoolean("searchHint", v).apply()

    /** Delete is offered as a decision (A13). */
    var deleteOffered: Boolean
        get() = p.getBoolean("deleteOffered", false)
        set(v) = p.edit().putBoolean("deleteOffered", v).apply()

    /** Whether delete and the send wait were ever set here: only set values are shared with the other devices (A61). */
    val deleteSet get() = p.contains("deleteOffered")
    val undoSendSet get() = p.contains("undoSendSeconds")
    fun clearDelete() = p.edit().remove("deleteOffered").apply()
    fun clearUndoSend() = p.edit().remove("undoSendSeconds").apply()

    /** Senders put by hand under "Nebenbei" or "Im Blick": address → `aside` or `view`; set on the desktop for now (A61). */
    var senderBoxes: Map<String, String>
        get() = p.getString("senderBoxes", null)?.let { s -> runCatching { org.json.JSONObject(s).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.getOrNull() }.orEmpty()
        set(v) = p.edit().putString("senderBoxes", org.json.JSONObject(v).toString()).apply()

    /** Where this phone has asked to be unsubscribed: address → when. Only to tell it again, so it stays here. */
    var unsubscribed: Map<String, Long>
        get() = p.getString("unsubscribed", null)?.let { s -> runCatching { org.json.JSONObject(s).let { o -> o.keys().asSequence().associateWith { o.getLong(it) } } }.getOrNull() }.orEmpty()
        set(v) = p.edit().putString("unsubscribed", org.json.JSONObject(v).toString()).apply()

    /** The mailbox id of the settings account (A61), as this phone last knew it. */
    var settingsHome: String?
        get() = p.getString("settingsHome", null)
        set(v) = p.edit().apply { if (v == null) remove("settingsHome") else putString("settingsHome", v) }.apply()

    /** Seconds a mail waits before it goes out, so that "Undo" can still catch it (A14); 0 = at once. */
    var undoSendSeconds: Int
        get() = p.getInt("undoSendSeconds", 10)
        set(v) = p.edit().putInt("undoSendSeconds", v.coerceIn(0, 60)).apply()

    /** How new mail is announced: "off", "poll" (every [pollMinutes]) or "push" (a service keeps IDLE open), A3. */
    var notifyMode: String
        get() = p.getString("notifyMode", "off") ?: "off"
        set(v) = p.edit().putString("notifyMode", v).apply()

    /** Whether the question how new mail is to be announced was put after the first account (A9). */
    var notifyAsked: Boolean
        get() = p.getBoolean("notifyAsked", false)
        set(v) = p.edit().putBoolean("notifyAsked", v).apply()

    var pollMinutes: Int
        get() = p.getInt("pollMinutes", 30)
        set(v) = p.edit().putInt("pollMinutes", v.coerceAtLeast(15)).apply()

    /** Whether bulk mail ("Nebenbei") is announced too, in a quiet channel of its own (A44). Off by default. */
    var notifyAside: Boolean
        get() = p.getBoolean("notifyAside", false)
        set(v) = p.edit().putBoolean("notifyAside", v).apply()

    /** The highest inbox UID that has been announced (or was there when watching began); -1 = not yet known. */
    fun lastUid(account: String): Long = p.getLong("last-$account", -1)
    fun setLastUid(account: String, uid: Long) = p.edit().putLong("last-$account", uid).apply()
}
