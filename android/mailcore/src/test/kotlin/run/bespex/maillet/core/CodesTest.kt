package run.bespex.maillet.core

import org.json.JSONArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodesTest {
    /** The same mails as in `detect.rs`: both apps have to judge them alike. */
    @Test
    fun theCasesSharedWithTheDesktop() {
        val cases = JSONArray(javaClass.getResource("/code-cases.json")!!.readText())
        val wrong = (0 until cases.length()).map(cases::getJSONObject).mapNotNull { c ->
            val expected = c.optString("code").takeIf { !c.isNull("code") }
            if (expected != null) assertTrue(Codes.worthReading(c.getString("subject"), c.getString("text").take(200)), "${c.getString("name")} would not be read")
            val found = Codes.find(c.getString("subject"), c.getString("text"))
            if (found == expected) null else "${c.getString("name")}: $found instead of $expected"
        }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun aCodeThatStandsOnlyInTheHtml() {
        val html = "<html><head><style>.a{width:482000px}</style></head><body><p>Hallo,</p><table><tr><td>Ihr Anmeldecode</td></tr><tr><td><b>771&nbsp;204</b></td></tr></table></body></html>"
        assertEquals("771204", Codes.findIn("Anmeldung", MailBody(null, html, emptyList())))
        assertEquals("771204", Codes.findIn("Anmeldung", MailBody("Bitte HTML anzeigen.", html, emptyList())))
        assertNull(Codes.findIn("Rechnung", MailBody(null, "<p>Rechnung 482913</p>", emptyList())))
    }

    @Test
    fun aPreviewCutWithinTheCode() {
        assertEquals("482913", Codes.findInPreview("Dein Anmeldecode", "Dein Code lautet: 482913 Er gilt 10 Minuten."))
        val filler = "Hallo, ".repeat(24)
        assertNull(Codes.findInPreview("Anmeldung", filler + "Dein Code lautet: 4829"), "the rest of the number is missing")
        assertEquals("482913", Codes.findInPreview("Anmeldung", "Dein Code lautet: 482913. $filler"))
        assertNull(Codes.findInPreview("Rechnung 482913", "Danke für deinen Einkauf."))
    }

    @Test
    fun aLargeMailStaysFast() {
        val begun = System.nanoTime()
        Codes.find("Ihr Code", "Ihr Code 4821 und 583920 Bestellung ".repeat(5000))
        assertTrue(System.nanoTime() - begun < 5_000_000_000)
    }
}
