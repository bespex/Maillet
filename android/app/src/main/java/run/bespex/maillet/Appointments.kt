package run.bespex.maillet

import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.text.format.DateUtils
import run.bespex.maillet.core.Invite
import run.bespex.maillet.core.Invite.Moment
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Formatter

/** An appointment out of a mail: its time in words, and the way into the calendar app. */
object Appointments {
    private const val DAY = 86_400_000L

    /** Whether the phone knows the zone of a time the file did not explain. */
    private fun known(zone: String?) = zone?.let { runCatching { ZoneId.of(it) }.getOrNull() }

    /** Whole days count from midnight in Greenwich, as Android wants them; without a zone the clock of the phone is meant. */
    private fun millis(m: Moment): Long = when (m) {
        is Moment.Day -> m.day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        is Moment.At -> m.at * 1000
        is Moment.Local -> m.local.atZone(known(m.zone) ?: ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    /** For whole days the end is the midnight after the last one. */
    private fun end(v: Invite): Long? = if (v.start is Moment.Day) millis(v.end ?: v.start) + DAY else v.end?.let(::millis)

    fun time(c: Context, v: Invite): String {
        val from = millis(v.start)
        val day = v.start is Moment.Day
        val show = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or if (day) 0 else DateUtils.FORMAT_SHOW_TIME
        val text = DateUtils.formatDateRange(c, Formatter(StringBuilder(), c.resources.configuration.locales[0]), from, end(v) ?: from, show, if (day) "UTC" else null).toString()
        val zone = (v.start as? Moment.Local)?.zone
        return if (zone != null && known(zone) == null) "$text ($zone)" else text
    }

    /** "New appointment" of the calendar app, filled in; it saves nothing by itself, and Maillet needs no permission. */
    fun intent(v: Invite, subject: String): Intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, millis(v.start))
        end(v)?.let { putExtra(CalendarContract.EXTRA_EVENT_END_TIME, it) }
        putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, v.start is Moment.Day)
        putExtra(CalendarContract.Events.TITLE, v.title.ifBlank { subject })
        v.place?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
        v.repeats?.let { putExtra(CalendarContract.Events.RRULE, it) }
    }
}
