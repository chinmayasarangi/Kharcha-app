package com.kharcha.app.sync

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kharcha.app.KharchaApp
import com.kharcha.app.data.Account
import com.kharcha.app.data.PendingStatus
import com.kharcha.app.data.TxnType
import com.kharcha.app.sms.SmsProcessor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Reading past SMS because the user asked: deleted entries and those from before a fresh start come back, others aren't doubled. Made-up data. */
@RunWith(AndroidJUnit4::class)
class ForcedScanTest {
    private val app = ApplicationProvider.getApplicationContext<KharchaApp>()
    private val now = System.currentTimeMillis()
    private var a = 0L; private var b = 0L

    private suspend fun clear() {
        app.prefs.freshStart = 0
        app.db.txns().clear(); app.db.pending().clear(); app.repo.notes.clear()
        app.db.accounts().all().filter { it.name.startsWith("Forced") }.forEach { app.db.accounts().delete(it) }
    }
    @Before fun setUp() = runBlocking {
        repeat(50) { if (app.db.accounts().all().isEmpty()) delay(100) }
        clear(); app.prefs.update { it.copy(autoAddSms = true) }
        a = app.repo.saveAccount(Account(name = "Forced A", last4 = "4747")); b = app.repo.saveAccount(Account(name = "Forced B", last4 = "4848"))
    }
    @After fun tearDown() = runBlocking { clear() }

    private suspend fun spend(amount: Int, at: Long, force: Boolean) = SmsProcessor.process(app, "AX-HDFCBK-S", "Rs.$amount.00 debited from A/c XX4747 on 10-12-26. Avl bal Rs.5,000.00", at, false, force)
    private suspend fun receive(amount: Int, at: Long, force: Boolean) = SmsProcessor.process(app, "AX-HDFCBK-S", "Rs.$amount.00 credited to A/c XX4848 on 10-12-26", at, false, force)
    private suspend fun balance(id: Long) = app.repo.balances.first().first { it.account.id == id }.balance
    private suspend fun txns() = app.db.txns().all()

    @Test fun aDeletedEntryComesBackOnlyWhenAsked() = runBlocking {
        assertTrue(spend(311, now, force = false))
        assertFalse("recorded already", spend(311, now + 5000, force = true))
        app.repo.deleteTxn(txns().single().id)
        assertFalse(spend(311, now + 5000, force = false)); assertEquals(0, txns().size)
        assertTrue(spend(311, now + 5000, force = true)); assertEquals(1, txns().size); assertEquals(-311.0, balance(a), 0.001)
        assertFalse(spend(311, now + 5000, force = true)); assertEquals(1, txns().size)
    }

    @Test fun ignoredOnesStayIgnored() = runBlocking {
        app.prefs.update { it.copy(autoAddSms = false) }
        assertTrue(spend(322, now, force = false))
        assertFalse("waiting for review", spend(322, now, force = true))
        app.repo.setPendingStatus(app.db.pending().pendingNow().single().id, PendingStatus.IGNORED)
        assertFalse(spend(322, now, force = true)); assertEquals(0, txns().size)
    }

    @Test fun olderThanAFreshStartKeepsTheBalances() = runBlocking {
        app.prefs.freshStart = now - 3_600_000
        app.repo.setBalances(mapOf(a to 9000.0, b to 100.0))
        val old = now - 5 * 24 * 3_600_000L
        assertFalse(spend(333, old, force = false))
        assertTrue(spend(333, old, force = true)); assertTrue(receive(444, old, force = true))
        assertEquals(2, txns().size); assertEquals(9000.0, balance(a), 0.001); assertEquals(100.0, balance(b), 0.001)
        assertNull("an old balance isn't news", app.bankBalances.get(app.db.accounts().get(a)!!.uid))
        assertTrue(spend(50, now, force = true)); assertEquals("a newer one counts", 8950.0, balance(a), 0.001)
        // Two halves of an old transfer.
        assertTrue(spend(700, old, force = true)); assertTrue(receive(700, old + 60_000, force = true))
        assertEquals(1, txns().count { it.type == TxnType.TRANSFER }); assertEquals(8950.0, balance(a), 0.001); assertEquals(100.0, balance(b), 0.001)
    }

    @Test fun aJoinedTransferIsNotReadTwiceButComesBackWhenDeleted() = runBlocking {
        suspend fun both(force: Boolean) = spend(900, now, force) to receive(900, now + 60_000, force)
        both(false); assertEquals(TxnType.TRANSFER, txns().single().type)
        assertEquals(false to false, both(true)); assertEquals(1, txns().size)
        app.repo.deleteTxn(txns().single().id)
        both(true); assertEquals(TxnType.TRANSFER, txns().single().type)
    }
}
