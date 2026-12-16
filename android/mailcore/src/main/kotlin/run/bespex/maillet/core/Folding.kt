package run.bespex.maillet.core

/**
 * The parts of a mail that are rarely read, so the reader can fold them away (A58): the signature, the earlier mails quoted
 * below an answer, and the foot of a newsletter. Nothing is removed; a part that cannot be told apart safely stays in the text.
 */
object Folding {

    /** A plain text split into what is read and what is folded; [signature] and [quote] are null when there is none. */
    data class Text(val main: String, val signature: String?, val quote: String?)

    /** Where a folded part of an HTML mail begins. */
    enum class Part { SIGNATURE, QUOTE, FOOTER }

    private val wrote = Regex("""^\s*(Am|On|Le|El|Il|Op) .{4,240}(schrieb|wrote|a écrit|escribió|ha scritto|schreef)[^:]{0,80}:\s*$""", RegexOption.IGNORE_CASE)
    private val original = Regex("""^\s*-{2,}\s*(Original Message|Ursprüngliche Nachricht|Originalnachricht|Message d'origine)\s*-*\s*$""", RegexOption.IGNORE_CASE)
    private val fromLine = Regex("""^\s*\*?(Von|From|De)\s*:\*?\s+\S""", RegexOption.IGNORE_CASE)
    private val sentLine = Regex("""^\s*\*?(Gesendet|Sent|Datum|Date|Envoyé)\s*:\*?\s+\S""", RegexOption.IGNORE_CASE)

    fun text(text: String): Text {
        val lines = text.lines()
        val sig = lines.indexOfFirst { it.trimEnd() == "--" }.takeIf { it >= 0 }
        val quote = quoteStart(lines)
        val cut = listOfNotNull(sig, quote).minOrNull() ?: return Text(text, null, null)
        val main = lines.take(cut).joinToString("\n").trimEnd()
        // Nothing to read above the fold: then nothing is folded.
        if (main.isBlank()) return Text(text, null, null)
        fun part(from: Int, to: Int) = lines.subList(from, to).joinToString("\n").trim().takeIf { it.isNotEmpty() }
        return if (sig != null && (quote == null || sig < quote)) Text(main, part(sig + 1, quote ?: lines.size), quote?.let { part(it, lines.size) })
        else Text(main, null, part(quote!!, lines.size))
    }

    /** The first line of the earlier mails: a "… wrote:" line, an Outlook head, or the start of the "> " lines that end the text. */
    private fun quoteStart(lines: List<String>): Int? {
        for (i in lines.indices) {
            val l = lines[i]
            if (wrote.matches(l)) return i
            if (i + 1 < lines.size && !l.isBlank() && wrote.matches("$l ${lines[i + 1]}")) return i
            if (original.matches(l)) return i
            if (fromLine.containsMatchIn(l) && lines.drop(i + 1).take(4).any { sentLine.containsMatchIn(it) }) return i
        }
        // Lines with ">" up to the end (blank lines aside): the quoted mail below; answers between quotes stay as they are.
        val last = lines.indexOfLast { it.isNotBlank() }
        if (last < 0 || !lines[last].trimStart().startsWith(">")) return null
        var i = last
        while (i > 0 && (lines[i - 1].isBlank() || lines[i - 1].trimStart().startsWith(">"))) i--
        while (i < last && lines[i].isBlank()) i++
        return i
    }

    private val htmlMarks = listOf(
        Part.QUOTE to Regex("""<div[^>]*class\s*=\s*["']?[^"'>]*\bgmail_quote""", RegexOption.IGNORE_CASE),
        Part.QUOTE to Regex("""<div[^>]*class\s*=\s*["']?[^"'>]*\bmoz-cite-prefix""", RegexOption.IGNORE_CASE),
        Part.QUOTE to Regex("""<blockquote[^>]*type\s*=\s*["']?cite""", RegexOption.IGNORE_CASE),
        Part.QUOTE to Regex("""<div[^>]*id\s*=\s*["']?(divRplyFwdMsg|appendonsend)""", RegexOption.IGNORE_CASE),
        Part.QUOTE to Regex("""<hr[^>]*id\s*=\s*["']?stopSpelling""", RegexOption.IGNORE_CASE),
        Part.SIGNATURE to Regex("""<div[^>]*class\s*=\s*["']?[^"'>]*\b(gmail_signature|moz-signature)""", RegexOption.IGNORE_CASE),
        Part.SIGNATURE to Regex("""(?<=>|^)--\s?<br""", RegexOption.IGNORE_CASE),
    )
    private val footerWords = Regex("""abmelden|abbestellen|unsubscribe|newsletter abbestellen|impressum|désinscri|darse de baja""", RegexOption.IGNORE_CASE)
    private val block = Regex("""<(div|p|table)\b""", RegexOption.IGNORE_CASE)

    /**
     * Folds an HTML mail with `<details>`, which works without script: from the first mark of a signature or quote on, and
     * otherwise from the block that holds a newsletter's way to unsubscribe in its last third. The fold closes where the element
     * around the mark closes, so it takes the mark and what follows it there. [label] names a part for its summary line.
     */
    fun html(html: String, label: (Part) -> String): String {
        val hit = htmlMarks.mapNotNull { (part, re) -> re.find(html)?.let { part to it.range.first } }.minByOrNull { it.second }
            ?: footer(html)?.let { Part.FOOTER to it }
            ?: return html
        val (part, at) = hit
        // Nothing worth reading above the fold: leave it.
        if (visibleText(html.substring(0, at)).length < 2) return html
        return html.substring(0, at) + "<details class=\"maillet-fold\"><summary>" + escape(label(part)) + "</summary>" + html.substring(at)
    }

    private fun footer(html: String): Int? {
        val word = footerWords.findAll(html).map { it.range.first }.firstOrNull { it > html.length * 2 / 3 } ?: return null
        val start = block.findAll(html.substring(0, word)).lastOrNull()?.range?.first ?: return null
        // Only a short foot: what is folded must not be the mail itself.
        return start.takeIf { visibleText(html.substring(start)).length < 1200 && visibleText(html.substring(0, start)).length > 200 }
    }

    private fun visibleText(html: String) = html.replace(Regex("(?is)<(style|script)[^>]*>.*?</\\1>"), " ").replace(Regex("<[^>]*>"), " ")
        .replace(Regex("&nbsp;|&#160;"), " ").replace(Regex("\\s+"), " ").trim()

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
