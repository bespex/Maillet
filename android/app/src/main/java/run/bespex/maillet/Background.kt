package run.bespex.maillet

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** The periodic check of "Abfragen": looks into the inboxes now and then, with network. */
class PollWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        Notifier.checkAll(applicationContext)
        Result.success()
    }
}

/** Puts the chosen way of announcing new mail into effect: nothing, a check every so often, or the service. */
object Background {
    private const val WORK = "poll"

    fun schedulePoll(c: Context, prefs: Prefs = Prefs(c)) {
        val req = PeriodicWorkRequestBuilder<PollWorker>(prefs.pollMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun apply(c: Context, prefs: Prefs = Prefs(c), reload: Boolean = false) {
        val wm = WorkManager.getInstance(c)
        when (prefs.notifyMode) {
            "push" -> {
                wm.cancelUniqueWork(WORK)
                ContextCompat.startForegroundService(c, Intent(c, IdleService::class.java).putExtra("reload", reload))
            }
            "poll" -> {
                c.stopService(Intent(c, IdleService::class.java))
                schedulePoll(c, prefs)
            }
            else -> {
                wm.cancelUniqueWork(WORK)
                c.stopService(Intent(c, IdleService::class.java))
            }
        }
    }
}
