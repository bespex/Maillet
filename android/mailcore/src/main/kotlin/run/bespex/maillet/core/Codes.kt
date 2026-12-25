package run.bespex.maillet.core

import org.json.JSONObject

/**
 * Finds a one-time code in a mail: a number that stands next to words like "Bestätigungscode" or "is your code". When in doubt it
 * finds nothing. The words and the test cases are shared with the desktop app (`detect.rs`, `tools/check-shared.sh`); the steps
 * are the same there.
 */
object Codes {
    /** An older code has expired, nobody waits for it any more. */
    const val FRESH_MINUTES = 30L
    /** So much of the text is looked at; codes stand at the top. */
    private const val LONGEST = 20_000
    /** So many characters may lie between the word and the code. */
    private const val FARTHEST = 160

    private val words by lazy { JSONObject(Codes::class.java.getResource("code-words.json")!!.readText()) }
    private fun word(key: String) = lazy { Regex(words.getString(key), RegexOption.IGNORE_CASE) }
    private val sure by word("sure")
    private val weak by word("weak")
    private val otherCode by word("other_code")
    private val context by word("context")
    private val hint by word("hint")
    private val link by word("link")
    private val linkAfter by word("link_after")
    private val advert by word("advert")
    private val meeting by word("meeting")
    private val numberBefore by word("number_before")
    private val numberAfter by word("number_after")
    private val entry by word("entry")

    private val ADDRESS = Regex("(?:https?://|www\\.)\\S+|\\S+@\\S+", RegexOption.IGNORE_CASE)
    private val UNSEEN = Regex("[\\u00AD\\u034F\\u200B-\\u200F\\u2060\\uFEFF]")
    private val BLANK = Regex("[ \\t\\r\\u00A0\\u2007\\u202F]+")
    /** Digits in even groups ("123 456", "123-456", "12 34 56"), digits, or capitals and digits. */
    private val TOKEN = Regex("[0-9]{2}(?:[ -][0-9]{2}){2,3}|[0-9]{3}(?:[ -][0-9]{3}){1,2}|[0-9]{4}[ -][0-9]{4}|[A-Z0-9]{3,4}-[A-Z0-9]{3,4}|[A-Z0-9]{4,10}")

    /** [number]: digits only, perhaps in groups. */
    private class Token(val start: Int, val end: Int, val raw: String, val number: Boolean) {
        val digits = raw.filter { it in '0'..'9' }
        val value get() = if (number) digits else raw
    }

    /** Whether subject and beginning of a mail give a reason to read all of it. */
    fun worthReading(subject: String, preview: String) = hint.containsMatchIn(subject) || hint.containsMatchIn(preview)

    /** The code of a mail whose text was read: some mails hold it in their HTML only. */
    fun findIn(subject: String, body: MailBody): String? =
        body.text?.let { find(subject, it) } ?: body.html?.let { find(subject, Preview.lines(it)) }

    /**
     * The code of a mail of which only the beginning was read. A long preview is cut off somewhere, perhaps within the code: its
     * end does not count.
     */
    fun findInPreview(subject: String, preview: String): String? = when {
        !worthReading(subject, preview) -> null
        preview.length < 190 -> find(subject, preview)
        else -> find(subject, preview.dropLast(12).substringBeforeLast(' ', ""))
    }

    /** The code, as it is typed in: without the blanks and dashes between digits. */
    fun find(subject: String, text: String): String? {
        val head = clean(subject)
        val all = head + "\n" + clean(text)
        if (meeting.containsMatchIn(all)) return null
        val sureAt = anchors(sure, all)
        // "ZIP code", "error code"
        val weakAt = anchors(weak, all).filterNot { otherCode.containsMatchIn(tail(all, it.second)) }
        val hasContext = context.containsMatchIn(all)
        val isAdvert = advert.containsMatchIn(all)
        val tokens = tokens(all)
        // On a line of its own, behind a colon or "enter", not just anywhere in a sentence.
        fun standsOut(t: Token): Boolean {
            // Google writes "G-583920"; its form has the "G-" printed in front of the field.
            val before = tail(all, t.start).removeSuffix("G-")
            return before.trimEnd(' ').let { it.endsWith(':') || it.endsWith('\n') } || entry.containsMatchIn(before)
        }
        var best: Token? = null
        var bestScore = Int.MIN_VALUE
        for (t in tokens) {
            val six = t.number && t.digits.length == 6
            val year = t.raw.length == 4 && (t.raw.startsWith("19") || t.raw.startsWith("20"))
            val out = standsOut(t)
            for ((list, isSure) in listOf(sureAt to true, weakAt to false)) {
                if (!isSure && isAdvert) continue
                for ((from, to) in list) {
                    if (maxOf(t.start - to, from - t.end) > 4 * FARTHEST) continue
                    val gap: Int
                    val direct: Boolean
                    if (to <= t.start) {
                        gap = t.start - to
                        direct = link.containsMatchIn(all.substring(to, t.start))
                    } else if (from >= t.end) {
                        if (!linkAfter.containsMatchIn(all.substring(t.end, from))) continue
                        gap = from - t.end
                        direct = true
                    } else continue
                    val fits = when {
                        year -> direct
                        isSure && t.number -> direct || (out && gap <= if (six) FARTHEST else 80) || (six && gap <= 30)
                        isSure -> direct || gap <= 80
                        t.number -> (direct && (six || hasContext || gap <= 12)) || (hasContext && out && gap <= if (six) FARTHEST else 60)
                        else -> hasContext && (direct || (out && gap <= 80))
                    }
                    if (!fits) continue
                    val score = (if (isSure) 50 else 30) + (if (direct) 20 else 0) + (if (six) 10 else 0) + (if (t.number) 5 else 0) - gap / 8
                    if (score > bestScore) { bestScore = score; best = t }
                }
            }
        }
        // The subject says it is about a code, and the text holds a single number.
        if (best == null && !isAdvert && (sure.containsMatchIn(head) || (weak.containsMatchIn(head) && hasContext))) {
            best = tokens.filter { it.number && standsOut(it) && !(it.raw.length == 4 && it.raw.startsWith("20")) }.distinctBy { it.raw }.singleOrNull()
        }
        return best?.value
    }

    private fun clean(text: String) = text.take(LONGEST).replace(UNSEEN, "").replace(ADDRESS, " ").replace(BLANK, " ")

    /** The last characters before [end], enough for the patterns that look back. */
    private fun tail(text: String, end: Int) = text.substring(maxOf(0, end - 40), end)

    private fun anchors(re: Regex, text: String): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var at = 0
        // The character behind a word may be the one in front of the next: go on right behind the word.
        while (at <= text.length) {
            val g = re.find(text, at)?.groups?.get(1) ?: break
            out += g.range.first to g.range.last + 1
            at = g.range.last + 1
        }
        return out
    }

    /** What could be a code by its form, without amounts, dates, phone and other numbers. */
    private fun tokens(text: String): List<Token> {
        fun inWord(i: Int) = i in text.indices && (text[i].isLetterOrDigit() || text[i] == '_')
        val out = ArrayList<Token>()
        var at = 0
        while (at < text.length) {
            val m = TOKEN.find(text, at) ?: break
            val start = m.range.first
            val end = m.range.last + 1
            at = end
            if (inWord(start - 1) || inWord(end)) {
                // Part of a longer word or number: on behind it.
                while (inWord(at)) at++
                continue
            }
            val t = Token(start, end, m.value, m.value.none { it in 'A'..'Z' })
            if (t.digits.isEmpty() || (t.number && t.digits.length > 9)) continue
            if (numberBefore.containsMatchIn(tail(text, start)) || numberAfter.containsMatchIn(text.substring(end, minOf(text.length, end + 40)))) continue
            out += t
        }
        return out
    }
}
