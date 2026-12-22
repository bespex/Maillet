package run.bespex.maillet

import android.os.Process
import android.os.SystemClock
import android.util.Log

/** How long the steps of a reading take, for the log (`adb logcat -s MailletTime`). Accounts are numbered: no names, no content. */
object Timing {
    const val TAG = "MailletTime"

    fun now() = SystemClock.elapsedRealtime()

    inline fun <T> step(account: Int, name: String, block: () -> T): T {
        val from = now()
        val result = block()
        Log.i(TAG, "account $account $name ${now() - from} ms${(result as? Collection<*>)?.let { ", ${it.size}" } ?: ""}")
        return result
    }

    /** The time since [from] and since the process began. */
    fun log(name: String, from: Long) {
        Log.i(TAG, "$name ${now() - from} ms, ${now() - Process.getStartElapsedRealtime()} ms after start")
    }
}
