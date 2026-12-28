/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.guard

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A letter that is sent through an open group and that only the one with the private key can read. The text is locked with a
 * key made for this letter alone, and that key is locked for each reader (P-256 and AES-256-GCM). The number of the sender
 * takes part in it: a letter that somebody else copies and sends again does not open.
 */
internal object Envelope {
    private const val VERSION = 1
    private const val IV = 12
    private const val MOST_READERS = 4
    private const val FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    private val random = SecureRandom()

    fun pair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    fun write(key: PublicKey): String = Base64.encodeToString(key.encoded, FLAGS)

    fun write(key: PrivateKey): String = Base64.encodeToString(key.encoded, FLAGS)

    /** Null for whatever is not a key of this kind. */
    fun reader(text: String): PublicKey? = try {
        open(Base64.decode(text, FLAGS))
    } catch (_: Exception) {
        null
    }

    private fun open(bytes: ByteArray): PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes)).also {
        require((it as ECPublicKey).params.curve.field.fieldSize == 256)
    }

    fun secret(text: String): PrivateKey = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(Base64.decode(text, FLAGS)))

    private fun key(own: PrivateKey, other: PublicKey, letter: ByteArray, reader: ByteArray): SecretKeySpec {
        val shared = KeyAgreement.getInstance("ECDH").apply { init(own); doPhase(other, true) }.generateSecret()
        val sum = MessageDigest.getInstance("SHA-256")
        for (part in listOf("ngram letter 1".toByteArray(), shared, letter, reader)) sum.update(part)
        return SecretKeySpec(sum.digest(), "AES")
    }

    private fun lock(key: SecretKeySpec, bytes: ByteArray, about: ByteArray): ByteArray {
        val iv = ByteArray(IV).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)); updateAAD(about) }
        return iv + cipher.doFinal(bytes)
    }

    private fun unlock(key: SecretKeySpec, bytes: ByteArray, about: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, IV)); updateAAD(about) }
        return cipher.doFinal(bytes, IV, bytes.size - IV)
    }

    fun seal(text: String, readers: List<PublicKey>, sender: Long): String {
        require(readers.isNotEmpty())
        val about = "ngram $VERSION $sender".toByteArray()
        val once = pair()
        val letter = once.public.encoded
        val main = ByteArray(32).also(random::nextBytes)
        val out = ByteArrayOutputStream()
        DataOutputStream(out).run {
            writeByte(VERSION)
            writeShort(letter.size)
            write(letter)
            val some = readers.take(MOST_READERS)
            writeByte(some.size)
            for (reader in some) write(lock(key(once.private, reader, letter, reader.encoded), main, about))
            write(lock(SecretKeySpec(main, "AES"), text.toByteArray(), about))
        }
        return Base64.encodeToString(out.toByteArray(), FLAGS)
    }

    /** Null when it is not for this key, was changed on the way, or was sent by somebody else than its writer. */
    fun open(sealed: String, own: PrivateKey, reader: PublicKey, sender: Long): String? = try {
        val about = "ngram $VERSION $sender".toByteArray()
        val input = DataInputStream(Base64.decode(sealed.trim(), FLAGS).inputStream())
        require(input.readUnsignedByte() == VERSION)
        val letter = ByteArray(input.readUnsignedShort().also { require(it in 1..200) }).also(input::readFully)
        val once = open(letter)
        val locks = List(input.readUnsignedByte().also { require(it in 1..MOST_READERS) }) { ByteArray(IV + 32 + 16).also(input::readFully) }
        val rest = input.readBytes()
        val mine = key(own, once, letter, reader.encoded)
        locks.firstNotNullOfOrNull { lock ->
            try {
                unlock(mine, lock, about)
            } catch (_: Exception) {
                null
            }
        }?.let { String(unlock(SecretKeySpec(it, "AES"), rest, about)) }
    } catch (_: Exception) {
        null
    }
}
