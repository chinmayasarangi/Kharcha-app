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
}
