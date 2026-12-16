package run.bespex.maillet.core

import jakarta.mail.Folder
import jakarta.mail.event.MessageCountAdapter
import jakarta.mail.event.MessageCountEvent
import org.eclipse.angus.mail.imap.IMAPFolder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.min

/**
 * Keeps one IMAP connection open in IDLE and reports mails that arrive. Comes back after a drop with a growing wait
 * (2 s up to 5 min). [catchUp]: after every (re)connect the newest so many mails are reported too, so that nothing that came
 * while the connection was down is lost (0: only what arrives during IDLE). [keepAliveMinutes]: a NOOP before servers and
 * networks close an idle connection; it only runs while the CPU is awake, a sleeping phone calls [ping] from outside.
 */
class IdleWatcher(
    private val client: MailClient,
    private val folder: String = "INBOX",
    private val keepAliveMinutes: Long = 20,
    private val catchUp: Int = 0,
    private val onNew: (List<MailSummary>) -> Unit,
    private val onState: (State) -> Unit = {},
) {
    sealed interface State {
        data object Connected : State
        data class Failed(val error: Throwable, val retryInMillis: Long) : State
    }

    private val stopped = AtomicBoolean(false)
    @Volatile private var current: jakarta.mail.Store? = null
    @Volatile private var open: IMAPFolder? = null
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

    /**
     * Sends a NOOP and tells whether the server answered within [timeoutMillis]. False when there is no open connection or
     * it hangs (a dead network does not end a waiting IDLE by itself); then the caller starts a fresh watcher. Blocks.
     */
    fun ping(timeoutMillis: Long = 20_000): Boolean {
        val f = open ?: return false
        val done = java.util.concurrent.CountDownLatch(1)
        var ok = false
        thread(name = "maillet-idle-ping", isDaemon = true) {
            ok = runCatching { f.doCommand { p -> p.noop(); null } }.isSuccess
            done.countDown()
        }
        return done.await(timeoutMillis, TimeUnit.MILLISECONDS) && ok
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
        open = f
        if (catchUp > 0) {
            val count = f.messageCount
            if (count > 0) {
                val messages = f.getMessages(maxOf(1, count - catchUp + 1), count)
                f.fetch(messages, client.summaryProfile())
                runCatching { onNew(messages.map { client.summarize(f, it) }) }
            } else runCatching { onNew(emptyList()) }
        }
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
            open = null
            keepAlive.interrupt()
            runCatching { store.close() }
        }
    }
}
