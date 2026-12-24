package com.kharcha.app.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The key everything on the phone is encrypted with. It is random, made on this phone, and stored only wrapped by a key inside Android's
 * Keystore, which can't be copied off the phone. So a copy of the app's files is useless anywhere else.
 */
class Vault(private val file: File, private val alias: String = "kharcha.master") {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "vault.key"))

    /** The Keystore no longer has (or accepts) the key this phone's data was encrypted with. It can't be recovered. */
    class KeyLost(cause: Throwable? = null) : Exception("Encryption key lost", cause)

    val exists: Boolean get() = file.exists()

    /** The data key, made on first use. A passing Keystore fault is retried and then thrown: it must never look like a lost key. */
    fun open(): ByteArray {
        if (!exists) create()
        var last: Exception? = null
        repeat(4) {
            try {
                return unwrap()
            } catch (e: KeyLost) { throw e
            } catch (e: Exception) { last = e; Thread.sleep(150) }
        }
        throw last!!
    }

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun unwrap(): ByteArray {
        val raw = file.readBytes()
        if (raw.size <= IV) throw KeyLost()
        try {
            val master = store().getKey(alias, null) as? SecretKey ?: throw KeyLost()
            return cipher(Cipher.DECRYPT_MODE, master, raw.copyOf(IV)).doFinal(raw, IV, raw.size - IV)
        } catch (e: AEADBadTagException) { throw KeyLost(e)
        } catch (e: KeyPermanentlyInvalidatedException) { throw KeyLost(e)
        } catch (e: UnrecoverableKeyException) { throw KeyLost(e) }
    }

    private fun create() {
        val master = store().getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()
            )
        }.generateKey()
        val c = Cipher.getInstance(GCM).apply { init(Cipher.ENCRYPT_MODE, master) }
        val key = ByteArray(32).also(SecureRandom()::nextBytes)
        // On disk for certain before anything is encrypted with it.
        val tmp = File(file.path + ".tmp")
        FileOutputStream(tmp).use { it.write(c.iv + c.doFinal(key)); it.fd.sync() }
        check(tmp.renameTo(file)) { "Cannot store the key" }
        check(unwrap().contentEquals(key)) { "The stored key does not match" }
    }

    /** Puts a dead key aside so a new one can be made. */
    fun setAside(stamp: Long) { file.renameTo(File("${file.path}.lost-$stamp")) }

    companion object {
        const val IV = 12
        const val GCM = "AES/GCM/NoPadding"
        fun cipher(mode: Int, key: SecretKey, iv: ByteArray): Cipher = Cipher.getInstance(GCM).apply { init(mode, key, GCMParameterSpec(128, iv)) }
    }
}

/** Encrypts short texts kept outside the database (settings that hold amounts). Without a [dataKey] they are stored as they are. */
class Sealer(dataKey: ByteArray?) {
    private val key: SecretKey? = dataKey?.let {
        // Its own key, derived from the data key, so the two uses never mix.
        SecretKeySpec(Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(it, "HmacSHA256")) }.doFinal("kharcha settings v1".toByteArray()), "AES")
    }

    fun seal(text: String): String {
        val k = key ?: return text
        val c = Cipher.getInstance(Vault.GCM).apply { init(Cipher.ENCRYPT_MODE, k) }
        return PREFIX + Base64.encodeToString(c.iv + c.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    /** Null when it was sealed with a key that is gone. Text from before encryption is returned as it is. */
    fun open(stored: String): String? {
        if (!stored.startsWith(PREFIX)) return stored
        val k = key ?: return null
        return runCatching {
            val raw = Base64.decode(stored.drop(PREFIX.length), Base64.NO_WRAP)
            Vault.cipher(Cipher.DECRYPT_MODE, k, raw.copyOf(Vault.IV)).doFinal(raw, Vault.IV, raw.size - Vault.IV).decodeToString()
        }.getOrNull()
    }

    private companion object { const val PREFIX = "s1:" }
}
