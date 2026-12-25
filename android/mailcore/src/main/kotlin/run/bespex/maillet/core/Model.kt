package run.bespex.maillet.core

import java.time.Instant

enum class Security { SSL, STARTTLS, NONE }

data class ServerSettings(val host: String, val port: Int, val security: Security = Security.SSL)

/** Everything needed to talk to one mail service: IMAP for reading, SMTP for sending. */
data class AccountSettings(
    val imap: ServerSettings,
    val smtp: ServerSettings,
    val user: String,
    val password: String,
    /** The sender address; often the same as [user]. */
    val address: String = user,
    val displayName: String = "",
    /** Accept self-signed certificates (a local bridge, a test server). */
    val allowInvalidCerts: Boolean = false,
)

/** What a folder is for, from the server's special-use flags or, failing that, its name. */
enum class FolderRole { INBOX, SENT, DRAFTS, ARCHIVE, TRASH, JUNK }

data class FolderInfo(
    val name: String,
    val role: FolderRole?,
    val selectable: Boolean = true,
    /** What separates the parts of [name]. */
    val separator: Char = '/',
)

/** How many mails a folder holds and how many of them are unread. */
data class FolderCount(val total: Int, val unread: Int)

data class Person(val name: String?, val address: String) {
    val display: String get() = name?.takeIf { it.isNotBlank() } ?: address
}

data class MailSummary(
    val folder: String,
    val uid: Long,
    val messageId: String?,
    val inReplyTo: String?,
    val references: List<String>,
    val from: Person?,
    val to: List<Person>,
    val subject: String,
    val date: Instant?,
    val seen: Boolean,
    /** Starred (`\\Flagged`): "Gemerkt", also on a sent mail that waits for an answer. */
    val flagged: Boolean,
    /** Looks like bulk or automatic mail ("noise") judging by its headers. */
    val bulk: Boolean,
    val hasAttachments: Boolean,
    /** Copy recipients, for answering all. */
    val cc: List<Person> = emptyList(),
    /** Where answers should go when the sender asks for another address (`Reply-To`). */
    val replyTo: List<Person> = emptyList(),
    /** The UIDVALIDITY of the folder [uid] belongs to: under another one the number means another mail. */
    val validity: Long? = null,
    /** What in its headers makes it bulk: `newsletter`, `list`, `bulk`, `auto` or `noreply`. */
    val why: String? = null,
    /** The ways out of the newsletter it offers. */
    val unsubscribe: Unsubscribe.Offer? = null,
    /** An appointment comes along: `request`, `publish` or `cancel`, see [Invite]. */
    val invite: String? = null,
)

data class Attachment(val fileName: String, val contentType: String, val size: Int, val partIndex: Int)

data class MailBody(val text: String?, val html: String?, val attachments: List<Attachment>, val invite: Invite? = null)

data class Outgoing(
    val to: List<String>,
    val cc: List<String> = emptyList(),
    val subject: String,
    val text: String,
    /** `Message-ID` of the mail this one answers. */
    val inReplyTo: String? = null,
    val references: List<String> = emptyList(),
    /** Files sent along, in the order they were added. */
    val attachments: List<Enclosure> = emptyList(),
    /** Blind copies: they get the mail, the other recipients do not see them; kept in one's own copy and in drafts. */
    val bcc: List<String> = emptyList(),
)

/** A file sent along with a mail: its name, its MIME type and its content. */
class Enclosure(val name: String, val type: String, val data: ByteArray) {
    val size: Int get() = data.size
}
