package com.kharcha.app.money

import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Bill
import com.kharcha.app.data.Category
import com.kharcha.app.data.MainAccounts
import com.kharcha.app.data.Pots
import com.kharcha.app.data.TxnType
import com.kharcha.app.sms.SmsProcessor

/** Suggests which pot pays for which category, from the names the user gave them. */
object CoverMatch {
    /** Words that say nothing about what the money is for. "Home" is left out: it can be a loan, savings or repairs. */
    private val empty = setOf(
        "bank", "account", "savings", "saving", "salary", "income", "main", "home", "joint", "extra", "other", "others", "misc", "miscellaneous", "general", "fund", "funds", "money", "pot",
        "exp", "expense", "expenses", "spend", "spending", "daily", "everyday", "and", "the", "for", "my", "our", "card", "cash", "wallet", "transfer", "payment", "bill",
    )

    /** Other words for the same thing, for pots whose own words are in no category's name. */
    private val alike = listOf(
        setOf("travel", "trip", "holiday", "vacation", "tour", "flight"), setOf("fitness", "gym", "sport", "cricket", "yoga"),
        setOf("study", "studies", "education", "course", "learning"), setOf("school", "kid", "child", "children", "tuition"),
        setOf("shopping", "want", "sinking", "leisure", "fun", "lifestyle"), setOf("investment", "insurance", "sip", "ppf", "mutual", "stock"),
        setOf("medical", "health", "hospital", "medicine"), setOf("grocery", "food", "kitchen"), setOf("transportation", "transport", "fuel", "petrol", "vehicle"),
        setOf("maintenance", "rent", "society"),
    )

    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length >= 3 }.map(::stem).filter { it !in empty }.toSet()
    private fun stem(w: String) = when { w.endsWith("ies") && w.length > 4 -> w.dropLast(3) + "y"; w.endsWith("s") && !w.endsWith("ss") && w.length > 3 -> w.dropLast(1); else -> w }

    /**
     * Where money for card bills can come from: bank accounts and pots, but not a main account that only holds pots. Not cash,
     * wallets or meal coupons: a bank transfer can't be made from them.
     */
    fun sources(accounts: List<Account>) = accounts.filter { a ->
        !a.archived && a.type == AccountType.BANK && accounts.none { !it.archived && a.uid.isNotEmpty() && it.parentUid == a.uid }
    }

    fun payer(accounts: List<Account>): Account? = sources(accounts).let { l -> MainAccounts.namedSpending(l) ?: MainAccounts.spending(l) }

    /** Category uid -> pot uid. Main categories without a match are left out, and sub-categories that go with their main one. */
    fun suggest(accounts: List<Account>, categories: List<Category>, bills: List<Bill>, payer: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val pots = sources(accounts).filter { it.uid != payer && it.uid.isNotEmpty() }
        val byUid = accounts.associateBy { it.uid }
        val banks = SmsProcessor.bankHints.values.map { it.lowercase() }.toSet() + "indusind"
        val about = pots.associateWith { p ->
            // "Bank - Trip", but also "Bank Trip - 1234".
            words(p.name.substringAfter(" - ")).ifEmpty { words(p.name) } - words(byUid[p.parentUid]?.name.orEmpty()) - banks
        }.filterValues { it.isNotEmpty() }
        val cats = categories.filter { it.type == TxnType.EXPENSE && !it.archived && it.uid.isNotEmpty() }
        val tops = cats.filter { it.parentId == null }

        fun place(pots: Map<Account, Set<String>>) {
            for (top in tops) {
                val name = words(top.name)
                val fits = pots.filterValues { w -> w.any { it in name } }.keys
                if (fits.size == 1 && top.uid !in out) out[top.uid] = fits.first().uid
                for (sub in cats.filter { it.parentId == top.id }) {
                    val own = words(sub.name)
                    val best = pots.filterValues { w -> w.any { it in own } }.keys.singleOrNull() ?: continue
                    if (out[top.uid] != best.uid && sub.uid !in out) out[sub.uid] = best.uid
                }
            }
        }
        place(about)
        // Pots nothing was found for, by words that mean the same.
        place(about.filterKeys { it.uid !in out.values }.mapValues { (_, w) -> alike.filter { g -> g.any { it in w } }.flatten().toSet() })

        // What the user already told the app wins over names: a pot's own categories, and where a scheduled payment comes from.
        val ids = cats.associateBy { it.id }; val accs = pots.associateBy { it.id }
        bills.filter { it.active && it.type == TxnType.EXPENSE }.groupBy { it.categoryId }.forEach { (cat, l) ->
            val c = ids[cat] ?: return@forEach
            l.map { accs[it.accountId]?.uid }.distinct().singleOrNull()?.let { out[c.uid] = it }
        }
        for (p in pots) for (c in Pots.routeIds(p)) if (cats.any { it.uid == c }) out[c] = p.uid
        return out.filter { (c, p) -> cats.first { it.uid == c }.parentId?.let { ids[it]?.uid }?.let { out[it] != p } ?: true }
    }

    /**
     * A plan to show the user for approval, with every main category decided. What they [CoverPlan.chosen] by hand stays,
     * unless [replace]; links that were only suggested, and pots that are gone, are worked out again.
     */
    fun plan(old: CoverPlan?, accounts: List<Account>, categories: List<Category>, bills: List<Bill>, from: Long, replace: Boolean = false): CoverPlan? {
        val live = sources(accounts).map { it.uid }.toSet()
        val payer = old?.payer?.takeIf { it in live } ?: payer(accounts)?.uid ?: return null
        val kept = if (old == null || replace) emptyMap() else old.links.filter { (c, p) -> c in old.chosen && (p.isEmpty() || p in live) }
        val new = suggest(accounts, categories, bills, payer)
        val tops = categories.filter { it.parentId == null && it.type == TxnType.EXPENSE && !it.archived }
        return CoverPlan(payer, tops.associate { it.uid to "" } + new + kept, kept.keys, old?.from ?: from)
    }
}
