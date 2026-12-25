package com.kharcha.app.sms

import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Duplicates
import com.kharcha.app.data.Repository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who a UPI address belongs to. Made-up data. */
class UpiAddressTest {
    private fun name(a: String) = UpiAddress.nameOf(a)

    @Test fun readsTheWholeName() {
        val p = SmsParser.parse("Your HSBC Acc XXXXXX1111 is credited for INR 25000.00 on 25-Dec-26 from c.verma.sbi.blr@ybl. UPI Ref No 100000000001")!!
        assertEquals("C Verma", p.merchant); assertEquals("1111", p.last4); assertEquals(25000.0, p.amount, 0.0)
        assertEquals("Ravi Kumar", name("ravi.kumar@okaxis")); assertEquals("Ravi Kumar", name("ravi-kumar92-1@ybl")); assertEquals("R Kumar", name("r_kumar@upi"))
        assertEquals("Asha", name("asha1990@okicici")); assertEquals("Corner Store", name("corner.store.rzp@hdfcbank")); assertEquals("Swiggy", name("swiggy@icici"))
    }
    @Test fun codesWithoutANameStayApart() {
        for (a in listOf("q123456789@ybl", "9876500000@ybl", "paytmqr2810050501011ab@paytm", "paytm.s1abcde@pty", "bharatpe.9000000001@fbpe", "gpay-1100000001@okbizaxis", "ab@upi")) {
            assertEquals(a, name(a)); assertTrue(Duplicates.vague(name(a)))
        }
    }
    @Test fun aCodeIsOnlyTheSameAsItself() {
        val a = "paytmqr2810050501011abcd1@paytm"; val b = "paytmqr2810050501011abcd2@paytm"
        assertTrue(Repository.sameName(a, a)); assertFalse(Repository.sameName(a, b)); assertFalse(Repository.sameName("Paytm", a)); assertTrue(Repository.sameName("Swiggy", "Swiggy Stores"))
    }
    @Test fun knowsEveryWayToWriteAnAccount() {
        for (w in listOf("Acc XXXXXX1111", "A/c XX1111", "a/c no. 1111", "Acct *1111", "Account ending with 1111", "AC X1111"))
            assertEquals(w, "1111", SmsParser.parse("Rs.50.00 debited from $w on 25-Dec-26 to ravi.kumar@ybl")!!.last4)
    }
    @Test fun theBankInAnAddressIsNotTheUsersBank() {
        val body = "Your HSBC Acc XXXXXX1111 is credited for INR 25000.00 on 25-Dec-26 from c.verma.sbi.blr@ybl. UPI Ref No 100000000001"
        val sbi = Account(id = 1, name = "SBI Card", type = AccountType.CREDIT_CARD, last4 = "4321"); val hsbc = Account(id = 2, name = "HSBC", type = AccountType.BANK)
        assertEquals(2L, SmsProcessor.matchAccount("AX-HSBCIN-S", body, "1111", listOf(sbi, hsbc)))
        assertNull(SmsProcessor.matchAccount("AX-HSBCIN-S", body, "1111", listOf(sbi)))
        assertEquals("from the text when the sender says nothing", 2L, SmsProcessor.matchAccount("Gmail", body, "1111", listOf(sbi, hsbc)))
    }
    @Test fun findsItInTheText() {
        assertEquals("a.b@ybl", UpiAddress.find("Rs 5 debited to VPA A.B@ybl on 1-12-26")); assertEquals("x@ok1", UpiAddress.find("paid by x@ok1"))
        assertNull(UpiAddress.find("write to help@bank.com")); assertNull(UpiAddress.find("no address"))
    }
}
