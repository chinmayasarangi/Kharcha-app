package com.kharcha.app.sms

import com.kharcha.app.data.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsParserTest {

    @Test fun upiDebit() {
        val p = SmsParser.parse("Rs.450.00 debited from A/c XX1234 on 12-12-26 to VPA swiggy@icici (UPI Ref No 634512345678). Not you? Call 18001234")
        assertNotNull(p); p!!
        assertEquals(450.0, p.amount, 0.001)
        assertEquals(TxnType.EXPENSE, p.type)
        assertEquals("1234", p.last4)
        assertEquals("Swiggy", p.merchant)
    }

    @Test fun cardSpend() {
        val p = SmsParser.parse("INR 2,499.00 spent on your HDFC Bank Credit Card ending 5678 at AMAZON on 2026-12-11:10:15:20. Avl Lmt: INR 1,20,000")!!
        assertEquals(2499.0, p.amount, 0.001)
        assertEquals(TxnType.EXPENSE, p.type)
        assertEquals("5678", p.last4)
        assertEquals("AMAZON", p.merchant.uppercase())
    }

    @Test fun salaryCredit() {
        val p = SmsParser.parse("Your a/c no. XXXXXX9012 is credited with INR 50,000.00 on 31-12-26 by NEFT SALARY. Avl bal INR 3,00,000")!!
        assertEquals(50000.0, p.amount, 0.001)
        assertEquals(TxnType.INCOME, p.type)
        assertEquals("9012", p.last4)
    }

    @Test fun cardUsedIsExpense() {
        val p = SmsParser.parse("Your SBI Credit Card XX4321 has been used for Rs 1,250.50 at DMART on 10/12/26")!!
        assertEquals(TxnType.EXPENSE, p.type)
        assertEquals(1250.5, p.amount, 0.001)
        assertTrue(p.merchant.contains("Dmart", ignoreCase = true))
    }

    @Test fun ignoresOtpAndReminders() {
        assertNull(SmsParser.parse("123456 is your OTP for txn of Rs 500 at Amazon. Do not share."))
        assertNull(SmsParser.parse("Rs 5,000 will be debited from your a/c XX1234 on 05-01-27 towards SIP"))
        assertNull(SmsParser.parse("Your credit card statement is ready. Total due Rs 12,345. Minimum amount due Rs 620"))
        assertNull(SmsParser.parse("Hi, lunch tomorrow?"))
    }
}
