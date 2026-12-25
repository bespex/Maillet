package run.bespex.maillet.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.format.DateTimeFormatter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InviteTest {
    private fun moment(m: Invite.Moment?): Any = when (m) {
        null -> JSONObject.NULL
        is Invite.Moment.Day -> JSONObject().put("day", m.day.toString())
        is Invite.Moment.At -> JSONObject().put("at", m.at)
        is Invite.Moment.Local -> JSONObject().put("local", m.local.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)).put("zone", m.zone ?: JSONObject.NULL)
    }

    /** The same files as in `invite.rs`: both apps have to read them alike. */
    @Test
    fun theCasesSharedWithTheDesktop() {
        val cases = JSONArray(javaClass.getResource("/invite-cases.json")!!.readText())
        for (c in (0 until cases.length()).map(cases::getJSONObject)) {
            val file = c.getJSONArray("file").let { a -> (0 until a.length()).joinToString("\r\n") { a.getString(it) } }
            val v = Invite.parse(file.toByteArray())
            val found: Any = if (v == null) JSONObject.NULL else JSONObject().put("method", v.method).put("title", v.title).put("place", v.place ?: JSONObject.NULL)
                .put("organizer", v.organizer ?: JSONObject.NULL).put("start", moment(v.start)).put("end", moment(v.end)).put("repeats", v.repeats ?: JSONObject.NULL).put("more", v.more)
            val expected = c.get("found")
            if (expected is JSONObject && found is JSONObject) assertEquals(true, expected.similar(found), "${c.getString("name")}: $found instead of $expected")
            else assertEquals(expected, found, c.getString("name"))
        }
    }

    @Test
    fun garbageIsNoAppointment() {
        for (raw in listOf("", ":", "BEGIN:VEVENT", "BEGIN:VEVENT\nDTSTART:2027", "BEGIN:VCALENDAR\nBEGIN:VEVENT\nDTSTART:20270112T1830ÄÖ\nDTEND:x", "END:VEVENT\nEND:X", "BEGIN:STANDARD\nRRULE:BYDAY=Ü"))
            assertNull(Invite.parse(raw.toByteArray()), raw)
    }
}
