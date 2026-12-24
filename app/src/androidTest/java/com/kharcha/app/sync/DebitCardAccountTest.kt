package com.kharcha.app.sync

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.KharchaApp
import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountJson
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Repository
import com.kharcha.app.sms.SmsProcessor
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Debit card SMS end up on the savings account, now and for what was recorded before the card was added. Made-up data. */
@RunWith(AndroidJUnit4::class)
class DebitCardAccountTest {
    private val app = ApplicationProvider.getApplicationContext<KharchaApp>()
    private val start = System.currentTimeMillis() - 3 * 3600_000L
    private var one = 0L; private var two = 0L; private var credit = 0L

    private suspend fun clear() {
        app.db.txns().all().forEach { app.repo.deleteTxn(it.id) }
        app.db.pending().clear()
        app.db.accounts().all().filter { it.name.startsWith("Yes Bank Test") }.forEach { app.repo.deleteOrArchiveAccount(it) }
    }
    @Before fun setUp() = runBlocking {
        repeat(50) { if (app.db.accounts().all().isEmpty()) delay(100) }
        app.prefs.freshStart = 0; app.prefs.update { it.copy(autoAddSms = true) }
        clear()
        credit = app.repo.saveAccount(Account(name = "Yes Bank Test Card", type = AccountType.CREDIT_CARD, last4 = "2020", sortOrder = -3))
        one = app.repo.saveAccount(Account(name = "Yes Bank Test A", last4 = "1010", sortOrder = -2))
        two = app.repo.saveAccount(Account(name = "Yes Bank Test B", last4 = "3030", sortOrder = -1))
    }
    @After fun tearDown() = runBlocking { clear() }

    private suspend fun spend(amount: Int, at: Long, card: String = "6060") = SmsProcessor.process(app, "AX-YESBNK",
        "Spent Rs.$amount From YES Bank Card x$card At BIG STORE On 2026-12-10:10:00:00 Bal Rs.9000 Not You? SMS BLOCK DC $card to 7000000000", at, notify = false)
    private suspend fun accountOf(amount: Double) = app.db.txns().all().single { it.amount == amount }.accountId

    @Test fun addingTheCardMovesWhatWasRecordedAndSendsNewOnesThere() = runBlocking {
        assertTrue(spend(501, start)); assertTrue(spend(502, start + 600_000)); assertTrue(spend(503, start + 1200_000, card = "7070"))
        assertEquals(one, accountOf(501.0))   // Not known yet: the bank's first account, not its credit card.
        app.db.txns().all().single { it.amount == 502.0 }.let { app.repo.saveTxn(it.copy(accountId = credit)) }

        app.repo.mapAccounts(listOf(Repository.AccountPick("YES", false, "6060", app.db.accounts().get(two)!!.uid, debitCard = true)))
        assertEquals("6060", app.db.accounts().get(two)!!.debitCards); assertEquals("3030", app.db.accounts().get(two)!!.last4)
        assertEquals(two, accountOf(501.0))
        assertEquals("the user's own choice stays", credit, accountOf(502.0))
        assertEquals("another card", one, accountOf(503.0))
        assertTrue(spend(504, start + 1800_000)); assertEquals(two, accountOf(504.0))
        assertEquals(9000.0, app.bankBalances.get(app.db.accounts().get(two)!!.uid)!!.amount, 0.0)
    }

    @Test fun theCardAndTheAccountReportingOnePaymentAreOne() = runBlocking {
        app.repo.saveAccount(app.db.accounts().get(two)!!.copy(debitCards = "6060"))
        assertTrue(spend(700, start))
        assertFalse(SmsProcessor.processNotification(app, "com.google.android.gm", "k1", "YES Bank Alerts",
            "Txn alert\nDear Customer, Rs.700.00 has been debited from account 3030 at BIG STORE on 10-12-26.", start + 60_000, notify = false))
        assertEquals(two, accountOf(700.0))
    }

    @Test fun debitCardsSyncAndAreBackedUp() = runBlocking {
        val a = app.db.accounts().get(two)!!.copy(debitCards = "6060, 7070")
        assertEquals(a, AccountJson.read(AccountJson.write(a), a.id, a.uid, a.updatedAt))
    }
}
