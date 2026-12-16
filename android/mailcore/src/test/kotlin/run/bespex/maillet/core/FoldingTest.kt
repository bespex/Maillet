package run.bespex.maillet.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FoldingTest {

    @Test
    fun signatureThenQuote() {
        val t = Folding.text("Hallo,\nja, passt.\n\n-- \nAnna Muster\nTel. 123\n\nAm 3. Dez. 2026 um 10:00 schrieb Ben <ben@example.org>:\n> Passt Dienstag?\n")
        assertEquals("Hallo,\nja, passt.", t.main)
        assertEquals("Anna Muster\nTel. 123", t.signature)
        assertTrue(t.quote!!.startsWith("Am 3. Dez."))
    }

    @Test
    fun wroteLineBrokenInTwo() {
        val t = Folding.text("Gern.\n\nOn Tue, Dec 3, 2026 at 10:00 AM Ben Example\n<ben@example.org> wrote:\n> Lunch?")
        assertEquals("Gern.", t.main)
        assertNull(t.signature)
        assertTrue(t.quote!!.startsWith("On Tue"))
    }

    @Test
    fun outlookHead() {
        val t = Folding.text("Erledigt.\n\nVon: Ben <ben@example.org>\nGesendet: Dienstag, 3. Dezember 2026 10:00\nAn: Anna\nBetreff: Frage\n\nText")
        assertEquals("Erledigt.", t.main)
        assertTrue(t.quote!!.startsWith("Von: Ben"))
    }

    @Test
    fun trailingQuoteLinesButNotInterleavedAnswers() {
        assertEquals("Ok.", Folding.text("Ok.\n\n> a\n>\n> b\n").main)
        val inter = "> Frage 1\nAntwort 1\n> Frage 2\nAntwort 2"
        assertEquals(inter, Folding.text(inter).main)
    }

    @Test
    fun nothingAboveTheFoldKeepsAll() {
        val s = "-- \nnur Signatur"
        assertEquals(s, Folding.text(s).main)
    }

    @Test
    fun htmlQuoteFolds() {
        val h = "<div>Ja, gern.</div><div class=\"gmail_quote\"><div>On … wrote:</div><blockquote>alt</blockquote></div>"
        val out = Folding.html(h) { it.name }
        assertTrue(out.startsWith("<div>Ja, gern.</div><details class=\"maillet-fold\"><summary>QUOTE</summary><div class=\"gmail_quote\">"))
    }

    @Test
    fun newsletterFooterFolds() {
        val body = "<p>" + "Neuigkeiten aus dem Verein. ".repeat(20) + "</p>"
        val h = "<div>$body</div><div><p>Sie erhalten diese Mail, weil … <a href=\"x\">Abmelden</a> · Impressum</p></div>"
        val out = Folding.html(h) { it.name }
        assertTrue(out.contains("<summary>FOOTER</summary><p>Sie erhalten"), out)
    }

    @Test
    fun plainHtmlStays() {
        val h = "<p>Hallo</p><p>Bis bald</p>"
        assertEquals(h, Folding.html(h) { it.name })
    }
}
