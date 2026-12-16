package run.bespex.maillet.core

/** One role of `folder-roles/v1/roles.json` in the repository `Data`: the flags and names that find it, the names it shows. */
data class RoleRule(val role: FolderRole, val flags: List<String>, val names: Set<String>, val displayDe: String, val displayEn: String)

/** All rules: the roles, and the virtual folders that are not listed as folders (Gmail's starred and important views). */
data class FolderRules(val roles: List<RoleRule>, val hiddenFlags: Set<String>, val hiddenPaths: Set<String>)

/**
 * What a folder is for and what it is called on screen. The rules come from the shared data (`Data/folder-roles`); the app
 * installs them at start. Until then, and if the data cannot be read, [BUILT_IN] applies, the same rules in code.
 * Role: the server's special-use flags (RFC 6154) first, then the last part of the path against the common names;
 * `INBOX` is always the inbox.
 */
object FolderRoles {
    val BUILT_IN = FolderRules(
        roles = listOf(
            RoleRule(FolderRole.INBOX, emptyList(), setOf("inbox"), "Eingang", "Inbox"),
            RoleRule(
                FolderRole.SENT, listOf("\\Sent"),
                setOf("sent", "sent items", "sent mail", "sent messages", "gesendet", "gesendete objekte", "gesendete elemente", "gesendete nachrichten"),
                "Gesendet", "Sent",
            ),
            RoleRule(FolderRole.DRAFTS, listOf("\\Drafts"), setOf("drafts", "draft", "entwürfe", "entwurf"), "Entwürfe", "Drafts"),
            RoleRule(
                FolderRole.ARCHIVE, listOf("\\Archive", "\\All"),
                setOf("archive", "archives", "archiv", "all mail", "alle nachrichten", "all messages"), "Archiv", "Archive",
            ),
            RoleRule(
                FolderRole.JUNK, listOf("\\Junk"),
                setOf("junk", "junk email", "junk e-mail", "junk-e-mail", "spam", "bulk mail"), "Spam", "Spam",
            ),
            RoleRule(
                FolderRole.TRASH, listOf("\\Trash"),
                setOf("trash", "deleted", "deleted items", "deleted messages", "papierkorb", "gelöschte objekte", "gelöschte elemente", "gelöschte nachrichten"),
                "Papierkorb", "Trash",
            ),
        ),
        hiddenFlags = setOf("\\Flagged", "\\Important"),
        hiddenPaths = setOf(
            "[gmail]/starred", "[gmail]/important", "[gmail]/markiert", "[gmail]/wichtig",
            "[google mail]/starred", "[google mail]/important", "[google mail]/markiert", "[google mail]/wichtig",
        ),
    )

    @Volatile
    var rules: FolderRules = BUILT_IN

    fun roleOf(fullName: String, attributes: List<String>): FolderRole? {
        if (fullName.equals("INBOX", ignoreCase = true)) return FolderRole.INBOX
        val a = attributes.map { it.lowercase() }
        rules.roles.firstOrNull { r -> r.flags.any { it.lowercase() in a } }?.let { return it.role }
        val leaf = fullName.substringAfterLast('/').substringAfterLast('.').lowercase()
        return rules.roles.firstOrNull { leaf in it.names }?.role?.takeIf { it != FolderRole.INBOX }
    }

    /** True for a virtual folder the app does not list (the star is the app's own "Gemerkt"). */
    fun hidden(fullName: String, attributes: List<String>): Boolean {
        val a = attributes.map { it.lowercase() }
        // The folder of the shared settings (A61) is Maillet's own, not one to show or to file into.
        if (fullName.substringAfterLast('/').substringAfterLast('.').equals(SharedSettings.FOLDER, ignoreCase = true)) return true
        return rules.hiddenFlags.any { it.lowercase() in a } || fullName.lowercase() in rules.hiddenPaths
    }

    /** The name shown for a role in [language] ("de", else English). */
    fun display(role: FolderRole, language: String): String {
        val r = rules.roles.firstOrNull { it.role == role } ?: BUILT_IN.roles.first { it.role == role }
        return if (language == "de") r.displayDe else r.displayEn
    }
}
