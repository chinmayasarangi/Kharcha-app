package com.kharcha.app.ui

import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import org.junit.Assert.assertEquals
import org.junit.Test

/** Lists show an expense and its reimbursements as one row. */
class FoldReimbursementsTest {
    private fun exp(id: Long, amount: Double, uid: String = "e$id", reimburses: String = "") =
        Txn(id = id, uid = uid, type = TxnType.EXPENSE, amount = amount, categoryId = 1, accountId = 1, timestamp = id, reimburses = reimburses)

    @Test fun reimbursementFoldsIntoItsExpense() {
        val trip = exp(1, 5_000.0)
        val back = exp(2, -4_000.0, reimburses = "e1")
        val rows = Lookup.fold(listOf(back, trip))
        assertEquals(listOf(trip to 4_000.0), rows)
    }

    @Test fun severalReimbursementsAddUp() {
        val rows = Lookup.fold(listOf(exp(1, 3_000.0), exp(2, -1_000.0, reimburses = "e1"), exp(3, -500.0, reimburses = "e1")))
        assertEquals(1, rows.size)
        assertEquals(1_500.0, rows[0].first.amount - rows[0].second, 0.001)
    }

    @Test fun reimbursementForAnExpenseNotListedKeepsItsRow() {
        // e.g. repaid this month for something bought last month, or paid into another account.
        val back = exp(2, -4_000.0, reimburses = "e9")
        assertEquals(listOf(back to 0.0), Lookup.fold(listOf(back, exp(1, 100.0))).filter { it.first.id == 2L })
    }

    @Test fun refundsAndOtherRowsAreUntouched() {
        val refund = exp(3, -200.0)
        val income = Txn(id = 4, uid = "i4", type = TxnType.INCOME, amount = 900.0, categoryId = 2, accountId = 1, timestamp = 4)
        val list = listOf(exp(1, 500.0), refund, income)
        assertEquals(list.map { it to 0.0 }, Lookup.fold(list))
    }
}

class FoldSplitsTest {
    private fun part(id: Long, cat: Long, amt: Double, group: String = "g1", ts: Long = 1000) =
        com.kharcha.app.data.Txn(id = id, uid = "u$id", type = com.kharcha.app.data.TxnType.EXPENSE, amount = amt, categoryId = cat, accountId = 1, timestamp = ts, splitGroup = group)

    @org.junit.Test fun partsOfOneSplitShowAsOneRowWithTheWholeAmount() {
        val rows = Lookup.fold(listOf(part(3, 30, 50.0), part(2, 20, 30.0), part(1, 10, 20.0), part(9, 10, 99.0, group = "")))
        org.junit.Assert.assertEquals(2, rows.size)
        val merged = rows.first().first
        org.junit.Assert.assertEquals(100.0, merged.amount, 0.001)
        org.junit.Assert.assertNull(merged.categoryId)
        org.junit.Assert.assertEquals(99.0, rows.last().first.amount, 0.001)
    }

    @org.junit.Test fun categoryListsKeepEachPartOnItsOwn() {
        org.junit.Assert.assertEquals(3, Lookup.fold(listOf(part(1, 10, 20.0), part(2, 20, 30.0), part(3, 30, 50.0)), splits = false).size)
    }

    @org.junit.Test fun aLoneRemainingPartIsNotMerged() {
        val rows = Lookup.fold(listOf(part(1, 10, 20.0)))
        org.junit.Assert.assertEquals(10L, rows.single().first.categoryId)
        org.junit.Assert.assertEquals(20.0, rows.single().first.amount, 0.001)
    }
}
