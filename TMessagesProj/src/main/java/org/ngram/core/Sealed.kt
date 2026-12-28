/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.core

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.telegram.messenger.FileLog
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Text that only this phone can read: the key of the cipher stays in the Android Keystore. */
object Sealed {
    private const val NAME = "ngram_settings"
    private const val MARK = "sealed1:"
    private const val IV = 12

    fun isSealed(text: String) = text.startsWith(MARK)

    /** The text as it is when the Keystore of the phone does not work: losing the settings would be worse. */
    @Synchronized
    fun seal(text: String): String = try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        MARK + Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    } catch (e: Exception) {
        FileLog.e(e)
        text
    }

    /** For a key to somebody's account: it is not kept at all rather than kept open. */
    fun lock(text: String): String = seal(text).also { if (!isSealed(it)) throw java.io.IOException("no keystore") }

    /** Null when it was sealed on another phone. */
    @Synchronized
    fun open(text: String): String? = if (!isSealed(text)) text else try {
        val bytes = Base64.decode(text.substring(MARK.length), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV))
        String(cipher.doFinal(bytes, IV, bytes.size - IV))
    } catch (e: Exception) {
        FileLog.e(e)
        null
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(NAME, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}
