package run.bespex.maillet.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters

/**
 * The appointment of an invitation, from the calendar file (iCalendar, RFC 5545) that comes with the mail. Only what is shown and
 * handed to the calendar app. The test cases are shared with the desktop app (`invite.rs`, `tools/check-shared.sh`); the steps are
 * the same there.
 */
data class Invite(
    /** `request` (somebody invites), `publish` (an appointment to take over) or `cancel`. */
    val method: String,
    val title: String,
    val place: String?,
    val organizer: String?,
    val start: Moment,
    /** For whole days the last day itself, not the one after it. */
    val end: Moment?,
    /** The rule of a repeated appointment (`FREQ=WEEKLY`). */
    val repeats: String?,
    /** How many other appointments the file holds. */
    val more: Int,
) {
    /** A point in time as the file gives it. */
    sealed interface Moment {
        data class Day(val day: LocalDate) : Moment
        /** Unix seconds. */
        data class At(val at: Long) : Moment
        /** The time on the clock there, in a zone the file does not explain (or in none). */
        data class Local(val local: LocalDateTime, val zone: String?) : Moment
    }

    private class Line(val name: String, val params: List<Pair<String, String>>, val value: String) {
        fun param(n: String) = params.firstOrNull { it.first == n }?.second
    }

    /** Begin of summer or winter time in a zone. [rule]: month, which weekday of it (negative: from the end), weekday. */
    private class Onset(val standard: Boolean) {
        var from: LocalDateTime = EPOCH
        var offset = 0L
        var rule: Triple<Int, Int, DayOfWeek>? = null
        var until: Int? = null
    }

    private class Zone {
        var id = ""
        val onsets = ArrayList<Onset>()

        /** Seconds east of Greenwich at this time on the clock. */
        fun offset(local: LocalDateTime): Long? {
            var best: Pair<LocalDateTime, Long>? = null
            for (o in onsets) {
                val rule = o.rule
                val days = if (rule == null) listOf(o.from) else listOf(local.year - 1, local.year)
                    .filter { y -> o.until.let { it == null || y <= it } }
                    .mapNotNull { nthWeekday(it, rule)?.atTime(o.from.toLocalTime()) }
                for (at in days) if (at <= local && at >= o.from && (best == null || at > best.first)) best = at to o.offset
            }
            return best?.second ?: (onsets.firstOrNull { it.standard } ?: onsets.firstOrNull())?.offset
        }
    }

    companion object {
        /** So much of a calendar file is looked at. */
        private const val LONGEST = 512 * 1024
        private val EPOCH = LocalDateTime.of(1970, 1, 1, 0, 0)

        /** `METHOD` of a calendar file as [Invite.method]; null for answers to one's own invitations. */
        fun method(raw: String?): String? = when (raw?.trim()?.lowercase()) {
            null, "", "publish" -> "publish"
            "request", "add" -> "request"
            "cancel" -> "cancel"
            else -> null
        }

        /** The first appointment of the file; null when there is nothing to take over: an answer, a task, no time. */
        fun parse(data: ByteArray): Invite? {
            val text = String(data, 0, minOf(data.size, LONGEST), Charsets.UTF_8)
            // Long lines go on in the next one, behind a blank.
            val whole = text.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "")
            var method: String? = null
            val zones = ArrayList<Zone>()
            val events = ArrayList<ArrayList<Line>>()
            val stack = ArrayList<String>()
            for (raw in whole.lineSequence()) {
                val l = line(raw) ?: continue
                if (l.name == "BEGIN") {
                    val what = l.value.trim().uppercase()
                    when (what) {
                        "VTIMEZONE" -> zones += Zone()
                        "VEVENT" -> events += ArrayList<Line>()
                        "STANDARD", "DAYLIGHT" -> zones.lastOrNull()?.onsets?.add(Onset(what == "STANDARD"))
                    }
                    stack += what
                    continue
                }
                if (l.name == "END") { stack.removeLastOrNull(); continue }
                when (stack.lastOrNull()) {
                    "VCALENDAR" -> if (l.name == "METHOD") method = l.value
                    "VTIMEZONE" -> if (l.name == "TZID") zones.lastOrNull()?.id = l.value.trim()
                    "STANDARD", "DAYLIGHT" -> zones.lastOrNull()?.onsets?.lastOrNull()?.let { o ->
                        when (l.name) {
                            "DTSTART" -> o.from = clock(l.value.trim()) ?: EPOCH
                            "TZOFFSETTO" -> o.offset = offset(l.value) ?: 0
                            "RRULE" -> readRule(l.value, o)
                        }
                    }
                    "VEVENT" -> events.lastOrNull()?.add(l)
                }
            }
            // A repeated appointment with exceptions: the whole, not one of the exceptions.
            val main = events.firstOrNull { e -> e.none { it.name == "RECURRENCE-ID" } } ?: events.firstOrNull() ?: return null
            fun find(n: String) = main.firstOrNull { it.name == n }
            fun words(n: String) = find(n)?.let { unescape(it.value) }?.ifEmpty { null }
            val kind = if (words("STATUS").equals("CANCELLED", ignoreCase = true)) "cancel" else method(method) ?: return null
            val start = moment(find("DTSTART") ?: return null, zones) ?: return null
            val until = find("DTEND")
            val end = if (until != null) when (val e = moment(until, zones)) {
                is Moment.Day -> Moment.Day(if (start is Moment.Day) maxOf(e.day.minusDays(1), start.day) else e.day)
                else -> e
            } else find("DURATION")?.let { duration(it.value) }?.let { plus(start, it) }
            return Invite(
                method = kind, title = words("SUMMARY").orEmpty(), place = words("LOCATION"),
                organizer = find("ORGANIZER")?.let { l ->
                    val v = l.value.trim()
                    l.param("CN")?.let(::unescape)?.ifEmpty { null } ?: (if (v.startsWith("mailto:", ignoreCase = true)) v.drop(7) else v).ifEmpty { null }
                },
                start = start, end = end, repeats = find("RRULE")?.value?.trim(),
                more = maxOf(0, events.mapNotNull { e -> e.firstOrNull { it.name == "UID" }?.value }.distinct().size - 1),
            )
        }

        /** `NAME;PARAM="a:b":value` */
        private fun line(raw: String): Line? {
            var quoted = false
            val pieces = arrayListOf(StringBuilder())
            for ((i, c) in raw.withIndex()) when {
                c == '"' -> quoted = !quoted
                c == ':' && !quoted -> {
                    val params = pieces.drop(1).map { it.toString() }.filter { '=' in it }.map { it.substringBefore('=').trim().uppercase() to it.substringAfter('=').trim() }
                    return Line(pieces[0].toString().trim().uppercase(), params, raw.substring(i + 1))
                }
                c == ';' && !quoted -> pieces += StringBuilder()
                else -> pieces.last().append(c)
            }
            return null
        }

        private fun unescape(text: String): String {
            val out = StringBuilder()
            var i = 0
            while (i < text.length) {
                val c = text[i++]
                when {
                    c == '\\' -> if (i < text.length) text[i++].let { out.append(if (it == 'n' || it == 'N') ' ' else it) }
                    c.isISOControl() -> out.append(' ')
                    else -> out.append(c)
                }
            }
            return out.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        }

        private fun nthWeekday(year: Int, rule: Triple<Int, Int, DayOfWeek>): LocalDate? = runCatching {
            val first = LocalDate.of(year, rule.first, 1)
            first.with(TemporalAdjusters.dayOfWeekInMonth(rule.second, rule.third)).takeIf { it.month == first.month }
        }.getOrNull()

        private fun readRule(value: String, o: Onset) {
            val parts = value.split(';').filter { '=' in it }.associate { it.substringBefore('=').uppercase() to it.substringAfter('=') }
            o.until = parts["UNTIL"]?.take(4)?.toIntOrNull()
            val month = parts["BYMONTH"]?.toIntOrNull() ?: return
            val day = parts["BYDAY"] ?: return
            val weekday = DayOfWeek.entries.firstOrNull { it.name.take(2) == day.takeLast(2) } ?: return
            val nth = day.dropLast(2).removePrefix("+").toIntOrNull() ?: return
            if (nth != 0 && nth in -5..5) o.rule = Triple(month, nth, weekday)
        }

        /** `+0100`, `-053000` */
        private fun offset(value: String): Long? {
            val v = value.trim()
            val digits = v.trimStart('+', '-')
            fun two(at: Int) = if (digits.length >= at + 2) digits.substring(at, at + 2).toLongOrNull() else null
            val seconds = (two(0) ?: return null) * 3600 + (two(2) ?: return null) * 60 + (two(4) ?: 0)
            return if (v.startsWith('-')) -seconds else seconds
        }

        private fun number(v: String, from: Int, to: Int) = v.substring(from, to).takeIf { p -> p.all { it in '0'..'9' } }?.toInt()

        private fun date(v: String): LocalDate? = runCatching { LocalDate.of(number(v, 0, 4)!!, number(v, 4, 6)!!, number(v, 6, 8)!!) }.getOrNull()

        private fun clock(v: String): LocalDateTime? = runCatching {
            if (v[8] != 'T') null else date(v)?.atTime(number(v, 9, 11)!!, number(v, 11, 13)!!, minOf(number(v, 13, 15)!!, 59))
        }.getOrNull()

        private fun moment(l: Line, zones: List<Zone>): Moment? {
            val v = l.value.trim()
            if (v.length == 8) return date(v)?.let(Moment::Day)
            val local = clock(v) ?: return null
            if (v.endsWith('Z')) return Moment.At(local.toEpochSecond(ZoneOffset.UTC))
            val zone = l.param("TZID")
            val offset = zones.firstOrNull { it.id == zone }?.offset(local) ?: return Moment.Local(local, zone)
            return Moment.At(local.toEpochSecond(ZoneOffset.UTC) - offset)
        }

        /** Seconds of `P1W`, `P2D`, `PT1H30M`. */
        private fun duration(value: String): Long? {
            val v = value.trim().trimStart('+')
            if (!v.startsWith('P')) return null
            var total = 0L
            var n = 0L
            for (c in v.drop(1)) when (c) {
                in '0'..'9' -> { n = n * 10 + (c - '0'); if (n >= 10_000_000) return null }
                'T' -> {}
                'W' -> { total += n * 604_800; n = 0 }
                'D' -> { total += n * 86_400; n = 0 }
                'H' -> { total += n * 3600; n = 0 }
                'M' -> { total += n * 60; n = 0 }
                'S' -> { total += n; n = 0 }
                else -> return null
            }
            return total
        }

        private fun plus(start: Moment, seconds: Long): Moment = when (start) {
            // The day before the one it ends at.
            is Moment.Day -> Moment.Day(start.day.plusDays(maxOf(0, seconds / 86_400 - 1)))
            is Moment.At -> Moment.At(start.at + seconds)
            is Moment.Local -> Moment.Local(start.local.plusSeconds(seconds), start.zone)
        }
    }
}
