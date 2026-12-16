package run.bespex.maillet

import android.content.Context
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

fun initials(name: String): String = name.split(' ', '.', '@').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }

/** "now", "12 min", "3 h", "yesterday", else the date. */
fun whenText(c: Context, t: Instant?): String {
    if (t == null) return ""
    val d = Duration.between(t, Instant.now())
    val r = c.resources
    return when {
        d.toMinutes() < 1 -> c.getString(R.string.when_now)
        d.toMinutes() < 60 -> r.getString(R.string.when_min, d.toMinutes().toInt())
        d.toHours() < 24 -> r.getString(R.string.when_hours, d.toHours().toInt())
        else -> {
            val day = t.atZone(ZoneId.systemDefault()).toLocalDate()
            if (day == LocalDate.now().minusDays(1)) c.getString(R.string.when_yesterday)
            else DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(day)
        }
    }
}

/** The time of a mail in a list, short: the clock today, "yesterday", the weekday within a week, else the day. */
fun rowTime(c: Context, t: Instant?): String {
    if (t == null) return ""
    val at = t.atZone(ZoneId.systemDefault())
    val locale = c.resources.configuration.locales[0]
    val days = java.time.temporal.ChronoUnit.DAYS.between(at.toLocalDate(), LocalDate.now())
    return when {
        days <= 0 -> android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date.from(t))
        days == 1L -> c.getString(R.string.when_yesterday)
        days < 7 -> DateTimeFormatter.ofPattern("EEE", locale).format(at)
        at.year == LocalDate.now().year -> DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "dMMM"), locale).format(at)
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale).format(at)
    }
}

/**
 * The time column of a mail list (A40): the clock today; before that the day ("gestern", the weekday, the date) with the clock
 * below. Under a heading by day ([byDay]) "gestern" is said already, so yesterday shows only the clock.
 */
fun listTime(c: Context, t: Instant?, byDay: Boolean): Pair<String, String?> {
    if (t == null) return "" to null
    val clock = android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date.from(t))
    val days = java.time.temporal.ChronoUnit.DAYS.between(t.atZone(ZoneId.systemDefault()).toLocalDate(), LocalDate.now())
    return if (days <= 0 || (days == 1L && byDay)) clock to null else rowTime(c, t) to clock
}

/** The heading a mail stands under in a folder: today, yesterday, the last seven days, older. */
fun dayGroup(t: Instant?): Int {
    val days = t?.let { java.time.temporal.ChronoUnit.DAYS.between(it.atZone(ZoneId.systemDefault()).toLocalDate(), LocalDate.now()) } ?: return R.string.group_older
    return when { days <= 0 -> R.string.group_today; days == 1L -> R.string.group_yesterday; days < 7 -> R.string.group_week; else -> R.string.group_older }
}

/** A number as the language writes it: 3.212. */
fun num(n: Int): String = java.text.NumberFormat.getIntegerInstance().format(n)

/** How long ago, in days, as a phrase that starts with "since"/"seit": today, yesterday, n days, from eight weeks on n weeks (M4, M5). */
fun ageText(c: Context, t: Instant?): String {
    if (t == null) return ""
    val days = java.time.temporal.ChronoUnit.DAYS.between(t.atZone(ZoneId.systemDefault()).toLocalDate(), LocalDate.now())
    return when {
        days <= 0 -> c.getString(R.string.age_today)
        days == 1L -> c.getString(R.string.age_yesterday)
        days < 56 -> c.getString(R.string.age_days, days.toInt())
        else -> c.getString(R.string.age_weeks, (days / 7).toInt())
    }
}

/** Last resort for an address no provider list knows: the usual names `imap.<domain>` and `smtp.<domain>` (users can change them). */
data class Guess(val imapHost: String, val smtpHost: String, val imapPort: Int = 993, val smtpPort: Int = 465)

fun guessServers(address: String): Guess? {
    val domain = address.substringAfter('@', "").lowercase().trim()
    if (domain.isEmpty() || '.' !in domain) return null
    return Guess("imap.$domain", "smtp.$domain")
}
