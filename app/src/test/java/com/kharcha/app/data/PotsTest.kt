package com.kharcha.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PotsTest {
    private val bank = Account(id = 1, uid = "b", name = "Main")
    private val study = Account(id = 2, uid = "s", name = "Study", parentUid = "b", routeCats = "c-study")
    private val sink = Account(id = 3, uid = "k", name = "Holiday", parentUid = "b", routeCats = "c-wants,c-gift")
    private val cats = listOf(
        Category(id = 10, uid = "c-study", name = "Studies", type = TxnType.EXPENSE),
        Category(id = 11, uid = "c-wants", name = "Wants", type = TxnType.EXPENSE),
        Category(id = 12, uid = "c-sub", name = "Gadgets", type = TxnType.EXPENSE, parentId = 11),
        Category(id = 13, uid = "c-food", name = "Food", type = TxnType.EXPENSE),
    )
    private val all = listOf(bank, study, sink)

    @Test fun categoryGoesToItsPot() = assertEquals(2L, Pots.route(1, 10, all, cats))
    @Test fun subCategoryFollowsMainCategory() = assertEquals(3L, Pots.route(1, 12, all, cats))
    @Test fun otherCategoryStaysInMainAccount() = assertEquals(1L, Pots.route(1, 13, all, cats))
    @Test fun noCategoryStaysInMainAccount() = assertEquals(1L, Pots.route(1, null, all, cats))
    @Test fun accountWithoutPotsIsUnchanged() = assertEquals(9L, Pots.route(9, 10, all + Account(id = 9, uid = "x", name = "Other"), cats))
    @Test fun archivedPotIsSkipped() = assertEquals(1L, Pots.route(1, 10, listOf(bank, study.copy(archived = true)), cats))
}

class BankGroupTest {
    private fun a(id: Long, name: String, type: AccountType = AccountType.BANK, parent: String = "", archived: Boolean = false) =
        Account(id = id, uid = "u$id", name = name, type = type, parentUid = parent, archived = archived)

    @Test fun groupsEveryBankIncludingSingleAccounts() {
        val g = Pots.bankGroups(listOf(a(1, "HDFC - Holiday"), a(2, "HDFC - Gifts"), a(3, "Axis - Main"), a(4, "Cash"), a(5, "Amex - Card", AccountType.CREDIT_CARD)))
        assertEquals(setOf("HDFC", "Axis"), g.map { it.bank }.toSet())
        assertEquals(2, g.first { it.bank == "HDFC" }.members.size)
    }
    @Test fun usesExistingBankAccountAndSkipsPotsAndArchived() {
        val g = Pots.bankGroups(listOf(a(1, "HDFC"), a(2, "HDFC - A"), a(3, "HDFC - B"), a(4, "HDFC - C", parent = "u1"), a(5, "HDFC - D", archived = true)))
        assertEquals(1L, g[0].existing?.id)
        assertEquals(listOf(2L, 3L), g[0].members.map { it.id })
    }
    @Test fun nothingToGroupAfterwards() =
        assertTrue(Pots.bankGroups(listOf(a(1, "HDFC"), a(2, "HDFC - A", parent = "u1"), a(3, "HDFC - B", parent = "u1"))).isEmpty())
    @Test fun accountThatHoldsPotsIsStillGrouped() {
        val g = Pots.bankGroups(listOf(a(1, "HDFC - Main"), a(2, "HDFC - Pot", parent = "u1"), a(3, "HDFC - Other")))
        assertEquals(listOf(1L, 3L), g.single().members.map { it.id })
    }
}
