package com.kharcha.app.data

/**
 * Pots are sub-accounts inside one real bank account (e.g. "Holiday" and "Emergency" inside a savings account).
 * A bank SMS names only the real account, so the pot is chosen from the transaction's category.
 */
object Pots {
    fun potsOf(parent: Account, accounts: List<Account>) =
        if (parent.uid.isEmpty()) emptyList() else accounts.filter { !it.archived && it.parentUid == parent.uid }

    class BankGroup(val bank: String, val members: List<Account>, val existing: Account?)

    /**
     * Accounts named "<Bank> - <purpose>" (e.g. "HDFC - Holiday") that belong together: every bank that has one or more of them
     * not yet inside another account. [BankGroup.existing] is an account already named just "<Bank>", if any.
     */
    fun bankGroups(accounts: List<Account>): List<BankGroup> {
        val live = accounts.filter { !it.archived && it.uid.isNotEmpty() }
        return live.filter { it.type != AccountType.CREDIT_CARD && it.parentUid.isEmpty() && " - " in it.name }
            .groupBy { it.name.substringBefore(" - ").trim() }
            .filter { (bank, _) -> bank.isNotEmpty() }
            .map { (bank, m) ->
                BankGroup(bank, m, live.firstOrNull { it.parentUid.isEmpty() && it.name.equals(bank, ignoreCase = true) && it.type != AccountType.CREDIT_CARD })
            }
    }

    /** The main account for a bank group: a fixed id (so two phones make the same one), ordered where its first pot was. */
    fun bankAccount(g: BankGroup) = Account(
        uid = Seed.accUid(g.bank), name = g.bank, type = g.members.first().type, color = g.members.first().color,
        sortOrder = g.members.minOf { it.sortOrder },
    )

    fun routeIds(a: Account) = a.routeCats.split(',').filter { it.isNotBlank() }.toSet()

    /** The account an SMS in [categoryId] should be booked to: a pot of [accountId] set up for that category, else [accountId]. */
    fun route(accountId: Long, categoryId: Long?, accounts: List<Account>, categories: List<Category>): Long {
        val parent = accounts.firstOrNull { it.id == accountId } ?: return accountId
        if (categoryId == null) return accountId
        val pots = potsOf(parent, accounts)
        if (pots.isEmpty()) return accountId
        val cat = categories.firstOrNull { it.id == categoryId } ?: return accountId
        // A sub-category follows its main category's pot.
        val top = cat.parentId?.let { p -> categories.firstOrNull { it.id == p } } ?: cat
        val keys = setOf(cat.uid, top.uid).filter { it.isNotEmpty() }
        return pots.firstOrNull { p -> routeIds(p).any { it in keys } }?.id ?: accountId
    }
}
