package run.bespex.maillet.core

import jakarta.mail.Folder
import jakarta.mail.event.MessageCountAdapter
import jakarta.mail.event.MessageCountEvent
import org.eclipse.angus.mail.imap.IMAPFolder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.min

/**
 * Keeps one IMAP connection open in IDLE and reports mails that arrive. Comes back after a drop with a growing wait
 * (2 s up to 5 min). [keepAliveMinutes]: a NOOP before servers and networks close an idle connection.
 */
class IdleWatcher(
    private val client: MailClient,
    private val folder: String = "INBOX",
    private val keepAliveMinutes: Long = 20,
    private val onNew: (List<MailSummary>) -> Unit,
    private val onState: (State) -> Unit = {},
) {
    sealed interface State {
        data object Connected : State
        data class Failed(val error: Throwable, val retryInMillis: Long) : State
    }

    private val stopped = AtomicBoolean(false)
    @Volatile private var current: jakarta.mail.Store? = null
    private var worker: Thread? = null

    fun start() {
        stopped.set(false)
        worker = thread(name = "maillet-idle", isDaemon = true) { loop() }
    }

    fun stop() {
        stopped.set(true)
        val store = current
        // Closing a store that sits in IDLE waits for the server; never do that on the caller's (maybe the main) thread.
        thread(name = "maillet-idle-stop", isDaemon = true) { runCatching { store?.close() } }
        worker?.interrupt()
    }

    private fun loop() {
        var wait = 2_000L
        while (!stopped.get()) {
            try {
                watch { wait = 2_000L }
            } catch (e: Exception) {
                if (stopped.get()) return
                onState(State.Failed(e, wait))
                try { Thread.sleep(wait) } catch (_: InterruptedException) { return }
                wait = min(wait * 2, 300_000L)
            }
        }
    }

    private fun watch(connected: () -> Unit) {
        val store = client.openStore(idle = true).also { current = it }
        val f = store.getFolder(folder) as IMAPFolder
        f.open(Folder.READ_ONLY)
        f.addMessageCountListener(object : MessageCountAdapter() {
            override fun messagesAdded(e: MessageCountEvent) {
                runCatching {
                    f.fetch(e.messages, client.summaryProfile())
                    onNew(e.messages.map { client.summarize(f, it) })
                }
            }
        })
        connected()
        onState(State.Connected)
        // A call from another thread ends the IDLE; the loop below starts it again.
        val keepAlive = thread(name = "maillet-idle-keepalive", isDaemon = true) {
            try {
                while (!stopped.get()) { Thread.sleep(keepAliveMinutes * 60_000); runCatching { f.doCommand { p -> p.noop(); null } } }
            } catch (_: InterruptedException) {}
        }
        try {
            while (!stopped.get()) f.idle()
        } finally {
            keepAlive.interrupt()
            runCatching { store.close() }
        }
    }
}
