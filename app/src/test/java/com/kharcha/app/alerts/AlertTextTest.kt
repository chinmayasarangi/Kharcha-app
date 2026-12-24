package com.kharcha.app.alerts

import com.kharcha.app.data.TxnType
import com.kharcha.app.sms.SmsKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Made-up notifications in the style of each kind of app. */
class AlertTextTest {
    private fun upi(title: String, text: String = "") = AlertText.read(AppKind.UPI, title, text)?.parsed
    private fun check(amount: Double, type: TxnType, who: String, title: String, text: String = "") {
        val p = upi(title, text)
        assertNotNull("$title / $text", p)
        assertEquals(amount, p!!.amount, 0.001); assertEquals(type, p.type); assertEquals(who, p.merchant)
    }

    @Test fun moneySent() {
        check(50.0, TxnType.EXPENSE, "Ravi Snack Stall", "Payment successful", "₹50 paid to RAVI SNACK STALL")
        check(120.0, TxnType.EXPENSE, "Asha Rao", "You paid ₹120.00 to Asha Rao", "Tap to see details")
        check(1250.5, TxnType.EXPENSE, "City Mart", "Payment of ₹1,250.50 to City Mart successful")
        check(99.0, TxnType.EXPENSE, "Corner Shop", "Sent Rs.99 to Corner Shop using UPI")
        check(75.0, TxnType.EXPENSE, "Asha Rao", "₹75 sent successfully to Asha Rao", "From your bank account")
    }

    @Test fun moneyReceived() {
        check(300.0, TxnType.INCOME, "Asha Rao", "Asha Rao paid you ₹300.00", "Paid via UPI")
        check(300.0, TxnType.INCOME, "Asha Rao", "Asha Rao", "paid you ₹300")
        check(40.0, TxnType.INCOME, "Asha Rao", "Money received", "You've received ₹40 from Asha Rao")
        check(40.0, TxnType.INCOME, "Asha Rao", "₹40 received from asha rao")
        check(40.0, TxnType.INCOME, "Asha Rao", "Received ₹40 from Asha Rao in your bank account")
    }

    @Test fun notPayments() {
        for ((t, b) in listOf(
            "Asha Rao requested ₹300" to "Pay now", "Payment failed" to "₹50 to Ravi Tea Stall", "Your payment of ₹50 to Ravi is pending" to "",
            "You won ₹20 cashback!" to "₹20 received from PhonePe", "Electricity bill due" to "₹900 to be paid to City Power", "Pay ₹1 to Asha Rao" to "",
            "Get up to ₹500" to "when ₹100 is sent to a friend", "₹499 will be debited tomorrow" to "Autopay", "Happy Diwali" to "Send gifts", "" to "",
        )) assertNull("$t / $b", upi(t, b))
    }

    @Test fun cardBillThroughAUpiAppIsNotSpending() {
        val p = upi("Payment successful", "Payment of ₹5,000 received towards your HDFC Bank Credit Card ending 4321")
        if (p != null) assertEquals(SmsKind.CARD_PAYMENT, p.kind)
    }

    @Test fun bankAppNeedsAnAccountOrReference() {
        val a = AlertText.read(AppKind.BANK, "Transaction alert", "Rs.45.00 debited from A/c XX7777 on 10-12-26 to RAVI TEA. UPI Ref 100000000001. Not you? Call 1800")!!
        assertEquals(45.0, a.parsed.amount, 0.001); assertEquals("7777", a.parsed.last4); assertFalse("1800" in a.text)
        assertNull(AlertText.read(AppKind.BANK, "Big sale", "Rs.500 credited when you spend today"))
        assertNull(AlertText.read(AppKind.BANK, "OTP", "123456 is your OTP for Rs.500 at SHOP"))
    }

    @Test fun bankEmailInAMailApp() {
        val text = "You have done a UPI txn. Check details!\nDear Customer, Rs.40.00 has been debited from account 7777 to VPA q1@ybl RAVI STORES on 10-12-26. Your UPI transaction reference number is 100000000001."
        val a = AlertText.read(AppKind.MAIL, "HDFC Bank InstaAlerts", text)!!
        assertEquals("Ravi Stores", a.parsed.merchant); assertEquals("7777", a.parsed.last4); assertEquals("HDFC Bank InstaAlerts", a.sender)
        assertNull(AlertText.read(AppKind.MAIL, "Asha Rao", text))
        assertNull(AlertText.read(AppKind.MAIL, "HDFC Bank", "Your account statement\nRs.40 debited from account 7777"))
    }

    @Test fun aTextCutShortBeforeTheAmountIsNotGuessed() = assertNull(AlertText.read(AppKind.MAIL, "Axis Bank Alerts", "Debit transaction alert\nDear Customer, thank you for banking with us. Your account…"))

    @Test fun hugeOrOddTextIsHarmless() {
        for (k in AppKind.entries) for (s in listOf("₹".repeat(50_000), "Rs.1 paid to ".repeat(5_000), "a ".repeat(50_000), "HDFC Rs. 1 debited \u0000\u202e", "₹999999999999999999999 paid to X")) AlertText.read(k, s, s)
    }
}
