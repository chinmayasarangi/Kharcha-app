package com.kharcha.app.security

import org.junit.Assert.*
import org.junit.Test

class BackupCryptoTest {
    private val text = "{\"accounts\":[]} ₹".toByteArray()
    private fun enc(pw: String = "correct horse") = BackupCrypto.encrypt(text, pw.toCharArray(), 1_000)

    @Test fun roundTrip() {
        val f = enc()
        assertTrue(BackupCrypto.isEncrypted(f)); assertFalse(String(f, Charsets.ISO_8859_1).contains("accounts"))
        assertArrayEquals(text, BackupCrypto.decrypt(f, "correct horse".toCharArray()))
    }
    @Test fun everyFileIsDifferent() = assertFalse(enc().contentEquals(enc()))
    @Test fun wrongPasswordIsRefused() { assertThrows(BackupCrypto.WrongPassword::class.java) { BackupCrypto.decrypt(enc(), "correct horsf".toCharArray()) } }
    @Test fun anyChangedByteIsNoticed() {
        val f = enc()
        // Rounds are left out: a changed number there is a different key, or refused below.
        for (i in 12 until f.size) assertThrows(BackupCrypto.WrongPassword::class.java) { BackupCrypto.decrypt(f.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }, "correct horse".toCharArray()) }
    }
    @Test fun absurdRoundsAreRefusedAtOnce() {
        val f = enc().also { it[8] = 0x7f }
        assertThrows(BackupCrypto.WrongPassword::class.java) { BackupCrypto.decrypt(f, "correct horse".toCharArray()) }
    }
    @Test fun shortPasswordsAreRefused() { assertThrows(IllegalArgumentException::class.java) { enc("short") } }
    @Test fun plainBackupsAreRecognised() { assertFalse(BackupCrypto.isEncrypted(text)); assertFalse(BackupCrypto.isEncrypted(ByteArray(0))) }
    @Test fun realStrength() = assertTrue(BackupCrypto.ROUNDS >= 600_000)
}
