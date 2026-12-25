package com.kharcha.app.sms

import com.kharcha.app.data.Duplicates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two SMS of a NEFT between the user's own accounts. Made-up data. */
class BankTransferSmsTest {
    private val out = "UPDATE: INR 27,000.00 debited from HDFC Bank XX1111 on 25-DEC-26. Info: NEFT Dr-UTIB0000001-RAVI KUMAR-SAMPLE - MUM-HDFCH00000012345-NET BANKING SI -school. Avl bal:INR 9,595.41"
    private val into = "INR 27000.00 credited to Axis Bank A/c XX2222 on 25-12-26 at 02:42:54 IST. Ref: NEFT/HDFCH00000012345/RAVI.View bal: https://example.test/x"

    @Test fun readsTheAccountAndWhoWasPaid() {
        val p = SmsParser.parse(out)!!
        assertEquals("1111", p.last4); assertEquals("Ravi Kumar", p.merchant); assertEquals("2222", SmsParser.parse(into)!!.last4)
    }
    @Test fun bothCarryOneReference() {
        assertEquals(setOf("HDFCH00000012345"), Duplicates.transferRefs(out)); assertEquals(Duplicates.transferRefs(out), Duplicates.transferRefs(into))
        assertTrue(Duplicates.transferRefs("Rs 5 debited from A/c XXXXXX12345678 to UTIB0000001").isEmpty())
    }
}
