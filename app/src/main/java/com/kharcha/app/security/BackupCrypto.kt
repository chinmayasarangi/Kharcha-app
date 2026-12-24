package com.kharcha.app.security

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * A backup file only its password opens: AES-256-GCM, with the key made from the password by PBKDF2 (HMAC-SHA256).
 * Layout: "KHARCHA1", rounds (4 bytes), salt (16), iv (12), encrypted data. The part before the data is authenticated too.
 */
object BackupCrypto {
    private val MAGIC = "KHARCHA1".toByteArray()
    private const val SALT = 16
    private const val HEAD = 8 + 4 + SALT + Vault.IV
    const val ROUNDS = 600_000
    const val MIN_PASSWORD = 8

    class WrongPassword : Exception("Wrong password, or the file is damaged")

    fun isEncrypted(data: ByteArray) = data.size > HEAD && data.copyOf(MAGIC.size).contentEquals(MAGIC)

    private fun key(password: CharArray, salt: ByteArray, rounds: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, rounds, 256)
        try { return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES") } finally { spec.clearPassword() }
    }

    fun encrypt(plain: ByteArray, password: CharArray, rounds: Int = ROUNDS): ByteArray {
        require(password.size >= MIN_PASSWORD) { "The password needs at least $MIN_PASSWORD characters" }
        val rnd = SecureRandom()
        val salt = ByteArray(SALT).also(rnd::nextBytes); val iv = ByteArray(Vault.IV).also(rnd::nextBytes)
        val head = ByteBuffer.allocate(HEAD).put(MAGIC).putInt(rounds).put(salt).put(iv).array()
        val c = Cipher.getInstance(Vault.GCM).apply { init(Cipher.ENCRYPT_MODE, key(password, salt, rounds), GCMParameterSpec(128, iv)); updateAAD(head) }
        return head + c.doFinal(plain)
    }

    fun decrypt(data: ByteArray, password: CharArray): ByteArray {
        require(isEncrypted(data)) { "Not an encrypted Kharcha backup" }
        val b = ByteBuffer.wrap(data, MAGIC.size, HEAD - MAGIC.size)
        val rounds = b.int
        // The file says how many rounds; a made-up number must not hang the phone.
        if (rounds !in 1..5_000_000) throw WrongPassword()
        val salt = ByteArray(SALT).also { b.get(it) }; val iv = ByteArray(Vault.IV).also { b.get(it) }
        val c = Cipher.getInstance(Vault.GCM).apply { init(Cipher.DECRYPT_MODE, key(password, salt, rounds), GCMParameterSpec(128, iv)); updateAAD(data, 0, HEAD) }
        return try { c.doFinal(data, HEAD, data.size - HEAD) } catch (e: AEADBadTagException) { throw WrongPassword() }
    }
}
