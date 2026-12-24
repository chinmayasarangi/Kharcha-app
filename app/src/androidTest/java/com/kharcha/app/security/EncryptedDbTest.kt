package com.kharcha.app.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.room.Room
import com.kharcha.app.KharchaApp
import com.kharcha.app.backup.BackupManager
import com.kharcha.app.data.Account
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.money.MoneyPrefs
import com.kharcha.app.money.MoneyState
import com.kharcha.app.money.RegularChoice
import com.kharcha.app.money.RegularNote
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The database is encrypted without losing anything, and nothing is deleted when it can't be opened. */
@RunWith(AndroidJUnit4::class)
class EncryptedDbTest {
    private val context = ApplicationProvider.getApplicationContext<KharchaApp>() as Context
    private val name = "enc-test.db"
    private val file get() = context.getDatabasePath(name)
    private val keyFile = File(context.noBackupFilesDir, "enc-test.key")
    private val vault = Vault(keyFile, "kharcha.test")

    private fun clean() {
        file.parentFile?.listFiles { f -> f.name.startsWith("enc-test") }?.forEach { it.deleteRecursively() }
        context.noBackupFilesDir.listFiles { f -> f.name.startsWith("enc-test") }?.forEach { it.delete() }
    }
    @Before fun before() = clean()
    @After fun after() = clean()

    private fun room(e: EncryptedDb?) = Room.databaseBuilder(context, AppDatabase::class.java, name).apply { e?.factory?.let(::openHelperFactory) }.build()
    private fun prepare(v: Vault = vault) = EncryptedDb.prepare(context, name, v)
    private suspend fun fill(db: AppDatabase, n: Int) {
        val a = db.accounts().insert(Account(name = "Findable Bank"))
        repeat(n) { db.txns().insert(Txn(type = TxnType.EXPENSE, amount = it + 0.5, accountId = a, timestamp = it.toLong(), merchant = "Shop ₹ $it")) }
    }
    private fun readable(f: File) = String(f.readBytes(), Charsets.ISO_8859_1).contains("Findable Bank")

    @Test fun convertsAnOldDatabaseWithEverythingInIt() = runBlocking {
        // Not closed, so the latest rows are still in the side file, as after the app was killed.
        val old = room(null); fill(old, 500)
        assertTrue(EncryptedDb.isPlain(file))
        old.close()
        val e = prepare()
        assertTrue(e.encrypted); assertFalse(e.lost); assertTrue(EncryptedDb.isLocked(file)); assertFalse(readable(file))
        val db = room(e)
        val t = db.txns().all()
        assertEquals(500, t.size); assertEquals(500 * 499 / 2 + 250.0, t.sumOf { it.amount }, 0.001); assertTrue(t.any { it.merchant == "Shop ₹ 499" })
        db.close()
        // Next start: nothing to convert, same data.
        val again = room(prepare()); assertEquals(500, again.txns().all().size); again.close()
        assertFalse(File(file.path + ".new").exists())
    }

    @Test fun convertsRowsStillInTheSideFile() = runBlocking {
        val old = room(null); fill(old, 20)
        // Copy the files while open: this is what is left when the app is killed.
        val side = File(file.path + "-wal"); assertTrue(side.length() > 0)
        val copies = listOf(file, side).map { it.name to it.readBytes() }
        old.close(); clean()
        copies.forEach { (n, b) -> File(file.parentFile, n).writeBytes(b) }
        val e = prepare(); assertTrue(e.encrypted); assertTrue(EncryptedDb.isLocked(file))
        val db = room(e); assertEquals(20, db.txns().all().size); db.close()
    }

    @Test fun aFailedConversionKeepsTheOldDatabaseInUse() = runBlocking {
        val old = room(null); fill(old, 4); old.close()
        // Something in the way of the new file makes the conversion fail.
        val block = File(file.path + ".new"); File(block, "x").mkdirs()
        val e = prepare()
        assertFalse(e.encrypted); assertFalse(e.lost)
        val db = room(e); assertEquals(4, db.txns().all().size); db.close()
        block.deleteRecursively()
        val later = prepare(); assertTrue(later.encrypted)
        val again = room(later); assertEquals(4, again.txns().all().size); again.close()
    }

    @Test fun aNewDatabaseIsEncryptedFromTheStart() = runBlocking {
        val db = room(prepare()); fill(db, 3); db.close()
        assertTrue(EncryptedDb.isLocked(file)); assertFalse(readable(file))
    }

    @Test fun aLostKeyKeepsTheOldFile() = runBlocking {
        val db = room(prepare()); fill(db, 3); db.close()
        val before = file.readBytes()
        // As if the phone's Keystore had been wiped: the stored key can't be unwrapped any more.
        keyFile.writeBytes(ByteArray(60) { 7 })
        val e = prepare()
        assertTrue(e.lost); assertTrue(e.encrypted)
        val kept = file.parentFile!!.listFiles { f -> f.name.startsWith("enc-test-locked") && f.name.endsWith(".db") }!!.single()
        assertArrayEquals(before, kept.readBytes())
        val fresh = room(e); assertTrue(fresh.txns().all().isEmpty()); fresh.close()
    }

    @Test fun aKeyThatDoesNotFitKeepsTheOldFile() = runBlocking {
        val db = room(prepare()); fill(db, 3); db.close()
        val e = prepare(Vault(File(context.noBackupFilesDir, "enc-test-other.key"), "kharcha.test"))
        assertTrue(e.lost)
        assertEquals(1, file.parentFile!!.listFiles { f -> f.name.startsWith("enc-test-locked") && f.name.endsWith(".db") }!!.size)
    }

    @Test fun theAppsOwnDatabaseIsEncrypted() {
        val app = context as KharchaApp
        app.db.openHelper.writableDatabase
        assertTrue(app.storage.encrypted); assertTrue(EncryptedDb.isLocked(context.getDatabasePath(AppDatabase.NAME)))
    }

    @Test fun settingsAreSealed() {
        val sealer = Sealer(vault.open())
        val s = sealer.seal("1234.50|99")
        assertFalse(s.contains("1234")); assertEquals("1234.50|99", sealer.open(s)); assertNotEquals(s, sealer.seal("1234.50|99"))
        assertEquals("from before", "5.0|1", sealer.open("5.0|1")); assertNull(Sealer(ByteArray(32)).open(s))
    }

    @Test fun moneyChoicesSurviveSavingAndReading() {
        val s = MoneyState(setOf("a"), mapOf("streamly" to RegularNote(RegularChoice.CANCELLED, 5)), setOf("x"), setOf("y"), mapOf("p" to 12.5), "sal", 77)
        assertEquals(s, MoneyState.read(JSONObject(s.json().toString())))
        assertEquals(MoneyState(), MoneyState.read(JSONObject(MoneyState().json().toString())))
        assertEquals(MoneyState(), MoneyState.read(JSONObject()))
    }

    @Test fun backupRoundTrip() = runBlocking {
        val from = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build(); fill(from, 5)
        val to = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build(); fill(to, 2)
        val f = File(context.cacheDir, "enc-test.kharcha"); val uri = android.net.Uri.fromFile(f)
        val money = MoneyState(plan = mapOf("p" to 100.0)).json()
        try {
            for (pw in listOf("longpassword", null)) {
                BackupManager.exportJson(context, from, uri, emptySet(), money, pw?.toCharArray())
                assertEquals(pw != null, BackupManager.isEncrypted(context, uri)); assertEquals(pw == null, readable(f))
                if (pw != null) {
                    assertTrue(runCatching { BackupManager.importJson(context, to, uri, "", "wrongpassword".toCharArray(), {}) {} }.exceptionOrNull() is BackupCrypto.WrongPassword)
                    assertEquals("a wrong password changes nothing", 2, to.txns().all().size)
                }
                var plan: MoneyState? = null
                BackupManager.importJson(context, to, uri, "", pw?.toCharArray(), {}) { plan = MoneyState.read(it) }
                assertEquals(5, to.txns().all().size); assertEquals(100.0, plan!!.plan["p"]!!, 0.0)
            }
        } finally { f.delete(); from.close(); to.close() }
    }
}
