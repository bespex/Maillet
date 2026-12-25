package run.bespex.maillet

import android.content.Context
import jakarta.mail.AuthenticationFailedException
import jakarta.mail.FolderNotFoundException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** The server has no trash folder, so there is nowhere to move a deleted mail. */
class NoTrashFolder : Exception("No trash folder on the server")

/**
 * What went wrong, in words the person can act on. The mail library reports a refused connection, a wrong password and a
 * missing folder all as a [jakarta.mail.MessagingException] with an English text; the cause says which it was. Anything not
 * recognised keeps the library's own text, so nothing is hidden.
 */
object Errors {
    /** Gmail, also with an address of one's own (Google Workspace). */
    fun isGoogle(host: String?): Boolean = host != null && Regex("(^|\\.)(gmail|googlemail)\\.com$", RegexOption.IGNORE_CASE).containsMatchIn(host.trim())

    /** [host]: the mail server of the account, if known. Google refuses for reasons of its own, which are named then. */
    fun text(c: Context, e: Throwable, host: String? = null): String {
        var t: Throwable? = e
        var depth = 0
        while (t != null && depth++ < 8) {
            when (t) {
                is AuthenticationFailedException -> return c.getString(if (isGoogle(host) && aboutPassword(t)) R.string.err_auth_google else R.string.err_auth)
                is NoTrashFolder -> return c.getString(R.string.err_no_trash)
                is run.bespex.maillet.core.MailClient.MailGone -> return c.getString(R.string.mail_gone)
                is run.bespex.maillet.core.MailClient.Renumbered -> return c.getString(R.string.err_renumbered)
                is FolderNotFoundException -> return c.getString(R.string.err_no_folder)
                is UnknownHostException, is ConnectException, is NoRouteToHostException -> return c.getString(R.string.err_no_network)
                is SocketTimeoutException -> return c.getString(R.string.err_timeout)
                is SSLException -> return c.getString(R.string.err_tls)
                is SocketException -> return c.getString(R.string.err_no_network)
            }
            t = t.cause?.takeIf { it !== t }
        }
        return e.message?.trim()?.ifEmpty { null } ?: e.javaClass.simpleName
    }

    /** Google also refuses for other reasons, like too many connections at once. */
    private fun aboutPassword(e: Throwable) = listOf("credentials", "password", "AUTHENTICATIONFAILED").any { e.message?.contains(it, ignoreCase = true) == true }
}
