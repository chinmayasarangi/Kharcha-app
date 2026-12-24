package com.kharcha.app.work

import com.kharcha.app.data.Category
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetAlertsTest {
    private val food = Category(id = 1, name = "Food", budget = 1000.0)
    private val fuel = Category(id = 2, name = "Fuel", budget = 500.0)
    private val none = Category(id = 3, name = "Misc", budget = 0.0)
    private val sub = Category(id = 4, name = "Eating out", parentId = 1, budget = 100.0)
    private val cats = listOf(food, fuel, none, sub)
    private fun spend(cat: Long, amt: Double, type: TxnType = TxnType.EXPENSE) = Txn(type = type, amount = amt, categoryId = cat, accountId = 1, timestamp = 0)

    @Test fun nothingBelowEightyPercent() {
        assertTrue(BudgetAlerts.due(cats, listOf(spend(1, 799.0)), emptySet(), 1).isEmpty())
    }

    @Test fun eightyAndOverAreSeparateLevels() {
        val at80 = BudgetAlerts.due(cats, listOf(spend(1, 800.0)), emptySet(), 1)
        assertEquals(listOf(80), at80.map { it.level })
        val over = BudgetAlerts.due(cats, listOf(spend(1, 1000.0)), emptySet(), 1)
        assertEquals(listOf(100), over.map { it.level })
    }

    @Test fun eachAlertIsShownOncePerCycle() {
        val shown = setOf(BudgetAlerts.key(1, 1, 80))
        assertTrue(BudgetAlerts.due(cats, listOf(spend(1, 850.0)), shown, 1).isEmpty())
        // Passing 100 after 80 still alerts; after 100 nothing more, and 80 is not repeated either.
        assertEquals(listOf(100), BudgetAlerts.due(cats, listOf(spend(1, 1100.0)), shown, 1).map { it.level })
        val both = shown + BudgetAlerts.key(1, 1, 100)
        assertTrue(BudgetAlerts.due(cats, listOf(spend(1, 1500.0)), both, 1).isEmpty())
        // A new cycle starts fresh.
        assertEquals(1, BudgetAlerts.due(cats, listOf(spend(1, 850.0)), shown, 2).size)
    }

    @Test fun refundsAndNonExpensesAndNoBudgetCategoriesAreIgnored() {
        val txns = listOf(spend(1, 900.0), spend(1, -200.0), spend(3, 5000.0), spend(2, 300.0, TxnType.INCOME))
        assertTrue(BudgetAlerts.due(cats, txns, emptySet(), 1).isEmpty())
    }

    @Test fun onlyTopLevelCategoriesAlert() {
        assertTrue(BudgetAlerts.due(cats, listOf(spend(4, 500.0)), emptySet(), 1).isEmpty())
    }
}
