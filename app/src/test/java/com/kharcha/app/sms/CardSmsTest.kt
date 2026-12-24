package com.kharcha.app.sms

import com.kharcha.app.data.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Card bill payments become transfers and refunds come off spending, instead of both being counted as income/expense. */
class CardSmsTest {

    @Test fun bankDebitTowardsCardIsABillPayment() {
        val p = SmsParser.parse("Rs.25,000.00 debited from A/c XX1234 on 05-12-26 towards HDFC Bank Credit Card XX5678. Avl Bal Rs 40,000")!!
        assertEquals(SmsKind.CARD_PAYMENT, p.kind)
        assertEquals(TxnType.TRANSFER, p.type)
        assertTrue(p.fromBank)
        assertEquals("1234", p.last4)
        assertEquals("5678", p.cardLast4)
        assertEquals(25000.0, p.amount, 0.001)
    }

    @Test fun cardPaymentReceivedIsTheOtherHalf() {
        val p = SmsParser.parse("Payment of Rs 25,000.00 has been received on your HDFC Bank Credit Card ending 5678 on 05-12-26. Thank you.")!!
        assertEquals(SmsKind.CARD_PAYMENT, p.kind)
        assertFalse(p.fromBank)
        assertEquals("5678", p.cardLast4)
    }

    @Test fun otherCardPaymentWordings() {
        listOf(
            "We have received payment of INR 12,000.00 towards your ICICI Bank Credit Card XX0011. Thank you",
            "Thank you for your payment of Rs.3,000 on your SBI Card ending 4321.",
            "You have paid Rs 5,000 towards your Axis Bank credit card XX9876 from A/c XX1234",
            "Rs 8,000 debited from A/c XX1234 to VPA cred.club@axisbank UPI Ref 123456",
        ).forEach { s -> assertEquals(s, SmsKind.CARD_PAYMENT, SmsParser.parse(s)!!.kind) }
    }

    @Test fun spendingWithACardIsStillAnExpense() {
        listOf(
            "INR 2,499.00 spent on your HDFC Bank Credit Card ending 5678 at AMAZON on 2026-12-11. Avl Lmt: INR 1,20,000",
            "Your SBI Credit Card XX4321 has been used for Rs 1,250.50 at DMART on 10/12/26",
            "Rs 450 spent on ICICI CC XX0011 at SWIGGY on 11-12-26",
        ).forEach { s ->
            val p = SmsParser.parse(s)!!
            assertEquals(s, SmsKind.NORMAL, p.kind)
            assertEquals(s, TxnType.EXPENSE, p.type)
        }
    }

    @Test fun refundIsMoneyBackNotIncome() {
        val p = SmsParser.parse("Refund of Rs 499.00 from AMAZON has been credited to your HDFC Bank Credit Card XX5678 on 12-12-26")!!
        assertEquals(SmsKind.REFUND, p.kind)
        assertEquals(TxnType.EXPENSE, p.type)
        assertEquals(499.0, p.amount, 0.001)
        assertEquals("AMAZON", p.merchant.uppercase())
    }

    @Test fun cashbackStaysIncome() {
        val p = SmsParser.parse("Cashback of Rs 50 credited to your a/c XX1234 on 12-12-26")!!
        assertEquals(SmsKind.NORMAL, p.kind)
        assertEquals(TxnType.INCOME, p.type)
    }
}
