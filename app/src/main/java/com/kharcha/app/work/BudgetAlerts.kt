package com.kharcha.app.work

import android.content.Context
import com.kharcha.app.KharchaApp
import com.kharcha.app.data.Category
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.util.Period
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Tells the user when a category's spending in this budget cycle reaches 80% of its budget and when it passes 100%.
 * Each alert is shown once per category per cycle, however many transactions follow.
 */
object BudgetAlerts {
    const val WARN_AT = 0.8

    class Alert(val category: Category, val level: Int, val spent: Double, val budget: Double)

    /** Alerts newly due. Passing 100% covers the 80% one too, so a jump straight over it gives one alert, not two. */
    fun due(categories: List<Category>, txns: List<Txn>, alreadyShown: Set<String>, cycle: Long): List<Alert> {
        val spentBy = txns.filter { it.type == TxnType.EXPENSE }.groupBy { it.categoryId }.mapValues { (_, l) -> l.sumOf { it.amount } }
        return categories.filter { it.parentId == null && it.type == TxnType.EXPENSE && !it.archived && it.budget > 0 }.mapNotNull { c ->
            val spent = spentBy[c.id] ?: 0.0
            val level = when {
                spent >= c.budget -> 100
                spent >= c.budget * WARN_AT -> 80
                else -> 0
            }
            if (level == 0 || key(c.id, cycle, level) in alreadyShown || (level == 80 && key(c.id, cycle, 100) in alreadyShown)) null
            else Alert(c, level, spent, c.budget)
        }
    }

    fun key(categoryId: Long, cycle: Long, level: Int) = "$categoryId:$cycle:$level"

    private val lock = Mutex()

    /** Checks this cycle's spending against the budgets and posts what is newly due. Safe to call often. */
    suspend fun check(app: KharchaApp) = lock.withLock {
        if (!app.prefs.current.budgetAlerts) return@withLock
        val period = Period.current(app.prefs.current.monthStartDay)
        val cycle = period.start.toEpochDay()
        val shown = app.getSharedPreferences("budget_alerts", Context.MODE_PRIVATE)
        // Keys from earlier cycles are no longer needed.
        val kept = shown.all.keys.filter { it.split(':').getOrNull(1) == cycle.toString() }.toSet()
        val categories = app.db.categories().all()
        val txns = app.db.txns().between(period.startMillis, period.endMillis)
        val alerts = due(categories, txns, kept, cycle)
        shown.edit().apply {
            shown.all.keys.filter { it !in kept }.forEach { remove(it) }
            alerts.forEach { a ->
                putBoolean(key(a.category.id, cycle, a.level), true)
                if (a.level == 100) putBoolean(key(a.category.id, cycle, 80), true)
            }
        }.apply()
        alerts.forEach { Notifier.budget(app, it.category, it.level, it.spent, it.budget) }
    }
}
