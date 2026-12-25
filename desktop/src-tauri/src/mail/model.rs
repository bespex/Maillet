//! Data model of the mail core: what Maillet knows about a mail.

use serde::Serialize;

/// Decoded mail text, as far as features and the reader need it.
/// `html` still contains the `href` targets (needed for link detection).
/// A folder at a glance: how full it is and what came last.
#[derive(Debug, Clone, Default, serde::Serialize)]
pub struct Glance {
    pub count: u32,
    pub unread: u32,
    /// Mails of the last days; `None` where the service does not tell cheaply (Graph).
    pub recent: Option<u32>,
    /// The newest mails, newest first.
    pub latest: Vec<MailSummary>,
}

#[derive(Debug, Default, Clone)]
pub struct MailBody {
    pub text: String,
    pub html: String,
}

/// Result of a feature looking at a mail, e.g. a one-time code.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Finding {
    /// Feature id, e.g. `otp`.
    pub feature: String,
    /// What was found, e.g. `code` or `link`.
    pub kind: String,
    pub value: String,
    /// Human-readable source, e.g. the rule name.
    pub label: String,
}

/// A mail of the watched mailbox by its number, with the numbering (UIDVALIDITY) the number belongs
/// to: after the server renumbered the mailbox, the same number is another mail.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MailAt {
    pub uid: u32,
    /// 0: unknown (Microsoft Graph, servers that tell none); then it is not checked.
    pub validity: u32,
}

impl MailAt {
    /// Account and place out of a mail id (`account:uidvalidity:uid`).
    pub fn of_id(id: &str) -> Option<(&str, Self)> {
        let mut parts = id.rsplitn(3, ':');
        let uid = parts.next()?.parse().ok()?;
        let validity = parts.next()?.parse().ok()?;
        Some((parts.next()?, Self { uid, validity }))
    }
}

/// Everything the mail list needs, without the full text.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct MailSummary {
    /// Stable within a mailbox generation: `account:uidvalidity:uid`.
    pub id: String,
    pub account_id: String,
    pub account: String,
    pub uid: u32,
    pub from_name: Option<String>,
    pub from_addr: Option<String>,
    pub subject: String,
    /// Unix timestamp (seconds) from the `Date` header, if parseable.
    pub date: Option<i64>,
    pub preview: String,
    pub has_attachments: bool,
    /// Read (`\Seen`) on the server.
    pub seen: bool,
    /// Kept (`\Flagged`) on the server.
    pub flagged: bool,
    /// `Message-ID` header, used to find the mail again after moving it.
    pub message_id: Option<String>,
    /// Message-ID of the mail this one answers.
    pub in_reply_to: Option<String>,
    /// Message-IDs of the conversation so far, oldest first.
    pub references: Vec<String>,
    /// Addresses in `To`, for mails of one's own.
    pub to: Vec<String>,
    /// Newsletter or other bulk mail (`List-Unsubscribe`, `Precedence: bulk`, …).
    pub bulk: bool,
    /// What in its headers makes it bulk: `newsletter`, `list`, `bulk`, `auto` or `noreply`.
    pub why: Option<&'static str>,
    /// The ways out of the newsletter it offers.
    pub unsubscribe: Option<super::unsubscribe::Offer>,
    /// An appointment comes along: `request`, `publish` or `cancel`, see [`super::invite`].
    pub invite: Option<&'static str>,
    pub findings: Vec<Finding>,
}

/// An attachment as the reader lists it; `index` addresses it for opening and saving.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Attachment {
    pub index: usize,
    pub name: String,
    /// MIME type, e.g. `application/pdf`.
    pub mime: String,
    /// Decoded size in bytes.
    pub size: usize,
    /// Small enough to be viewed from a temporary copy; larger ones can only be saved.
    pub viewable: bool,
}

/// Full content for the reader.
#[derive(Clone, Serialize)]
pub struct MailContent {
    pub text: String,
    /// Sanitized HTML, if the mail has an HTML part.
    pub html: Option<String>,
    /// Remote images in `html`, blocked until loaded on request.
    pub remote_images: usize,
    pub attachments: Vec<Attachment>,
    /// Where answers should go (`Reply-To`), if the sender asks for another address.
    pub reply_to: Vec<String>,
    /// Who the mail went to (`To`), each as `Name <address>` or the bare address.
    pub to: Vec<String>,
    /// Who got a copy (`Cc`), in the same form.
    pub cc: Vec<String>,
    /// The appointment that comes with the mail.
    pub invite: Option<super::invite::Invite>,
    /// A one-time code in the text (set by the app layer).
    pub code: Option<String>,
    /// Key of the raw mail in the app's attachment cache (set by the app layer).
    pub key: String,
    /// The raw mail, kept so attachments can be opened without fetching it again.
    #[serde(skip)]
    pub raw: Vec<u8>,
}

impl std::fmt::Debug for MailContent {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("MailContent").field("text", &self.text).field("attachments", &self.attachments).field("raw_len", &self.raw.len()).finish_non_exhaustive()
    }
}
