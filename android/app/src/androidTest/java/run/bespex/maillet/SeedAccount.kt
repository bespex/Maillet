package run.bespex.maillet

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import run.bespex.maillet.core.AccountSettings
import run.bespex.maillet.core.Security
import run.bespex.maillet.core.ServerSettings

/** Puts the GreenMail account of the host into the app (for looking at the app in the emulator); runs only on request. */
@RunWith(AndroidJUnit4::class)
class SeedAccount {
    @Test
    fun seed() {
        val args = InstrumentationRegistry.getArguments()
        Assume.assumeTrue("seed=true not given", args.getString("seed") == "true")
        val store = AccountStore(InstrumentationRegistry.getInstrumentation().targetContext)
        // "-e accounts me,work" for several accounts; the user name on the server is the account's name.
        store.save((args.getString("accounts") ?: "me").split(',').map { user ->
            Account(if (user == "me") "test" else user, if (user == "me") "Test" else user.replaceFirstChar { it.uppercase() }, AccountSettings(
                ServerSettings("10.0.2.2", 3993, Security.SSL), ServerSettings("10.0.2.2", 3465, Security.SSL),
                user, "pw", "$user@test.example", allowInvalidCerts = true))
        })
    }
}
