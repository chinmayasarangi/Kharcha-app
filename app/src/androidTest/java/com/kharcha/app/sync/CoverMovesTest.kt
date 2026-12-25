package com.kharcha.app.sync

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.KharchaApp
import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Category
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.money.Cover
import com.kharcha.app.money.CoverMoves
import com.kharcha.app.money.CoverPlan
import com.kharcha.app.money.Money
import com.kharcha.app.sms.SmsProcessor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Money moved from pots for card bills, with and without the bank's SMS about it. Made-up data. */
@RunWith(AndroidJUnit4::class)
class CoverMovesTest {
    private val app = ApplicationProvider.getApplicationContext<KharchaApp>()
    private val now = System.currentTimeMillis()
    private var bank = 0L; private var study = 0L; private var wants = 0L; private var exp = 0L; private var card = 0L
    private var studies = 0L; private var shop = 0L

    private suspend fun clear() {
        app.moneyPrefs.update { it.copy(cover = null, coverFor = emptyMap(), coverNot = emptySet(), coverSkips = emptyList()) }
        app.db.txns().clear(); app.db.pending().clear(); app.repo.notes.clear()
        app.db.accounts().all().filter { it.name.startsWith("Cov") }.forEach { app.db.accounts().delete(it) }
        app.db.categories().all().filter { it.name.startsWith("Cov") }.forEach { app.repo.deleteCategory(it) }
    }
    private suspend fun uid(id: Long) = app.db.accounts().get(id)!!.uid
    @Before fun setUp(): Unit = runBlocking {
        repeat(50) { if (app.db.accounts().all().isEmpty()) delay(100) }
        app.prefs.freshStart = 0; clear(); app.prefs.update { it.copy(autoAddSms = true) }
        bank = app.repo.saveAccount(Account(name = "Cov HDFC", last4 = "4747")); val b = uid(bank)
        study = app.repo.saveAccount(Account(name = "Cov Study", parentUid = b, openingBalance = 9000.0)); wants = app.repo.saveAccount(Account(name = "Cov Wants", parentUid = b, openingBalance = 9000.0))
        exp = app.repo.saveAccount(Account(name = "Cov Exp", last4 = "4848")); card = app.repo.saveAccount(Account(name = "Cov Card", type = AccountType.CREDIT_CARD, last4 = "4949"))
        app.db.categories().insert(Category(uid = "cov1", name = "Cov Studies")); app.db.categories().insert(Category(uid = "cov2", name = "Cov Shop"))
        app.db.categories().all().let { l -> studies = l.first { it.uid == "cov1" }.id; shop = l.first { it.uid == "cov2" }.id }
        val plan = CoverPlan(uid(exp), mapOf("cov1" to uid(study), "cov2" to uid(wants)), from = now - 10 * 86_400_000L)
        app.moneyPrefs.update { it.copy(cover = plan) }
        spend(6200.0, studies); spend(4811.0, shop); Unit
    }
    @After fun tearDown(): Unit = runBlocking { clear() }

    private suspend fun spend(amount: Double, cat: Long) = app.repo.saveTxn(Txn(type = TxnType.EXPENSE, amount = amount, categoryId = cat, accountId = card, timestamp = now - 86_400_000L))
    private suspend fun cover() = Money.load(app).cover!!
    private suspend fun balance(id: Long) = app.repo.balances.first().first { it.account.id == id }.balance
    private suspend fun moves() = app.db.txns().all().filter { it.accountId != card }
    private suspend fun left(amount: Int, ref: String = "", at: Long = now, to: String = "") = SmsProcessor.process(app, "AX-HDFCBK-S", "Rs.$amount.00 debited from A/c XX4747 on 10-12-26$to. Ref $ref", at, true)
    private suspend fun came(amount: Int, ref: String = "", at: Long = now + 1000) = SmsProcessor.process(app, "AX-AXISBK-S", "Rs.$amount.00 credited to A/c XX4848 on 10-12-26. Ref $ref", at, true)
    private suspend fun move(amounts: List<Double>? = null) = cover().let { c -> c.banks.single().let { b -> CoverMoves.moved(app, c, b, amounts ?: b.rows.map { it.need }) } }
    private suspend fun assertMovedOnce() {
        assertEquals(listOf(4811.0, 6200.0), moves().map { it.amount }.sorted()); assertTrue(moves().all { it.source == "COVER" && it.toAccountId == exp })
        assertEquals(2800.0, balance(study), 0.001); assertEquals(4189.0, balance(wants), 0.001); assertEquals(0.0, balance(bank), 0.001); assertEquals(11_011.0, balance(exp), 0.001)
        assertEquals(0.0, cover().total, 0.001)
    }

    @Test fun movedThenTheSmsArrive() = runBlocking {
        assertEquals(11_011.0, cover().total, 0.001); move(); assertMovedOnce()
        left(11_011); assertMovedOnce(); came(11_011); assertMovedOnce()
        assertTrue(moves().all { it.smsRef.isNotEmpty() && app.repo.arrivalOf(it) != null })
    }
    @Test fun theSmsArriveFirst() = runBlocking { left(11_011); came(11_011); assertMovedOnce() }
    @Test fun onlyTheDebitWasReportedBeforeMoved() = runBlocking { left(11_011); assertEquals(1, moves().size); move(); assertMovedOnce() }
    @Test fun oneTransferPerPot() = runBlocking {
        move(); left(6200); came(6200); left(4811, at = now + 5000); came(4811, at = now + 6000); assertMovedOnce()
    }
    @Test fun aRescanAddsNothing() = runBlocking {
        move(); left(11_011); came(11_011)
        val body = app.db.pending().added().map { Triple(it.sender, it.body, it.timestamp) }
        body.forEach { (s, b, t) -> SmsProcessor.process(app, s, b, t, notify = false, force = true) }
        CoverMoves.check(app); assertMovedOnce()
    }
    @Test fun undoBringsBackWhatTheBankReported() = runBlocking {
        left(11_011); came(11_011); CoverMoves.undo(app, cover().moves.single())
        assertEquals(11_011.0, cover().total, 0.001); assertEquals(1, moves().size); assertEquals(TxnType.TRANSFER, moves().single().type); assertEquals("SMS", moves().single().source)
        CoverMoves.check(app); assertEquals("not taken again by itself", 11_011.0, cover().total, 0.001)
        move(); assertMovedOnce()
    }
    @Test fun aRoundPaymentToAShopIsNotTakenForTheTransfer() = runBlocking {
        move(listOf(5000.0, 0.0)); left(5000, to = " to VPA corner.store@ybl")
        assertEquals(1, moves().count { it.type == TxnType.EXPENSE }); assertEquals(6011.0, cover().total, 0.001)
    }
    @Test fun aUpiPaymentFromTheExpensesAccountCounts() = runBlocking {
        SmsProcessor.process(app, "AX-AXISBK-S", "Rs.500.00 debited from A/c XX4848 on 10-12-26 to VPA books@okbank. UPI Ref 3003", now, true)
        val t = app.db.txns().all().single { it.amount == 500.0 }; assertEquals(exp, t.accountId)
        app.repo.saveTxn(t.copy(categoryId = studies, subCategoryId = null)); assertEquals(11_511.0, cover().total, 0.001)
        move(); assertEquals(0.0, cover().total, 0.001); left(11_511, "7"); came(11_511, "8")
        assertEquals("the transfer is counted once", 3, moves().size); assertEquals(0.0, cover().total, 0.001); assertEquals(11_011.0, balance(exp), 0.001)
    }
    @Test fun ignoringRecordsNothingAndCanBeUndone() = runBlocking {
        val row = cover().banks.single().rows.first { it.pot.id == study }
        CoverMoves.ignore(app, listOf(row)); assertEquals(4811.0, cover().total, 0.001); assertEquals(0, moves().size); assertEquals(9000.0, balance(study), 0.001)
        CoverMoves.undoIgnore(app, cover().skips.single()); assertEquals(11_011.0, cover().total, 0.001)
    }
    @Test fun otherAmountsAreLeftAlone() = runBlocking {
        left(700); came(700); assertEquals(1, moves().size); assertEquals("SMS", moves().single().source); assertEquals(11_011.0, cover().total, 0.001)
    }
}
