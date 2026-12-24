package com.kharcha.app.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.Bill
import com.kharcha.app.data.Frequency
import com.kharcha.app.data.PendingSms
import com.kharcha.app.data.PendingStatus
import com.kharcha.app.data.Seed
import com.kharcha.app.data.TxnType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Money received against an expense, and the duplicate guards in the automation. */
@RunWith(AndroidJUnit4::class)
class ReimbursementTest {
    private lateinit var ctx: Context
    private lateinit var p: Phone

    private fun newDb() = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()

    @Before fun setUp() = runBlocking {
        ctx = ApplicationProvider.getApplicationContext()
        val db = newDb()
        Seed.seedIfEmpty(db, testAccounts)
        p = Phone("solo", db, FakeRemote())
        p.repo.ensureSelf()
    }

    @After fun tearDown() = p.db.close()

    private suspend fun spentIn(cat: String) =
        p.db.txns().all().filter { it.type == TxnType.EXPENSE && it.categoryId == p.catId(cat) }.sumOf { it.amount }

    private suspend fun expense(amount: Double, merchant: String, cat: String = "Travel") =
        p.db.txns().get(p.addTxn(amount, merchant, cat))!!

    @Test fun partReimbursedExpenseCountsOnlyTheRest() = runBlocking {
        val trip = expense(5_000.0, "Uber office trip")
        val salary = p.accountId("Alpha - Salary")
        assertNull(p.repo.saveReimbursement(trip, 4_000.0, salary, trip.timestamp + 1000, "office claim"))
        assertEquals(1_000.0, spentIn("Travel"), 0.01)
        val r = p.repo.reimbursementsOf(trip).single()
        assertEquals(-4_000.0, r.amount, 0.01)
        assertEquals(trip.uid, r.reimburses)
        assertEquals(salary, r.accountId)
        // Income totals are untouched: it's money back, not earnings.
        assertTrue(p.db.txns().all().none { it.type == TxnType.INCOME })
    }

    @Test fun cannotPayBackMoreThanWasSpent() = runBlocking {
        val dinner = expense(3_000.0, "Dinner", "Grocery/Food")
        val acc = p.accountId("Alpha - Spending")
        assertNull(p.repo.saveReimbursement(dinner, 2_000.0, acc, dinner.timestamp, ""))
        assertNotNull(p.repo.saveReimbursement(dinner, 1_500.0, acc, dinner.timestamp, ""))
        assertNull(p.repo.saveReimbursement(dinner, 1_000.0, acc, dinner.timestamp, ""))
        assertEquals(0.0, spentIn("Grocery/Food"), 0.01)
    }

    @Test fun editingAReimbursementChecksAgainstTheOthers() = runBlocking {
        val e = expense(1_000.0, "Taxi")
        val acc = p.accountId("Alpha - Spending")
        p.repo.saveReimbursement(e, 600.0, acc, e.timestamp, "")
        val r = p.repo.reimbursementsOf(e).single()
        assertNull(p.repo.saveReimbursement(e, 1_000.0, acc, e.timestamp, "", replacing = r))
        assertEquals(1, p.repo.reimbursementsOf(e).size)
        assertEquals(0.0, spentIn("Travel"), 0.01)
    }

    @Test fun reimbursementFollowsTheExpensesCategory() = runBlocking {
        val e = expense(2_000.0, "Hotel")
        p.repo.saveReimbursement(e, 2_000.0, p.accountId("Alpha - Spending"), e.timestamp, "")
        p.repo.saveTxn(e.copy(categoryId = p.catId("Studies")))
        assertEquals(0.0, spentIn("Studies"), 0.01)
        assertEquals(0.0, spentIn("Travel"), 0.01)
    }

    @Test fun deletingTheExpenseDeletesItsReimbursements() = runBlocking {
        val e = expense(800.0, "Lunch", "Grocery/Food")
        p.repo.saveReimbursement(e, 500.0, p.accountId("Alpha - Spending"), e.timestamp, "")
        p.repo.deleteTxn(e.id)
        assertTrue(p.db.txns().all().isEmpty())
    }

    @Test fun creditSmsUsedAsReimbursementIsMarkedDone() = runBlocking {
        val e = expense(1_200.0, "Flight")
        val pid = p.repo.addPending(PendingSms(
            fingerprint = "r1", sender = "AX-AXISBK", body = "Rs 1200 credited", timestamp = e.timestamp, amount = 1_200.0,
            type = TxnType.INCOME, merchant = "Credit", last4 = "", accountId = null, categoryId = null, subCategoryId = null,
        ))
        p.repo.saveReimbursement(e, 1_200.0, p.accountId("Alpha - Salary"), e.timestamp, "", fromPending = pid)
        assertEquals(PendingStatus.ADDED, p.db.pending().get(pid)!!.status)
    }

    @Test fun reimbursementReachesThePartnersPhone() = runBlocking {
        val remote = FakeRemote()
        val a = Phone("a", newDb(), remote); val b = Phone("b", newDb(), remote)
        Seed.seedIfEmpty(a.db, testAccounts); Seed.seedIfEmpty(b.db, testAccounts); a.repo.ensureSelf(); b.repo.ensureSelf()
        val e = a.db.txns().get(a.addTxn(5_000.0, "Conference", "Travel"))!!
        a.repo.saveReimbursement(e, 3_000.0, a.accountId("Alpha - Salary"), e.timestamp, "")
        a.sync(); b.sync()
        val onB = b.db.txns().all()
        assertEquals(2, onB.size)
        assertEquals(e.uid, onB.first { it.amount < 0 }.reimburses)
        assertEquals(2_000.0, onB.sumOf { it.amount }, 0.01)
        a.db.close(); b.db.close()
    }

    @Test fun addReimbursementOffersCreditSmsFoundAfterTheExpense() = runBlocking {
        val e = expense(2_000.0, "Office lunch", "Grocery/Food")
        fun credit(fp: String, ts: Long, type: TxnType = TxnType.INCOME) = PendingSms(
            fingerprint = fp, sender = "AX-AXISBK", body = fp, timestamp = ts, amount = 2_000.0, type = type,
            merchant = "NEFT ACME", last4 = "", accountId = null, categoryId = null, subCategoryId = null,
        )
        p.repo.addPending(credit("waiting", e.timestamp + 60_000))
        p.repo.addPending(credit("debit", e.timestamp + 60_000, TxnType.EXPENSE))
        p.repo.addPending(credit("too old", e.timestamp - 5 * 86_400_000L))
        val salary = p.repo.saveTxn(com.kharcha.app.data.Txn(type = TxnType.INCOME, amount = 2_000.0, categoryId = null,
            accountId = p.accountId("Alpha - Salary"), timestamp = e.timestamp + 120_000, merchant = "UPI ACME", source = "SMS"))
        val offered = p.repo.smsCreditsFor(e)
        assertEquals(listOf("UPI ACME", "NEFT ACME"), offered.map { it.merchant })
        assertEquals(salary, offered[0].recorded!!.id)
        assertEquals("waiting", offered[1].pending!!.fingerprint)
    }

    @Test fun creditAlreadyAddedAsIncomeBecomesTheReimbursement() = runBlocking {
        val e = expense(2_000.0, "Office lunch", "Grocery/Food")
        val acc = p.accountId("Alpha - Salary")
        val incId = p.repo.saveTxn(com.kharcha.app.data.Txn(type = TxnType.INCOME, amount = 1_500.0, categoryId = null,
            accountId = acc, timestamp = e.timestamp + 1000, merchant = "UPI ACME", source = "SMS"))
        val inc = p.db.txns().get(incId)!!
        assertNull(p.repo.saveReimbursement(e, 1_500.0, acc, inc.timestamp, "", replacing = inc))
        val all = p.db.txns().all()
        assertEquals(2, all.size)                       // converted, not duplicated
        assertTrue(all.none { it.type == TxnType.INCOME })
        assertEquals(incId, p.repo.reimbursementsOf(e).single().id)
        assertEquals(500.0, spentIn("Grocery/Food"), 0.01)
        // An expense can't be turned into a repayment of itself.
        assertNotNull(p.repo.saveReimbursement(e, 100.0, acc, e.timestamp, "", replacing = e))
    }

    // ---- duplicate guards ----

    @Test fun scheduledPaymentIsRecordedOnceEvenWhenRunsOverlap() = runBlocking {
        val today = LocalDate.now().toEpochDay()
        val id = p.repo.saveBill(Bill(name = "Rent", amount = 20_000.0, accountId = p.accountId("Alpha - Spending"),
            frequency = Frequency.MONTHLY, nextDue = today, autoAdd = true))
        val bill = p.db.bills().get(id)!!
        // Two runs that both read the bill before either moved it on.
        listOf(async { p.repo.payBill(bill, onDueDate = true) }, async { p.repo.payBill(bill, onDueDate = true) }).awaitAll()
        assertEquals(1, p.db.txns().all().count { it.merchant == "Rent" })
    }

    @Test fun sameSmsWithADifferentTimeStampIsRecognised() = runBlocking {
        val body = "Rs 450 debited from A/c XX1234 to VPA swiggy@icici"
        p.repo.addPending(PendingSms(
            fingerprint = "live", sender = "AX-HDFCBK", body = body, timestamp = 1_000_000L, amount = 450.0, type = TxnType.EXPENSE,
            merchant = "Swiggy", last4 = "1234", accountId = null, categoryId = null, subCategoryId = null,
        ))
        assertTrue(p.repo.seenSms("AX-HDFCBK", body, 1_000_000L + 90_000))
        assertFalse(p.repo.seenSms("AX-HDFCBK", body, 1_000_000L + 2 * 24 * 3600 * 1000))
        assertFalse(p.repo.seenSms("AX-HDFCBK", "Rs 451 debited", 1_000_000L))
    }

    @Test fun addingTheSameSmsTwiceRecordsOneTransaction() = runBlocking {
        val sms = PendingSms(
            fingerprint = "x", sender = "AX-HDFCBK", body = "Rs 99 debited", timestamp = 5_000L, amount = 99.0, type = TxnType.EXPENSE,
            merchant = "Chai", last4 = "", accountId = null, categoryId = null, subCategoryId = null,
        )
        val id = p.repo.addPending(sms)
        val acc = p.accountId("Alpha - Spending")
        p.repo.acceptPending(sms.copy(id = id), acc)
        p.repo.acceptPending(sms.copy(id = id), acc)
        assertEquals(1, p.db.txns().all().size)
    }
}
