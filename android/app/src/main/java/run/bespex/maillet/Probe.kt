package run.bespex.maillet

import kotlinx.coroutines.flow.MutableStateFlow
import run.bespex.maillet.core.AccountSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * State of the connection test (E2): the account lives in memory only, the log shows what IMAP, SMTP and IDLE did,
 * with times, so that a day on the phone can be read afterwards. Not for the real app.
 */
object Probe {
    @Volatile var account: AccountSettings? = null
    val log = MutableStateFlow<List<String>>(emptyList())
    val idleRunning = MutableStateFlow(false)
    private val clock = SimpleDateFormat("dd.MM. HH:mm:ss", Locale.ROOT)

    fun add(line: String) {
        log.value = (listOf("${clock.format(Date())}  $line") + log.value).take(300)
    }
}
