package com.kharcha.app.money

import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Bill
import com.kharcha.app.data.Frequency
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.util.Fmt

/** One share of the salary. [done] once that much has been moved there; [bill] when it is also a scheduled transfer. */
class Share(val to: Account, val amount: Double, val done: Boolean, val bill: Bill?, /** In the same bank account, so no SMS will report it. */ val sameBank: Boolean,
    /** Where to record it from: the salary's account, or the pot's own bank account once the money has arrived there. */ val from: Account)

class Split(val salary: Txn, val from: Account, val shares: List<Share>, /** Where the amounts come from. */ val basis: Basis, /** Every account that could get a share. */ val targets: List<Account>) {
    enum class Basis { PLAN, SCHEDULED, LAST_MONTH, NONE }
    val left: Double get() = salary.amount - shares.sumOf { it.amount }
    val open: Boolean get() = shares.isEmpty() || shares.any { !it.done }
}

/** Suggests how to divide a salary that has just arrived. It only suggests: moving the money is up to the user. */
object SalarySplit {
    const val DAYS = 10L

    /** [plan] is the user's own division (account uid -> amount). Without one: their scheduled transfers, else what they moved last month. */
    fun suggest(b: Books, plan: Map<String, Double>): Split? {
        val salary = b.mySalary ?: return null
        if (Fmt.toDate(salary.timestamp).isBefore(b.today.minusDays(DAYS))) return null
        val from = b.byId[salary.accountId] ?: return null
        val targets = b.live.filter { it.id != from.id && it.type != AccountType.CREDIT_CARD && it.type != AccountType.CASH }
        val ids = targets.map { it.id }.toSet()
        val scheduled = b.bills.filter { it.active && it.type == TxnType.TRANSFER && it.frequency == Frequency.MONTHLY && it.toAccountId in ids }
        val month = Fmt.millis(Fmt.toDate(salary.timestamp).minusMonths(1))
        val moved = { since: Long, until: Long -> b.txns.filter { it.type == TxnType.TRANSFER && it.toAccountId in ids && it.timestamp in since until until }.groupBy { it.toAccountId!! }.mapValues { (_, l) -> l.sumOf { it.amount } } }
        val planned = targets.filter { (plan[it.uid] ?: 0.0) > 0 }.associate { it.id to plan.getValue(it.uid) }
        val (amounts, basis) = when {
            planned.isNotEmpty() -> planned to Split.Basis.PLAN
            scheduled.isNotEmpty() -> scheduled.groupBy { it.toAccountId!! }.mapValues { (_, l) -> l.sumOf { it.amount } } to Split.Basis.SCHEDULED
            else -> moved(month, salary.timestamp).let { it to if (it.isEmpty()) Split.Basis.NONE else Split.Basis.LAST_MONTH }
        }
        val since = moved(salary.timestamp, Long.MAX_VALUE)
        // An SMS says the money reached the bank, not which pot it is for: it waits in the bank's main account until put in one.
        fun waiting(main: Long) = (since[main] ?: 0.0) - b.txns.filter { it.type == TxnType.TRANSFER && it.accountId == main && it.toAccountId != null && b.root(it.toAccountId) == main && it.timestamp >= salary.timestamp }.sumOf { it.amount }
        return Split(salary, from, targets.filter { it.id in amounts }.map { a ->
            val amount = amounts.getValue(a.id)
            Share(a, amount, (since[a.id] ?: 0.0) >= amount - 1, scheduled.singleOrNull { it.toAccountId == a.id }, b.root(a.id) == b.root(from.id),
                from = b.byId[b.root(a.id)]?.takeIf { it.id != a.id && it.id != from.id && b.root(from.id) != it.id && waiting(it.id) >= amount - 1 } ?: from)
        }, basis, targets)
    }
}
