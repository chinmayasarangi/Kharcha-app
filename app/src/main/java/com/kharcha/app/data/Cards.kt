package com.kharcha.app.data

import java.time.LocalDate
import java.time.ZoneId

/**
 * Credit cards that share one bill and one credit limit (an add-on card, or several cards on a shared limit).
 * [main] carries the limit, statement day and due day for the whole group; [cards] includes [main].
 */
data class CardGroup(val main: Account, val cards: List<Account>) {
    val isShared get() = cards.size > 1
    val ids get() = cards.map { it.id }.toSet()
}

/** Where a card (or card group) stands today. All amounts are positive rupees owed. */
data class CardStatus(
    val group: CardGroup,
    /** Everything owed right now, billed or not. */
    val outstanding: Double,
    /** Owed by each card in the group (spends minus payments made to that card). */
    val byCard: Map<Long, Double>,
    val limit: Double,
    /** Last statement date, or null when no statement day is set. */
    val statementDate: LocalDate?,
    /** The bill generated on [statementDate]. */
    val statementAmount: Double,
    /** Payments and refunds received since the statement, counted against the bill. */
    val paidSinceStatement: Double,
    /** Still to pay of the last bill. */
    val dueNow: Double,
    /** Next due date of the last bill (or of the month, when no statement day is set). */
    val dueDate: LocalDate?,
    /** Spent after the last statement; goes on the next bill. */
    val unbilled: Double,
) {
    val available get() = if (limit > 0) (limit - outstanding).coerceAtLeast(0.0) else 0.0
}

object Cards {

    /** Groups every credit card: cards linked to a main card go with it, the rest stand alone. */
    fun groups(accounts: List<Account>, includeArchived: Boolean = false): List<CardGroup> {
        val cards = accounts.filter { it.type == AccountType.CREDIT_CARD && (includeArchived || !it.archived) }
        val byUid = cards.associateBy { it.uid }
        val mainOf = { a: Account -> byUid[a.cardGroup]?.takeIf { it.cardGroup.isEmpty() && it.id != a.id } ?: a }
        return cards.groupBy { mainOf(it).id }.map { (mainId, list) ->
            val main = list.first { it.id == mainId }
            CardGroup(main, listOf(main) + list.filter { it.id != mainId })
        }
    }

    fun groupOf(accountId: Long, accounts: List<Account>): CardGroup? =
        groups(accounts, includeArchived = true).firstOrNull { accountId in it.ids }

    /** Effect of [t] on account [id]'s balance; matches the database's balance queries. */
    fun effect(t: Txn, id: Long): Double {
        var d = 0.0
        if (t.accountId == id) d += if (t.type == TxnType.INCOME) t.amount else -t.amount
        if (t.type == TxnType.TRANSFER && t.toAccountId == id) d += t.amount
        return d
    }

    /** Most recent date on or before [today] that falls on [day] of the month (short months use their last day). */
    fun lastOccurrence(day: Int, today: LocalDate): LocalDate {
        val thisMonth = today.withDayOfMonth(minOf(day, today.lengthOfMonth()))
        if (!thisMonth.isAfter(today)) return thisMonth
        val prev = today.minusMonths(1)
        return prev.withDayOfMonth(minOf(day, prev.lengthOfMonth()))
    }

    /** First date after [from] that falls on [day] of the month. */
    fun nextOccurrence(day: Int, from: LocalDate): LocalDate {
        val same = from.withDayOfMonth(minOf(day, from.lengthOfMonth()))
        if (same.isAfter(from)) return same
        val next = from.plusMonths(1)
        return next.withDayOfMonth(minOf(day, next.lengthOfMonth()))
    }

    fun status(group: CardGroup, txns: List<Txn>, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): CardStatus {
        val ids = group.ids
        val mine = txns.filter { it.accountId in ids || it.toAccountId in ids }
        // A transfer between two cards of the same group doesn't change what the group owes.
        val groupEffect = { t: Txn -> ids.sumOf { effect(t, it) } }

        val byCard = group.cards.associate { c -> c.id to -(c.openingBalance + mine.sumOf { effect(it, c.id) }) }
        val opening = group.cards.sumOf { it.openingBalance }
        val outstanding = (-(opening + mine.sumOf(groupEffect))).coerceAtLeast(0.0)

        val main = group.main
        val limit = main.creditLimit.takeIf { it > 0 } ?: group.cards.maxOf { it.creditLimit }
        val stmtDay = main.statementDay.takeIf { it > 0 } ?: group.cards.firstOrNull { it.statementDay > 0 }?.statementDay ?: 0
        val dueDay = main.dueDay.takeIf { it > 0 } ?: group.cards.firstOrNull { it.dueDay > 0 }?.dueDay ?: 0

        if (stmtDay == 0) {
            return CardStatus(
                group, outstanding, byCard, limit, null, 0.0, 0.0,
                dueNow = outstanding, dueDate = if (dueDay > 0) lastOrNextDue(dueDay, today) else null, unbilled = 0.0,
            )
        }

        val stmt = lastOccurrence(stmtDay, today)
        val cut = stmt.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val before = mine.filter { it.timestamp < cut }
        val after = mine.filter { it.timestamp >= cut }
        val billed = (-(opening + before.sumOf(groupEffect))).coerceAtLeast(0.0)
        // Money coming in to the group after the statement (bill payments, refunds) pays the bill off first.
        val credits = after.sumOf { groupEffect(it).coerceAtLeast(0.0) }
        val paid = minOf(credits, billed)
        val dueNow = billed - paid
        val dueDate = if (dueDay > 0) nextOccurrence(dueDay, stmt) else null
        return CardStatus(
            group, outstanding, byCard, limit, stmt, billed, paid, dueNow, dueDate,
            unbilled = (outstanding - dueNow).coerceAtLeast(0.0),
        )
    }

    /**
     * The card whose bill [amount] pays: the amount due, or everything owed, matches to within a rupee.
     * Only an answer when exactly one card group matches (two cards with the same bill can't be told apart).
     * [among] limits the search to the card the SMS named; [txns] should be what was recorded before the SMS.
     */
    fun billMatching(
        amount: Double, accounts: List<Account>, txns: List<Txn>, on: LocalDate,
        among: Long? = null, zone: ZoneId = ZoneId.systemDefault(),
    ): CardGroup? {
        if (amount < 1) return null
        val hits = groups(accounts)
            .filter { among == null || among in it.ids }
            .filter { g ->
                val s = status(g, txns, on, zone)
                listOf(s.dueNow, s.outstanding).any { owed -> owed >= 1 && kotlin.math.abs(owed - amount) <= BILL_MATCH_TOLERANCE }
            }
        return hits.singleOrNull()
    }

    /** Bills are often paid rounded to the rupee. */
    const val BILL_MATCH_TOLERANCE = 1.0

    /** Without a statement day, the due day this month (or next month once it has passed). */
    private fun lastOrNextDue(day: Int, today: LocalDate): LocalDate {
        val thisMonth = today.withDayOfMonth(minOf(day, today.lengthOfMonth()))
        return if (thisMonth.isBefore(today)) nextOccurrence(day, today) else thisMonth
    }
}
