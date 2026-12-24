package com.kharcha.app.sync

import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.KharchaApp
import com.kharcha.app.backup.BackupManager
import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.FreshStart
import com.kharcha.app.data.Loan
import com.kharcha.app.data.Seed
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.money.RegularChoice
import com.kharcha.app.sms.SmsProcessor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Start fresh erases what was read and recorded, keeps the setup, and nothing old comes back. Everything here is made up. */
@RunWith(AndroidJUnit4::class)
class FreshStartTest {
    private val app = ApplicationProvider.getApplicationContext<KharchaApp>()
    private val dbs = ArrayList<AppDatabase>()

    @Before fun setUp() = runBlocking {
        repeat(50) { if (app.db.accounts().all().isEmpty()) delay(100) }
        app.prefs.freshStart = 0
        app.prefs.update { it.copy(autoAddSms = true) }
    }
    // Other tests send messages from the past.
    @After fun tearDown() = runBlocking {
        app.prefs.freshStart = 0
        app.db.loans().clear()
        app.db.accounts().all().filter { it.name.startsWith("Fresh") }.forEach { app.repo.deleteOrArchiveAccount(it) }
        dbs.forEach { it.close() }
    }

    private suspend fun sms(amount: Int, at: Long) =
        SmsProcessor.process(app, "AX-HDFCBK-S", "Rs.$amount.00 debited from A/c XX4141 on 10-12-26. Avl bal Rs.5,000.00", at, notify = false)

    @Test fun erasesWhatWasReadAndKeepsTheSetup() = runBlocking {
        val acc = app.repo.saveAccount(Account(name = "Fresh bank", last4 = "4141", openingBalance = 900.0))
        app.repo.saveLoan(Loan(name = "Fresh loan", principal = 12000.0, annualRate = 0.0, tenureMonths = 12, emi = 1000.0, firstDue = 20000, paidBefore = 2, accountId = acc))
        val loan = app.db.loans().all().single()
        assertTrue(app.repo.payLoanEmi(loan))
        val old = System.currentTimeMillis() - 3600_000L
        assertTrue(sms(321, old))
        app.repo.notes.setMerged("a", "b"); app.repo.notes.setFilledFromApps("c")
        app.moneyPrefs.update { it.copy(plan = mapOf("x" to 5.0)) }
        app.moneyPrefs.note("shop", RegularChoice.entries.first(), 1)
        val uid = app.db.accounts().get(acc)!!.uid
        assertEquals(5000.0, app.bankBalances.get(uid)!!.amount, 0.0)
        val accounts = app.db.accounts().all().size; val cats = app.db.categories().all()

        assertNull(FreshStart.run(app))

        assertEquals(0, app.db.txns().all().size)
        assertEquals(0, app.db.pending().between(0, Long.MAX_VALUE).size)
        assertTrue(app.db.accounts().all().all { it.openingBalance == 0.0 })
        assertTrue(app.repo.balances.first().all { it.balance == 0.0 })
        assertEquals(accounts, app.db.accounts().all().size); assertEquals(cats, app.db.categories().all())
        assertEquals(3, app.repo.paidCount(app.db.loans().all().single()))
        assertNull(app.bankBalances.get(uid))
        assertTrue(app.repo.notes.merged().isEmpty()); assertTrue(app.repo.notes.filledFromApps().isEmpty())
        assertEquals(mapOf("x" to 5.0), app.moneyPrefs.state.value.plan); assertTrue(app.moneyPrefs.state.value.regulars.isEmpty())

        // The old message is not read again, by SMS or notification; a new one is.
        assertFalse(sms(321, old))
        assertFalse(SmsProcessor.processNotification(app, "com.google.android.gm", "k", "HDFC Bank InstaAlerts",
            "UPI txn\nDear Customer, Rs.55.00 has been debited from account 4141 to VPA q1@ybl TEA on 10-12-26. Your UPI transaction reference number is 100000000009.", old, notify = false))
        assertNull(app.bankBalances.get(uid))
        app.repo.setBalances(mapOf(acc to 7000.0))
        assertTrue(sms(100, System.currentTimeMillis() + 1000))
        assertEquals(6900.0, app.repo.balances.first().first { it.account.id == acc }.balance, 0.001)
        // The next EMI can be recorded: it isn't taken for one that was erased.
        assertTrue(app.repo.payLoanEmi(app.db.loans().all().single()))
        app.db.txns().all().forEach { app.repo.deleteTxn(it.id) }
        app.moneyPrefs.update { it.copy(plan = emptyMap()) }
    }

    @Test fun theTypedBalanceIsWhatTheAccountHoldsNow() = runBlocking {
        val p = phone("solo", FakeRemote())
        val (a, b) = p.db.accounts().all().filter { it.type != AccountType.CREDIT_CARD }.map { it.id }
        p.repo.saveTxn(Txn(type = TxnType.EXPENSE, amount = 250.55, accountId = a, timestamp = 1, merchant = "Shop"))
        p.repo.saveTxn(Txn(type = TxnType.TRANSFER, amount = 100.0, accountId = a, toAccountId = b, timestamp = 1))
        p.repo.setBalances(mapOf(a to 1000.1, b to -20.0))
        val now = p.repo.balances.first().associate { it.account.id to it.balance }
        assertEquals(1000.1, now[a]!!, 0.001); assertEquals(-20.0, now[b]!!, 0.001)
    }

    private suspend fun phone(name: String, remote: RemoteStore): Phone {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build().also { dbs += it }
        Seed.seedIfEmpty(db, app.defaults)
        return Phone(name, db, remote)
    }
    private suspend fun Phone.spend(amount: Double) =
        repo.saveTxn(Txn(type = TxnType.EXPENSE, amount = amount, accountId = db.accounts().all().first().id, timestamp = 1000, merchant = "Shop"))

    @Test fun theOtherPhoneForgetsTooAndNothingComesBack() = runBlocking {
        val remote = FakeRemote()
        val a = phone("aaa", remote); val b = phone("bbb", remote)
        a.spend(10.0); b.spend(20.0)
        val first = a.db.accounts().all().first()
        a.repo.saveAccount(first.copy(openingBalance = 500.0))
        a.sync(); b.sync(); a.sync()
        // Changed last by a phone whose clock runs an hour ahead.
        a.db.txns().all().first().let { a.db.txns().update(it.copy(updatedAt = System.currentTimeMillis() + 3600_000L)) }
        a.sync(); b.sync(); a.sync()
        assertEquals(2, a.db.txns().all().size); assertEquals(2, b.db.txns().all().size)

        a.repo.eraseHistory(System.currentTimeMillis())
        repeat(2) { a.sync(); b.sync() }
        assertEquals(0, a.db.txns().all().size); assertEquals(0, b.db.txns().all().size)
        assertEquals(0.0, b.db.accounts().all().first { it.uid == first.uid }.openingBalance, 0.0)
        b.spend(30.0); b.sync(); a.sync()
        assertEquals(30.0, a.db.txns().all().single().amount, 0.0)
    }

    @Test fun aBackupFromBeforeBringsItAllBackEvenWithSync() = runBlocking {
        val remote = FakeRemote()
        val a = phone("aaa", remote); val b = phone("bbb", remote)
        a.spend(10.0); b.spend(20.0)
        val first = a.db.accounts().all().first()
        a.repo.saveAccount(first.copy(openingBalance = 500.0))
        a.sync(); b.sync(); a.sync()
        val f = File(app.cacheDir, "fresh.kharcha"); val uri = Uri.fromFile(f)
        try {
            BackupManager.exportJson(app, a.db, uri, emptySet(), JSONObject(), "longenough1".toCharArray(), 0)
            val at = System.currentTimeMillis()
            a.repo.eraseHistory(at)
            repeat(2) { a.sync(); b.sync() }
            var fresh = at
            BackupManager.importJson(app, a.db, uri, "", "longenough1".toCharArray(), {}, at, { fresh = it }) {}
            assertEquals(0, fresh)
            repeat(2) { a.sync(); b.sync() }
            for (p in listOf(a, b)) {
                assertEquals(listOf(10.0, 20.0), p.db.txns().all().map { it.amount }.sorted())
                assertEquals(500.0, p.db.accounts().all().first { it.uid == first.uid }.openingBalance, 0.0)
            }
        } finally { f.delete() }
    }
}
