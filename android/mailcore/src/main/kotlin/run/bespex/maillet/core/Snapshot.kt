package run.bespex.maillet.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * What the last reading of one account found, kept so that the next start has something to show before the server answers, or
 * without a connection. Only the heads of the mails, never their text. A cache: it can go at any time.
 */
data class Snapshot(val read: Instant, val hidden: Int, val unloaded: Int, val entries: List<Entry>) {
    /** A mail with the [kind] of list it stood in, the waiting mail it answers, and whether it is itself a nudge. */
    data class Entry(val mail: MailSummary, val kind: String, val answerTo: MailSummary? = null, val followed: Boolean = false)

    fun toJson(): String = JSONObject().apply {
        put("version", VERSION); put("read", read.toEpochMilli()); put("hidden", hidden); put("unloaded", unloaded)
        put("entries", JSONArray().also { a ->
            entries.forEach { e -> a.put(JSONObject().apply { put("mail", mail(e.mail)); put("kind", e.kind); e.answerTo?.let { put("answerTo", mail(it)) }; if (e.followed) put("followed", true) }) }
        })
    }.toString()

    companion object {
        /** Goes up when the format changes: an older snapshot is dropped, the next reading makes a new one. */
        private const val VERSION = 1

        /** Null for anything that cannot be read as a snapshot of this version. */
        fun fromJson(text: String): Snapshot? = runCatching {
            val o = JSONObject(text)
            if (o.getInt("version") != VERSION) return null
            Snapshot(
                Instant.ofEpochMilli(o.getLong("read")), o.getInt("hidden"), o.getInt("unloaded"),
                objects(o.getJSONArray("entries")).map { e -> Entry(mail(e.getJSONObject("mail")), e.getString("kind"), e.optJSONObject("answerTo")?.let(::mail), e.optBoolean("followed")) },
            )
        }.getOrNull()

        private fun objects(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
        private fun JSONObject.text(k: String) = if (isNull(k)) null else getString(k)

        private fun person(p: Person) = JSONObject().apply { p.name?.let { put("name", it) }; put("address", p.address) }
        private fun person(o: JSONObject) = Person(o.text("name"), o.getString("address"))
        private fun people(l: List<Person>) = JSONArray().also { a -> l.forEach { a.put(person(it)) } }

        private fun mail(m: MailSummary) = JSONObject().apply {
            put("folder", m.folder); put("uid", m.uid); m.messageId?.let { put("messageId", it) }; m.inReplyTo?.let { put("inReplyTo", it) }
            put("references", JSONArray(m.references)); m.from?.let { put("from", person(it)) }; put("to", people(m.to)); put("subject", m.subject)
            m.date?.let { put("date", it.toEpochMilli()) }; put("seen", m.seen); put("flagged", m.flagged); put("bulk", m.bulk)
            put("hasAttachments", m.hasAttachments); put("cc", people(m.cc)); put("replyTo", people(m.replyTo)); m.validity?.let { put("validity", it) }
            m.why?.let { put("why", it) }; m.unsubscribe?.let { put("unsubscribe", offer(it)) }; m.invite?.let { put("invite", it) }
        }

        private fun mail(o: JSONObject): MailSummary {
            fun people(k: String) = objects(o.getJSONArray(k)).map(::person)
            return MailSummary(
                folder = o.getString("folder"), uid = o.getLong("uid"), messageId = o.text("messageId"), inReplyTo = o.text("inReplyTo"),
                references = o.getJSONArray("references").let { a -> (0 until a.length()).map(a::getString) },
                from = o.optJSONObject("from")?.let(::person), to = people("to"), subject = o.getString("subject"),
                date = if (o.isNull("date")) null else Instant.ofEpochMilli(o.getLong("date")), seen = o.getBoolean("seen"), flagged = o.getBoolean("flagged"),
                bulk = o.getBoolean("bulk"), hasAttachments = o.getBoolean("hasAttachments"), cc = people("cc"), replyTo = people("replyTo"),
                validity = if (o.isNull("validity")) null else o.getLong("validity"),
                why = o.text("why"), unsubscribe = o.optJSONObject("unsubscribe")?.let(::offer), invite = o.text("invite"),
            )
        }

        private fun offer(u: Unsubscribe.Offer) = JSONObject().apply {
            u.oneClick?.let { put("oneClick", it) }; u.web?.let { put("web", it) }
            u.mail?.let { put("mail", JSONObject().put("to", it.to).put("subject", it.subject).put("body", it.body)) }
        }
        private fun offer(o: JSONObject) = Unsubscribe.Offer(o.text("oneClick"), o.optJSONObject("mail")?.let { Unsubscribe.LeaveMail(it.getString("to"), it.getString("subject"), it.getString("body")) }, o.text("web"))
    }
}
