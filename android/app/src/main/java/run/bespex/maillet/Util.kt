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

/** Best guess of server names and ports from the address (users can change them); known services first. */
data class Guess(val imapHost: String, val smtpHost: String, val imapPort: Int = 993, val smtpPort: Int = 465)

fun guessServers(address: String): Guess? {
    val domain = address.substringAfter('@', "").lowercase().trim()
    if (domain.isEmpty() || '.' !in domain) return null
    return when (domain) {
        "mailbox.org" -> Guess("imap.mailbox.org", "smtp.mailbox.org")
        "posteo.de", "posteo.net" -> Guess("posteo.de", "posteo.de")
        "gmx.de", "gmx.net", "gmx.at", "gmx.ch" -> Guess("imap.gmx.net", "mail.gmx.net")
        "web.de" -> Guess("imap.web.de", "smtp.web.de")
        "gmail.com", "googlemail.com" -> Guess("imap.gmail.com", "smtp.gmail.com")
        "fastmail.com", "fastmail.fm" -> Guess("imap.fastmail.com", "smtp.fastmail.com")
        else -> Guess("imap.$domain", "smtp.$domain")
    }
}
