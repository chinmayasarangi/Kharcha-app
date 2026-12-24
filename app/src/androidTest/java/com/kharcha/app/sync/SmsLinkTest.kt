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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmsLinkTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private var acc = 0L

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, myPersonId = { "me" })
        acc = repo.saveAccount(Account(name = "Bank"))
    }

    @After fun tearDown() = db.close()

    private fun sms(fp: String = "fp1") = PendingSms(
        fingerprint = fp, sender = "AX-TESTBK", body = "Rs 10 debited at SHOP", timestamp = 1_000, amount = 10.0, type = TxnType.EXPENSE,
        merchant = "Shop", last4 = "", accountId = acc, categoryId = null, subCategoryId = null,
    )

    @Test fun anAddedTransactionKeepsItsSms() = runBlocking {
        val id = repo.addPending(sms())
        repo.acceptPending(db.pending().get(id)!!, acc)
        val t = db.txns().all().single()
        assertEquals("fp1", t.smsRef)
        assertEquals("Rs 10 debited at SHOP", repo.smsFor(t)?.body)
    }

    @Test fun editingKeepsTheLinkAndHandEnteredHasNone() = runBlocking {
        val id = repo.addPending(sms())
        repo.acceptPending(db.pending().get(id)!!, acc)
        val t = db.txns().all().single()
        repo.saveFromForm(t.copy(note = "edited", smsRef = ""))
        assertEquals("fp1", db.txns().all().single().smsRef)
        val hand = db.txns().get(repo.saveFromForm(t.copy(id = 0, uid = "", smsRef = "")))!!
        assertNotNull(hand)
    }

    @Test fun missingSmsGivesNothing() = runBlocking {
        val t = com.kharcha.app.data.Txn(type = TxnType.EXPENSE, amount = 1.0, accountId = acc, timestamp = 1, smsRef = "gone")
        assertNull(repo.smsFor(t))
    }
}

@RunWith(AndroidJUnit4::class)
class SmsRelinkTest {
    @Test fun oldSmsTransactionsGetTheirSmsAMerchantAndACategory() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = Repository(db, myPersonId = { "me" })
        val acc = repo.saveAccount(Account(name = "Bank"))
        val food = repo.saveCategory(com.kharcha.app.data.Category(name = "Food", type = TxnType.EXPENSE))
        db.rules().upsert(com.kharcha.app.data.MerchantRule(Repository.merchantKey("Blinkit"), food, null))
        val body = "INR 450.00 debited from A/c no. XX111111 on Blinkit 10-12-2026 10:00:00 IST. Avl bal: INR 9999.00. Not you? SMS BLOCKCARD XX2222 to +919999999999 - Axis Bank"
        db.pending().insert(PendingSms(
            fingerprint = "old", sender = "AX-TESTBK", body = body, timestamp = 5_000, amount = 450.0, type = TxnType.EXPENSE,
            merchant = "", last4 = "", accountId = acc, categoryId = null, subCategoryId = null,
            status = com.kharcha.app.data.PendingStatus.ADDED,
        ))
        db.pending().insert(PendingSms(
            fingerprint = "mine", sender = "AX-TESTBK", body = body, timestamp = 6_000, amount = 450.0, type = TxnType.EXPENSE,
            merchant = "", last4 = "", accountId = acc, categoryId = null, subCategoryId = null,
            status = com.kharcha.app.data.PendingStatus.ADDED,
        ))
        repo.saveTxn(com.kharcha.app.data.Txn(type = TxnType.EXPENSE, amount = 450.0, accountId = acc, timestamp = 5_000, merchant = "", source = "SMS"))
        val renamed = repo.saveTxn(com.kharcha.app.data.Txn(type = TxnType.EXPENSE, amount = 450.0, accountId = acc, timestamp = 6_000, merchant = "My name", source = "SMS"))
        assertEquals(1, repo.relinkSms())
        val t = db.txns().all().first { it.timestamp == 5_000L }
        assertEquals("old", t.smsRef)
        assertEquals("Blinkit", t.merchant)
        assertEquals(food, t.categoryId)
        assertEquals("My name", db.txns().get(renamed)!!.merchant)
        assertEquals(0, repo.relinkSms())
        db.close()
    }
}
