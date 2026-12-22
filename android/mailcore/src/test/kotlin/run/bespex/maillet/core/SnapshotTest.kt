package run.bespex.maillet.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SnapshotTest {
    private val full = MailSummary(
        "INBOX", 7, "<a@x>", "<b@x>", listOf("<b@x>", "<c@x>"), Person("Ann \"Ä\"", "ann@example.com"), listOf(Person(null, "me@test.example")), "Grüße\n\u2028😀",
        Instant.ofEpochMilli(1_700_000_000_123), seen = true, flagged = false, bulk = true, hasAttachments = true, cc = listOf(Person("Bob", "bob@example.com")), replyTo = listOf(Person(null, "r@example.com")), validity = 1_797_964_469,
    )
    private val bare = MailSummary("Sent", 1, null, null, emptyList(), null, emptyList(), "", null, seen = false, flagged = true, bulk = false, hasAttachments = false)

    @Test
    fun comesBackAsItWas() {
        val s = Snapshot(Instant.ofEpochMilli(5), 3, 4, listOf(Snapshot.Entry(full, "NEW", bare), Snapshot.Entry(bare, "WAIT", followed = true)))
        assertEquals(s, Snapshot.fromJson(s.toJson()))
        assertEquals(Snapshot(Instant.EPOCH, 0, 0, emptyList()), Snapshot.fromJson(Snapshot(Instant.EPOCH, 0, 0, emptyList()).toJson()))
    }

    @Test
    fun anythingElseIsDropped() {
        val good = Snapshot(Instant.EPOCH, 0, 0, listOf(Snapshot.Entry(full, "NEW"))).toJson()
        listOf("", "{}", "[]", good.dropLast(20), good.replace("\"version\":1", "\"version\":0")).forEach { assertNull(Snapshot.fromJson(it), it) }
    }
}
