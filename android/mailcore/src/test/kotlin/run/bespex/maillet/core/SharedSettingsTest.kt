package run.bespex.maillet.core

import org.json.JSONObject
import run.bespex.maillet.core.SharedSettings.Entry
import run.bespex.maillet.core.SharedSettings.Scope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedSettingsTest {
    private val cases = JSONObject(javaClass.getResource("/settings-merge-cases.json")!!.readText())

    @Test
    fun canonicalFormMatchesTheSharedCases() {
        val list = cases.getJSONArray("canonical")
        for (i in 0 until list.length()) {
            val c = list.getJSONObject(i)
            assertEquals(c.getString("text"), SharedSettings.canonical(c.opt("value")), "case $i")
        }
    }

    @Test
    fun mergeMatchesTheSharedCasesInBothOrders() {
        val list = cases.getJSONArray("merge")
        for (i in 0 until list.length()) {
            val c = list.getJSONObject(i)
            val a = SharedSettings.entriesFromJson(c.getJSONObject("a"))
            val b = SharedSettings.entriesFromJson(c.getJSONObject("b"))
            val want = SharedSettings.entriesFromJson(c.getJSONObject("merged"))
            val name = c.getString("name")
            assertTrue(SharedSettings.sameEntries(want, SharedSettings.merge(a, b)), name)
            assertTrue(SharedSettings.sameEntries(want, SharedSettings.merge(b, a)), "$name (reversed)")
        }
    }

    @Test
    fun aDocumentSurvivesTheRoundTrip() {
        val e = mapOf("send.wait" to Entry(5, "2026-12-16T08:00:00.000Z"), "x" to Entry(null, "2026-12-16T08:00:00.000Z"))
        val doc = SharedSettings.parse(SharedSettings.toText(Scope.GLOBAL, e))!!
        assertTrue(doc.readable)
        assertEquals("global", doc.scope)
        assertTrue(SharedSettings.sameEntries(e, doc.entries))
        assertFalse(SharedSettings.parse("""{"format":"maillet-settings","version":2,"entries":{}}""")!!.readable)
        assertNull(SharedSettings.parse("""{"format":"other"}"""))
    }

    @Test
    fun aLaterAsideForTheSenderEndsTheFocus() {
        val g = mutableMapOf(SharedSettings.FOCUS to Entry(JSONObject().put("id", "m1@x").put("from", "a@x"), "2026-12-16T08:00:00.000Z"))
        assertEquals("m1@x", SharedSettings.focus(g)!!.getString("id"))
        g["sender/addr:a@x"] = Entry(JSONObject().put("box", "aside"), "2026-12-16T07:00:00.000Z")
        assertTrue(SharedSettings.focus(g) != null, "chosen after the sender went aside")
        g["sender/addr:a@x"] = Entry(JSONObject().put("box", "aside"), "2026-12-16T09:00:00.000Z")
        assertNull(SharedSettings.focus(g))
    }

    @Test
    fun trackingStampsChangesAndDeletions() {
        val now = "2026-12-16T10:00:00.000Z"
        val first = SharedSettings.track(null, mapOf("send.wait" to 5), { true }, now)
        assertEquals(SharedSettings.EPOCH, first["send.wait"]!!.t)
        val same = SharedSettings.track(first, mapOf("send.wait" to 5), { true }, now)
        assertEquals(SharedSettings.EPOCH, same["send.wait"]!!.t)
        val changed = SharedSettings.track(first, mapOf("send.wait" to 20), { true }, now)
        assertEquals(Entry(20, now), changed["send.wait"])
        val known = mapOf("category/a" to Entry(JSONObject().put("name", "A"), "2026-01-01T00:00:00.000Z"), "post.times" to Entry("x", "2026-01-01T00:00:00.000Z"))
        val gone = SharedSettings.track(known, emptyMap(), { it.startsWith("category/") }, now)
        assertEquals(Entry(null, now), gone["category/a"])
        assertEquals("x", gone["post.times"]!!.v, "an unknown key is passed on untouched")
    }

    /** A settings store in memory, as an account of a test server would be; [mailbox] holds what the server holds. */
    private class Mailbox {
        val mails = mutableMapOf<Long, Pair<Scope, Map<String, Entry>>>()
        var next = 1L
        fun count(scope: Scope) = mails.values.count { it.first == scope }
        fun only(scope: Scope) = mails.values.single { it.first == scope }.second
    }

    private class Box(override val local: String, override val label: String, val mailbox: Mailbox = Mailbox()) : SettingsStore {
        override fun read(scope: Scope) = mailbox.mails.filterValues { it.first == scope }.map { (id, m) -> id to SharedSettings.Doc(1, scope.id, m.second) }
        override fun write(scope: Scope, entries: Map<String, Entry>) { mailbox.mails[mailbox.next++] = scope to entries }
        override fun delete(scope: Scope, ids: List<Long>) { ids.forEach { mailbox.mails.remove(it) } }
        override fun mark() = "${mailbox.next}:${mailbox.mails.size}"
    }

    private val global = { k: String -> k == "send.wait" || k.startsWith("sender/addr:") }
    private val perAccount = { k: String -> k == "archive.folder" }
    private var made = 0

    private fun sync(known: SettingsSync.Known, current: SettingsSync.Current, stores: List<Box>, now: String) =
        SettingsSync.run(known, current, stores, global, perAccount, now) { "id-${++made}" }

    private fun SettingsSync.Result.known() = known(SettingsSync.Known())
    private fun cur(wait: Int, home: String? = null, accounts: Map<String, Map<String, Any?>> = emptyMap()) =
        SettingsSync.Current(buildMap { put("send.wait", wait); home?.let { put(SharedSettings.HOME, it) } }, accounts)

    @Test
    fun twoDevicesShareTheirChangesAndKnowAMailboxByItsId() {
        val work = Mailbox(); val private = Mailbox()
        // The desktop is the first: every mailbox gets an id, the first account becomes the settings account.
        val desk = listOf(Box("d1", "work@example.org", work), Box("d2", "me@example.org", private))
        val a = sync(SettingsSync.Known(), cur(20, accounts = mapOf("d1" to mapOf("archive.folder" to "Done"))), desk, "2026-12-16T08:00:00.000Z")
        val workId = a.ids["d1"]!!
        assertEquals(workId, a.home)
        assertEquals("d1", a.homeAccount)
        assertEquals("work@example.org", a.homeLabel)
        assertEquals(1, work.count(Scope.GLOBAL))
        assertEquals(workId, work.only(Scope.ACCOUNT)[SharedSettings.ID]!!.v)
        // The phone has its own ids for the accounts and another address for the work mailbox: it finds it all the same.
        val phone = listOf(Box("p1", "me@example.org", private), Box("p2", "w@alias.example", work))
        val b = sync(SettingsSync.Known(), cur(30), phone, "2026-12-16T08:05:00.000Z")
        assertEquals(workId, b.ids["p2"])
        assertEquals("p2", b.homeAccount)
        assertEquals(20, b.global["send.wait"]!!.v)
        assertEquals(1, work.count(Scope.GLOBAL))
        // It changes the wait; the desktop takes it over.
        val c = sync(b.known(), cur(0, b.home), phone, "2026-12-16T09:00:00.000Z")
        val d = sync(a.known(), cur(20, a.home, mapOf("d1" to mapOf("archive.folder" to "Done"))), desk, "2026-12-16T09:30:00.000Z")
        assertEquals(0, d.global["send.wait"]!!.v)
        // The phone moves the settings to the private mailbox; the desktop follows.
        val e = sync(c.known(), cur(0, c.ids["p1"]), phone, "2026-12-16T10:00:00.000Z")
        assertEquals("p1", e.homeAccount)
        assertEquals("me@example.org", e.homeLabel)
        assertEquals(0, work.count(Scope.GLOBAL))
        assertEquals(1, private.count(Scope.GLOBAL))
        val f = sync(d.known(), cur(0, d.home), desk, "2026-12-16T10:30:00.000Z")
        assertEquals("d2", f.homeAccount)
        // Nothing changed: nothing is written.
        val before = private.next
        sync(f.known(), cur(0, f.home), desk, "2026-12-16T10:31:00.000Z")
        assertEquals(before, private.next)
    }

    @Test
    fun twoAccountsWithOneAddressAreTwoMailboxes() {
        // An old account with the same address, still set up, comes first.
        val old = Mailbox(); val now = Mailbox()
        val stores = listOf(Box("a", "me@example.org", old), Box("b", "me@example.org", now))
        val r = sync(SettingsSync.Known(), cur(20), stores, "2026-12-16T08:00:00.000Z")
        assertEquals("a", r.homeAccount)
        val moved = sync(r.known(), cur(20, r.ids["b"]), stores, "2026-12-16T08:10:00.000Z")
        assertEquals("b", moved.homeAccount)
        assertEquals(0, old.count(Scope.GLOBAL))
        assertEquals(1, now.count(Scope.GLOBAL))
    }

    @Test
    fun aHomeByAddressFromBeforeMailboxIdsIsTakenOver() {
        val box = Mailbox()
        box.mails[box.next++] = Scope.GLOBAL to mapOf(SharedSettings.HOME to Entry("me@example.org", "2026-12-16T07:00:00.000Z"), "send.wait" to Entry(5, "2026-12-16T07:00:00.000Z"))
        val stores = listOf(Box("x", "other@example.org"), Box("y", "Me@Example.org", box))
        val r = sync(SettingsSync.Known(), cur(10, "me@example.org"), stores, "2026-12-16T08:00:00.000Z")
        assertEquals("y", r.homeAccount)
        assertEquals(r.ids["y"], r.global[SharedSettings.HOME]!!.v)
        assertEquals(5, r.global["send.wait"]!!.v)
        assertEquals(1, box.count(Scope.GLOBAL))
    }

    @Test
    fun aHomeByAnAddressSetUpOtherwiseIsTheAccountWhereTheMailLies() {
        val box = Mailbox()
        box.mails[box.next++] = Scope.GLOBAL to mapOf(SharedSettings.HOME to Entry("me@own.example", "2026-12-16T07:00:00.000Z"))
        val r = sync(SettingsSync.Known(), cur(10), listOf(Box("x", "other@example.org"), Box("y", "me@provider.example", box)), "2026-12-16T08:00:00.000Z")
        assertEquals("y", r.homeAccount)
        assertEquals(r.ids["y"], r.global[SharedSettings.HOME]!!.v)
    }

    @Test
    fun aDeviceWithoutTheSettingsAccountWritesNothingShared() {
        val work = Mailbox(); val private = Mailbox()
        val a = sync(SettingsSync.Known(), cur(20), listOf(Box("d1", "work@example.org", work), Box("d2", "me@example.org", private)), "2026-12-16T08:00:00.000Z")
        // A device that knows the settings account, but where it is not set up (any more).
        val phone = sync(SettingsSync.Known(a.global), cur(5, a.home), listOf(Box("p1", "me@example.org", private)), "2026-12-16T08:30:00.000Z")
        assertTrue(phone.homeMissing)
        assertEquals("work@example.org", phone.homeLabel)
        assertEquals(a.home, phone.home)
        assertEquals(0, private.count(Scope.GLOBAL))
    }

    @Test
    fun leftoversOfTwoWritersAreMergedIntoOne() {
        val box = Mailbox()
        val stores = listOf(Box("w", "work@example.org", box))
        val a = sync(SettingsSync.Known(), cur(20), stores, "2026-12-16T08:00:00.000Z")
        // A second device wrote at the same moment and did not see this one.
        box.mails[box.next++] = Scope.GLOBAL to mapOf("sender/addr:x@y.example" to Entry(JSONObject().put("box", "aside"), "2026-12-16T08:00:01.000Z"))
        val b = sync(a.known(), cur(20, a.home), stores, "2026-12-16T08:01:00.000Z")
        assertEquals(1, box.count(Scope.GLOBAL))
        assertEquals("aside", (b.global["sender/addr:x@y.example"]!!.v as JSONObject).getString("box"))
        // The device has applied what it read, so its settings now hold the sender too: no new mail.
        val before = box.next
        val applied = SettingsSync.Current(mapOf("send.wait" to 20, SharedSettings.HOME to b.home, "sender/addr:x@y.example" to JSONObject().put("box", "aside")), emptyMap())
        sync(b.known(), applied, stores, "2026-12-16T08:02:00.000Z")
        assertEquals(before, box.next)
    }

    @Test
    fun aDeviceThatLostTheSharedMailToAnotherAccountDoesNotMakeItAgain() {
        val work = Mailbox(); val private = Mailbox()
        // A new phone with only the private mailbox makes the settings its own ...
        val phone = listOf(Box("p1", "me@example.org", private))
        val p = sync(SettingsSync.Known(), cur(5), phone, "2026-12-16T08:00:00.000Z")
        assertEquals(1, private.count(Scope.GLOBAL))
        // ... the desktop, which has both and chose work by hand before, keeps work and takes the mail away.
        val desk = listOf(Box("d1", "work@example.org", work), Box("d2", "me@example.org", private))
        val first = sync(SettingsSync.Known(), cur(20), desk, "2026-12-16T07:00:00.000Z")
        val chose = sync(first.known(), cur(20, first.ids["d1"]), desk, "2026-12-16T07:30:00.000Z")
        val d = sync(chose.known(), cur(20, chose.home), desk, "2026-12-16T08:10:00.000Z")
        assertEquals("d1", d.homeAccount)
        assertEquals(0, private.count(Scope.GLOBAL))
        // The phone does not make it again: it says the settings are elsewhere.
        val p2 = sync(p.known(), cur(5, p.home), phone, "2026-12-16T08:20:00.000Z")
        assertTrue(p2.homeMissing)
        assertEquals(0, private.count(Scope.GLOBAL))
        // Chosen here by hand, they move to the private mailbox, and the desktop follows.
        val p3 = sync(p2.known(p.known()), cur(5, p.ids["p1"]).copy(chosen = true), phone, "2026-12-16T08:30:00.000Z")
        assertEquals("p1", p3.homeAccount)
        assertEquals(1, private.count(Scope.GLOBAL))
        val d2 = sync(d.known(), cur(20, d.home), desk, "2026-12-16T08:40:00.000Z")
        assertEquals("d2", d2.homeAccount)
        assertEquals(0, work.count(Scope.GLOBAL))
    }

    @Test
    fun onlyOwnChangesArePending() {
        val box = Mailbox()
        val stores = listOf(Box("w", "work@example.org", box))
        assertTrue(SettingsSync.pending(SettingsSync.Known(), cur(20), global, perAccount))
        val r = sync(SettingsSync.Known(), cur(20, accounts = mapOf("w" to mapOf("archive.folder" to "Done"))), stores, "2026-12-16T08:00:00.000Z")
        val k = r.known()
        assertFalse(SettingsSync.pending(k, cur(20, r.home, mapOf("w" to mapOf("archive.folder" to "Done"))), global, perAccount))
        assertTrue(SettingsSync.pending(k, cur(25, r.home, mapOf("w" to mapOf("archive.folder" to "Done"))), global, perAccount))
        assertTrue(SettingsSync.pending(k, cur(20, r.home, mapOf("w" to mapOf("archive.folder" to "Old"))), global, perAccount))
        assertTrue(SettingsSync.pending(k, cur(20, r.home).copy(chosen = true), global, perAccount))
    }
}
