package com.kharcha.app.sync

import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kharcha.app.KharchaApp
import com.kharcha.app.data.APP_PREFIX
import com.kharcha.app.data.Account
import com.kharcha.app.data.PendingStatus
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.sms.SmsProcessor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The whole path: SMS and notifications in, transactions out. Everything here is made up. */
@RunWith(AndroidJUnit4::class)
class DuplicateAlertsTest {
    private val app = ApplicationProvider.getApplicationContext<KharchaApp>()
    private val start = System.currentTimeMillis() - 3 * 3600_000L
    private val min = 60_000L

    @Before fun setUp() = runBlocking {
        repeat(50) { if (app.db.accounts().all().isEmpty()) delay(100) }
        app.db.txns().all().forEach { app.repo.deleteTxn(it.id) }
        app.db.openHelper.writableDatabase.execSQL("DELETE FROM pending_sms")
        if (app.db.accounts().all().none { it.last4 == "7777" }) app.repo.saveAccount(Account(name = "Test bank", last4 = "7777"))
        app.prefs.freshStart = 0
        app.prefs.update { it.copy(autoAddSms = true) }
    }

    private val gmail = "com.google.android.gm"
    private val phonepe = "com.phonepe.app"
    private fun ref(n: Int) = "10000000000$n"
    /** A bank's email as Gmail announces it. Returns how many new payments it made. */
    private suspend fun mail(id: String, amount: Int, ref: Int, name: String, at: Long, from: String = "HDFC Bank InstaAlerts", account: String = "7777") = note(gmail, id, from,
        "UPI txn\nDear Customer, Rs.$amount.00 has been debited from account $account to VPA q$ref@ybl $name on 10-12-26. Your UPI transaction reference number is ${ref(ref)}. If you did not do this, call us", at)
    private suspend fun note(pkg: String, id: String, title: String, text: String, at: Long) = if (SmsProcessor.processNotification(app, pkg, id, title, text, at, notify = false)) 1 else 0
    private suspend fun sms(amount: Int, ref: Int, at: Long) =
        SmsProcessor.process(app, "AX-HDFCBK-S", "Rs.$amount.00 debited from A/c XX7777 on 10-12-26. UPI Ref ${ref(ref)}. Not you? Call 1800", at, notify = false)
    private suspend fun txns() = app.db.txns().all()

    @Test fun smsThenEmailIsOneTransactionAndTheEmailAddsTheName() = runBlocking {
        assertTrue(sms(600, 1, start))
        assertEquals("", txns().single().merchant)
        assertEquals(1, mail("a", 600, 1, "RAVI STORES", start + min) + mail("b", 40, 2, "CITY TEA", start + 2 * min))
        val all = txns()
        assertEquals(setOf(600.0, 40.0), all.map { it.amount }.toSet()); assertEquals(2, all.size)
        val big = all.first { it.amount == 600.0 }
        assertEquals("Ravi Stores", big.merchant)
        assertEquals("Gmail · HDFC Bank InstaAlerts", app.repo.alsoReported(big).single().sender)
        assertEquals(1, app.repo.autoMerged(0).count { it.txn.id == big.id })
        // Seeing the same notifications again changes nothing.
        assertEquals(0, mail("a", 600, 1, "RAVI STORES", start + min) + mail("b", 40, 2, "CITY TEA", start + 2 * min))
        assertEquals(2, txns().size)
    }

    @Test fun emailThenSmsIsOneToo() = runBlocking {
        assertEquals(1, mail("c", 700, 3, "RAVI STORES", start))
        assertEquals(false, sms(700, 3, start + 5 * min))
        assertEquals(1, txns().size)
    }

    @Test fun twoEqualPaymentsStayTwo() = runBlocking {
        sms(800, 4, start); sms(800, 5, start + 2 * min)
        assertEquals(0, mail("d", 800, 4, "TEA", start) + mail("e", 800, 5, "TEA", start + 2 * min))
        assertEquals(2, txns().size)
    }

    @Test fun deletedPaymentsDoNotComeBackByNotification() = runBlocking {
        sms(900, 6, start); app.repo.deleteTxn(txns().single().id)
        assertEquals(0, mail("f", 900, 6, "TEA", start))
        assertTrue(txns().isEmpty())
    }

    @Test fun anEmailThatNamesNoKnownAccountWaitsForTheUser() = runBlocking {
        assertEquals(0, mail("g", 10, 7, "X SHOP", start, from = "Asha Rao"))
        assertEquals(1, mail("h", 11, 8, "X SHOP", start, account = "5555"))
        assertTrue(txns().isEmpty())
        assertEquals(PendingStatus.PENDING, app.db.pending().between(0, Long.MAX_VALUE).single().status)
        // The bank's SMS for it settles the matter.
        SmsProcessor.process(app, "AX-HDFCBK-S", "Rs.11.00 debited from A/c XX5555 on 10-12-26. UPI Ref ${ref(8)}. Not you? Call 1800", start + min, notify = false)
        assertEquals(11.0, txns().single().amount, 0.0)
    }

    @Test fun upiAppFirstThenTheSmsTakesOver() = runBlocking {
        assertEquals(1, note(phonepe, "k", "Payment successful", "₹70 paid to BOBBY INDUSTRIES", start))
        val t = txns().single()
        assertEquals(app.repo.defaultAccountId(), t.accountId); assertEquals("Bobby Industries", t.merchant)
        assertEquals(false, sms(70, 3, start + min))
        val now = txns().single()
        assertEquals(t.uid, now.uid)
        assertEquals("the bank says which account", "7777", app.db.accounts().get(now.accountId)!!.last4)
        assertEquals("Bobby Industries", now.merchant); assertFalse(now.smsRef.startsWith(APP_PREFIX))
        assertEquals("PhonePe", app.repo.alsoReported(now).single().sender)
        // The email about it is the third report of the same payment.
        assertEquals(0, mail("l", 70, 3, "BOBBY INDUSTRIES", start + 3 * min)); assertEquals(1, txns().size)
        // Undoing the merge gives two payments again.
        assertTrue(app.repo.separate(app.repo.alsoReported(txns().single()).first { it.sender == "PhonePe" })); assertEquals(2, txns().size)
    }

    @Test fun aVeryLateSmsIsLeftForTheUserToDecide() = runBlocking {
        note(phonepe, "p", "Payment successful", "₹72 paid to RAVI TEA", start)
        assertTrue(sms(72, 5, start + 100 * min))
        assertEquals(2, txns().size)
        val (a, b) = app.repo.possibleDuplicates.first().single()
        assertNull(app.repo.mergeTxns(a, b))
        assertEquals("Ravi TEA", txns().single().merchant)
        assertTrue(app.repo.possibleDuplicates.first().isEmpty())
    }

    @Test fun anAccountTheUserChoseIsKeptWhenTheSmsArrives() = runBlocking {
        note(phonepe, "m", "Payment successful", "₹71 paid to RAVI TEA", start)
        val other = app.db.accounts().all().first { it.id != app.repo.defaultAccountId() && it.last4 != "7777" }.id
        app.repo.saveTxn(txns().single().copy(accountId = other, merchant = "Ravi"))
        sms(71, 4, start + min)
        assertEquals(other, txns().single().accountId); assertEquals("Ravi", txns().single().merchant)
    }

    @Test fun aRefreshedNotificationIsOnePaymentButTwoTeasAreTwo() = runBlocking {
        assertEquals(1, note(phonepe, "n", "Payment successful", "₹15 paid to RAVI TEA", start))
        assertEquals(0, note(phonepe, "n", "Payment successful", "₹15 paid to RAVI TEA. Tap to rate", start))
        assertEquals(0, note(phonepe, "n", "Payment successful", "₹15 paid to RAVI TEA", start + 5_000))
        assertEquals(1, note(phonepe, "o", "Payment successful", "₹15 paid to RAVI TEA", start + 20 * min))
        assertEquals(2, txns().size)
    }

    /** Through Android itself: another app posts a notification and the reader picks it up, but only once that app is ticked. */
    @Test fun theReaderSeesOnlyTickedApps() = runBlocking {
        val shell = "com.android.shell"
        fun sh(c: String) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(c).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().decodeToString() }
        val me = "${app.packageName}/com.kharcha.app.alerts.PaymentListener"
        sh("cmd notification allow_listener $me")
        try {
            app.alertPrefs.setApp(shell, false)
            delay(1500)
            sh("cmd notification post -t Alert skipped Rs.81.00_debited_from_A/c_XX7777")
            delay(1500)
            assertTrue(txns().isEmpty()); assertTrue(app.db.pending().between(0, Long.MAX_VALUE).isEmpty())
            app.alertPrefs.setApp(shell, true)
            sh("cmd notification post -t Alert read Rs.82.00\u00a0debited\u00a0from\u00a0A/c\u00a0XX7777")
            repeat(50) { if (txns().isEmpty()) delay(100) }
            assertEquals(82.0, txns().single().amount, 0.0)
        } finally {
            app.alertPrefs.setApp(shell, false)
            sh("cmd notification disallow_listener $me")
        }
    }

    @Test fun aWrongMergeCanBeUndoneForGood() = runBlocking {
        sms(650, 9, start); mail("i", 650, 9, "RAVI STORES", start)
        assertTrue(app.repo.separate(app.repo.alsoReported(txns().single()).single()))
        assertEquals(2, txns().size)
        assertTrue(app.repo.possibleDuplicates.first().isEmpty())
    }

    @Test fun handEnteredTwinIsSuggestedThenMerged() = runBlocking {
        val cat = app.db.categories().all().first { it.type == TxnType.EXPENSE && it.parentId == null }.id
        val acc = app.db.accounts().all().first { it.last4 == "7777" }.id
        sms(550, 1, start)
        app.repo.saveTxn(Txn(type = TxnType.EXPENSE, amount = 550.0, accountId = acc, timestamp = start + 60 * min, merchant = "Dinner", note = "with Asha", categoryId = cat))
        val (a, b) = app.repo.possibleDuplicates.first().single()
        assertNull(app.repo.mergeTxns(a, b))
        val t = txns().single()
        assertEquals("Dinner", t.merchant); assertEquals("with Asha", t.note); assertEquals(cat, t.categoryId)
        assertTrue(app.repo.smsFor(t) != null)
        assertTrue(app.repo.possibleDuplicates.first().isEmpty())
        // The email for it still finds its place.
        assertEquals(0, mail("j", 550, 1, "RAVI STORES", start + min))
        assertEquals(1, txns().size)
    }

    @Test fun keepingBothStopsAsking() = runBlocking {
        val acc = app.db.accounts().all().first { it.last4 == "7777" }.id
        sms(560, 2, start)
        app.repo.saveTxn(Txn(type = TxnType.EXPENSE, amount = 560.0, accountId = acc, timestamp = start + min))
        val (a, b) = app.repo.possibleDuplicates.first().single()
        app.repo.keepBoth(a, b)
        assertTrue(app.repo.possibleDuplicates.first().isEmpty()); assertEquals(2, txns().size)
    }
}
