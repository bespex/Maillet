package run.bespex.maillet.core

/**
 * The same mail can be in several folders: Gmail lists it in "All Mail" and under every label. A search shows it once, from the
 * folder that says most about it: the inbox (it can be decided there), drafts and sent mail (they open as such), the archive,
 * then the rest.
 */
object Copies {
    /** The folders of an account in the order in which their copy counts. */
    fun ranked(folders: List<FolderInfo>): List<FolderInfo> = folders.sortedBy {
        when (it.role) {
            FolderRole.INBOX -> 0
            FolderRole.DRAFTS -> 1
            FolderRole.SENT -> 2
            FolderRole.ARCHIVE -> 3
            else -> 4
        }
    }

    /** [hits] of one account without the later copies of a mail (same `Message-ID`); a mail without one always stays. */
    fun <T> once(hits: List<T>, messageId: (T) -> String?): List<T> {
        val seen = HashSet<String>()
        return hits.filter { h -> messageId(h)?.trim()?.trim('<', '>')?.ifEmpty { null }?.let(seen::add) ?: true }
    }
}
