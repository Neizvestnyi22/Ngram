/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.sync

import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * What is laid on GitHub: a compressed text under AES-256-GCM. The key is made of the sync password, which never leaves
 * the phone, so whoever gets the file, GitHub included, sees only its size.
 */
internal object Envelope {

    private const val ROUNDS = 310_000
    private const val LIMIT = 8 shl 20
    private val AAD = "ngram-sync-1".toByteArray()

    class Key(val salt: ByteArray, val bytes: ByteArray, val rounds: Int)

    fun newKey(password: String): Key {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return key(password, salt, ROUNDS)
    }

    /** Slow on purpose: not on the main thread. */
    fun key(password: String, salt: ByteArray, rounds: Int): Key {
        val spec = PBEKeySpec(password.toCharArray(), salt, rounds, 256)
        try {
            return Key(salt, SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, rounds)
        } finally {
            spec.clearPassword()
        }
    }

    fun close(text: String, key: Key): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.bytes, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(AAD)
        return JSONObject().put("v", 1).put("salt", encode(key.salt)).put("rounds", key.rounds).put("iv", encode(iv)).put("data", encode(cipher.doFinal(packed))).toString()
    }

    /** The salt and the rounds that the file was closed with; null when it is not ours. */
    fun head(file: String): Pair<ByteArray, Int>? = try {
        val json = JSONObject(file)
        val rounds = json.getInt("rounds")
        // a changed file must not make the key weak, nor the phone busy for minutes
        if (json.getInt("v") != 1 || rounds !in 100_000..2_000_000) null else decode(json.getString("salt")) to rounds
    } catch (e: Exception) {
        null
    }

    /** Null when the password is another one or the file has been changed by somebody. */
    fun open(file: String, key: Key): String? = try {
        val json = JSONObject(file)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.bytes, "AES"), GCMParameterSpec(128, decode(json.getString("iv"))))
        cipher.updateAAD(AAD)
        val out = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(cipher.doFinal(decode(json.getString("data"))))).use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > LIMIT) return null
            }
        }
        out.toString("UTF-8")
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: Exception) {
        null
    }

    fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    fun decode(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)
}
