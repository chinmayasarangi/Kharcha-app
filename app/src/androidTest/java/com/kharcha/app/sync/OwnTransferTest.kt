package com.kharcha.app.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.PendingSms
import com.kharcha.app.data.Person
import com.kharcha.app.data.Repository
import com.kharcha.app.data.TxnType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Moving money between your own accounts sends two SMS; they become one transfer, not spending plus income. */
@RunWith(AndroidJUnit4::class)
class OwnTransferTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private var hdfc = 0L
    private var hsbc = 0L
    private var card = 0L
    private val t0 = 1_800_000_000_000L

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, myPersonId = { "me" })
        db.people().upsert(Person(uid = "me", name = "Asha Verma"))
        hdfc = repo.saveAccount(Account(name = "HDFC", type = AccountType.BANK))
        hsbc = repo.saveAccount(Account(name = "HSBC", type = AccountType.BANK))
        card = repo.saveAccount(Account(name = "Card", type = AccountType.CREDIT_CARD))
    }

    @After fun tearDown() = db.close()

    private suspend fun sms(fp: String, type: TxnType, amount: Double, acc: Long, ts: Long, merchant: String): Boolean {
        val p = PendingSms(fingerprint = fp, sender = "AX-BANK", body = fp, timestamp = ts, amount = amount, type = type,
            merchant = merchant, last4 = "", accountId = acc, categoryId = null, subCategoryId = null)
        return repo.acceptPending(p.copy(id = repo.addPending(p)), acc)
    }

    @Test fun debitAndCreditBetweenOwnAccountsBecomeOneTransfer() = runBlocking {
        sms("d", TxnType.EXPENSE, 2_500.50, hdfc, t0, "VERMA A ASHA")
        sms("c", TxnType.INCOME, 2_500.50, hsbc, t0 + 60_000, "averma@upi")
        val t = db.txns().all().single()
        assertEquals(TxnType.TRANSFER, t.type)
        assertEquals(hdfc, t.accountId); assertEquals(hsbc, t.toAccountId)
    }

    @Test fun creditFirstAlsoPairs() = runBlocking {
        sms("c", TxnType.INCOME, 500.0, hsbc, t0, "Self transfer")
        sms("d", TxnType.EXPENSE, 500.0, hdfc, t0 + 300_000, "IMPS 1234")
        assertEquals(TxnType.TRANSFER, db.txns().all().single().type)
    }

    @Test fun someoneElsePayingTheSameAmountIsNotATransfer() = runBlocking {
        sms("d", TxnType.EXPENSE, 390.0, hdfc, t0, "TURF BOOKINGS")
        sms("c", TxnType.INCOME, 390.0, hsbc, t0 + 60_000, "friend@okaxis")
        assertEquals(2, db.txns().all().size)
    }

    @Test fun tooFarApartOrOnACardIsNotPaired() = runBlocking {
        sms("d", TxnType.EXPENSE, 1000.0, hdfc, t0, "Asha Verma")
        sms("c", TxnType.INCOME, 1000.0, hsbc, t0 + 3 * 3_600_000, "Asha Verma")
        sms("d2", TxnType.EXPENSE, 700.0, card, t0, "Asha Verma")
        sms("c2", TxnType.INCOME, 700.0, hsbc, t0 + 60_000, "Asha Verma")
        assertEquals(4, db.txns().all().size)
    }

    private val out = "UPDATE: INR 27,000.00 debited from HDFC Bank XX1111 on 25-DEC-26. Info: NEFT Dr-UTIB0000001-RAVI KUMAR-SAMPLE - MUM-HDFCH00000012345-NET BANKING SI -school. Avl bal:INR 9,595.41"
    private val into = "INR 27000.00 credited to Axis Bank A/c XX2222 on 25-12-26 at 02:42:54 IST. Ref: NEFT/HDFCH00000012345/RAVI.View bal: https://example.test/x"

    /** As the app records it: read from the text, on the account given. */
    private suspend fun real(body: String, acc: Long, ts: Long): Boolean {
        val s = com.kharcha.app.sms.SmsParser.parse(body)!!
        val p = PendingSms(fingerprint = body, sender = "AX-BANK", body = body, timestamp = ts, amount = s.amount, type = s.type,
            merchant = s.merchant, last4 = s.last4, accountId = acc, categoryId = null, subCategoryId = null)
        return repo.acceptPending(p.copy(id = repo.addPending(p)), acc)
    }

    @Test fun oneBankReferenceInBothIsATransferEvenHoursApart() = runBlocking {
        real(into, hsbc, t0); real(out, hdfc, t0 + 10 * 3_600_000)
        val t = db.txns().all().single()
        assertEquals(TxnType.TRANSFER, t.type); assertEquals(hdfc, t.accountId); assertEquals(hsbc, t.toAccountId)
        assertEquals("its SMS can still be read", out, repo.smsFor(t)?.body)
    }

    @Test fun anotherReferenceIsNotATransfer() = runBlocking {
        real(out, hdfc, t0); real(into.replace("12345/", "99999/"), hsbc, t0 + 60_000)
        assertEquals(2, db.txns().all().size)
    }

    @Test fun pairsRecordedBeforeAreJoinedOnce() = runBlocking {
        for ((body, acc, type) in listOf(Triple(out, hdfc, TxnType.EXPENSE), Triple(into, hsbc, TxnType.INCOME))) {
            db.pending().insert(PendingSms(fingerprint = body, sender = "AX-BANK", body = body, timestamp = t0, amount = 27000.0, type = type, merchant = "x",
                last4 = "", accountId = acc, categoryId = null, subCategoryId = null, status = com.kharcha.app.data.PendingStatus.ADDED))
            repo.saveTxn(com.kharcha.app.data.Txn(type = type, amount = 27000.0, accountId = acc, timestamp = t0, source = "SMS", smsRef = body))
        }
        assertEquals(1, repo.joinOwnTransfers()); assertEquals(TxnType.TRANSFER, db.txns().all().single().type)
        assertEquals(0, repo.joinOwnTransfers())
    }

    @Test fun sameAmountWithNobodyNamedIsJoinedWithinAnHourOnly() = runBlocking {
        sms("d", TxnType.EXPENSE, 800.0, hdfc, t0, ""); sms("c", TxnType.INCOME, 800.0, hsbc, t0 + 50 * 60_000, "Credit")
        assertEquals(TxnType.TRANSFER, db.txns().all().single().type)
        sms("d2", TxnType.EXPENSE, 900.0, hdfc, t0, ""); sms("c2", TxnType.INCOME, 900.0, hsbc, t0 + 5 * 3_600_000, "Credit")
        assertEquals(3, db.txns().all().size)
    }

    @Test fun theUserDecidesAndIsAskedOnce() = runBlocking {
        val now = System.currentTimeMillis()
        sms("d", TxnType.EXPENSE, 500.0, hdfc, now - 9_000_000, "Dinner Place"); sms("c", TxnType.INCOME, 500.0, hsbc, now - 6_000_000, "friend@upi")
        sms("d2", TxnType.EXPENSE, 700.0, hdfc, now - 9_000_000, ""); sms("c2", TxnType.INCOME, 700.0, hsbc, now, "Credit")
        assertEquals(setOf(500.0, 700.0), repo.possibleTransfers.first().map { it.first.amount }.toSet())
        repo.possibleTransfers.first().first { it.first.amount == 500.0 }.let { repo.notTransfer(it.first, it.second) }
        repo.possibleTransfers.first().single().let { assertEquals(null, repo.joinTransfer(it.first, it.second)) }
        assertEquals(0, repo.possibleTransfers.first().size)
        assertEquals(1, db.txns().all().count { it.type == TxnType.TRANSFER }); assertEquals(3, db.txns().all().size)
    }

    @Test fun notATransferBringsBothBackForGood() = runBlocking {
        sms("d", TxnType.EXPENSE, 650.0, hdfc, t0, "")
        val cat = db.categories().insert(com.kharcha.app.data.Category(uid = "k", name = "Food"))
        db.txns().all().single().let { repo.saveTxn(it.copy(categoryId = cat, note = "lunch")) }
        sms("c", TxnType.INCOME, 650.0, hsbc, t0 + 60_000, "Credit")
        val t = db.txns().all().single()
        assertEquals("c", repo.arrivalOf(t)?.body)
        assertEquals(true, repo.splitTransfer(t.id))
        val out = db.txns().all().single { it.type == TxnType.EXPENSE }; val into = db.txns().all().single { it.type == TxnType.INCOME }
        assertEquals(cat, out.categoryId); assertEquals("lunch", out.note); assertEquals(hdfc, out.accountId); assertEquals(hsbc, into.accountId)
        assertEquals(0, repo.joinOwnTransfers()); assertEquals(0, repo.possibleTransfers.first().size)
    }

    @Test fun aPaymentAlreadyPaidBackIsLeftAlone() = runBlocking {
        sms("d", TxnType.EXPENSE, 400.0, hdfc, t0, "")
        repo.saveReimbursement(db.txns().all().single(), 400.0, hdfc, t0 + 1000, "")
        sms("c", TxnType.INCOME, 400.0, hsbc, t0 + 60_000, "Credit")
        assertEquals(3, db.txns().all().size)
    }
}
