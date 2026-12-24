package com.kharcha.app.sync

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.KharchaApp
import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Seed
import com.kharcha.app.sms.AccountFinder
import com.kharcha.app.sms.AccountScan
import com.kharcha.app.sms.SmsProcessor
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Accounts and cards appear from bank SMS by themselves. Made-up data. */
@RunWith(AndroidJUnit4::class)
class AccountFinderTest {
    private val app = ApplicationProvider.getApplicationContext<KharchaApp>()
    private val now = System.currentTimeMillis()
    private val sender = "AX-IDFCFB"
    private lateinit var before: List<Account>

    private fun bank(i: Int) = "Rs.${810 + i}.00 debited from A/c XX8181 to VPA shop$i@ybl on 10-12-26. UPI Ref 9$i"
    private fun card(i: Int) = "Rs.${910 + i}.00 spent on your IDFC credit card ending 9292 at STORE$i on 10-12-26"
    private suspend fun accounts() = app.db.accounts().all()

    @Before fun setUp() = runBlocking {
        repeat(50) { if (app.db.accounts().all().isEmpty()) delay(100) }
        app.prefs.freshStart = 0; app.prefs.update { it.copy(autoAddSms = true) }
        app.moneyPrefs.update { it.copy(accountsSeen = emptySet()) }
        app.db.txns().all().forEach { app.repo.deleteTxn(it.id) }; app.db.pending().clear()
        before = accounts()
        Unit
    }
    @After fun tearDown() = runBlocking {
        app.db.txns().all().forEach { app.repo.deleteTxn(it.id) }; app.db.pending().clear()
        accounts().filter { a -> before.none { it.uid == a.uid } }.forEach { app.db.accounts().delete(it) }
        before.filter { b -> accounts().none { it.uid == b.uid } }.forEach { app.db.accounts().insert(it) }
        app.moneyPrefs.update { it.copy(accountsSeen = emptySet()) }
    }

    @Test fun createsThemOnceAndReplacesTheStarter() = runBlocking {
        accounts().firstOrNull { it.uid == Seed.accUid(Seed.STARTER) }?.let { app.db.accounts().delete(it) }
        app.db.accounts().insert(Account(uid = Seed.accUid(Seed.STARTER), name = Seed.STARTER))
        val msgs = (0..2).flatMap { listOf(AccountScan.Msg(sender, bank(it), now), AccountScan.Msg(sender, card(it), now)) }
        val r = AccountFinder.add(app, msgs)
        assertEquals(1, r.accounts); assertEquals(1, r.cards)
        val a = accounts().single { it.last4 == "8181" }; val c = accounts().single { it.last4 == "9292" }
        assertEquals(AccountType.BANK, a.type); assertEquals("IDFC ••8181", a.name)
        assertEquals(AccountType.CREDIT_CARD, c.type); assertEquals("IDFC Card ••9292", c.name)
        assertNull(accounts().firstOrNull { it.uid == Seed.accUid(Seed.STARTER) })
        assertEquals(0, AccountFinder.add(app, msgs).accounts)
        app.repo.deleteOrArchiveAccount(a)
        assertEquals("a deleted one stays deleted", 0, AccountFinder.add(app, msgs).accounts)
    }

    @Test fun aStarterInUseStays() = runBlocking {
        accounts().firstOrNull { it.uid == Seed.accUid(Seed.STARTER) }?.let { app.db.accounts().delete(it) }
        app.db.accounts().insert(Account(uid = Seed.accUid(Seed.STARTER), name = Seed.STARTER, openingBalance = 500.0, updatedAt = 5))
        AccountFinder.add(app, (0..2).map { AccountScan.Msg(sender, bank(it), now) })
        assertNotNull(accounts().firstOrNull { it.uid == Seed.accUid(Seed.STARTER) })
    }

    @Test fun paymentsRecordedBeforeMoveToTheNewAccount() = runBlocking {
        assertTrue(SmsProcessor.process(app, sender, bank(0), now - 60_000, notify = false))
        assertTrue(app.db.txns().all().single { it.amount == 810.0 }.accountId in before.map { it.id })
        AccountFinder.onMessage(app, sender, bank(1), now)
        assertTrue("one message is not enough", accounts().none { it.last4 == "8181" })
        AccountFinder.add(app, listOf(AccountScan.Msg(sender, bank(0), now), AccountScan.Msg(sender, bank(1), now)))
        assertEquals(accounts().single { it.last4 == "8181" }.id, app.db.txns().all().single { it.amount == 810.0 }.accountId)
    }
}
