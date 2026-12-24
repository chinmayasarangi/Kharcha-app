package com.kharcha.app.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.PendingSms
import com.kharcha.app.data.PendingStatus
import com.kharcha.app.data.Repository
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.sms.SmsProcessor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The bank's "debited" SMS and the card's "payment received" SMS for one bill end up as a single transfer. */
@RunWith(AndroidJUnit4::class)
class CardPaymentTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private var bank = 0L
    private var card = 0L
    private val day = 24L * 3600 * 1000
    private val t0 = 1_800_000_000_000L

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        bank = repo.saveAccount(Account(name = "HDFC - Main", type = AccountType.BANK, last4 = "1234"))
        card = repo.saveAccount(Account(name = "HDFC Card", type = AccountType.CREDIT_CARD, last4 = "5678"))
    }

    @After fun tearDown() = db.close()

    private fun sms(fp: String, from: Long?, to: Long?, ts: Long, amount: Double = 25_000.0) = PendingSms(
        fingerprint = fp, sender = "AX-HDFCBK", body = fp, timestamp = ts, amount = amount, type = TxnType.TRANSFER,
        merchant = "HDFC Card bill", last4 = "", accountId = from, categoryId = null, subCategoryId = null, toAccountId = to,
    )

    @Test fun bankAndCardSmsMergeIntoOne() = runBlocking {
        val first = repo.addCardPayment(sms("bank", bank, card, t0))
        assertTrue(first.isNew)
        val second = repo.addCardPayment(sms("card", null, card, t0 + day))
        assertFalse(second.isNew)
        assertEquals(first.pendingId, second.pendingId)
        assertEquals(1, db.pending().pendingNow().size)
    }

    @Test fun cardSmsFirstThenBankSmsFillsInTheBank() = runBlocking {
        val first = repo.addCardPayment(sms("card", null, card, t0 + 3600_000))
        repo.addCardPayment(sms("bank", bank, null, t0))
        val held = db.pending().get(first.pendingId)!!
        assertEquals(bank, held.accountId)
        assertEquals(card, held.toAccountId)
        assertEquals(t0, held.timestamp)
        assertTrue(repo.acceptPending(held, bank))
        val txns = db.txns().all()
        assertEquals(1, txns.size)
        assertEquals(TxnType.TRANSFER, txns[0].type)
        assertEquals(card, txns[0].toAccountId)
    }

    @Test fun alreadyEnteredByHandIsSkipped() = runBlocking {
        repo.saveTxn(Txn(type = TxnType.TRANSFER, amount = 25_000.0, accountId = bank, toAccountId = card, timestamp = t0))
        assertEquals(-1L, repo.addCardPayment(sms("card", null, card, t0 + day)).pendingId)
        assertTrue(db.pending().pendingNow().isEmpty())
    }

    @Test fun differentAmountOrFarApartAreSeparatePayments() = runBlocking {
        repo.addCardPayment(sms("a", bank, card, t0))
        assertTrue(repo.addCardPayment(sms("b", null, card, t0, amount = 5_000.0)).isNew)
        assertTrue(repo.addCardPayment(sms("c", null, card, t0 + 10 * day)).isNew)
        assertEquals(3, db.pending().pendingNow().size)
    }

    @Test fun ignoredPaymentDoesNotComeBack() = runBlocking {
        val first = repo.addCardPayment(sms("bank", bank, card, t0))
        repo.setPendingStatus(first.pendingId, PendingStatus.IGNORED)
        assertEquals(-1L, repo.addCardPayment(sms("card", null, card, t0 + day)).pendingId)
    }

    @Test fun paymentWithoutAKnownCardWaitsForReview() = runBlocking {
        val r = repo.addCardPayment(sms("cred", bank, null, t0))
        assertFalse(repo.acceptPending(db.pending().get(r.pendingId)!!, bank))
        assertTrue(db.txns().all().isEmpty())
    }

    @Test fun cardAndBankAreRecognisedFromTheSms() = runBlocking {
        val accounts = db.accounts().all()
        assertEquals(card, SmsProcessor.matchCard("AX-HDFCBK", "towards HDFC Bank Credit Card XX5678", "5678", accounts))
        assertEquals(card, SmsProcessor.matchCard("VM-ICICIB", "towards your HDFC Bank credit card", "", accounts))
        assertEquals(bank, SmsProcessor.matchBank("AX-HDFCBK", "1234", accounts))
        assertEquals(bank, SmsProcessor.matchBank("AX-HDFCBK", "", accounts))
    }

    @Test fun bothHalvesOfAMergedPaymentAreRememberedForRescans() = runBlocking {
        repo.addCardPayment(sms("bank", bank, card, t0))
        repo.addCardPayment(sms("card", null, card, t0 + 60_000))
        // An inbox scan later reports each message's received time, a little off from when it was first seen.
        assertTrue(repo.seenSms("AX-HDFCBK", "bank", t0 + 30_000))
        assertTrue(repo.seenSms("AX-HDFCBK", "card", t0 + 90_000))
        assertEquals(1, db.pending().pendingNow().size)
    }

    @Test fun aHalfArrivingAfterThePaymentWasAddedIsRemembered() = runBlocking {
        val first = repo.addCardPayment(sms("bank", bank, card, t0))
        repo.acceptPending(db.pending().get(first.pendingId)!!, bank)
        repo.addCardPayment(sms("card", null, card, t0 + day))
        assertTrue(repo.seenSms("AX-HDFCBK", "card", t0 + day))
        assertEquals(1, db.txns().all().size)
        assertEquals(0, db.pending().pendingNow().size)
    }

    @Test fun cardSideAddedFirstGetsTheRealBankWhenItsSmsArrives() = runBlocking {
        val guess = repo.saveAccount(Account(name = "Alpha - Spending", type = AccountType.BANK))
        val first = repo.addCardPayment(sms("card", null, card, t0 + 3600_000))
        assertTrue(repo.acceptPending(db.pending().get(first.pendingId)!!, guess))
        assertEquals(guess, db.txns().all().single().accountId)
        // Then the bank's SMS: not a second payment, but it says where the money really came from.
        val second = repo.addCardPayment(sms("bank", bank, card, t0))
        assertEquals(-1L, second.pendingId)
        val t = db.txns().all().single()
        assertEquals(bank, t.accountId)
        assertEquals(t0, t.timestamp)
    }

    @Test fun aHandEnteredPaymentIsNotChangedByTheSms() = runBlocking {
        val other = repo.saveAccount(Account(name = "Kotak", type = AccountType.BANK))
        repo.saveTxn(Txn(type = TxnType.TRANSFER, amount = 25_000.0, accountId = other, toAccountId = card, timestamp = t0, source = "MANUAL"))
        repo.addCardPayment(sms("bank", bank, card, t0))
        assertEquals(other, db.txns().all().single().accountId)
    }

    @Test fun everythingWaitingIsAddedExceptACardPaymentWithNoCard() = runBlocking {
        repo.addPending(sms("spend", bank, null, t0, 300.0).copy(type = TxnType.EXPENSE, merchant = "Chai"))
        repo.addCardPayment(sms("nocard", bank, null, t0 + 5 * day, 9_999.0))
        assertEquals(1, repo.addAllWaiting())
        assertEquals(1, db.pending().pendingNow().size)
        assertEquals(300.0, db.txns().all().single().amount, 0.01)
    }
}
