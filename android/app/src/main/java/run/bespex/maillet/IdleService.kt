package run.bespex.maillet

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import run.bespex.maillet.core.IdleWatcher
import run.bespex.maillet.core.MailClient

/** "Sofort": a foreground service keeps one IDLE connection per account open and announces what arrives (A3). */
class IdleService : Service() {
    private val running = mutableListOf<Pair<MailClient, IdleWatcher>>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Notifier.channels(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, Notifier.CHANNEL_SERVICE).setSmallIcon(R.drawable.ic_stat_mail)
            .setContentTitle(getString(R.string.service_title)).setContentText(getString(R.string.service_text))
            .setOngoing(true).setContentIntent(open).build()
        startForeground(1000, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (running.isNotEmpty() && intent?.getBooleanExtra("reload", false) != true) return START_STICKY
        stopWatching()
        val accounts = AccountStore(this).load().filter { !it.disabled && it.settings.password.isNotEmpty() }
        if (accounts.isEmpty() || Prefs(this).notifyMode != "push") { stopSelf(); return START_NOT_STICKY }
        accounts.forEach { a ->
            val c = MailClient(a.settings)
            val w = IdleWatcher(c, onNew = { mails -> Notifier.report(applicationContext, a, mails) })
            // Remember where the inbox stands now, so that only later mail is announced.
            if (Prefs(this).lastUid(a.id) < 0) kotlin.concurrent.thread { runCatching { Notifier.report(applicationContext, a, c.list("INBOX", 30)) } }
            w.start()
            running += c to w
        }
        return START_STICKY
    }

    private fun stopWatching() {
        val old = running.toList()
        running.clear()
        // Closing connections waits for the servers: off the main thread.
        kotlin.concurrent.thread(name = "maillet-stop", isDaemon = true) { old.forEach { (c, w) -> w.stop(); runCatching { c.close() } } }
    }

    override fun onDestroy() {
        stopWatching()
        super.onDestroy()
    }
}
