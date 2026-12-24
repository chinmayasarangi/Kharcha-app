package com.kharcha.app.sms

import com.kharcha.app.data.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Merchant names from the SMS layouts Indian banks use. Every message here is made up. */
class UpiMerchantTest {
    private fun m(body: String) = SmsParser.parse(body)!!.merchant

    @Test fun axisUpiMerchantAndPerson() {
        assertEquals("Hill View Fee", m("INR 99.00 debited A/c no. XX1111 10-12-26, 10:00:00 UPI/P2M/123456789012/Hill View Fee Not you? SMS BLOCKUPI Cust ID to 919999999999 Axis Bank"))
        assertEquals("Ravi Kumar", m("INR 250.00 debited A/c no. XX1111 10-12-26, 10:00:00 UPI/P2A/123456789012/RAVI KUMAR Not you? SMS BLOCKUPI Cust ID to 919999999999 Axis Bank"))
    }

    @Test fun axisIncomingUpiNamesTheSender() {
        val p = SmsParser.parse("INR 5000.00 credited A/c no. XX1111 10-12-26, 10:00:00 IST UPI/P2A/123456789012/ASHA RAO/SBIN/Rent - Axis Bank")!!
        assertEquals(TxnType.INCOME, p.type); assertEquals("Asha RAO", p.merchant)
    }

    @Test fun axisDebitWithMerchantBeforeTheDate() {
        assertEquals("Blinkit", m("INR 450.00 debited from A/c no. XX111111 on Blinkit 10-12-2026 10:00:00 IST. Avl bal: INR 9999.00. Not you? SMS BLOCKCARD XX2222 to +919999999999 - Axis Bank"))
    }

    @Test fun cardNamesWithStarsAndStoreNumbers() {
        assertEquals("Raz*foodhub", m("HSBC Credit Card xx1111 used at RAZ*FOODHUB for INR 99.00 on 10/12/26. Avl limit INR 100000.00; due INR 0.00. Call +919999999999 to report fraud."))
        assertEquals("1234 Dmart Lakeside", m("HSBC Credit Card xx1111 used at 1234 DMART Lakeside for INR 999.00 on 10/12/26. Avl limit INR 100000.00. Call +919999999999 to report fraud."))
        assertEquals("Streamly* Music SUB", m("Transaction Successful! INR 999.00 spent on your IDFC FIRST Bank Credit Card ending XX1111 at STREAMLY* MUSIC SUB on 10 DEC 2026 at 10:00 PM Avbl Limit: INR 100000 If not done by you, call 18001234567 for dispute"))
    }

    @Test fun iciciAndAxisCardLayouts() {
        assertEquals("Amazon PAY IN E", m("INR 999.00 spent using ICICI Bank Card XX1111 on 10-Dec-26 on AMAZON PAY IN E. Avl Limit: INR 9,99,999.99. If not you, call 18001234/SMS BLOCK 1111 to 9999999999."))
        assertEquals("Flipkart", m("Spent INR 99999 Axis Bank Card no. XX1111 10-12-26 10:00:00 IST Flipkart Avl Limit: INR 999999 Not you? SMS BLOCK 1111 to 919999999999"))
    }

    @Test fun vpaAfterTowardsAndTheKotakAtSign() {
        assertEquals("Swiggy", m("A/C *XX1111 debited by Rs 99.00 towards swiggy@ybl. RRN:123456789012. Avl Bal:9999.00. Not you? Call 99999999999 - IndusInd bank"))
        assertEquals("Teastall", m("Sent Rs.20.00 from Kotak Bank AC X1111 to teastall¡ybl on 10-12-26.UPI Ref 123456789012. Not you, https://kotak.com/KBANKT/Fraud"))
    }

    @Test fun hsbcPaidTo() {
        assertEquals("Chai Point FD", m("INR 99.00 is paid from HSBC account XXXXXX1111 to Chai Point FD on 10-Dec-26 with ref 123456789012. If this is not done by you, call 99999999999 to report."))
    }

    @Test fun billsAndOrders() {
        assertEquals("City Power Board", m("Bill Paid: City Power Board Bill 123456789012 of Rs. 99.00 paid on 10-Dec-2026 from HDFC Bank Credit Card xxXXXXXXXXXXXX1111 via SmartPay.  Ref:ABCDE999AD9999999999"))
        assertEquals("Swiggy", m("Payment Confirmed! Your Swiggy Order #123456789012345 of Rs. 399.0 was successfully paid on 10/12/2026 at 10:00 PM. Txn ID: 123456789012345. Enjoy your order!"))
    }

    @Test fun promotionsAreNotTransactions() {
        assertNull(SmsParser.parse("Hey! ACME has sent a Cashback of Rs. 1000. Click on the link https://example.com/x to receive your Cashback amount. Powered by Cashfree"))
        assertNull(SmsParser.parse("INR 999.00 for Netflix will be deducted from Bank Credit Card XX1111 on 10/12/2026 basis standing instruction (SI)."))
    }

    @Test fun sendingToAnAccountNumber() {
        assertEquals("Transfer ••9999", m("IMPS INR 9,999.00 sent from HDFC Bank A/c XX1111 on 10-12-26 To A/c xxxxxxxxxx9999 Ref-123456789012 Not you?Call 99999999999"))
    }
}
