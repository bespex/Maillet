package run.bespex.maillet

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import run.bespex.maillet.core.MailSummary
import run.bespex.maillet.core.isNoReply

/**
 * The address book of the phone, read only (A13, A49): the mail addresses of every contact, among them those the phone syncs
 * from the mail service (Google, Exchange, CardDAV with DAVx5). Only in memory, read again when the address book changes; nothing
 * of it is written anywhere or leaves the phone. Without the permission, or with the setting off, the app works as before.
 */
object Contacts {
    data class Entry(val name: String, val address: String)

    /** Every address once, lower case, with the name of its contact. */
    private val all = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = all
    @Volatile private var byAddress: Map<String, Entry> = emptyMap()
    @Volatile private var byName: Map<String, Entry> = emptyMap()
    @Volatile private var loaded = false
    private var observer: ContentObserver? = null

    fun allowed(c: Context): Boolean =
        ContextCompat.checkSelfPermission(c, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Whether the address book is in use: switched on and allowed. */
    fun active(c: Context): Boolean = Prefs(c).useContacts && allowed(c)

    /** Reads the address book once, if in use; later changes read it again by themselves. Cheap when already read. */
    @Synchronized
    fun ensure(c: Context) {
        if (!active(c)) { clear(); return }
        if (loaded) return
        load(c.applicationContext)
        if (observer == null) observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { synchronized(this@Contacts) { loaded = false } }
        }.also { c.applicationContext.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, it) }
    }

    @Synchronized
    fun clear() {
        loaded = false; byAddress = emptyMap(); byName = emptyMap(); all.value = emptyList()
    }

    private fun load(c: Context) {
        val list = runCatching {
            c.contentResolver.query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                null, null, null,
            )?.use { cur ->
                buildList {
                    while (cur.moveToNext()) {
                        val address = cur.getString(0)?.trim()?.lowercase().orEmpty()
                        if ('@' in address) add(Entry(cur.getString(1)?.trim().orEmpty(), address))
                    }
                }
            }.orEmpty()
        }.getOrDefault(emptyList()).distinctBy { it.address }.sortedBy { it.name.lowercase() }
        byAddress = list.associateBy { it.address }
        byName = list.filter { it.name.isNotBlank() }.associateBy { it.name.lowercase() }
        all.value = list
        loaded = true
    }

    fun knows(address: String?): Boolean = address != null && address.trim().lowercase() in byAddress

    /**
     * Whether a mail stays aside: it looks like bulk mail and does not come from a contact. A contact who writes through a
     * mailing list or a newsletter tool (club, landlord, school) is a person and comes into view; a noreply address of a
     * contact stays aside (A49).
     */
    fun aside(m: MailSummary): Boolean {
        // The user's own word about the sender comes first (A61).
        SenderBoxes.box(m.from?.address)?.let { return it == "aside" }
        return m.bulk && !(knows(m.from?.address) && !isNoReply(m.from?.address))
    }

    /**
     * A sender who uses the name of a contact under another address: a hint, since phishing likes to borrow known names.
     * Null when the sender is a contact or no contact has that name.
     */
    fun lookalike(m: MailSummary): Entry? {
        val from = m.from ?: return null
        if (knows(from.address)) return null
        val name = from.name?.trim()?.lowercase()?.takeIf { it.length >= 3 } ?: return null
        return byName[name]
    }

    /** Up to [limit] contacts whose name or address starts with the text, or has a word starting with it. */
    fun suggest(text: String, limit: Int = 4): List<Entry> {
        val q = text.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        fun hit(s: String) = s.startsWith(q) || s.split(' ', '.', '-', '_', '@').any { it.startsWith(q) }
        return all.value.asSequence().filter { hit(it.name.lowercase()) || hit(it.address) }.take(limit).toList()
    }

    /** The screen "Kontakt anlegen" of the contacts app, with name and address filled in; the app itself writes nothing. */
    fun addIntent(name: String?, address: String): Intent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
        type = ContactsContract.RawContacts.CONTENT_TYPE
        putExtra(ContactsContract.Intents.Insert.EMAIL, address)
        if (!name.isNullOrBlank()) putExtra(ContactsContract.Intents.Insert.NAME, name)
    }
}
