package com.kharcha.app.sync

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.KharchaApp
import com.kharcha.app.data.Account
import com.kharcha.app.sms.SmsProcessor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Payments named by a UPI address, new and as an older version left them. Made-up data. */
@RunWith(AndroidJUnit4::class)
class UpiNameTest {
    private val app = ApplicationProvider.getApplicationContext<KharchaApp>()
    private val now = System.currentTimeMillis()
    private var a = 0L; private var b = 0L

    private suspend fun clear() {
        app.prefs.freshStart = 0
        app.db.txns().clear(); app.db.pending().clear(); app.repo.notes.clear()
        app.db.accounts().all().filter { it.name.startsWith("Upi") }.forEach { app.db.accounts().delete(it) }
    }
    @Before fun setUp() = runBlocking {
        repeat(50) { if (app.db.accounts().all().isEmpty()) delay(100) }
        clear(); app.prefs.update { it.copy(autoAddSms = true) }
        a = app.repo.saveAccount(Account(name = "Upi A", last4 = "4747")); b = app.repo.saveAccount(Account(name = "Upi B", last4 = "4848"))
    }
    @After fun tearDown() = runBlocking { clear() }

    private suspend fun credit(address: String, amount: Int, at: Long = now) =
        SmsProcessor.process(app, "AX-HSBCIN-S", "Your HSBC Acc XXXXXX4848 is credited for INR $amount.00 on 25-Dec-26 from $address. UPI Ref No 10000000$amount", at, false)
    private suspend fun balance(id: Long) = app.repo.balances.first().first { it.account.id == id }.balance
    private suspend fun only() = app.db.txns().all().single()

    /** As 1.5.3 stored it: a cut name, no account number, on another account. */
    private suspend fun makeOld(name: String) {
        val p = app.db.pending().added().single()
        app.db.pending().update(p.copy(merchant = name, rawMerchant = name, last4 = "", accountId = a))
        app.db.txns().update(only().copy(merchant = name, rawMerchant = name, accountId = a))
    }

    @Test fun aNewOneGetsTheFullNameAndTheRightAccount() = runBlocking {
        credit("c.verma.sbi.blr@ybl", 2500)
        assertEquals("C Verma", only().merchant); assertEquals(b, only().accountId); assertEquals(2500.0, balance(b), 0.001)
    }

    @Test fun anOldOneIsCorrectedOnce() = runBlocking {
        credit("c.verma.sbi.blr@ybl", 2500); makeOld("C")
        assertEquals(1, app.repo.rereadUpi(0))
        assertEquals("C Verma", only().merchant); assertEquals(b, only().accountId)
        assertEquals(0.0, balance(a), 0.001); assertEquals(2500.0, balance(b), 0.001)
        assertEquals("4848", app.db.pending().added().single().last4)
        assertEquals(0, app.repo.rereadUpi(0))
    }

    @Test fun aNameTheUserGaveStays() = runBlocking {
        credit("c.verma.sbi.blr@ybl", 2500); makeOld("C")
        app.db.txns().update(only().copy(merchant = "Rent from friend"))
        app.repo.rereadUpi(0)
        assertEquals("Rent from friend", only().merchant)
    }

    @Test fun balancesEnteredAtAFreshStartStay() = runBlocking {
        credit("c.verma.sbi.blr@ybl", 2500, now - 86_400_000); makeOld("C")
        app.repo.setBalances(mapOf(a to 900.0, b to 100.0))
        app.repo.rereadUpi(now - 3_600_000)
        assertEquals(b, only().accountId); assertEquals(900.0, balance(a), 0.001); assertEquals(100.0, balance(b), 0.001)
    }

    @Test fun codesWithoutANameAreDifferentShops() = runBlocking {
        credit("paytmqr2810050501011abcd1@paytm", 11); credit("paytmqr2810050501011abcd2@paytm", 12)
        assertEquals(setOf("paytmqr2810050501011abcd1@paytm", "paytmqr2810050501011abcd2@paytm"), app.db.txns().all().map { it.merchant }.toSet())
    }
}
