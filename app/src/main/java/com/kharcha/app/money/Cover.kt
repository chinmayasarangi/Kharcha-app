package com.kharcha.app.money

import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Category
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.util.Fmt
import java.time.LocalDate
import kotlin.math.abs

/** Which pot pays for which category's spending, by credit card or straight from [payer]. Accounts and categories are given by uid. */
data class CoverPlan(
    /** The account that card bills and everyday payments are paid from. */
    val payer: String,
    /** Category -> pot. Blank: nothing to move, [payer] pays it itself. A sub-category that isn't here follows its main category. */
    val links: Map<String, String> = emptyMap(),
    /** Categories the user set by hand; a new suggestion leaves them alone. */
    val chosen: Set<String> = emptySet(),
    /** Spending counts from this moment. */
    val from: Long = 0,
)

/** What one category still needs from its pot. Below zero when more was moved than spent. */
class CoverPart(val key: String, val name: String, val amount: Double)

class CoverRow(val pot: Account, val need: Double, val parts: List<CoverPart>, val balance: Double) {
    val short: Double get() = (need - balance).coerceAtLeast(0.0)
}

/** One transfer to make in the bank's app: every pot of one bank account together. */
class CoverBank(val account: Account, val rows: List<CoverRow>) {
    val total: Double get() = Cover.round(rows.sumOf { it.need })
}

/** Amounts the user chose not to move: pot (uid) -> category -> amount. Nothing is recorded; they are only left off the list. */
data class CoverSkip(val id: String, val at: Long, val pots: Map<String, Map<String, Double>>) {
    val total: Double get() = Cover.round(pots.values.sumOf { it.values.sum() })
}

/** Transfers recorded together for one bank account. */
class CoverMove(val id: String, val parts: List<Txn>) {
    val total: Double get() = Cover.round(parts.sumOf { it.amount })
    val timestamp: Long get() = parts.first().timestamp
}

class Cover(
    /** Null when the account that pays the bills is gone. */
    val payer: Account?, val banks: List<CoverBank>,
    /** This month's spending that [payer] pays itself, and what has no category yet. */
    val directPayments: List<Txn>, val unsortedPayments: List<Txn>,
    /** Main categories whose pot was deleted or archived. */
    val lostPot: List<Category>,
    /** Main categories added since the user last looked at the mapping. */
    val undecided: List<Category>,
    val moves: List<CoverMove>, val skips: List<CoverSkip>, val today: LocalDate,
) {
    val total: Double get() = round(banks.sumOf { it.total })
    val direct: Double get() = round(directPayments.sumOf { it.amount })
    val unsorted: Double get() = round(unsortedPayments.sumOf { it.amount })
    /** The last 7 days of the month, when it is time to move the money. */
    val time: Boolean get() = isTime(today)

    companion object {
        const val PREFIX = "cover:"
        fun round(v: Double) = Math.round(v * 100) / 100.0
        fun isTime(d: LocalDate) = d.dayOfMonth > d.lengthOfMonth() - 7
        fun isMove(t: Txn) = t.uid.startsWith(PREFIX)
        fun uid(move: String, n: Int) = "$PREFIX$move:$n"
        fun moveId(t: Txn) = t.uid.removePrefix(PREFIX).substringBeforeLast(':')
        fun moves(txns: List<Txn>) = txns.filter { isMove(it) && it.type == TxnType.TRANSFER }.groupBy(::moveId)
            .map { (id, l) -> CoverMove(id, l.sortedBy { it.uid }) }.sortedByDescending { it.timestamp }

        /** [ledger]: what each recorded transfer (uid) was for, by category. */
        fun of(b: Books, plan: CoverPlan, ledger: Map<String, Map<String, Double>>, skips: List<CoverSkip> = emptyList()): Cover {
            val cats = b.categories.associateBy { it.id }; val byUid = b.categories.associateBy { it.uid }
            val live = b.live.filter { it.type == AccountType.BANK }.associateBy { it.uid }
            // 1.6.0 suggested meal coupons too. They count as "no transfer".
            val wallets = b.live.filter { it.type == AccountType.WALLET }.map { it.uid }.toSet()
            val payer = live[plan.payer]
            fun mine(t: Txn) = t.owner.isEmpty() || t.owner == b.me
            val pays = pays(b, plan)
            fun key(t: Txn) = (cats[t.subCategoryId] ?: cats[t.categoryId])?.uid.orEmpty()
            fun link(key: String): String {
                val c = byUid[key] ?: return ""
                return plan.links[key] ?: c.parentId?.let { cats[it] }?.let { plan.links[it.uid] }.orEmpty()
            }
            fun pot(key: String): Account? = link(key).let { l -> if (l.isEmpty() || l == plan.payer) null else live[l] }

            val spent = b.txns.filter(pays)
            val left = LinkedHashMap<String, Double>()
            for (t in spent) left.merge(key(t), t.amount, Double::plus)
            val moves = moves(b.txns.filter(::mine)); val credit = HashMap<Long, Double>()
            for (t in moves.flatMap { it.parts }) {
                val what = ledger[t.uid]; val sum = what?.values?.sum() ?: 0.0
                // The amount may have been corrected since.
                if (what != null && abs(sum) >= 0.005) what.forEach { (k, v) -> left.merge(k, -v * t.amount / sum, Double::plus) }
                else credit.merge(t.accountId, t.amount, Double::plus)
            }
            for (s in skips) for (parts in s.pots.values) for ((k, v) in parts) left.merge(k, -v, Double::plus)
            val rows = left.entries.filter { abs(it.value) >= 0.005 }.mapNotNull { (k, v) -> pot(k)?.let { p -> p to CoverPart(k, byUid[k]?.name.orEmpty(), round(v)) } }
                .groupBy({ it.first.id }, { it.second }).map { (id, parts) ->
                    CoverRow(b.byId.getValue(id), round(parts.sumOf { it.amount } - (credit[id] ?: 0.0)), parts.sortedByDescending { it.amount }, b.balances[id] ?: 0.0)
                }.filter { it.need >= 1 }
            val banks = if (payer == null) emptyList() else rows.groupBy { b.root(it.pot.id) }
                .map { (root, l) -> CoverBank(b.byId.getValue(root), l.sortedByDescending { it.need }) }.sortedByDescending { it.total }

            val month = spent.filter { it.timestamp >= Fmt.millis(b.today.withDayOfMonth(1)) }
            val tops = b.categories.filter { it.parentId == null && it.type == TxnType.EXPENSE && !it.archived }
            return Cover(
                payer, banks,
                directPayments = month.filter { key(it).isNotEmpty() && pot(key(it)) == null }.sortedByDescending { it.timestamp },
                unsortedPayments = month.filter { key(it).isEmpty() }.sortedByDescending { it.timestamp },
                lostPot = tops.filter { c -> (listOf(c) + b.categories.filter { it.parentId == c.id }).any { s -> plan.links[s.uid].let { !it.isNullOrEmpty() && it !in live && it !in wallets } } },
                undecided = tops.filter { it.uid !in plan.links },
                moves = moves, skips = skips.sortedByDescending { it.at }, today = b.today,
            )
        }

        /** What [amount], moved for [row], was for. In proportion, so that moving a little more or less evens out next time. */
        fun share(row: CoverRow, amount: Double): Map<String, Double> {
            val sum = row.parts.sumOf { it.amount }
            return if (abs(sum) < 0.005) emptyMap() else row.parts.associate { it.key to it.amount * amount / sum }
        }

        /**
         * Which payments [plan] is about: by credit card, whose bill the payer pays later, or from the payer directly. An alert only
         * names the bank account the payer is in, so what was left there counts too. What was paid from a pot is settled already.
         */
        private fun pays(b: Books, plan: CoverPlan): (Txn) -> Boolean {
            val payer = b.live.firstOrNull { it.uid == plan.payer }?.id
            val direct = if (payer == null) emptySet() else setOf(payer, b.root(payer))
            return { t -> t.type == TxnType.EXPENSE && t.timestamp >= plan.from && (b.isCard(t.accountId) || t.accountId in direct) && (t.owner.isEmpty() || t.owner == b.me) }
        }

        /** The payments behind [row] since [plan] began, newest first. */
        fun payments(b: Books, plan: CoverPlan, row: CoverRow): List<Txn> {
            val keys = row.parts.map { it.key }.toSet(); val cats = b.categories.associateBy { it.id }
            return b.txns.filter(pays(b, plan)).filter { t -> (cats[t.subCategoryId] ?: cats[t.categoryId])?.uid in keys }.sortedByDescending { it.timestamp }
        }
    }
}
