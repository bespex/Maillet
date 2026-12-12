package run.bespex.maillet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import run.bespex.maillet.core.IdleWatcher
import run.bespex.maillet.core.MailClient

/** Holds the IDLE connection in a foreground service (A3); for the test it only logs what arrives. */
class ProbeService : Service() {
    private var client: MailClient? = null
    private var watcher: IdleWatcher? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val account = Probe.account ?: return START_NOT_STICKY.also { stopSelf() }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Mail", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, ProbeService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Maillet")
            .setContentText("Waiting for new mail")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (watcher == null) {
            val c = MailClient(account).also { client = it }
            watcher = IdleWatcher(
                c,
                onNew = { mails -> mails.forEach { Probe.add("NEW: ${it.from?.display} – ${it.subject}") } },
                onState = { Probe.add(if (it is IdleWatcher.State.Connected) "IDLE connected" else "IDLE failed: ${(it as IdleWatcher.State.Failed).error.message} (retry in ${it.retryInMillis / 1000} s)") },
            ).also { it.start() }
            Probe.idleRunning.value = true
            Probe.add("IDLE started")
        }
        return START_STICKY
    }

    override fun onDestroy() {
        watcher?.stop()
        client?.close()
        watcher = null
        Probe.idleRunning.value = false
        Probe.add("IDLE stopped")
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "mail"
        const val ACTION_STOP = "run.bespex.maillet.STOP"
    }
}
