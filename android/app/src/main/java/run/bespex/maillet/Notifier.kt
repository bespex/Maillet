package run.bespex.maillet

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import run.bespex.maillet.core.Codes
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.MailSummary

/** Announces new mails (with "done" and "keep" in the notification) and tells which ones are new. */
object Notifier {
    const val CHANNEL_MAIL = "mail"
    const val CHANNEL_SERVICE = "service2"
    /** "Nebenbei", when the user wants it announced (A44): shown, but without sound or vibration. */
    const val CHANNEL_ASIDE = "aside"
    /** A one-time code out of a mail: somebody is waiting for it, so it shows up at the top of the screen. */
    const val CHANNEL_CODE = "code"
    /** Something that went wrong without the app being open, such as a mail that was not sent. */
    const val CHANNEL_PROBLEM = "problem"
    /** A tap on the notification of a mail: `MainActivity` opens that mail. */
    const val ACTION_OPEN = "run.bespex.maillet.OPEN"
    /** A tap on the note that gathers several mails: "Im Blick". */
    const val ACTION_FOCUS = "run.bespex.maillet.FOCUS"
    /** The number all mail notifications share; which mail one is for says its [tag]. */
    const val MAIL_ID = 3
    private const val CHANNEL_SERVICE_OLD = "service"
    private const val GROUP = "new-mail"
    private const val GROUP_ASIDE = "aside-mail"
    private const val SUMMARY_ASIDE = 2
    private const val PROBLEM_ID = 4

    fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_MAIL, c.getString(R.string.ch_mail), NotificationManager.IMPORTANCE_DEFAULT))
        // The service notice must not count on the launcher icon: that number is for mails waiting. A channel keeps its badge
        // setting once created, hence a new id; the old one goes.
        nm.deleteNotificationChannel(CHANNEL_SERVICE_OLD)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_SERVICE, c.getString(R.string.ch_service), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_PROBLEM, c.getString(R.string.ch_problem), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_CODE, c.getString(R.string.ch_code), NotificationManager.IMPORTANCE_HIGH).apply { description = c.getString(R.string.ch_code_hint) })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ASIDE, c.getString(R.string.ch_aside), NotificationManager.IMPORTANCE_LOW))
    }

    /** Tells one mail's notification from every other (a number made of account and UID would not). */
    fun tag(account: String, folder: String, uid: Long) = "$account/$folder/$uid"

    /** Keeps apart the intents of different notifications: extras alone do not. */
    private fun dataOf(tag: String) = android.net.Uri.Builder().scheme("maillet").authority("mail").appendPath(tag).build()

    /**
     * Announces mails above the highest UID seen so far; the first look only remembers where the inbox stands. A mail with a
     * one-time code shows the code, also one that is "Nebenbei". May ask the server for the text of a mail: not for the main thread.
     */
    fun report(c: Context, a: Account, mails: List<MailSummary>) {
        val fresh = arrived(c, a, mails)
        if (fresh.isEmpty() || !NotificationManagerCompat.from(c).areNotificationsEnabled()) return
        channels(c)
        val codes = codes(c, a, fresh)
        Contacts.ensure(c)
        val aside = Prefs(c).notifyAside
        fresh.forEach { m -> codes[m.uid]?.let { postCode(c, a, m, it) } }
        val others = fresh.filter { it.uid !in codes && (!Contacts.aside(it) || aside) }
        others.forEach { post(c, a, it) }
        if (others.any { !Contacts.aside(it) }) summary(c, CHANNEL_MAIL, GROUP, 1)
        if (others.any { Contacts.aside(it) }) summary(c, CHANNEL_ASIDE, GROUP_ASIDE, SUMMARY_ASIDE)
    }

    /** The unread mails that were not reported before, oldest first; from now on they were. */
    @Synchronized
    private fun arrived(c: Context, a: Account, mails: List<MailSummary>): List<MailSummary> {
        val prefs = Prefs(c)
        val top = mails.maxOfOrNull { it.uid } ?: 0L
        val last = prefs.lastUid(a.id)
        if (top > last) prefs.setLastUid(a.id, top)
        if (last < 0) return emptyList()
        // An open app shows it at once, also mail that is not announced (aside mail with its notifications off).
        if (top > last) MailEvents.arrived.tryEmit(Unit)
        return mails.filter { it.uid > last && !it.seen }.sortedBy { it.uid }
    }

    /**
     * The one-time codes in [mails], by UID. Reads only mails that came just now and speak of a code, over a connection of its own
     * (the one that reported them waits in IDLE). What cannot be read is announced like any other mail.
     */
    private fun codes(c: Context, a: Account, mails: List<MailSummary>): Map<Long, String> {
        if (NotificationManagerCompat.from(c).getNotificationChannel(CHANNEL_CODE)?.importance == NotificationManager.IMPORTANCE_NONE) return emptyMap()
        val since = java.time.Instant.now().minusSeconds(Codes.FRESH_MINUTES * 60)
        val recent = mails.filter { it.date?.isAfter(since) != false }
        if (recent.isEmpty()) return emptyMap()
        val lock = c.getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "maillet:code")
        lock.acquire(60_000)
        val out = HashMap<Long, String>()
        try {
            MailClient(a.settings).use { cl ->
                for ((place, list) in recent.groupBy { it.folder to it.validity }) {
                    val (folder, validity) = place
                    val unclear = list.filter { !Codes.worthReading(it.subject, "") }
                    val previews = if (unclear.isEmpty()) emptyMap() else cl.previews(folder, unclear.map { it.uid }, validity)
                    for (m in list) {
                        if (!Codes.worthReading(m.subject, previews[m.uid] ?: "")) continue
                        runCatching { Codes.findIn(m.subject, cl.read(folder, m.uid, validity)) }.getOrNull()?.let { out[m.uid] = it }
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("Maillet", "codes not looked for: ${e.javaClass.simpleName}")
        } finally {
            if (lock.isHeld) lock.release()
        }
        return out
    }

    private fun action(c: Context, a: Account, m: MailSummary, act: String, label: Int, code: String? = null): NotificationCompat.Action {
        val tag = tag(a.id, m.folder, m.uid)
        return NotificationCompat.Action.Builder(
            0, c.getString(label),
            PendingIntent.getBroadcast(
                c, 0,
                Intent(c, MailActionReceiver::class.java).setAction(act).setData(dataOf(tag))
                    .putExtra("account", a.id).putExtra("folder", m.folder).putExtra("uid", m.uid).putExtra("validity", m.validity ?: -1L).putExtra("tag", tag)
                    .apply { if (code != null) putExtra("code", code) },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        ).build()
    }

    /** A tap opens this mail: the intent names it (account id, folder, UID; nothing secret). */
    private fun open(c: Context, a: Account, m: MailSummary) = PendingIntent.getActivity(
        c, 0,
        Intent(c, MainActivity::class.java).setAction(ACTION_OPEN).setData(dataOf(tag(a.id, m.folder, m.uid))).putExtra("account", a.id).putExtra("folder", m.folder).putExtra("uid", m.uid)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * A code with "copy". Not on the lock screen at all: what a phone shows there of a merely "private" notification is up to its
     * settings. It goes when the code has expired.
     */
    private fun postCode(c: Context, a: Account, m: MailSummary, code: String) {
        val n = NotificationCompat.Builder(c, CHANNEL_CODE)
            .setSmallIcon(R.drawable.ic_stat_mail)
            .setContentTitle(code)
            .setContentText(m.from?.display?.ifBlank { null }?.let { c.getString(R.string.code_from, it) } ?: m.subject)
            .setSubText(a.label)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET).setLocalOnly(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setTimeoutAfter(Codes.FRESH_MINUTES * 60_000)
            .setAutoCancel(true).setContentIntent(open(c, a, m))
            .addAction(action(c, a, m, MailActionReceiver.COPY, R.string.act_copy_code, code))
            .addAction(action(c, a, m, MailActionReceiver.DONE, R.string.act_done))
            .build()
        post(c, MAIL_ID, n, tag(a.id, m.folder, m.uid))
    }

    private fun post(c: Context, a: Account, m: MailSummary) {
        val n = NotificationCompat.Builder(c, if (Contacts.aside(m)) CHANNEL_ASIDE else CHANNEL_MAIL)
            .setSmallIcon(R.drawable.ic_stat_mail)
            .setContentTitle(m.from?.display ?: "")
            .setContentText(m.subject.ifBlank { c.getString(R.string.no_subject) })
            .setSubText(a.label)
            .setGroup(if (Contacts.aside(m)) GROUP_ASIDE else GROUP).setAutoCancel(true).setContentIntent(open(c, a, m))
            .addAction(action(c, a, m, MailActionReceiver.DONE, R.string.act_done))
            .addAction(action(c, a, m, MailActionReceiver.KEEP, R.string.act_keep))
            .build()
        post(c, MAIL_ID, n, tag(a.id, m.folder, m.uid))
    }

    /** The permission may have been refused: then nothing is shown, which is no error (the settings page says so). */
    @android.annotation.SuppressLint("MissingPermission")
    private fun post(c: Context, id: Int, n: android.app.Notification, tag: String? = null) {
        runCatching { NotificationManagerCompat.from(c).notify(tag, id, n) }
    }

    private fun summary(c: Context, channel: String, group: String, id: Int) {
        val open = PendingIntent.getActivity(
            c, 0,
            Intent(c, MainActivity::class.java).setAction(ACTION_FOCUS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(c, channel).setSmallIcon(R.drawable.ic_stat_mail).setGroup(group).setGroupSummary(true)
            // Not auto-cancel: that would take every mail's notification along.
            .setContentIntent(open).build()
        post(c, id, n)
    }

    /** The notification of a mail while its button is being carried out: without the buttons. Returns it as it was. */
    fun working(c: Context, tag: String): android.app.Notification? {
        val n = c.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.tag == tag && it.id == MAIL_ID }?.notification ?: return null
        post(c, MAIL_ID, NotificationCompat.Builder(c, n).clearActions().setContentText(c.getString(R.string.act_working)).setOnlyAlertOnce(true).build(), tag)
        return n
    }

    /** The button did not work: the notification is back with its buttons and says why. */
    fun failed(c: Context, tag: String, before: android.app.Notification?, why: String) {
        before ?: return
        val subject = before.extras.getCharSequence(android.app.Notification.EXTRA_TEXT) ?: ""
        val text = c.getString(R.string.act_not_done, why)
        post(c, MAIL_ID, NotificationCompat.Builder(c, before).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText("$subject\n$text")).build(), tag)
    }

    /** Tells about something that went wrong while the app was closed; false when notifications are not allowed. */
    fun problem(c: Context, title: String, text: String): Boolean {
        channels(c)
        val nm = NotificationManagerCompat.from(c)
        if (!nm.areNotificationsEnabled() || nm.getNotificationChannel(CHANNEL_PROBLEM)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java).setAction(ACTION_FOCUS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(c, CHANNEL_PROBLEM).setSmallIcon(R.drawable.ic_stat_mail).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(open).build()
        post(c, PROBLEM_ID, n, "problem/${java.util.UUID.randomUUID()}")
        return true
    }

    fun cancel(c: Context, tag: String) = NotificationManagerCompat.from(c).cancel(tag, MAIL_ID)

    fun cancel(c: Context, account: String, folder: String, uid: Long) = NotificationManagerCompat.from(c).cancel(tag(account, folder, uid), MAIL_ID)

    /**
     * Removes the notifications of mails that are no longer waiting for a decision (decided or read on another device), and the group
     * summary when no mail notification is left. Only judged when every account was read without error (a notification does not tell its account).
     */
    fun sync(c: Context, items: List<Item>) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val waiting = items.filter { (it.kind == Kind.NEW || it.kind == Kind.NOISE || it.kind == Kind.OLD) && !it.mail.seen }
            .map { tag(it.account.id, it.mail.folder, it.mail.uid) }.toSet()
        clear(nm) { n -> n.tag !in waiting }
    }

    /** The mails of the inbox of [account] that have a notification now, by UID. */
    fun announced(c: Context, account: String): Set<Long> {
        val inbox = tag(account, "INBOX", 0).dropLast(1)
        return c.getSystemService(NotificationManager::class.java).activeNotifications
            .filter { it.id == MAIL_ID && it.tag?.startsWith(inbox) == true }.mapNotNull { it.tag.removePrefix(inbox).toLongOrNull() }.toSet()
    }

    /** Mails of the inbox that were read, starred, moved or deleted elsewhere: their notifications go. */
    fun decided(c: Context, account: String, uids: Set<Long>) {
        val gone = uids.map { tag(account, "INBOX", it) }.toSet()
        clear(c.getSystemService(NotificationManager::class.java)) { it.tag in gone }
    }

    /** Removes the notifications of mails that are [gone], and a group summary that has no mail left. */
    private fun clear(nm: NotificationManager, gone: (android.service.notification.StatusBarNotification) -> Boolean) {
        val left = mutableMapOf(CHANNEL_MAIL to 0, CHANNEL_ASIDE to 0, CHANNEL_CODE to 0)
        for (n in nm.activeNotifications) {
            val ch = n.notification.channelId
            if (n.id != MAIL_ID || ch !in left) continue
            if (gone(n)) nm.cancel(n.tag, n.id) else left[ch] = left.getValue(ch) + 1
        }
        if (left[CHANNEL_MAIL] == 0) nm.cancel(1)
        if (left[CHANNEL_ASIDE] == 0) nm.cancel(SUMMARY_ASIDE)
    }

    /** Looks into the inbox of every account once (for the periodic check and "check now"); returns how many accounts failed. */
    fun checkAll(c: Context): Int {
        var failed = 0
        AccountStore(c).load().filter { !it.disabled && it.settings.password.isNotEmpty() }.forEach { a ->
            runCatching {
                MailClient(a.settings).use { cl ->
                    report(c, a, cl.list("INBOX", 30))
                    val told = announced(c, a.id)
                    decided(c, a.id, told - cl.undecided("INBOX", told))
                }
            }.onFailure { failed++ }
        }
        return failed
    }
}

/**
 * Tells an open app that new mail has arrived, found by the push service or the periodic check (both run in the app's
 * process); "Im Blick" then reads the inbox again. Several arrivals in a row make one reading.
 */
object MailEvents {
    val arrived = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
}
