package run.bespex.maillet

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import run.bespex.maillet.core.MailClient
import kotlin.concurrent.thread

/** "Done" and "Task" out of a notification: the server is told, the notification goes away. */
class MailActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        val id = intent.getStringExtra("account") ?: return pending.finish()
        val folder = intent.getStringExtra("folder") ?: "INBOX"
        val uid = intent.getLongExtra("uid", -1)
        val act = intent.action
        androidx.core.app.NotificationManagerCompat.from(app).cancel(intent.getIntExtra("nid", 0))
        thread(name = "maillet-action") {
            runCatching {
                val a = AccountStore(app).load().first { it.id == id }
                MailClient(a.settings).use { c ->
                    val dest = if (act == DONE) c.archiveFolder(a.archiveFolder) else c.resolveFolder(TASK_FOLDER, true) ?: TASK_FOLDER
                    c.move(folder, uid, dest)
                }
            }.onFailure { android.util.Log.w("Maillet", "notification action failed", it) }
            pending.finish()
        }
    }

    companion object {
        const val DONE = "run.bespex.maillet.DONE"
        const val TASK = "run.bespex.maillet.TASK"
    }
}
