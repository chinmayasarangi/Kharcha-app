package com.kharcha.app.data

/** Which account everyday spending comes from and salary goes to, judged by what the user named it ("Bank - Spending", "Salary"). */
object MainAccounts {
    private val spendingWord = Regex("""(?i)\b(exp|expenses?|spend|spending|daily|everyday)\b""")
    private val incomeWord = Regex("""(?i)\b(salary|income)\b""")

    private fun named(accounts: List<Account>, word: Regex) =
        accounts.firstOrNull { !it.archived && it.type != AccountType.CREDIT_CARD && word.containsMatchIn(it.name) }

    fun namedSpending(accounts: List<Account>): Account? = named(accounts, spendingWord)
    fun namedIncome(accounts: List<Account>): Account? = named(accounts, incomeWord)

    /** The account to use when nothing says which: the one named for it, else the first bank account, else any. */
    fun spending(accounts: List<Account>): Account? = namedSpending(accounts) ?: first(accounts)
    fun income(accounts: List<Account>): Account? = namedIncome(accounts) ?: first(accounts)

    private fun first(accounts: List<Account>): Account? =
        accounts.filter { !it.archived }.let { l -> l.firstOrNull { it.type == AccountType.BANK } ?: l.firstOrNull() }
}
