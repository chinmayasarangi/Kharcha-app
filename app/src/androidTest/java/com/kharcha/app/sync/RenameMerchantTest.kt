package com.kharcha.app.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.data.Account
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.PendingSms
import com.kharcha.app.data.Repository
import com.kharcha.app.data.TxnType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Renaming a merchant code renames its other transactions and waiting SMS, and names future ones the same. */
@RunWith(AndroidJUnit4::class)
class RenameMerchantTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private var acc = 0L
    private val t0 = 1_800_000_000_000L

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, myPersonId = { "me" })
        acc = repo.saveAccount(Account(name = "Bank"))
    }

    @After fun tearDown() = db.close()

    private suspend fun sms(fp: String, raw: String, ts: Long, accept: Boolean = true): PendingSms {
        val p = PendingSms(fingerprint = fp, sender = "AX-BANK", body = fp, timestamp = ts, amount = 100.0, type = TxnType.EXPENSE,
            merchant = repo.nameFor(raw), rawMerchant = raw, last4 = "", accountId = acc, categoryId = null, subCategoryId = null)
        val withId = p.copy(id = repo.addPending(p))
        if (accept) repo.acceptPending(withId, acc)
        return withId
    }

    @Test fun renamesPastRecordedAndWaitingAndFutureSms() = runBlocking {
        sms("a", "XYZ*PQR7781", t0); sms("b", "XYZ*PQR7781", t0 + 1000); sms("c", "OTHER SHOP", t0 + 2000)
        val waiting = sms("w", "XYZ*PQR7781", t0 + 3000, accept = false)
        assertEquals(3, repo.renameCount("XYZ*PQR7781", "Tailor Ravi"))
        assertEquals(3, repo.renameMerchant("XYZ*PQR7781", "Tailor Ravi"))
        assertEquals(listOf("Tailor Ravi", "Tailor Ravi", "OTHER SHOP"), db.txns().all().sortedBy { it.timestamp }.map { it.merchant })
        assertEquals("Tailor Ravi", db.pending().get(waiting.id)!!.merchant)
        // A later SMS with the code is named the same, and keeps the code.
        assertEquals("Tailor Ravi", repo.nameFor("xyz*pqr7781"))
        sms("f", "XYZ*PQR7781", t0 + 9000)
        val last = db.txns().all().maxByOrNull { it.timestamp }!!
        assertEquals("Tailor Ravi", last.merchant); assertEquals("XYZ*PQR7781", last.rawMerchant)
        assertEquals(0, repo.renameCount("XYZ*PQR7781", "Tailor Ravi"))
    }

    @Test fun builtInVendorNamesApplyUnlessTheUserRenamed() = runBlocking {
        assertEquals("Zomato", repo.nameFor("ETERNAL LIMITED"))
        repo.renameMerchant("ETERNAL LIMITED", "Dinner out")
        assertEquals("Dinner out", repo.nameFor("ETERNAL LIMITED"))
    }

    @Test fun aliasesSurviveBackupAndSync() = runBlocking {
        sms("a", "CODE12345", t0)
        repo.renameMerchant("CODE12345", "Milk man")
        val snap = SyncStore.export(db, HeldBack(false, emptySet()))
        assertEquals("Milk man", snap.records("aliases").values.single().getString("name"))
        // The other phone ends up with the alias and the code.
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            SyncStore.apply(other, snap, HeldBack(false, emptySet()))
            assertEquals("Milk man", other.aliases().all().single().name)
            assertEquals("CODE12345", other.txns().all().single().rawMerchant)
        } finally { other.close() }
    }
}
