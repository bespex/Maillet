package run.bespex.maillet

import android.content.Intent
import android.provider.CalendarContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import run.bespex.maillet.core.Invite
import java.time.LocalDate
import java.time.LocalDateTime

/** What the calendar app gets of an appointment. */
@RunWith(AndroidJUnit4::class)
class AppointmentsTest {
    private fun invite(start: Invite.Moment, end: Invite.Moment?, title: String = "Elternabend") = Invite("request", title, "Aula", null, start, end, "FREQ=WEEKLY", 0)
    private fun Intent.begin() = getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, -1)
    private fun Intent.end() = getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, -1)

    @Test
    fun aFixedTime() {
        val i = Appointments.intent(invite(Invite.Moment.At(1_799_775_000), Invite.Moment.At(1_799_780_400), title = ""), "Betreff")
        assertEquals(Intent.ACTION_INSERT, i.action)
        assertEquals(1_799_775_000_000, i.begin())
        assertEquals(1_799_780_400_000, i.end())
        assertEquals("Betreff", i.getStringExtra(CalendarContract.Events.TITLE))
        assertEquals("Aula", i.getStringExtra(CalendarContract.Events.EVENT_LOCATION))
        assertEquals("FREQ=WEEKLY", i.getStringExtra(CalendarContract.Events.RRULE))
    }

    @Test
    fun wholeDaysEndAtTheMidnightAfterTheLast() {
        val i = Appointments.intent(invite(Invite.Moment.Day(LocalDate.of(2027, 5, 1)), Invite.Moment.Day(LocalDate.of(2027, 5, 3))), "")
        assertEquals(true, i.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false))
        assertEquals(LocalDate.of(2027, 5, 1).toEpochDay() * 86_400_000, i.begin())
        assertEquals(LocalDate.of(2027, 5, 4).toEpochDay() * 86_400_000, i.end())
    }

    @Test
    fun aZoneOnlyThePhoneKnows() {
        val i = Appointments.intent(invite(Invite.Moment.Local(LocalDateTime.of(2027, 1, 12, 18, 30), "Europe/London"), null), "")
        assertEquals(LocalDateTime.of(2027, 1, 12, 18, 30).toEpochSecond(java.time.ZoneOffset.UTC) * 1000, i.begin())
        assertEquals(-1, i.end())
    }
}
