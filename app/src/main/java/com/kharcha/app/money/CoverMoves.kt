package com.kharcha.app.money

import com.kharcha.app.KharchaApp
import com.kharcha.app.data.Duplicates
import com.kharcha.app.data.Reconcile
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlin.math.abs

/**
 * Records money moved from pots to the account that paid for them, by card or directly. The bank reports the same transfer by SMS, as one
 * amount for all pots of a bank account, so what it reported is put together with what was recorded here, whichever came first.
 */
object CoverMoves {
    private const val HOUR = 3_600_000L
    const val WINDOW = 4 * 24 * HOUR
    private val lock = Mutex()

    /** The user moved [amounts] (one per row) out of [bank]. Nothing is recorded twice when tapped twice: the need is gone. */
    suspend fun moved(app: KharchaApp, cover: Cover, bank: CoverBank, amounts: List<Double>) = lock.withLock {
        val payer = cover.payer ?: return@withLock
        save(app, payer.id, bank.rows.zip(amounts).filter { it.second >= 0.01 }, System.currentTimeMillis())
        tidy(app)
    }

    /** The user won't move [rows] this time. Later spending is listed as usual. */
    fun ignore(app: KharchaApp, rows: List<CoverRow>) {
        if (rows.isEmpty()) return
        val skip = CoverSkip(UUID.randomUUID().toString(), System.currentTimeMillis(), rows.associate { it.pot.uid to Cover.share(it, it.need) })
        app.moneyPrefs.update { it.copy(coverSkips = it.coverSkips + skip) }
    }

    fun undoIgnore(app: KharchaApp, skip: CoverSkip) = app.moneyPrefs.update { s -> s.copy(coverSkips = s.coverSkips.filter { it.id != skip.id }) }

    /** Puts bank alerts and recorded transfers together, and recognises a transfer the bank reported before the user said so. */
    suspend fun check(app: KharchaApp) = lock.withLock { if (app.moneyPrefs.state.value.cover != null) tidy(app) }

    /** Takes back a recorded transfer. What the bank reported about it is shown by itself again. */
    suspend fun undo(app: KharchaApp, move: CoverMove) = lock.withLock {
        val alerts = app.repo.undoCover(move.parts)
        app.moneyPrefs.update { s -> s.copy(coverFor = s.coverFor - move.parts.map { it.uid }.toSet(), coverNot = s.coverNot + alerts) }
    }

    /**
     * Whether [amount] leaving [account] is what was, or is to be, moved from its pots. It can equal what a card owes, but it isn't
     * the card's bill, which is paid from another bank account.
     */
    suspend fun expects(app: KharchaApp, account: Long?, amount: Double, at: Long): Boolean {
        val s = app.moneyPrefs.state.value
        val plan = s.cover ?: return false
        val b = books(app); val cover = Cover.of(b, plan, s.coverFor, s.coverSkips)
        val payer = cover.payer ?: return false
        val from = b.root(account ?: return false)
        if (from == b.root(payer.id)) return false
        val planned = cover.banks.filter { it.account.id == from }.flatMap { k -> k.rows.map { it.need } + k.total }
        val done = cover.moves.filter { m -> b.root(m.parts[0].accountId) == from && abs(m.timestamp - at) <= WINDOW && m.parts.any { it.smsRef.isEmpty() } }.flatMap { m -> m.parts.map { it.amount } + m.total }
        return (planned + done).any { abs(it - amount) < 0.005 }
    }

    private suspend fun books(app: KharchaApp) = Books(
        app.db.accounts().all(), app.db.txns().all(), app.db.categories().all(), emptyList(), emptyList(), app.prefs.personId, 1, java.time.LocalDate.now())

    private suspend fun save(app: KharchaApp, payer: Long, rows: List<Pair<CoverRow, Double>>, at: Long): List<Txn> {
        if (rows.isEmpty()) return emptyList()
        val id = UUID.randomUUID().toString()
        val parts = rows.mapIndexed { i, (row, amount) ->
            Txn(uid = Cover.uid(id, i), type = TxnType.TRANSFER, amount = Cover.round(amount), accountId = row.pot.id, toAccountId = payer, timestamp = at, merchant = "From pots", source = "COVER",
                note = row.parts.filter { it.amount > 0 }.joinToString { it.name })
        }
        // First what it is for: without it, the money would only be credited to the pot.
        app.moneyPrefs.update { s -> s.copy(coverFor = s.coverFor + rows.mapIndexed { i, (row, amount) -> parts[i].uid to Cover.share(row, amount) }) }
        app.repo.saveCover(parts)
        return parts
    }

    private suspend fun tidy(app: KharchaApp) {
        val plan = app.moneyPrefs.state.value.cover ?: return
        val repo = app.repo
        val accounts = app.db.accounts().all(); val byId = accounts.associateBy { it.id }
        fun root(id: Long?) = byId[id]?.let { Reconcile.root(it, accounts).id }
        val from = maxOf(app.prefs.freshStart, plan.from)

        suspend fun reported() = app.db.txns().between(from, Long.MAX_VALUE).filter {
            it.source == "SMS" && it.smsRef.isNotEmpty() && !it.isMoneyBack && it.splitGroup.isEmpty() && it.loanUid.isEmpty() && it.reimburses.isEmpty()
        }
        for (move in Cover.moves(app.db.txns().between(from - WINDOW, Long.MAX_VALUE))) {
            // All pots in one transfer, or one transfer for each.
            for (unit in (listOf(move.parts) + move.parts.map { listOf(it) }).distinct()) {
                val out = root(unit[0].accountId); val into = root(unit[0].toAccountId)
                if (out == null || into == null || out == into) continue
                val sum = unit.sumOf { it.amount }
                for (t in reported().filter { abs(it.amount - sum) < 0.005 && abs(it.timestamp - move.timestamp) <= WINDOW }.sortedBy { abs(it.timestamp - move.timestamp) }) {
                    val now = unit.mapNotNull { app.db.txns().byUid(it.uid) }
                    if (now.size != unit.size) break
                    val debit = now.firstOrNull { it.smsRef.isNotEmpty() }?.let { app.db.pending().byFingerprint(it.smsRef) }
                    val credit = now.firstNotNullOfOrNull { repo.arrivalOf(it) }
                    if (t.type == TxnType.TRANSFER) {
                        if (debit == null && credit == null && root(t.accountId) == out && root(t.toAccountId) == into) repo.attachToCover(now, t)
                        continue
                    }
                    val leaving = t.type == TxnType.EXPENSE
                    if ((if (leaving) debit else credit) != null || root(t.accountId) != (if (leaving) out else into)) continue
                    // The app only guessed the account when the alert didn't name one.
                    if (app.db.pending().byFingerprint(t.smsRef)?.accountId == null) continue
                    val other = if (leaving) credit else debit
                    // A round amount to a named person or shop can just as well be another payment.
                    val sure = !repo.namesSomeoneElse(t) || Math.round(t.amount * 100) % 10_000 != 0L || (other != null && abs(other.timestamp - t.timestamp) <= 6 * HOUR)
                    if (sure) repo.attachToCover(now, t)
                }
            }
        }

        // The bank reported a transfer of exactly what was to be moved.
        for (t in reported().filter { it.type == TxnType.TRANSFER && it.smsRef !in app.moneyPrefs.state.value.coverNot }) {
            val s = app.moneyPrefs.state.value
            val cover = Cover.of(books(app), plan, s.coverFor, s.coverSkips)
            val payer = cover.payer ?: return
            if (root(t.toAccountId) != root(payer.id)) continue
            val bank = cover.banks.firstOrNull { it.account.id == root(t.accountId) && it.account.id != root(payer.id) } ?: continue
            val rows = if (abs(bank.total - t.amount) < 0.005) bank.rows else bank.rows.filter { abs(it.need - t.amount) < 0.005 }.take(1)
            if (rows.isNotEmpty()) save(app, payer.id, rows.map { it to it.need }, t.timestamp).let { repo.attachToCover(it, t) }
        }
    }
}
