package run.bespex.maillet.core

import jakarta.mail.internet.MimeUtility
import java.io.ByteArrayInputStream

/** Makes the short text under a subject out of the first bytes of a mail's text part, which may end anywhere. */
internal object Preview {
    private const val LENGTH = 200

    fun of(bytes: ByteArray, encoding: String?, charset: String?, html: Boolean): String {
        val raw = runCatching { decode(bytes, encoding) }.getOrDefault(bytes)
        val cs = runCatching { charset(MimeUtility.javaCharset(charset ?: "UTF-8")) }.getOrDefault(Charsets.UTF_8)
        // A character cut in half at the end decodes to the replacement sign.
        val text = String(raw, cs).trimEnd('�')
        return tidy(if (html) strip(text) else text)
    }

    private fun decode(bytes: ByteArray, encoding: String?): ByteArray {
        val enc = encoding?.trim()?.lowercase() ?: return bytes
        val whole = if (enc == "base64") {
            // Only whole groups of four can be decoded.
            val clean = bytes.filter { it > ' '.code.toByte() }.toByteArray()
            clean.copyOf(clean.size / 4 * 4)
        } else bytes
        return MimeUtility.decode(ByteArrayInputStream(whole), enc).use { it.readBytes() }
    }

    private val HIDDEN = Regex("(?is)<!--.*?(-->|$)|<(head|style|script|title)\\b.*?(</\\2\\s*>|$)")
    private val TAG = Regex("(?s)<[^>]*(>|$)")
    private val ENTITY = Regex("&(#\\d+|#[xX][0-9a-fA-F]+|[a-zA-Z]+);")
    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "shy" to "", "zwnj" to "", "zwj" to "",
        "auml" to "ä", "ouml" to "ö", "uuml" to "ü", "Auml" to "Ä", "Ouml" to "Ö", "Uuml" to "Ü", "szlig" to "ß", "euro" to "€",
        "ndash" to "–", "mdash" to "—", "hellip" to "…", "bdquo" to "„", "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’",
    )

    private fun strip(html: String): String =
        html.replace(HIDDEN, " ").replace(TAG, " ").replace(ENTITY) { m ->
            val n = m.groupValues[1]
            when {
                n.startsWith("#x", true) -> codePoint(n.drop(2).toIntOrNull(16))
                n.startsWith("#") -> codePoint(n.drop(1).toIntOrNull())
                else -> NAMED[n] ?: " "
            }
        }

    private val BLOCK = Regex("(?i)</?(?:br|p|div|tr|td|th|li|h[1-6]|table|hr|pre|blockquote|section|ul|ol)\\b[^>]*>")

    /** The text of a whole HTML mail, with the line breaks of its blocks. */
    fun lines(html: String): String = strip(html.replace(HIDDEN, " ").replace(Regex("\\s+"), " ").replace(BLOCK, "\n"))

    private fun codePoint(n: Int?) = if (n != null && Character.isValidCodePoint(n)) String(Character.toChars(n)) else " "

    private val LINK = Regex("[<(\\[]?https?://\\S+")
    private val RULE = Regex("[-_=*~#]{3,}")
    private val INVISIBLE = Regex("[\\u00AD\\u034F\\u200B-\\u200F\\u2060\\uFEFF]")
    private val SPACE = Regex("[\\s\\u00A0\\u2007\\u202F]+")

    /** One line without quoted text, links, drawn rules and the invisible filler of newsletters. */
    private fun tidy(text: String): String {
        val own = text.lineSequence().filter { !it.trimStart().startsWith(">") }.joinToString(" ")
        val line = own.replace(LINK, " ").replace(RULE, " ").replace(INVISIBLE, "").replace(SPACE, " ").trim()
        return if (line.length <= LENGTH) line else line.take(LENGTH).trimEnd()
    }
}
