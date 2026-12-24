package com.kharcha.app.data

/**
 * The categories and accounts a new install starts with: a neutral sample here, or the user's own [Defaults] when the app was built
 * with them. Everything can be edited in the app.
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
        SeedCat("Maintenance", CategoryGroup.NEEDS, 0.0, "home", 0xFF5C6BC0, listOf("Maintain/Electricity")),
        SeedCat("Electricity", CategoryGroup.NEEDS, 0.0, "bolt", 0xFFFFB300, listOf("Electricity Bill")),
        SeedCat("Maid/Cook", CategoryGroup.NEEDS, 0.0, "cleaning", 0xFF8D6E63, listOf("Salary")),
        SeedCat("Grocery/Food", CategoryGroup.NEEDS, 0.0, "grocery", 0xFF43A047, listOf("Monthly Grocery", "Grocery Transfer", "Food Ordering")),
        SeedCat("Transportation", CategoryGroup.NEEDS, 0.0, "car", 0xFF1E88E5, listOf("Car & Bike Petrol", "Extra")),
        SeedCat("Parlor/Salon", CategoryGroup.NEEDS, 0.0, "salon", 0xFFEC407A, emptyList()),
        SeedCat("Medical Expenses", CategoryGroup.NEEDS, 0.0, "medical", 0xFFE53935, listOf("Consultation")),
        SeedCat("Subscriptions", CategoryGroup.NEEDS, 0.0, "news", 0xFF78909C, listOf("News Paper etc.")),
        SeedCat("Bills/Recharges", CategoryGroup.NEEDS, 0.0, "receipt", 0xFF00ACC1, listOf("Bills")),
        SeedCat("Car-Bike & NewsPaper", CategoryGroup.NEEDS, 0.0, "bike", 0xFF546E7A, listOf("Subscription")),
        SeedCat("Miscellaneous", CategoryGroup.NEEDS, 0.0, "misc", 0xFF9E9E9E, listOf("Miscellaneous")),
        SeedCat("Wants & Sinking Fund", CategoryGroup.WANTS, 0.0, "shopping", 0xFFAB47BC, listOf("Shopping", "Gifts", "Maintain", "Car", "Bike", "Entertainment", "Mobile Recharge", "Gas Bill", "OTT")),
        SeedCat("Cricket&Gym", CategoryGroup.WANTS, 0.0, "fitness", 0xFFFF7043, listOf("Cricket", "Cult/gym")),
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

    data class SeedAccount(val name: String, val type: AccountType, val color: Long)

    val accounts = listOf(
        SeedAccount("Cash", AccountType.CASH, 0xFF6D4C41),
        SeedAccount("Axis - Salary", AccountType.BANK, 0xFF97144D),
        SeedAccount("Axis - Exp", AccountType.BANK, 0xFF97144D),
        SeedAccount("HDFC - Study", AccountType.BANK, 0xFF004C8F),
        SeedAccount("Kotak - Travel", AccountType.BANK, 0xFFED1C24),
        SeedAccount("ICICI Card", AccountType.CREDIT_CARD, 0xFFB02A30),
    )

    val sample = Defaults(
        categories, accounts,
        plan = listOf(
            Defaults.Planned("Maintenance", 1000.0, category = "Maintenance"),
            Defaults.Planned("Electricity bill", 1000.0, category = "Electricity"),
            Defaults.Planned("Transfer to Travel", 1000.0, to = "Kotak - Travel"),
        ),
        vendors = emptyList(),
    )

    // Deterministic sync ids: both phones seed the same defaults, which must merge into one record, not two.
    fun catUid(name: String) = "cat:" + name.lowercase()
    fun subUid(parent: String, name: String) = "cat:" + parent.lowercase() + "/" + name.lowercase()
    fun accUid(name: String) = "acc:" + name.lowercase()

    const val DEFAULT_EXPENSE_ACCOUNT = "Axis - Exp"
    const val DEFAULT_INCOME_ACCOUNT = "Axis - Salary"

    suspend fun seedIfEmpty(db: AppDatabase, d: Defaults = sample) {
        if (db.categories().count() > 0) return
        d.categories.forEachIndexed { i, sc ->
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
        db.accounts().insertAll(d.accounts.mapIndexed { i, a ->
            Account(uid = accUid(a.name), name = a.name, type = a.type, color = a.color, sortOrder = i)
        })
        // Each bank starts as one account with its "Bank - purpose" accounts as pots inside it.
        for (g in Pots.bankGroups(db.accounts().all())) {
            db.accounts().insert(Pots.bankAccount(g))
            g.members.forEach { db.accounts().update(it.copy(parentUid = accUid(g.bank))) }
        }
    }
}
