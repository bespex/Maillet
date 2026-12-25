package run.bespex.maillet

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import run.bespex.maillet.core.MailClient
import kotlin.concurrent.thread

/**
 * "Copy" of a one-time code, and "Done" and "Keep" (the star) out of a notification. For the last two: the server is told, and only then the notification goes away. If that
 * fails it comes back with the reason, so a mail never counts as done that is not.
 */
class MailActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        if (intent.action == COPY) return copy(app, intent)
        val pending = goAsync()
        val id = intent.getStringExtra("account") ?: return pending.finish()
        val tag = intent.getStringExtra("tag") ?: return pending.finish()
        val folder = intent.getStringExtra("folder") ?: "INBOX"
        val uid = intent.getLongExtra("uid", -1)
        val validity = intent.getLongExtra("validity", -1).takeIf { it >= 0 }
        val act = intent.action
        val before = Notifier.working(app, tag)
        thread(name = "maillet-action") {
            runCatching {
                val a = AccountStore(app).load().first { it.id == id }
                MailClient(a.settings).use { c ->
                    if (act == DONE) c.move(folder, uid, c.archiveFolder(a.archiveFolder), flagged = false, validity = validity) else c.setFlagged(folder, uid, true, validity)
                }
            }.onSuccess { Notifier.cancel(app, tag) }.onFailure {
                android.util.Log.w("Maillet", "notification action failed", it)
                // Gone from the inbox already, decided on another device: nothing left to do here.
                if (it is MailClient.MailGone) Notifier.cancel(app, tag) else Notifier.failed(app, tag, before, Errors.text(app, it))
            }
            pending.finish()
        }
    }

    private fun copy(app: Context, intent: Intent) {
        copyCode(app, intent.getStringExtra("code") ?: return)
        intent.getStringExtra("tag")?.let { Notifier.cancel(app, it) }
    }

    companion object {
        const val COPY = "run.bespex.maillet.COPY"
        const val DONE = "run.bespex.maillet.DONE"
        const val KEEP = "run.bespex.maillet.KEEP"
    }
}

/** Android shows itself that something was copied; "sensitive" keeps the code out of that and of keyboard suggestions. */
fun copyCode(c: Context, code: String) {
    val clip = android.content.ClipData.newPlainText("", code)
    clip.description.extras = android.os.PersistableBundle().apply { putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true) }
    c.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
}
