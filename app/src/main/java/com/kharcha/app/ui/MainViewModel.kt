package com.kharcha.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kharcha.app.KharchaApp
import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountBalance
import com.kharcha.app.data.Bill
import com.kharcha.app.data.Category
import com.kharcha.app.data.PendingSms
import com.kharcha.app.data.Person
import com.kharcha.app.data.Settings
import com.kharcha.app.data.Txn
import com.kharcha.app.util.Period
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.YearMonth

class Lookup(
    categories: List<Category>,
    accounts: List<Account>,
    val people: List<Person> = emptyList(),
    /** [Person.uid] of this phone's owner. */
    val me: String = "",
    /** Expense uid -> amount paid back by reimbursements. */
    val reimbursed: Map<String, Double> = emptyMap(),
) {
    /** How much of expense [t] has been paid back (0 for anything else). */
    fun paidBack(t: Txn): Double = if (t.uid.isEmpty() || t.isMoneyBack) 0.0 else reimbursed[t.uid] ?: 0.0

    /**
     * For showing a list: each reimbursement whose expense is also in [list] is folded into that expense's row,
     * so one row shows what the user really spent. Returns each row with the amount folded into it.
     * A reimbursement whose expense isn't in the list (another month, another account) keeps its own row.
     */
    fun fold(list: List<Txn>): List<Pair<Txn, Double>> = Lookup.fold(list)

    companion object {
        /**
         * [splits]: the rows of a purchase split across categories show as one row with the whole amount and no single
         * category. Turn it off for a list that belongs to one category, where each part should show on its own.
         */
        fun fold(list: List<Txn>, splits: Boolean = true): List<Pair<Txn, Double>> {
            val shown = list.mapNotNullTo(HashSet()) { t -> t.uid.takeIf { it.isNotEmpty() && t.type == com.kharcha.app.data.TxnType.EXPENSE && !t.isMoneyBack } }
            val folded = list.filter { it.isReimbursement && it.reimburses in shown }
            val base: List<Pair<Txn, Double>> = if (folded.isEmpty()) list.map { it to 0.0 } else {
                val back = folded.groupBy { it.reimburses }.mapValues { (_, rs) -> -rs.sumOf { it.amount } }
                list.filterNot { it.isReimbursement && it.reimburses in shown }.map { it to (back[it.uid] ?: 0.0) }
            }
            if (!splits) return base
            val groups = base.filter { it.first.splitGroup.isNotEmpty() }.groupBy { it.first.splitGroup }.filter { it.value.size >= 2 }
            if (groups.isEmpty()) return base
            val done = HashSet<String>()
            return base.mapNotNull { (t, f) ->
                val g = groups[t.splitGroup]
                when {
                    g == null -> t to f
                    done.add(t.splitGroup) -> t.copy(amount = g.sumOf { it.first.amount }, categoryId = null, subCategoryId = null) to g.sumOf { it.second }
                    else -> null
                }
            }
        }
    }

    val cats: Map<Long, Category> = categories.associateBy { it.id }
    val accs: Map<Long, Account> = accounts.associateBy { it.id }
    val peopleById: Map<String, Person> = people.associateBy { it.uid }

    /** More than one person is in the household, so "who" is worth showing. */
    val shared: Boolean get() = people.size > 1

    /** Short name for a person: "Me" for this phone, otherwise their name (or "Partner" if they haven't set one). */
    fun nameOf(uid: String): String = when {
        uid.isEmpty() || uid == me -> "Me"
        else -> peopleById[uid]?.name?.takeIf { it.isNotBlank() } ?: "Partner"
    }

    /** Real name if set, so avatars show the person's own initial rather than "M" for "Me". */
    fun initialName(uid: String): String = peopleById[uid.ifEmpty { me }]?.name?.takeIf { it.isNotBlank() } ?: nameOf(uid)

    fun colorOf(uid: String): Long = peopleById[uid]?.color ?: 0xFF607D8B

    /** Name and colour to show next to a transaction, or null when only one person uses the app. */
    fun ownerTag(t: Txn): Pair<String, Long>? = if (shared) initialName(t.owner) to colorOf(t.owner.ifEmpty { me }) else null
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    val app = application as KharchaApp
    val repo = app.repo
    val prefs = app.prefs

    val settings: StateFlow<Settings> = prefs.settings

    // Streams below only run while a screen is showing them (plus 5 s), so a backgrounded app keeps no database
    // observers alive and does no work when data changes.
    private val lazily = SharingStarted.WhileSubscribed(5000)

    private val _month = MutableStateFlow(Period.current(prefs.current.monthStartDay).month)
    val period: StateFlow<Period> = combine(_month, settings) { m, s -> Period(m, s.monthStartDay) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Period(_month.value, prefs.current.monthStartDay))

    val categories: StateFlow<List<Category>> = repo.categories.stateIn(viewModelScope, lazily, emptyList())
    val accounts: StateFlow<List<Account>> = repo.accounts.stateIn(viewModelScope, lazily, emptyList())
    val people: StateFlow<List<Person>> = repo.people.stateIn(viewModelScope, lazily, emptyList())
    val lookup: StateFlow<Lookup> = combine(categories, accounts, people, settings, repo.reimbursed) { c, a, p, _, r ->
        Lookup(c, a, p, prefs.personId, r)
    }
        .stateIn(viewModelScope, lazily, Lookup(emptyList(), emptyList(), emptyList(), prefs.personId))
    val balances: StateFlow<List<AccountBalance>> = repo.balances.stateIn(viewModelScope, lazily, emptyList())

    /** Whose transactions the screens show: "" = the whole household together. Falls back to together if that person is gone. */
    val scope: StateFlow<String> = combine(settings, people) { s, p ->
        if (s.scope.isEmpty() || p.any { it.uid == s.scope }) s.scope else ""
    }.stateIn(viewModelScope, lazily, prefs.current.scope)

    fun setScope(uid: String) = prefs.update { it.copy(scope = uid) }

    private fun scoped(source: Flow<List<Txn>>): Flow<List<Txn>> = combine(source, scope) { l, s ->
        if (s.isEmpty()) l else l.filter { it.owner == s }
    }

    /** This month's transactions for everyone, regardless of the selected person (used for the "who spent what" split). */
    val householdTxns: StateFlow<List<Txn>> = period.flatMapLatest { repo.txnsIn(it) }.stateIn(viewModelScope, lazily, emptyList())
    val periodTxns: StateFlow<List<Txn>> = scoped(householdTxns).stateIn(viewModelScope, lazily, emptyList())
    val allTxns: StateFlow<List<Txn>> = scoped(repo.allTxns).stateIn(viewModelScope, lazily, emptyList())
    val pending: StateFlow<List<PendingSms>> = repo.pending.stateIn(viewModelScope, lazily, emptyList())
    /** Pairs of transactions that may be one payment reported twice. */
    val duplicates: StateFlow<List<Pair<Txn, Txn>>> = repo.possibleDuplicates.stateIn(viewModelScope, lazily, emptyList())
    /** A debit and a credit that may be one transfer between the user's own accounts. */
    val transfers: StateFlow<List<Pair<Txn, Txn>>> = repo.possibleTransfers.stateIn(viewModelScope, lazily, emptyList())
    val bills: StateFlow<List<Bill>> = repo.bills.stateIn(viewModelScope, lazily, emptyList())
    val loans: StateFlow<List<com.kharcha.app.data.Loan>> = repo.loans.stateIn(viewModelScope, lazily, emptyList())

    /** Safe to spend, forecast, regular payments, things to check and the salary split. Null until worked out. */
    val money: StateFlow<com.kharcha.app.money.Money?> = combine(
        combine(repo.allTxns, repo.accounts, repo.categories) { t, a, c -> Triple(t, a, c) }, combine(repo.bills, repo.loans) { b, l -> b to l },
        app.moneyPrefs.state, repo.possibleDuplicates, settings.map { it.monthStartDay }.distinctUntilChanged(),
    ) { (t, a, c), (b, l), s, d, day ->
        val today = java.time.LocalDate.now()
        val alerts = repo.db.pending().between(com.kharcha.app.util.Fmt.millis(today.minusDays(com.kharcha.app.money.Unusual.SHOW_DAYS)), Long.MAX_VALUE)
        com.kharcha.app.money.Money.of(com.kharcha.app.money.Books(a, t, c, b, l, prefs.personId, day, today), s, d, com.kharcha.app.money.Money.toPerson(t, alerts))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, lazily, null)

    /** Last 6 budget months ending at the selected one: list of (period, transactions). */
    val trend: StateFlow<List<Pair<Period, List<Txn>>>> = period.flatMapLatest { p ->
        val first = Period(p.month.minusMonths(5), p.startDay)
        scoped(repo.txnsBetween(first.startMillis, p.endMillis)).map { txns ->
            (5 downTo 0).map { back ->
                val pp = Period(p.month.minusMonths(back.toLong()), p.startDay)
                pp to txns.filter { it.timestamp >= pp.startMillis && it.timestamp < pp.endMillis }
            }
        }
    }.stateIn(viewModelScope, lazily, emptyList())

    fun prevMonth() { _month.value = _month.value.minusMonths(1) }
    fun nextMonth() { _month.value = _month.value.plusMonths(1) }
    fun setMonth(m: YearMonth) { _month.value = m }

    fun io(block: suspend () -> Unit) = viewModelScope.launch(Dispatchers.IO) { block() }
}
