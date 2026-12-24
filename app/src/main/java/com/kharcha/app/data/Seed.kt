package com.kharcha.app.data

/**
 * The categories and accounts every new install starts with. The same for everyone, with no budgets, banks or people in it:
 * the user fills in their own in the app.
 */
object Seed {

    data class SeedCat(
        val name: String,
        val group: CategoryGroup,
        val budget: Double,
        val icon: String,
        val color: Long,
        val subs: List<String>,
        val type: TxnType = TxnType.EXPENSE,
    )

    val categories = listOf(
        SeedCat("Maintenance", CategoryGroup.NEEDS, 0.0, "home", 0xFF5C6BC0, listOf("Rent", "Society charges")),
        SeedCat("Electricity", CategoryGroup.NEEDS, 0.0, "bolt", 0xFFFFB300, listOf("Electricity Bill")),
        SeedCat("Maid/Cook", CategoryGroup.NEEDS, 0.0, "cleaning", 0xFF8D6E63, listOf("Salary")),
        SeedCat("Grocery/Food", CategoryGroup.NEEDS, 0.0, "grocery", 0xFF43A047, listOf("Monthly Grocery", "Food Ordering")),
        SeedCat("Transportation", CategoryGroup.NEEDS, 0.0, "car", 0xFF1E88E5, listOf("Petrol", "Extra")),
        SeedCat("Parlor/Salon", CategoryGroup.NEEDS, 0.0, "salon", 0xFFEC407A, emptyList()),
        SeedCat("Medical Expenses", CategoryGroup.NEEDS, 0.0, "medical", 0xFFE53935, listOf("Consultation")),
        SeedCat("Subscriptions", CategoryGroup.NEEDS, 0.0, "news", 0xFF78909C, listOf("Newspaper")),
        SeedCat("Bills/Recharges", CategoryGroup.NEEDS, 0.0, "receipt", 0xFF00ACC1, listOf("Bills", "Mobile Recharge", "Gas Bill")),
        SeedCat("Miscellaneous", CategoryGroup.NEEDS, 0.0, "misc", 0xFF9E9E9E, listOf("Miscellaneous")),
        SeedCat("Shopping & Leisure", CategoryGroup.WANTS, 0.0, "shopping", 0xFFAB47BC, listOf("Shopping", "Gifts", "Entertainment", "OTT")),
        SeedCat("Fitness & Sports", CategoryGroup.WANTS, 0.0, "fitness", 0xFFFF7043, listOf("Gym", "Sports")),
        SeedCat("Studies", CategoryGroup.WANTS, 0.0, "school", 0xFF3949AB, listOf("Studies")),
        SeedCat("Travel", CategoryGroup.WANTS, 0.0, "flight", 0xFF26A69A, listOf("Travel")),
        SeedCat("Investments & Insurance", CategoryGroup.SAVINGS, 0.0, "invest", 0xFF2E7D32, listOf("MF & PPF", "Life Insurance")),
        SeedCat("School Expenses", CategoryGroup.SAVINGS, 0.0, "child", 0xFF6D4C41, listOf("School Fees", "Miscellaneous")),
        SeedCat("Emergency", CategoryGroup.SAVINGS, 0.0, "shield", 0xFFC62828, listOf("Emergency")),
        SeedCat("Salary", CategoryGroup.INCOME, 0.0, "salary", 0xFF2E7D32, emptyList(), TxnType.INCOME),
        SeedCat("Interest", CategoryGroup.INCOME, 0.0, "percent", 0xFF00897B, listOf("Savings Interest", "FD Interest"), TxnType.INCOME),
        SeedCat("Refund & Cashback", CategoryGroup.INCOME, 0.0, "refund", 0xFF7CB342, emptyList(), TxnType.INCOME),
        SeedCat("Other Income", CategoryGroup.INCOME, 0.0, "income", 0xFF558B2F, emptyList(), TxnType.INCOME),
    )

    /** Stands in until the user's own bank accounts are added or found in their SMS. */
    const val STARTER = "Bank account"

    data class SeedAccount(val name: String, val type: AccountType, val color: Long)

    val accounts = listOf(
        SeedAccount("Cash", AccountType.CASH, 0xFF6D4C41),
        SeedAccount(STARTER, AccountType.BANK, 0xFF1565C0),
    )

    /** A monthly bill to start from; the amounts are only placeholders. */
    class SeedBill(val name: String, val amount: Double, val category: String)

    val monthlyPlan = listOf(
        SeedBill("Rent / maintenance", 1000.0, "Maintenance"),
        SeedBill("Electricity bill", 1000.0, "Electricity"),
        SeedBill("Mobile and internet", 1000.0, "Bills/Recharges"),
    )

    // Deterministic sync ids: both phones seed the same defaults, which must merge into one record, not two.
    fun catUid(name: String) = "cat:" + name.lowercase()
    fun subUid(parent: String, name: String) = "cat:" + parent.lowercase() + "/" + name.lowercase()
    fun accUid(name: String) = "acc:" + name.lowercase()

    suspend fun seedIfEmpty(db: AppDatabase, accounts: List<SeedAccount> = this.accounts) {
        if (db.categories().count() > 0) return
        categories.forEachIndexed { i, sc ->
            val parentId = db.categories().insert(
                Category(
                    uid = catUid(sc.name), name = sc.name, type = sc.type, group = sc.group, icon = sc.icon,
                    color = sc.color, budget = sc.budget, sortOrder = i
                )
            )
            sc.subs.forEachIndexed { j, sub ->
                db.categories().insert(
                    Category(
                        uid = subUid(sc.name, sub), name = sub, type = sc.type, group = sc.group, parentId = parentId,
                        icon = sc.icon, color = sc.color, sortOrder = j
                    )
                )
            }
        }
        db.accounts().insertAll(accounts.mapIndexed { i, a ->
            Account(uid = accUid(a.name), name = a.name, type = a.type, color = a.color, sortOrder = i)
        })
        // Each bank starts as one account with its "Bank - purpose" accounts as pots inside it.
        for (g in Pots.bankGroups(db.accounts().all())) {
            db.accounts().insert(Pots.bankAccount(g))
            g.members.forEach { db.accounts().update(it.copy(parentUid = accUid(g.bank))) }
        }
    }
}
