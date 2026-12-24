package com.kharcha.app.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.data.AppDatabase
import com.kharcha.app.data.PendingSms
import com.kharcha.app.data.Seed
import com.kharcha.app.data.TxnType
import com.kharcha.app.sms.CategoryGuesser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Categories chosen by hand are reused for bank SMS. */
@RunWith(AndroidJUnit4::class)
class SmsLearningTest {
    private lateinit var p: Phone

    @Before fun setUp() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        Seed.seedIfEmpty(db, testAccounts)
        p = Phone("solo", db, FakeRemote())
    }

    @After fun tearDown() { p.db.close() }

    private suspend fun guess(merchant: String) =
        CategoryGuesser.guess(merchant, "Rs 100 debited at $merchant", TxnType.EXPENSE, p.db.categories().all(), p.repo.rules()).first

    private fun sms(id: Int, merchant: String) = PendingSms(
        fingerprint = "f$id", sender = "AX-HDFCBK", body = "Rs 100 at $merchant", timestamp = id.toLong(), amount = 100.0,
        type = TxnType.EXPENSE, merchant = merchant, last4 = "", accountId = null, categoryId = null, subCategoryId = null,
    )

    @Test fun newSmsFromAKnownMerchantGetsTheChosenCategory() = runBlocking {
        assertNull(guess("RAJU KIRANA"))
        p.addTxn(100.0, "Raju Kirana", cat = "Studies")
        assertEquals(p.catId("Studies"), guess("RAJU KIRANA"))
        assertEquals(p.catId("Studies"), guess("RAJU KIRANA STORE"))
    }

    @Test fun smsWaitingForReviewPickUpTheCategoryChosenLater() = runBlocking {
        val waiting = p.repo.addPending(sms(1, "RAJU KIRANA STORE"))
        val other = p.repo.addPending(sms(2, "SOMEONE ELSE"))
        p.addTxn(100.0, "Raju Kirana", cat = "Studies")
        assertEquals(p.catId("Studies"), p.db.pending().get(waiting)!!.categoryId)
        assertNull(p.db.pending().get(other)!!.categoryId)
    }

    @Test fun categoryChosenOnThePartnersPhoneIsUsedHereToo() = runBlocking {
        val remote = FakeRemote()
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        fun db() = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val a = Phone("a", db(), remote); val b = Phone("b", db(), remote)
        Seed.seedIfEmpty(a.db, testAccounts); Seed.seedIfEmpty(b.db, testAccounts)
        a.addTxn(100.0, "Raju Kirana", cat = "Studies")
        a.sync(); b.sync()
        val cats = b.db.categories().all()
        assertEquals(b.catId("Studies"), CategoryGuesser.guess("RAJU KIRANA", "", TxnType.EXPENSE, cats, b.repo.rules()).first)
        a.db.close(); b.db.close()
    }
}
