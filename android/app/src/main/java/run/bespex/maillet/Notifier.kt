package run.bespex.maillet

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import run.bespex.maillet.core.MailClient
import run.bespex.maillet.core.MailSummary

/** Announces new mails (with "done" and "keep" in the notification) and tells which ones are new. */
object Notifier {
    const val CHANNEL_MAIL = "mail"
    const val CHANNEL_SERVICE = "service2"
    /** "Nebenbei", when the user wants it announced (A44): shown, but without sound or vibration. */
    const val CHANNEL_ASIDE = "aside"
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

    fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_MAIL, c.getString(R.string.ch_mail), NotificationManager.IMPORTANCE_DEFAULT))
        // The service notice must not count on the launcher icon: that number is for mails waiting. A channel keeps its badge
        // setting once created, hence a new id; the old one goes.
        nm.deleteNotificationChannel(CHANNEL_SERVICE_OLD)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_SERVICE, c.getString(R.string.ch_service), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ASIDE, c.getString(R.string.ch_aside), NotificationManager.IMPORTANCE_LOW))
    }

    /** Tells one mail's notification from every other (a number made of account and UID would not). */
    fun tag(account: String, folder: String, uid: Long) = "$account/$folder/$uid"

    /** Keeps apart the intents of different notifications: extras alone do not. */
    private fun dataOf(tag: String) = android.net.Uri.Builder().scheme("maillet").authority("mail").appendPath(tag).build()

    /** Announces mails above the highest UID seen so far; the first look only remembers where the inbox stands. */
    @Synchronized
    fun report(c: Context, a: Account, mails: List<MailSummary>) {
        val prefs = Prefs(c)
        val top = mails.maxOfOrNull { it.uid } ?: 0L
        val last = prefs.lastUid(a.id)
        if (top > last) prefs.setLastUid(a.id, top)
        if (last < 0) return
        // An open app shows it at once, also mail that is not announced (aside mail with its notifications off).
        if (top > last) MailEvents.arrived.tryEmit(Unit)
        Contacts.ensure(c)
        val aside = prefs.notifyAside
        val fresh = mails.filter { it.uid > last && !it.seen && (!Contacts.aside(it) || aside) }.sortedBy { it.uid }
        if (fresh.isEmpty() || !NotificationManagerCompat.from(c).areNotificationsEnabled()) return
        channels(c)
        fresh.forEach { post(c, a, it) }
        if (fresh.any { !Contacts.aside(it) }) summary(c, CHANNEL_MAIL, GROUP, 1)
        if (fresh.any { Contacts.aside(it) }) summary(c, CHANNEL_ASIDE, GROUP_ASIDE, SUMMARY_ASIDE)
    }

    private fun post(c: Context, a: Account, m: MailSummary) {
        val tag = tag(a.id, m.folder, m.uid)
        fun action(act: String, label: Int) = NotificationCompat.Action.Builder(
            0, c.getString(label),
            PendingIntent.getBroadcast(
                c, 0,
                Intent(c, MailActionReceiver::class.java).setAction(act).setData(dataOf(tag))
                    .putExtra("account", a.id).putExtra("folder", m.folder).putExtra("uid", m.uid).putExtra("tag", tag),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        ).build()
        // A tap opens this mail: the intent names it (account id, folder, UID; nothing secret).
        val open = PendingIntent.getActivity(
            c, 0,
            Intent(c, MainActivity::class.java).setAction(ACTION_OPEN).setData(dataOf(tag)).putExtra("account", a.id).putExtra("folder", m.folder).putExtra("uid", m.uid)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(c, if (Contacts.aside(m)) CHANNEL_ASIDE else CHANNEL_MAIL)
            .setSmallIcon(R.drawable.ic_stat_mail)
            .setContentTitle(m.from?.display ?: "")
            .setContentText(m.subject.ifBlank { c.getString(R.string.no_subject) })
            .setSubText(a.label)
            .setGroup(if (Contacts.aside(m)) GROUP_ASIDE else GROUP).setAutoCancel(true).setContentIntent(open)
            .addAction(action(MailActionReceiver.DONE, R.string.act_done))
            .addAction(action(MailActionReceiver.KEEP, R.string.act_keep))
            .build()
        post(c, MAIL_ID, n, tag)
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

    fun cancel(c: Context, account: String, folder: String, uid: Long) = NotificationManagerCompat.from(c).cancel(tag(account, folder, uid), MAIL_ID)

    /**
     * Removes the notifications of mails that are no longer waiting for a decision (decided or read on another device), and the group
     * summary when no mail notification is left. Only judged when every account was read without error (a notification does not tell its account).
     */
    fun sync(c: Context, items: List<Item>) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val waiting = items.filter { (it.kind == Kind.NEW || it.kind == Kind.NOISE || it.kind == Kind.OLD) && !it.mail.seen }
            .map { tag(it.account.id, it.mail.folder, it.mail.uid) }.toSet()
        val left = mutableMapOf(CHANNEL_MAIL to 0, CHANNEL_ASIDE to 0)
        for (n in nm.activeNotifications) {
            val ch = n.notification.channelId
            if ((n.tag == null && (n.id == 1 || n.id == SUMMARY_ASIDE)) || ch !in left) continue
            if (n.tag in waiting) { left[ch] = left.getValue(ch) + 1; continue }
            nm.cancel(n.tag, n.id)
        }
        if (left[CHANNEL_MAIL] == 0) nm.cancel(1)
        if (left[CHANNEL_ASIDE] == 0) nm.cancel(SUMMARY_ASIDE)
    }

    /** Looks into the inbox of every account once (for the periodic check and "check now"); returns how many accounts failed. */
    fun checkAll(c: Context): Int {
        var failed = 0
        AccountStore(c).load().filter { !it.disabled && it.settings.password.isNotEmpty() }.forEach { a ->
            runCatching { MailClient(a.settings).use { cl -> report(c, a, cl.list("INBOX", 30)) } }.onFailure { failed++ }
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
