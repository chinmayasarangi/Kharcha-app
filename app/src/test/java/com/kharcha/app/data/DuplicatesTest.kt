package com.kharcha.app.data

import com.kharcha.app.data.Duplicates.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All alerts here are made up. */
class DuplicatesTest {
    private val min = 60_000L
    private var n = 0
    private fun alert(
        at: Long, body: String = "Rs 20 debited", amount: Double = 20.0, last4: String = "1111", merchant: String = "", app: Boolean = false,
        type: TxnType = TxnType.EXPENSE, sender: String = if (app) "PhonePe" else "AX-HDFCBK-S",
    ) = PendingSms(fingerprint = (if (app) APP_PREFIX + "com.phonepe.app|" else "") + "f${n++}", sender = sender, body = body, timestamp = at, amount = amount, type = type, merchant = merchant,
        last4 = last4, accountId = null, categoryId = null, subCategoryId = null, status = PendingStatus.ADDED)

    @Test fun findsUpiReferencesButNotPhoneNumbers() {
        assertEquals(setOf("123456789012"), Duplicates.refs("INR 9 debited UPI/P2M/123456789012/Shop Not you? SMS BLOCKUPI Cust ID to 919999999999"))
        assertEquals(setOf("123456789012"), Duplicates.refs("debited towards a@ybl. RRN:123456789012. Call 919999999999"))
        assertEquals(setOf("123456789012"), Duplicates.refs("Your UPI transaction reference number is 123456789012."))
        assertTrue(Duplicates.refs("Order 1234567890123456 paid. Call 919999999999").isEmpty())
    }

    @Test fun sameReferenceIsTheSamePaymentEvenHoursLater() {
        val a = alert(0, "UPI Ref 123456789012"); val b = alert(300 * min, "RRN: 123456789012", app = true, last4 = "")
        assertEquals(Verdict.SAME, Duplicates.compare(a, b))
    }

    @Test fun aReversalIsNotTheSamePayment() = assertEquals(Verdict.NO,
        Duplicates.compare(alert(0, "Used Rs 20 by UPI 123456789012"), alert(min, "Your UPI transaction has been reversed (UPI Ref no. 123456789012)", type = TxnType.TRANSFER)))

    @Test fun differentReferencesAreNever() =
        assertEquals(Verdict.NO, Duplicates.compare(alert(0, "UPI Ref 123456789012"), alert(0, "UPI Ref 123456789013", app = true)))

    @Test fun smsAndAppWithoutReferenceMatchByCardNameAndTime() {
        assertEquals(Verdict.SAME, Duplicates.compare(alert(0, merchant = "Shop"), alert(10 * min, merchant = "SHOP", app = true)))
        assertEquals(Verdict.NO, Duplicates.compare(alert(0), alert(min, last4 = "2222", app = true)))
        // The bank shows a UPI id where the app shows the shop's name: the same only if it is almost the same moment.
        assertEquals(Verdict.SAME, Duplicates.compare(alert(0, merchant = "q123"), alert(min, merchant = "Other place", app = true)))
        assertEquals(Verdict.MAYBE, Duplicates.compare(alert(0, merchant = "q123"), alert(10 * min, merchant = "Other place", app = true)))
        assertEquals(Verdict.SAME, Duplicates.compare(alert(0), alert(min, last4 = "", merchant = "Shop", app = true)))
        assertEquals(Verdict.MAYBE, Duplicates.compare(alert(0), alert(10 * min, last4 = "", merchant = "Shop", app = true)))
        assertEquals(Verdict.SAME, Duplicates.compare(alert(0, merchant = "Shop"), alert(10 * min, last4 = "", merchant = "Shop", app = true)))
        // An SMS that comes hours late: the user is asked, unless the names differ.
        assertEquals(Verdict.MAYBE, Duplicates.compare(alert(0), alert(90 * min, last4 = "", merchant = "Shop", app = true)))
        assertEquals(Verdict.MAYBE, Duplicates.compare(alert(0, merchant = "Shop"), alert(300 * min, merchant = "Shop", app = true)))
        assertEquals(Verdict.NO, Duplicates.compare(alert(0, merchant = "Tea"), alert(90 * min, last4 = "", merchant = "Shop", app = true)))
        assertEquals(Verdict.NO, Duplicates.compare(alert(0), alert(400 * min, app = true)))
        assertEquals(Verdict.NO, Duplicates.compare(alert(0), alert(24 * 60 * min, app = true)))
        assertEquals(Verdict.NO, Duplicates.compare(alert(0), alert(0, amount = 21.0, app = true)))
        assertEquals(Verdict.NO, Duplicates.compare(alert(0), alert(0, type = TxnType.INCOME, app = true)))
    }

    @Test fun twoAlikePaymentsBySmsAndAppStayTwo() {
        val s1 = alert(0); val s2 = alert(10 * min)
        val e1 = alert(min, app = true)
        val first = Duplicates.repeated(e1, listOf(s1, s2), emptyMap())
        assertEquals(s1, first)
        val e2 = alert(11 * min, app = true)
        val known = listOf(s1, s2, e1.copy(status = PendingStatus.MERGED))
        assertEquals(s2, Duplicates.repeated(e2, known, mapOf(e1.fingerprint to s1.fingerprint)))
        val e3 = alert(12 * min, app = true)
        assertNull(Duplicates.repeated(e3, known + e2.copy(status = PendingStatus.MERGED), mapOf(e1.fingerprint to s1.fingerprint, e2.fingerprint to s2.fingerprint)))
    }

    @Test fun twoSmsAreNeverMergedWithoutAReference() = assertNull(Duplicates.repeated(alert(min), listOf(alert(0)), emptyMap()))

    @Test fun notificationOfACardBillAlreadyRecordedAsTransfer() {
        val sms = alert(0, "UPI Ref 123456789012", type = TxnType.TRANSFER)
        val mail = alert(min, "reference number is 123456789012", app = true)
        assertEquals(sms, Duplicates.repeated(mail, listOf(sms), emptyMap()))
    }

    private fun txn(id: Long, at: Long, ref: String = "", merchant: String = "Shop", source: String = if (ref.isEmpty()) "MANUAL" else "SMS") =
        Txn(id = id, uid = "u$id", type = TxnType.EXPENSE, amount = 20.0, accountId = 1, timestamp = at, merchant = merchant, source = source, smsRef = ref)

    @Test fun handEnteredAndDetectedAreSuggestedUntilKeptApart() {
        val p = alert(0, merchant = "Shop")
        val notes = MemoryDuplicateNotes()
        val a = txn(1, 0, p.fingerprint); val b = txn(2, 120 * min)
        assertEquals(listOf(a to b), Duplicates.suspects(listOf(a, b), mapOf(p.fingerprint to p), notes))
        notes.setSeparate(Duplicates.keyOf(b), Duplicates.keyOf(a))
        assertTrue(Duplicates.suspects(listOf(a, b), mapOf(p.fingerprint to p), notes).isEmpty())
    }

    @Test fun aPotAndItsMainAccountAreOneAccount() {
        val p = alert(0); val a = txn(1, 0, p.fingerprint); val b = txn(2, min).copy(accountId = 5)
        val alerts = mapOf(p.fingerprint to p)
        assertTrue(Duplicates.suspects(listOf(a, b), alerts, MemoryDuplicateNotes()).isEmpty())
        assertEquals(1, Duplicates.suspects(listOf(a, b), alerts, MemoryDuplicateNotes()) { if (it == 5L) 1 else it }.size)
    }

    @Test fun twoTeasFromTheSameShopHoursApartAreNotSuggested() {
        val p = alert(0, merchant = "Tea"); val q = alert(180 * min, merchant = "Tea")
        assertTrue(Duplicates.suspects(listOf(txn(1, 0, p.fingerprint), txn(2, 180 * min, q.fingerprint)), listOf(p, q).associateBy { it.fingerprint }, MemoryDuplicateNotes()).isEmpty())
    }
}
