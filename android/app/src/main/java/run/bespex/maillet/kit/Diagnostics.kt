// Generated from be spex kit, android/src/Diagnostics.kt (kit android 0.3.0). Do not edit: change it in the kit and run android/sync.sh.
package run.bespex.maillet.kit

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Privacy-safe rotating file log and anonymised diagnostic report for be spex Android apps.
 *
 * Lives in `kit/android/src/Diagnostics.kt` and is synced into each app's `kit/` package via
 * `kit/android/sync.sh`. Apps must never log credentials, tokens, login codes, mail bodies,
 * event titles or task text.
 */
object AppLog {
    private const val LOG_DIR = "logs"
    private const val LOG_FILE = "app.log"
    private const val BACKUP_FILE = "app.log.1"
    private const val MAX_BYTES = 128L * 1024L
    private const val MAX_LINE_CHARS = 512

    private val lock = Any()
    private val isoUtc: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC)

    @Volatile
    private var logDir: File? = null

    /** Call once in `Application.onCreate` or `MainActivity.onCreate`. */
    fun init(context: Context) {
        logDir = File(context.applicationContext.filesDir, LOG_DIR)
    }

    fun i(tag: String, message: String) = write("INFO", tag, message, null)

    fun w(tag: String, message: String, error: Throwable? = null) = write("WARN", tag, message, error)

    fun e(tag: String, message: String, error: Throwable? = null) = write("ERROR", tag, message, error)

    private fun write(level: String, tag: String, message: String, error: Throwable?) {
        val dir = logDir ?: return
        val timestamp = isoUtc.format(Instant.now())
        val cleanMsg = singleLine(message)
        val errSuffix = error?.let { " (${it.javaClass.simpleName}: ${singleLine(it.message.orEmpty())})" }.orEmpty()
        val line = "$timestamp $level [$tag] $cleanMsg$errSuffix\n"
        synchronized(lock) {
            runCatching {
                if (!dir.exists()) dir.mkdirs()
                val current = File(dir, LOG_FILE)
                if (current.exists() && current.length() + line.length > MAX_BYTES) {
                    val backup = File(dir, BACKUP_FILE)
                    if (backup.exists()) backup.delete()
                    current.renameTo(backup)
                }
                current.appendText(line)
            }
        }
    }

    /** Returns up to [maxLines] recent lines across the backup and current log files. */
    fun recentLines(context: Context, maxLines: Int = 60): List<String> {
        if (maxLines <= 0) return emptyList()
        val dir = File(context.applicationContext.filesDir, LOG_DIR)
        synchronized(lock) {
            val all = mutableListOf<String>()
            for (name in listOf(BACKUP_FILE, LOG_FILE)) {
                val file = File(dir, name)
                if (file.isFile) {
                    runCatching { all.addAll(file.readLines()) }
                }
            }
            return if (all.size > maxLines) all.takeLast(maxLines) else all
        }
    }

    private fun singleLine(raw: String): String {
        val compact = raw.replace('\r', ' ').replace('\n', ' ').trim()
        return if (compact.length > MAX_LINE_CHARS) compact.take(MAX_LINE_CHARS) + "…" else compact
    }
}

/**
 * Captures uncaught exceptions into a small private file so the user can include the last crash
 * in a diagnostic report on the next launch.
 */
object CrashRecorder {
    private const val LOG_DIR = "logs"
    private const val CRASH_FILE = "last-crash.txt"
    private const val MAX_FRAMES = 25

    private val isoUtc: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC)

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val dir = File(appContext.filesDir, LOG_DIR)
                if (!dir.exists()) dir.mkdirs()
                val text = formatCrash(thread.name, throwable)
                File(dir, CRASH_FILE).writeText(text)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun peek(context: Context): String? {
        val file = File(File(context.applicationContext.filesDir, LOG_DIR), CRASH_FILE)
        if (!file.isFile) return null
        return runCatching { file.readText().trim().ifEmpty { null } }.getOrNull()
    }

    fun clear(context: Context) {
        val file = File(File(context.applicationContext.filesDir, LOG_DIR), CRASH_FILE)
        runCatching { if (file.exists()) file.delete() }
    }

    private fun formatCrash(threadName: String, throwable: Throwable): String {
        val sb = StringBuilder()
        sb.append(isoUtc.format(Instant.now()))
        sb.append(" crash on thread ").append(threadName).append(": ")
        sb.append(throwable.javaClass.name)
        throwable.message?.takeIf { it.isNotBlank() }?.let {
            sb.append(": ").append(it.replace('\n', ' ').take(240))
        }
        sb.append('\n')
        throwable.stackTrace.take(MAX_FRAMES).forEach { frame ->
            sb.append("  at ").append(frame).append('\n')
        }
        return sb.toString()
    }
}

/** Builds, copies and shares an anonymised diagnostic report matching the desktop format. */
object Diagnostics {
    private val isoUtc: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC)

    fun versionLabel(context: Context): String = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, 0)
        }
        val name = info.versionName ?: "?"
        val code = info.longVersionCode
        "$name ($code)"
    }.getOrDefault("unknown")

    /**
     * Formats a ready-to-paste diagnostic block without credentials, addresses or personal content.
     *
     * [extras] carries app-specific status pairs such as `"Sync" to "S3 (ok 4m ago)"`.
     */
    fun formatReport(
        context: Context,
        appName: String,
        extras: List<Pair<String, String>> = emptyList(),
        maxLogLines: Int = 60,
    ): String {
        val sb = StringBuilder()
        sb.append(appName).append(' ').append(versionLabel(context)).append(" (Android)\n")
        sb.append("Time:    ").append(isoUtc.format(Instant.now())).append('\n')
        sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("Device:  ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        for ((k, v) in extras) {
            sb.append(k).append(": ").append(v).append('\n')
        }

        CrashRecorder.peek(context)?.let { crash ->
            sb.append("\n--- Last crash ---\n")
            sb.append(crash).append('\n')
        }

        val lines = AppLog.recentLines(context, maxLogLines)
        if (lines.isNotEmpty()) {
            sb.append("\n--- Recent log (last ").append(lines.size).append(" lines) ---\n")
            for (line in lines) {
                sb.append(line).append('\n')
            }
        }
        return sb.toString()
    }

    fun copyToClipboard(context: Context, label: String, report: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, report))
    }

    fun shareIntent(subject: String, report: String): Intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, report)
    }
}
