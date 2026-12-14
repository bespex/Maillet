package run.bespex.maillet

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** The sayings of the empty inbox: the shipped file is valid, the date decides, broken files are rejected. */
@RunWith(AndroidJUnit4::class)
class EmptyMomentsTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val json = ctx.assets.open("empty-moments.json").use { it.readBytes().decodeToString() }
    private val list = EmptyMoments.parse(json)!!
    private fun ids(day: String) = list.on(LocalDate.parse(day)).map { it.id }

    @Test
    fun festivalsShowOnlyTheirOwn() {
        for ((day, prefix) in mapOf("2026-12-24" to "xm-", "2026-12-31" to "ny-", "2027-01-01" to "ny-", "2027-02-06" to "ln-", "2027-03-28" to "ea-", "2027-03-29" to "ea-")) {
            assertTrue(day, ids(day).any { it.startsWith(prefix) })
            assertFalse(day, "quiet" in ids(day))
        }
        assertFalse(ids("2027-03-30").any { it.startsWith("ea-") })
        assertEquals(LocalDate.of(2028, 4, 16), EmptyMoments.easter(2028))
    }

    @Test
    fun seasonsMixAndOtherDaysAreGeneral() {
        assertTrue(ids("2027-01-20").any { it.startsWith("jan-") } && "quiet" in ids("2027-01-20"))
        assertTrue(ids("2027-07-20").any { it.startsWith("jul-") } && "quiet" in ids("2027-07-20"))
        assertEquals(list.always.size, ids("2026-12-14").size)
    }

    @Test
    fun textsFollowTheLanguage() {
        val m = list.on(LocalDate.of(2026, 12, 25)).first { it.id == "xm-sydney" }
        assertEquals("Sydney, 25. Dezember", m.place("de"))
        assertEquals("Sydney, 25 December", m.place("en"))
        assertNotNull(m.fact("de"))
    }

    @Test
    fun brokenFilesAreRejected() {
        assertNull(EmptyMoments.parse(json.replace("\"schema\": 1", "\"schema\": 2")))
        assertNull(EmptyMoments.parse(json.replace("\"icon\": \"palmtree\"", "\"icon\": \"nothing\"")))
        assertNull(EmptyMoments.parse(json.replaceFirst("[\"M", "[\"<M")))
        assertNull(EmptyMoments.parse("{"))
    }

    @Test
    fun aBrokenDownloadFallsBackToTheShippedFile() {
        assertEquals(list.updated, EmptyMoments.newest(json, "<html>404</html>")!!.updated)
        assertEquals(list.updated, EmptyMoments.newest(json, null)!!.updated)
        assertEquals("2099-01-01", EmptyMoments.newest(json, json.replace("\"updated\": \"${list.updated}\"", "\"updated\": \"2099-01-01\""))!!.updated)
        assertNull(EmptyMoments.newest(null, "{"))
    }
}
