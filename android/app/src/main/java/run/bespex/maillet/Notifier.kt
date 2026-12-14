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
    private const val CHANNEL_SERVICE_OLD = "service"
    private const val GROUP = "new-mail"

    fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_MAIL, c.getString(R.string.ch_mail), NotificationManager.IMPORTANCE_DEFAULT))
        // The service notice must not count on the launcher icon: that number is for mails waiting. A channel keeps its badge
        // setting once created, hence a new id; the old one goes.
        nm.deleteNotificationChannel(CHANNEL_SERVICE_OLD)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_SERVICE, c.getString(R.string.ch_service), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
    }

    fun id(account: String, uid: Long) = (account.hashCode() * 31 + uid.toInt()) and 0x7fffffff or 0x100

    /** Announces mails above the highest UID seen so far; the first look only remembers where the inbox stands. */
    @Synchronized
    fun report(c: Context, a: Account, mails: List<MailSummary>) {
        val prefs = Prefs(c)
        val top = mails.maxOfOrNull { it.uid } ?: 0L
        val last = prefs.lastUid(a.id)
        if (top > last) prefs.setLastUid(a.id, top)
        if (last < 0) return
        val fresh = mails.filter { it.uid > last && !it.seen && !it.bulk }.sortedBy { it.uid }
        if (fresh.isEmpty() || !NotificationManagerCompat.from(c).areNotificationsEnabled()) return
        channels(c)
        fresh.forEach { post(c, a, it) }
        summary(c)
    }

    private fun post(c: Context, a: Account, m: MailSummary) {
        val nid = id(a.id, m.uid)
        fun action(act: String, label: Int) = NotificationCompat.Action.Builder(
            0, c.getString(label),
            PendingIntent.getBroadcast(
                c, nid * 4 + act.hashCode().and(3),
                Intent(c, MailActionReceiver::class.java).setAction(act).putExtra("account", a.id).putExtra("folder", m.folder).putExtra("uid", m.uid).putExtra("nid", nid),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        ).build()
        val open = PendingIntent.getActivity(c, nid, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, CHANNEL_MAIL)
            .setSmallIcon(R.drawable.ic_stat_mail)
            .setContentTitle(m.from?.display ?: "")
            .setContentText(m.subject.ifBlank { c.getString(R.string.no_subject) })
            .setSubText(a.label)
            .setGroup(GROUP).setAutoCancel(true).setContentIntent(open)
            .addAction(action(MailActionReceiver.DONE, R.string.act_done))
            .addAction(action(MailActionReceiver.KEEP, R.string.act_keep))
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(nid, n) }
    }

    private fun summary(c: Context) {
        val n = NotificationCompat.Builder(c, CHANNEL_MAIL).setSmallIcon(R.drawable.ic_stat_mail).setGroup(GROUP).setGroupSummary(true).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(c).notify(1, n) }
    }

    fun cancel(c: Context, account: String, uid: Long) = NotificationManagerCompat.from(c).cancel(id(account, uid))

    /**
     * Removes the notifications of mails that are no longer waiting for a decision (decided or read on another device), and the group
     * summary when no mail notification is left. Only judged when every account was read without error (a notification does not tell its account).
     */
    fun sync(c: Context, items: List<Item>) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val waiting = items.filter { (it.kind == Kind.NEW || it.kind == Kind.NOISE || it.kind == Kind.OLD) && !it.mail.seen }
            .map { id(it.account.id, it.mail.uid) }.toSet()
        var left = 0
        for (n in nm.activeNotifications) {
            if (n.id == 1 || n.notification.channelId != CHANNEL_MAIL) continue
            if (n.id in waiting) { left++; continue }
            nm.cancel(n.id)
        }
        if (left == 0) nm.cancel(1)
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
