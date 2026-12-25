// Generated from be spex kit, android/src/SecretStore.kt (kit android 0.2.0). Do not edit: change it in the kit and run android/sync.sh.
package run.bespex.maillet.kit

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Secrets sealed with AES-GCM under a key in the Android Keystore (StrongBox where available).
 * The key never leaves the Keystore; on disk lies only the ciphertext bound to the secret's name,
 * inside the app's no-backup folder.
 */
class KeystoreSecretStore(context: Context, private val alias: String) {
    private val dir = File(context.noBackupFilesDir, "secrets")

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        fun make(strongBox: Boolean): SecretKey {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            gen.init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setIsStrongBoxBacked(strongBox)
                    .build(),
            )
            return gen.generateKey()
        }
        return try {
            make(strongBox = true)
        } catch (_: StrongBoxUnavailableException) {
            make(strongBox = false)
        }
    }

    private fun file(name: String) = File(dir, name.replace(Regex("[^A-Za-z0-9._-]"), "_"))

    /** Keep [value] under [name], replacing what was there. */
    fun put(name: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(name.toByteArray())
        val sealed = cipher.doFinal(value.toByteArray())
        val iv = cipher.iv
        dir.mkdirs()
        val target = file(name)
        val temp = File(dir, ".${target.name}.tmp")
        temp.writeBytes(byteArrayOf(iv.size.toByte()) + iv + sealed)
        if (!temp.renameTo(target)) {
            temp.delete()
            error("secret not stored")
        }
    }

    /** The value under [name], or null if there is none. */
    fun get(name: String): String? {
        val bytes = file(name).takeIf { it.exists() }?.readBytes() ?: return null
        val n = bytes[0].toInt()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 1, n))
        cipher.updateAAD(name.toByteArray())
        return String(cipher.doFinal(bytes, 1 + n, bytes.size - 1 - n))
    }

    fun remove(name: String) {
        file(name).delete()
    }

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
