package com.kharcha.app.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.data.Account
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.Loan
import com.kharcha.app.data.LoanMath
import com.kharcha.app.data.PendingSms
import com.kharcha.app.data.Repository
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.util.Fmt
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

@RunWith(AndroidJUnit4::class)
class SplitAndLoanTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private var acc = 0L
    private val ts = System.currentTimeMillis()

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, myPersonId = { "me" })
        acc = repo.saveAccount(Account(name = "Bank"))
    }

    @After fun tearDown() = db.close()

    private fun base(amount: Double = 1000.0) = Txn(type = TxnType.EXPENSE, amount = amount, accountId = acc, timestamp = ts, merchant = "BigMart")
    private fun parts(vararg a: Double) = a.mapIndexed { i, x -> Repository.SplitPart(100L + i, null, x) }

    // ---- splits ----

    @Test fun splitCreatesOneRowPerCategoryAddingUpToTheTotal() = runBlocking {
        assertNull(repo.saveSplit(base(), parts(600.0, 300.0, 100.0)))
        val rows = db.txns().all()
        assertEquals(3, rows.size)
        assertEquals(1000.0, rows.sumOf { it.amount }, 0.001)
        assertEquals(1, rows.map { it.splitGroup }.distinct().size)
        assertTrue(rows.all { it.splitGroup.isNotEmpty() && it.merchant == "BigMart" && it.uid.isNotEmpty() })
        assertEquals(setOf(100L, 101L, 102L), rows.map { it.categoryId }.toSet())
    }

    @Test fun splitNeedsTwoPositivePartsAndAnExpense() = runBlocking {
        assertEquals("Add at least two categories", repo.saveSplit(base(), parts(1000.0)))
        assertEquals("Every part needs an amount", repo.saveSplit(base(), parts(1000.0, 0.0)))
        assertEquals("Only expenses can be split", repo.saveSplit(base().copy(type = TxnType.INCOME), parts(1.0, 2.0)))
        assertEquals(0, db.txns().all().size)
    }

    @Test fun splittingARecordedPurchaseReusesItsRow() = runBlocking {
        val id = repo.saveFromForm(base().copy(categoryId = 100))
        val original = db.txns().get(id)!!
        assertNull(repo.saveSplit(original, parts(700.0, 300.0)))
        val rows = db.txns().all()
        assertEquals(2, rows.size)
        assertTrue(rows.any { it.uid == original.uid })
    }

    @Test fun editingASplitReusesRowsAndDropsExtras() = runBlocking {
        repo.saveSplit(base(), parts(500.0, 300.0, 200.0))
        val first = db.txns().all().first()
        assertNull(repo.saveSplit(first.copy(amount = 1000.0), parts(900.0, 100.0)))
        val rows = db.txns().all()
        assertEquals(2, rows.size); assertEquals(1000.0, rows.sumOf { it.amount }, 0.001)
        assertEquals(1, rows.map { it.splitGroup }.distinct().size)
        assertEquals(1, db.tombstones().all().size)
    }

    @Test fun deletingOnePartDeletesTheWholePurchase() = runBlocking {
        repo.saveSplit(base(), parts(600.0, 400.0))
        repo.deleteTxn(db.txns().all().first().id)
        assertEquals(0, db.txns().all().size)
    }

    @Test fun collapsingLeavesOneRow() = runBlocking {
        repo.saveSplit(base(), parts(600.0, 400.0))
        val group = db.txns().all().first().splitGroup
        val keep = repo.collapseSplit(group)!!
        repo.saveFromForm(keep.copy(amount = 1000.0, splitGroup = "", categoryId = 100))
        val rows = db.txns().all()
        assertEquals(1, rows.size); assertEquals(1000.0, rows.single().amount, 0.001); assertEquals("", rows.single().splitGroup)
    }

    @Test fun splitFromAWaitingSmsMarksItAddedAndKeepsTheCode() = runBlocking {
        val p = PendingSms(fingerprint = "f", sender = "AX-B", body = "b", timestamp = ts, amount = 1000.0, type = TxnType.EXPENSE,
            merchant = "BigMart", rawMerchant = "BIGMART PVT", last4 = "", accountId = acc, categoryId = null, subCategoryId = null)
        val id = repo.addPending(p)
        assertNull(repo.saveSplit(base(), parts(400.0, 600.0), fromPending = id))
        assertTrue(db.txns().all().all { it.rawMerchant == "BIGMART PVT" })
        assertTrue(db.pending().pendingNow().isEmpty())
    }

    @Test fun splitSurvivesSync() = runBlocking {
        repo.saveSplit(base(), parts(600.0, 400.0))
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            SyncStore.apply(other, SyncStore.export(db, HeldBack(false, emptySet())), HeldBack(false, emptySet()))
            val rows = other.txns().all()
            assertEquals(2, rows.size); assertEquals(1, rows.map { it.splitGroup }.distinct().size)
        } finally { other.close() }
    }

    // ---- loans ----

    private suspend fun newLoan(first: LocalDate = LocalDate.now(), paidBefore: Int = 0) = repo.getLoan(repo.saveLoan(
        Loan(name = "Car loan", principal = 120_000.0, annualRate = 12.0, tenureMonths = 12, emi = 10_662.0, firstDue = first.toEpochDay(),
            paidBefore = paidBefore, accountId = acc, categoryId = 100)
    ))!!

    @Test fun payingAnEmiRecordsAnExpenseOnceAndMovesTheSchedule() = runBlocking {
        val l = newLoan()
        assertTrue(repo.payLoanEmi(l))
        assertEquals(1, repo.paidCount(l))
        val t = db.txns().forLoan(l.uid).single()
        assertEquals(TxnType.EXPENSE, t.type); assertEquals(10_662.0, t.amount, 0.001); assertEquals(100L, t.categoryId)
        assertEquals("EMI 1 of 12", t.note)
        assertTrue(repo.payLoanEmi(l)); assertEquals(2, repo.paidCount(l))
        assertEquals(setOf("loan:${l.uid}:1", "loan:${l.uid}:2"), db.txns().forLoan(l.uid).map { it.uid }.toSet())
    }

    @Test fun earlierPaymentsCountAndTheLoanClosesAfterTheLastEmi() = runBlocking {
        val l = newLoan(paidBefore = 11)
        assertEquals(11, repo.paidCount(l))
        assertTrue(repo.payLoanEmi(l))
        assertFalse(repo.payLoanEmi(l))
        assertTrue(LoanMath.status(l, repo.paidCount(l)).closed)
    }

    @Test fun anSmsDebitOfTheEmiNearTheDueDateIsLinkedToTheLoan() = runBlocking {
        val l = newLoan(first = LocalDate.now().plusDays(2))
        fun sms(fp: String, amount: Double, at: Long) = PendingSms(fingerprint = fp, sender = "AX-B", body = fp, timestamp = at, amount = amount,
            type = TxnType.EXPENSE, merchant = "NACH DEBIT", last4 = "", accountId = acc, categoryId = null, subCategoryId = null)
        // Wrong amount, and right amount far from the due date: not an EMI.
        val a = sms("a", 500.0, ts); repo.acceptPending(a.copy(id = repo.addPending(a)), acc)
        val far = sms("far", 10_662.0, ts - 40L * 86_400_000); repo.acceptPending(far.copy(id = repo.addPending(far)), acc)
        assertEquals(0, db.txns().forLoan(l.uid).size)
        val ok = sms("ok", 10_662.0, ts); repo.acceptPending(ok.copy(id = repo.addPending(ok)), acc)
        val linked = db.txns().forLoan(l.uid).single()
        assertEquals(100L, linked.categoryId); assertEquals(1, repo.paidCount(l))
    }

    @Test fun loansSyncAndBackUp() = runBlocking {
        val l = newLoan(paidBefore = 2)
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            SyncStore.apply(other, SyncStore.export(db, HeldBack(false, emptySet())), HeldBack(false, emptySet()))
            val got = other.loans().all().single()
            assertEquals(l.name, got.name); assertEquals(2, got.paidBefore); assertEquals(10_662.0, got.emi, 0.001)
        } finally { other.close() }
    }

    @Test fun deletingALoanSyncsAsADeletion() = runBlocking {
        val l = newLoan()
        repo.deleteLoan(l.id)
        assertNull(db.loans().get(l.id))
        assertNotNull(db.tombstones().all().firstOrNull { it.uid == l.uid })
    }
}
