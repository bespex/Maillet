package run.bespex.maillet

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import run.bespex.maillet.core.IdleWatcher
import run.bespex.maillet.core.MailClient
import kotlin.concurrent.thread

/**
 * "Sofort": a foreground service keeps one IDLE connection per account open and announces what arrives (A3).
 *
 * A connection can die without either side noticing (network change, a router or server dropping a quiet connection), and a
 * sleeping phone runs no timers of its own. So an alarm wakes the service every [CHECK_MINUTES]: each connection must answer a
 * NOOP, a silent one is replaced. A new default network replaces all of them. Every new connection first reports what came
 * while none was open.
 */
class IdleService : Service() {
    private class Watch(val account: Account, val client: MailClient, val watcher: IdleWatcher)

    private val running = mutableListOf<Watch>()
    private var network: Network? = null
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) {
            val before = network
            network = n
            // The first call only tells the network there is now.
            if (before != null && before != n) {
                Log.i(TAG, "network changed, reconnecting")
                android.os.Handler(mainLooper).post { running.toList().forEach(::replace) }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runCatching { getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(callback) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Notifier.channels(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, Notifier.CHANNEL_SERVICE).setSmallIcon(R.drawable.ic_stat_mail)
            .setContentTitle(getString(R.string.service_title)).setContentText(getString(R.string.service_text))
            .setOngoing(true).setContentIntent(open).build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else 0
        ServiceCompat.startForeground(this, 1000, n, type)
        when {
            intent?.action == ACTION_CHECK && running.isNotEmpty() -> { check(); return START_STICKY }
            running.isNotEmpty() && intent?.getBooleanExtra("reload", false) != true -> return START_STICKY
        }
        stopWatching()
        val accounts = AccountStore(this).load().filter { !it.disabled && it.settings.password.isNotEmpty() }
        if (accounts.isEmpty() || Prefs(this).notifyMode != "push") { cancelAlarm(); stopSelf(); return START_NOT_STICKY }
        accounts.forEach { running += watch(it) }
        scheduleAlarm()
        return START_STICKY
    }

    private fun watch(a: Account): Watch {
        val c = MailClient(a.settings)
        val w = IdleWatcher(
            c, catchUp = CATCH_UP,
            onNew = { mails -> Notifier.report(applicationContext, a, mails) },
            onState = { s ->
                when (s) {
                    is IdleWatcher.State.Connected -> { Log.i(TAG, "connected: ${a.label}"); IdleStatus.connected(a.id) }
                    is IdleWatcher.State.Failed -> {
                        Log.w(TAG, "failed: ${a.label}: ${s.error.javaClass.simpleName}, retry in ${s.retryInMillis / 1000} s")
                        IdleStatus.failed(a.id, s.error)
                    }
                }
            },
            announced = { Notifier.announced(applicationContext, a.id) },
            onDecided = { uids -> Notifier.decided(applicationContext, a.id, uids) },
        )
        w.start()
        return Watch(a, c, w)
    }

    /** Puts a fresh connection in place of [old]; the old one is closed in the background (it may hang on a dead network). */
    private fun replace(old: Watch) {
        val i = running.indexOf(old)
        if (i < 0) return
        running[i] = watch(old.account)
        close(listOf(old))
    }

    /** Asks every connection for a sign of life, holding the CPU awake meanwhile; replaces the silent ones. */
    private fun check() {
        scheduleAlarm()
        val list = running.toList()
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maillet:idle-check")
        lock.acquire(60_000)
        thread(name = "maillet-check", isDaemon = true) {
            try {
                val dead = list.filter { !it.watcher.ping() }
                if (dead.isNotEmpty()) {
                    dead.forEach { Log.i(TAG, "no answer: ${it.account.label}, reconnecting") }
                    android.os.Handler(mainLooper).post { dead.forEach(::replace) }
                    // Give the new connections time to catch up before the CPU may sleep again.
                    Thread.sleep(30_000)
                }
            } finally {
                if (lock.isHeld) lock.release()
            }
        }
    }

    // A foreground start: also brings the service back if Android had ended it.
    private fun alarmIntent() = PendingIntent.getForegroundService(
        this, 0, Intent(this, IdleService::class.java).setAction(ACTION_CHECK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Inexact, but also while the phone dozes (then Android allows it about every 10 minutes at most). */
    private fun scheduleAlarm() {
        getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + CHECK_MINUTES * 60_000, alarmIntent(),
        )
    }

    private fun cancelAlarm() = getSystemService(AlarmManager::class.java).cancel(alarmIntent())

    private fun stopWatching() {
        IdleStatus.clear()
        val old = running.toList()
        running.clear()
        close(old)
    }

    // Closing connections waits for the servers: off the main thread.
    private fun close(list: List<Watch>) {
        if (list.isEmpty()) return
        thread(name = "maillet-stop", isDaemon = true) { list.forEach { runCatching { it.watcher.stop() }; runCatching { it.client.close() } } }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "foreground service timed out (type=$fgsType), falling back to polling")
        cancelAlarm()
        stopWatching()
        if (Prefs(this).notifyMode == "push") Background.schedulePoll(applicationContext)
        stopSelf(startId)
    }

    override fun onDestroy() {
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(callback) }
        cancelAlarm()
        stopWatching()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MailletIdle"
        private const val ACTION_CHECK = "run.bespex.maillet.CHECK"
        private const val CHECK_MINUTES = 15L
        private const val CATCH_UP = 30
    }
}

/**
 * What the push service cannot reach, by account id, for the app to show as an account error (service and app share a process).
 * A refused login counts at once; anything else (no network for a moment) only after [TRIES] failures in a row. A connection
 * that stands again takes the error away.
 */
object IdleStatus {
    private const val TRIES = 3
    val errors = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())
    private val failures = HashMap<String, Int>()

    @Synchronized
    fun failed(account: String, error: Throwable) {
        val n = (failures[account] ?: 0) + 1
        failures[account] = n
        if (n >= TRIES || error is jakarta.mail.AuthenticationFailedException) errors.value = errors.value + (account to (error.message?.trim()?.ifEmpty { null } ?: error.javaClass.simpleName))
    }

    @Synchronized
    fun connected(account: String) {
        failures.remove(account)
        errors.value = errors.value - account
    }

    @Synchronized
    fun clear() {
        failures.clear()
        errors.value = emptyMap()
    }
}
