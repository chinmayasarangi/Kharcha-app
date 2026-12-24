package com.kharcha.app.money

import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Bill
import com.kharcha.app.data.Cards
import com.kharcha.app.data.Category
import com.kharcha.app.data.Frequency
import com.kharcha.app.data.Loan
import com.kharcha.app.data.LoanMath
import com.kharcha.app.data.Reconcile
import com.kharcha.app.data.Repository
import com.kharcha.app.data.Seed
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.util.Fmt
import com.kharcha.app.util.Period
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.floor

/** Everything the money features work from, read once. */
class Books(
    val accounts: List<Account>, val txns: List<Txn>, val categories: List<Category>, val bills: List<Bill>, val loans: List<Loan>,
    /** [com.kharcha.app.data.Person.uid] of this phone's owner. */
    val me: String, val monthStartDay: Int, val today: LocalDate,
) {
    val byId: Map<Long, Account> = accounts.associateBy { it.id }
    val live: List<Account> = accounts.filter { !it.archived }
    /** Balance of every account by itself (a main account without its pots). */
    val balances: Map<Long, Double> by lazy {
        val m = accounts.associateTo(HashMap()) { it.id to it.openingBalance }
        for (t in txns) {
            m.merge(t.accountId, if (t.type == TxnType.INCOME) t.amount else -t.amount, Double::plus)
            if (t.type == TxnType.TRANSFER && t.toAccountId != null) m.merge(t.toAccountId, t.amount, Double::plus)
        }
        m
    }
    /** No balance entered and nothing recorded anywhere, as on a new phone or after starting fresh. */
    val nothingEntered: Boolean get() = txns.isEmpty() && accounts.all { it.openingBalance == 0.0 }
    fun isCard(id: Long?) = id != null && byId[id]?.type == AccountType.CREDIT_CARD
    /** The real bank account an account's money sits in. */
    fun root(id: Long): Long = byId[id]?.let { Reconcile.root(it, accounts).id } ?: id
    val defaultAccount: Long? get() = (live.firstOrNull { it.name == Seed.DEFAULT_EXPENSE_ACCOUNT }
        ?: live.firstOrNull { it.type == AccountType.BANK } ?: live.firstOrNull())?.id

    /** Each earner's latest salary, this phone's owner first. */
    val salaries: List<Txn> by lazy {
        val cats = categories.filter { it.parentId == null && it.type == TxnType.INCOME && it.name.equals("Salary", true) }.map { it.id }.toSet()
        val since = Fmt.millis(today.minusDays(62))
        txns.filter { it.type == TxnType.INCOME && it.categoryId in cats && it.timestamp >= since }
            .groupBy { it.owner.ifEmpty { me } }.values
            // A small extra in the Salary category (arrears, a claim) is not payday.
            .mapNotNull { l -> val top = l.maxOf { it.amount }; l.filter { it.amount >= top / 2 }.maxByOrNull { it.timestamp } }
            .sortedBy { it.owner.isNotEmpty() && it.owner != me }
    }
    val mySalary: Txn? get() = salaries.firstOrNull()?.takeIf { it.owner.isEmpty() || it.owner == me }

    fun nextPayday(salary: Txn): LocalDate {
        var d = Fmt.toDate(salary.timestamp).plusMonths(1)
        // A few days late still means any day now.
        if (!d.isAfter(today) && !d.isBefore(today.minusDays(5))) return today.plusDays(1)
        while (!d.isAfter(today)) d = d.plusMonths(1)
        return d
    }
}

/** Money expected to move on [day]. [from] and [to] are account ids; null is the world outside. */
class Planned(val day: LocalDate, val name: String, val amount: Double, val kind: Kind, val from: Long?, val to: Long?) {
    enum class Kind { BILL, EMI, CARD, REGULAR, TRANSFER, INCOME, SALARY }
}

/** What can be spent without touching money that is spoken for. */
class Safe(
    val perDay: Double, val total: Double, val days: Int, val until: LocalDate, val untilSalary: Boolean,
    val available: Double, val setAside: Double, val counted: Set<Long>, val upcoming: List<Planned>,
    /** Counted bank accounts that are below zero in the app. Their real balance isn't known, so neither is what is safe. */
    val wrong: List<Account>,
)

/** An account that may not hold enough on [day]. [certain]: even without everyday spending. */
class Shortfall(val day: LocalDate, val account: Account, val short: Double, val cause: Planned?, val certain: Boolean, val moveFrom: Account?)

/** [total] is the expected closing balance of all bank accounts and cash for each day from today. */
class Outlook(
    val days: List<LocalDate>, val total: List<Double>, val low: List<Pair<Account, Pair<LocalDate, Double>>>,
    val shortfalls: List<Shortfall>, val planned: List<Planned>, val everyday: Double,
    /** Below zero already: the app doesn't know their real balance, so nothing can be predicted. */
    val unknown: List<Account>,
    /** Something is due from them, but they have no balance and no transactions yet: not entered, rather than empty. */
    val notEntered: List<Account>,
)

object Forecast {
    const val DAYS = 35

    /** Bills, EMIs, card dues, regular payments and salaries from today up to (not including) [until]. Late ones count as today. */
    fun planned(b: Books, regulars: List<Regular>, until: LocalDate): List<Planned> {
        val out = ArrayList<Planned>()
        val today = b.today
        fun day(d: LocalDate) = if (d.isBefore(today)) today else d
        // Paid from the bank's app and found by SMS, but not ticked off here: it must not be counted again.
        fun alreadyPaid(bill: Bill, due: LocalDate): Boolean = !due.isAfter(today.plusDays(7)) && b.txns.any {
            it.type == bill.type && it.billId == null && abs(it.amount - bill.amount) <= 1.0 && Fmt.toDate(it.timestamp).let { d -> !d.isBefore(due.minusDays(7)) && !d.isAfter(today) }
        }
        for (bill in b.bills.filter { it.active }) {
            // Paid by card, or paying a card: both are part of the card's own bill.
            if (b.isCard(bill.accountId) || b.isCard(bill.toAccountId)) continue
            var due = bill.nextDue
            var guard = 0
            while (due < until.toEpochDay() && guard++ < 600) {
                val d = LocalDate.ofEpochDay(due)
                // The next one has come round as well: this one was paid without being ticked off, or dropped. Only the latest one can still be owed.
                val stale = bill.frequency != Frequency.ONCE && Repository.nextDue(due, bill.frequency) <= today.toEpochDay()
                if (!stale && !alreadyPaid(bill, d)) out += when (bill.type) {
                    TxnType.EXPENSE -> Planned(day(d), bill.name, bill.amount, Planned.Kind.BILL, bill.accountId, null)
                    TxnType.INCOME -> Planned(day(d), bill.name, bill.amount, Planned.Kind.INCOME, null, bill.accountId)
                    TxnType.TRANSFER -> Planned(day(d), bill.name, bill.amount, Planned.Kind.TRANSFER, bill.accountId, bill.toAccountId)
                }
                if (bill.frequency == Frequency.ONCE) break
                due = Repository.nextDue(due, bill.frequency)
            }
        }
        for (l in b.loans.filter { it.active && !b.isCard(it.accountId) }) {
            val paid = l.paidBefore + b.txns.count { it.loanUid.isNotEmpty() && it.loanUid == l.uid && it.amount > 0 }
            LoanMath.schedule(l).drop(paid).takeWhile { it.due.isBefore(until) }.forEach { out += Planned(day(it.due), "${l.name} EMI", it.emi, Planned.Kind.EMI, l.accountId, null) }
        }
        for (g in Cards.groups(b.accounts)) {
            val s = Cards.status(g, b.txns, today)
            val payer = b.txns.filter { it.type == TxnType.TRANSFER && it.toAccountId in g.ids && !b.isCard(it.accountId) }.maxByOrNull { it.timestamp }?.accountId ?: b.defaultAccount
            val due = s.dueDate ?: today
            if (s.dueNow >= 1 && due.isBefore(until)) out += Planned(day(due), "${g.main.name} bill", s.dueNow, Planned.Kind.CARD, payer, g.main.id)
            // What has been spent since goes on the next bill.
            val next = s.statementDate?.let { st -> s.dueDate?.let { st.plusMonths(1).plusDays(it.toEpochDay() - st.toEpochDay()) } }
            if (s.unbilled >= 1 && next != null && next.isBefore(until)) out += Planned(day(next), "${g.main.name} next bill", s.unbilled, Planned.Kind.CARD, payer, g.main.id)
        }
        for (r in regulars.filter { !it.cancelled && !b.isCard(it.last.accountId) }) {
            val key = Repository.merchantKey(r.name)
            if (b.bills.any { it.active && (Repository.sameMerchant(Repository.merchantKey(it.name), key) || (abs(it.amount - r.amount) <= 1 && abs(it.nextDue - r.next.toEpochDay()) <= 5)) }) continue
            var d = r.next
            while (d.isBefore(until)) {
                out += Planned(day(d), r.name, r.amount, Planned.Kind.REGULAR, r.last.accountId, null)
                d = LocalDate.ofEpochDay(Repository.nextDue(d.toEpochDay(), r.every))
            }
        }
        for (s in b.salaries) {
            var d = b.nextPayday(s)
            while (d.isBefore(until)) { out += Planned(d, "Salary", s.amount, Planned.Kind.SALARY, null, s.accountId); d = d.plusMonths(1) }
        }
        return out.sortedWith(compareBy({ it.day }, { it.from == null }))
    }

    /** Counted unless the user chooses otherwise: bank accounts and cash, but not pots, except the pots everyday money is kept in. */
    fun defaultCounted(accounts: List<Account>): Set<Long> = accounts.filter {
        !it.archived && it.includeInTotal && (it.type == AccountType.BANK || it.type == AccountType.CASH) &&
            (it.parentUid.isEmpty() || it.name == Seed.DEFAULT_EXPENSE_ACCOUNT || it.name == Seed.DEFAULT_INCOME_ACCOUNT)
    }.map { it.id }.toSet()

    /** Money in a real bank account with all its pots. Archived pots still hold their money, so they count too. */
    private fun whole(b: Books, root: Long) = b.accounts.filter { b.root(it.id) == root }.sumOf { b.balances[it.id] ?: 0.0 }
    private fun belowZero(b: Books) = b.live.filter { b.root(it.id) == it.id && it.type == AccountType.BANK && whole(b, it.id) < 0 }

    /**
     * The lowest the counted money gets before the next payday, once everything planned is paid. Taking the lowest point, not the
     * end, keeps a bill on the 3rd covered even when other money comes in on the 5th.
     */
    fun safe(b: Books, regulars: List<Regular>, chosen: Set<String>?): Safe {
        val counted = if (chosen == null) defaultCounted(b.accounts) else b.live.filter { it.uid in chosen && it.type != AccountType.CREDIT_CARD }.map { it.id }.toSet()
        val salary = b.mySalary
        val until = salary?.let(b::nextPayday) ?: Period.current(b.monthStartDay, b.today).endExclusive
        // A salary is only a guess until it arrives, so it is never counted as safe.
        val all = planned(b, regulars, until).filter { it.kind != Planned.Kind.SALARY }
        val touching = all.filter { (it.from in counted) != (it.to in counted) }
        val available = counted.sumOf { b.balances[it] ?: 0.0 }
        var bal = available; var low = available
        for (p in touching) { bal += if (p.from in counted) -p.amount else p.amount; low = minOf(low, bal) }
        val days = (until.toEpochDay() - b.today.toEpochDay()).toInt().coerceAtLeast(1)
        return Safe(
            perDay = if (low > 0) floor(low / days) else 0.0, total = low, days = days, until = until, untilSalary = salary != null, available = available,
            setAside = b.live.filter { it.id !in counted && it.type != AccountType.CREDIT_CARD }.sumOf { (b.balances[it.id] ?: 0.0).coerceAtLeast(0.0) },
            counted = counted, upcoming = touching, wrong = belowZero(b).filter { r -> counted.any { b.root(it) == r.id } },
        )
    }

    /** Usual spending per day from each real account: the last 60 days without bills, EMIs, regular payments and the largest one-offs. */
    fun everyday(b: Books, regulars: List<Regular>): Map<Long, Double> {
        val keys = regulars.map { it.key.substringBefore('#') }.toSet()
        val from = b.today.minusDays(60)
        val list = b.txns.filter {
            it.type == TxnType.EXPENSE && it.amount > 0 && it.loanUid.isEmpty() && it.billId == null && !b.isCard(it.accountId) &&
                Fmt.toDate(it.timestamp).let { d -> !d.isBefore(from) && d.isBefore(b.today) } && Repository.merchantKey(it.merchant) !in keys
        }
        if (list.isEmpty()) return emptyMap()
        val span = (b.today.toEpochDay() - list.minOf { Fmt.toDate(it.timestamp).toEpochDay() }).coerceIn(14, 60)
        val cap = if (list.size < 20) Double.MAX_VALUE else list.map { it.amount }.sorted()[(list.size * 95) / 100]
        return list.filter { it.amount <= cap }.groupBy { b.root(it.accountId) }.mapValues { (_, l) -> l.sumOf { it.amount } / span }
    }

    fun outlook(b: Books, regulars: List<Regular>, horizon: Int = DAYS): Outlook {
        val until = b.today.plusDays(horizon.toLong())
        val planned = planned(b, regulars, until)
        val roots = b.live.filter { b.root(it.id) == it.id && it.includeInTotal && (it.type == AccountType.BANK || it.type == AccountType.CASH) }
        val start = roots.associate { it.id to whole(b, it.id) }
        val unknown = belowZero(b).filter { it in roots }
        val touched = b.txns.flatMapTo(HashSet()) { t -> listOfNotNull(t.accountId, t.toAccountId).map(b::root) }
        val notEntered = roots.filter { r ->
            r.id !in touched && b.accounts.none { b.root(it.id) == r.id && it.openingBalance != 0.0 } && planned.any { p -> p.from != null && b.root(p.from) == r.id }
        }
        val known = roots - unknown.toSet() - notEntered.toSet()
        val daily = everyday(b, regulars)
        val days = (0 until horizon).map { b.today.plusDays(it.toLong()) }
        val byDay = planned.groupBy { it.day }
        fun series(root: Long, withEveryday: Boolean): List<Double> {
            var bal = start.getValue(root)
            return days.mapIndexed { i, d ->
                byDay[d].orEmpty().forEach { p ->
                    if (p.from != null && b.root(p.from) == root) bal -= p.amount
                    if (p.to != null && b.root(p.to) == root) bal += p.amount
                }
                if (withEveryday && i > 0) bal -= daily[root] ?: 0.0
                bal
            }
        }
        val likely = known.associate { it.id to series(it.id, true) }
        val fixed = known.associate { it.id to series(it.id, false) }
        val shortfalls = known.filter { it.type == AccountType.BANK }.mapNotNull { a ->
            val sure = fixed.getValue(a.id).indexOfFirst { it < -0.5 }
            val maybe = likely.getValue(a.id).indexOfFirst { it < -0.5 }
            if (sure < 0 && maybe < 0) return@mapNotNull null
            // Everyday spending can empty it earlier; the planned payment that can't be met is what matters.
            val i = if (sure >= 0) sure else maybe
            val short = -(if (sure >= 0) fixed else likely).getValue(a.id)[i]
            val helper = known.filter { it.id != a.id && it.type == AccountType.BANK }.map { it to likely.getValue(it.id).min() }.filter { it.second >= short }.maxByOrNull { it.second }?.first
            Shortfall(days[i], a, short, byDay[days[i]].orEmpty().filter { p -> p.from != null && b.root(p.from) == a.id }.maxByOrNull { it.amount }, sure >= 0, helper)
        }.sortedBy { it.day }
        // A transfer out of an account that is left out only moves money: it must not look like new money in the total.
        val ids = known.map { it.id }.toSet()
        val left = roots.map { it.id }.toSet() - ids
        fun moved(d: LocalDate) = byDay[d].orEmpty().filter { p -> p.from != null && p.to != null && b.root(p.from) in left && b.root(p.to) in ids }.sumOf { it.amount }
        var fromLeft = 0.0
        val total = days.indices.map { i -> fromLeft += moved(days[i]); likely.values.sumOf { it[i] } - fromLeft }
        return Outlook(
            days, total,
            known.map { a -> val s = likely.getValue(a.id); val i = s.indices.minBy { s[it] }; a to (days[i] to s[i]) },
            shortfalls, planned, known.sumOf { daily[it.id] ?: 0.0 }, unknown, notEntered,
        )
    }
}
