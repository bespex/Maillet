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
 * [announced] names the mails (by UID) the user was told about; those that are decided elsewhere, on another device, go to
 * [onDecided]: asked when the server reports a change, after every (re)connect and with [ping]. Some servers keep to themselves
 * that a mail was read until they are asked, so as long as there are such mails it also asks every [askSeconds].
 */
class IdleWatcher(
    private val client: MailClient,
    private val folder: String = "INBOX",
    private val keepAliveMinutes: Long = 20,
    private val catchUp: Int = 0,
    private val askSeconds: Long = 60,
    private val onNew: (List<MailSummary>) -> Unit,
    private val onState: (State) -> Unit = {},
    private val announced: () -> Set<Long> = { emptySet() },
    private val onDecided: (Set<Long>) -> Unit = {},
) {
    sealed interface State {
        data object Connected : State
        data class Failed(val error: Throwable, val retryInMillis: Long) : State
    }

    private val stopped = AtomicBoolean(false)
    @Volatile private var current: jakarta.mail.Store? = null
    @Volatile private var open: IMAPFolder? = null
    private var worker: Thread? = null
    private val checking = AtomicBoolean(false)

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
            // Not every server reports a mail read elsewhere by itself.
            if (ok) checkAnnounced(f)
        }
        return done.await(timeoutMillis, TimeUnit.MILLISECONDS) && ok
    }

    /** Looks a moment later, so that many changes at once make one question, and not on the thread that reports them. */
    private fun checkAnnounced(f: IMAPFolder) {
        if (!checking.compareAndSet(false, true)) return
        thread(name = "maillet-idle-decided", isDaemon = true) {
            try { Thread.sleep(SETTLE_MILLIS) } catch (_: InterruptedException) {}
            // From here on a new change asks again.
            checking.set(false)
            runCatching {
                val uids = announced()
                if (uids.isNotEmpty()) (uids - client.undecided(f, uids)).takeIf { it.isNotEmpty() }?.let(onDecided)
            }
        }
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
                // Decided while it was being announced.
                checkAnnounced(f)
            }

            override fun messagesRemoved(e: MessageCountEvent) = checkAnnounced(f)
        })
        f.addMessageChangedListener { checkAnnounced(f) }
        open = f
        if (catchUp > 0) {
            val count = f.messageCount
            if (count > 0) {
                val messages = f.getMessages(maxOf(1, count - catchUp + 1), count)
                f.fetch(messages, client.summaryProfile())
                runCatching { onNew(messages.map { client.summarize(f, it) }) }
            } else runCatching { onNew(emptyList()) }
        }
        checkAnnounced(f)
        connected()
        onState(State.Connected)
        // A call from another thread ends the IDLE; the loop below starts it again.
        val keepAlive = thread(name = "maillet-idle-keepalive", isDaemon = true) {
            try {
                while (!stopped.get()) { Thread.sleep(keepAliveMinutes * 60_000); runCatching { f.doCommand { p -> p.noop(); null } } }
            } catch (_: InterruptedException) {}
        }
        val asking = thread(name = "maillet-idle-asking", isDaemon = true) {
            try {
                while (!stopped.get()) { Thread.sleep(askSeconds * 1000); checkAnnounced(f) }
            } catch (_: InterruptedException) {}
        }
        try {
            while (!stopped.get()) f.idle()
        } finally {
            open = null
            keepAlive.interrupt()
            asking.interrupt()
            runCatching { store.close() }
        }
    }

    private companion object { const val SETTLE_MILLIS = 500L }
}
