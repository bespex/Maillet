package run.bespex.maillet

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import run.bespex.maillet.core.AccountSettings
import run.bespex.maillet.core.Security
import run.bespex.maillet.core.ServerSettings
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One set-up mail account of the phone. */
data class Account(
    val id: String,
    val label: String,
    val settings: AccountSettings,
    /** Target of "done"; empty = the folder the server marks as archive. */
    val archiveFolder: String = "",
    val disabled: Boolean = false,
)

/**
 * The accounts in `accounts.json` in the app's private folder. The passwords are in it too, but encrypted with a key in the
 * Android Keystore that cannot leave the device (A4 of the concept: nothing secret in plain files, logs or the repository).
 */
class AccountStore(context: Context) {
    private val file = File(context.filesDir, "accounts.json")

    @Synchronized
    fun load(): List<Account> {
        if (!file.exists()) return emptyList()
        val arr = JSONArray(file.readText())
        return (0 until arr.length()).map { i -> arr.getJSONObject(i).toAccount() }
    }

    @Synchronized
    fun save(accounts: List<Account>) {
        val arr = JSONArray()
        accounts.forEach { arr.put(it.toJson()) }
        val tmp = File(file.parentFile, "accounts.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }

    fun upsert(a: Account) = save(load().filter { it.id != a.id } + a)
    fun remove(id: String) = save(load().filter { it.id != id })

    private fun Account.toJson() = JSONObject().apply {
        put("id", id); put("label", label)
        put("imapHost", settings.imap.host); put("imapPort", settings.imap.port); put("imapSecurity", settings.imap.security.name)
        put("smtpHost", settings.smtp.host); put("smtpPort", settings.smtp.port); put("smtpSecurity", settings.smtp.security.name)
        put("user", settings.user); put("address", settings.address); put("displayName", settings.displayName)
        put("allowInvalidCerts", settings.allowInvalidCerts)
        put("archiveFolder", archiveFolder); put("disabled", disabled)
        put("secret", Vault.encrypt(settings.password))
    }

    private fun JSONObject.toAccount() = Account(
        id = getString("id"), label = getString("label"),
        settings = AccountSettings(
            imap = ServerSettings(getString("imapHost"), getInt("imapPort"), Security.valueOf(getString("imapSecurity"))),
            smtp = ServerSettings(getString("smtpHost"), getInt("smtpPort"), Security.valueOf(getString("smtpSecurity"))),
            user = getString("user"), password = runCatching { Vault.decrypt(getString("secret")) }.getOrDefault(""),
            address = getString("address"), displayName = optString("displayName"), allowInvalidCerts = optBoolean("allowInvalidCerts"),
        ),
        archiveFolder = optString("archiveFolder"), disabled = optBoolean("disabled"),
    )
}

/** AES-GCM with a key that lives in the Android Keystore. */
object Vault {
    private const val ALIAS = "maillet-accounts"
    private const val PROVIDER = "AndroidKeyStore"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun decrypt(blob: String): String {
        val b = Base64.decode(blob, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b.copyOfRange(0, 12))) }
        return String(c.doFinal(b, 12, b.size - 12))
    }
}
