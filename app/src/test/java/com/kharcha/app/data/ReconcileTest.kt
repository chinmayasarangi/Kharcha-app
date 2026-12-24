package com.kharcha.app.data

import com.kharcha.app.sms.SmsParser
import org.junit.Assert.*
import org.junit.Test

class ReconcileTest {
    @Test fun readsBalanceFromCommonFormats() {
        assertEquals(12345.67, SmsParser.balance("Rs.500 debited from A/c XX1234. Avl bal Rs.12,345.67.")!!, 0.001)
        assertEquals(5000.0, SmsParser.balance("Debited INR 20. Avl Bal: INR 5000")!!, 0.001)
        assertEquals(1000.0, SmsParser.balance("Available Balance is Rs. 1,000.00 as of today")!!, 0.001)
        assertNull(SmsParser.balance("Rs.500 spent on card XX1234. Avl limit Rs.40,000"))
    }

    private val main = Account(id = 1, uid = "m", name = "Main", openingBalance = 1000.0)
    private val pot = Account(id = 2, uid = "p", name = "Pot", openingBalance = 500.0, parentUid = "m")
    private fun t(ts: Long, type: TxnType, amt: Double, acc: Long, to: Long? = null) =
        Txn(timestamp = ts, type = type, amount = amt, accountId = acc, toAccountId = to)

    @Test fun sumsMainAndPotsUpToTheReportedTime() {
        val txns = listOf(
            t(10, TxnType.EXPENSE, 100.0, 2), t(20, TxnType.INCOME, 50.0, 1),
            t(30, TxnType.TRANSFER, 200.0, 1, 2),            // moves between main and pot: no net change
            t(99, TxnType.EXPENSE, 700.0, 1),                // after the bank's figure: not counted
        )
        val c = Reconcile.check(main, listOf(main, pot), txns, BankBalances.Reported(1450.0, 50))
        assertEquals(1450.0, c.app, 0.001)
        assertTrue(c.matches)
        assertEquals(-3.0, Reconcile.check(main, listOf(main, pot), txns, BankBalances.Reported(1447.0, 50)).diff, 0.001)
    }

    @Test fun rootOfPotIsItsMainAccount() {
        assertEquals("m", Reconcile.root(pot, listOf(main, pot)).uid)
        assertEquals("m", Reconcile.root(main, listOf(main, pot)).uid)
    }
}
