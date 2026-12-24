package com.kharcha.app.data

import com.kharcha.app.sms.CategoryGuesser
import com.kharcha.app.sms.MerchantDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every install starts the same, with nobody's own details, and still works for people whose lists look different. */
class SeedTest {
    @Test fun startsNeutral() {
        assertTrue(Seed.categories.all { it.budget == 0.0 })
        assertEquals(listOf("Cash", "Bank account"), Seed.accounts.map { it.name })
        assertEquals("placeholders only", setOf(1000.0), Seed.monthlyPlan.map { it.amount }.toSet())
        assertTrue(Seed.monthlyPlan.all { p -> Seed.categories.any { it.name == p.category } })
        assertEquals("a category is also found by its icon", Seed.categories.size, Seed.categories.map { it.icon }.toSet().size)
    }
    @Test fun nothingIsBundledWithTheApp() {
        assertFalse(File("src/main/assets").exists()); assertFalse(File("src/main/res/raw").exists())
        assertFalse(File("build.gradle.kts").readText().contains("assets.srcDir"))
    }
    @Test fun everyKnownShopHasADefaultCategory() =
        assertEquals(emptyList<String>(), MerchantDirectory.vendors.filter { v -> Seed.categories.none { it.name == v.category } }.map { it.name })

    private fun cat(id: Long, name: String, icon: String, parent: Long? = null) = Category(id = id, uid = "c$id", name = name, icon = icon, parentId = parent)
    private fun guess(who: String, c: List<Category>) = CategoryGuesser.guess(who, who, TxnType.EXPENSE, c, emptyList())

    @Test fun renamedCategoriesAreStillFound() {
        val mine = listOf(cat(1, "My sport", "fitness"), cat(2, "Swim/gym", "fitness", 1), cat(3, "Vehicle", "car"), cat(4, "Scooter Petrol", "car", 3), cat(5, "Fun", "shopping"), cat(6, "Mobile Recharge", "shopping", 5))
        assertEquals(1L to 2L, guess("Corner Gym", mine)); assertEquals(3L to 4L, guess("BPCL", mine))
        assertEquals("a sub-category kept elsewhere", 5L to 6L, guess("prepaid recharge", mine))
        assertNull(guess("Nobody Known", mine).first)
    }
    @Test fun picksTheAccountByItsName() {
        fun a(id: Long, n: String, t: AccountType = AccountType.BANK) = Account(id = id, uid = "a$id", name = n, type = t)
        val l = listOf(a(1, "Cash", AccountType.CASH), a(2, "Expense Card", AccountType.CREDIT_CARD), a(3, "Alpha - Export"), a(4, "Alpha - Exp"), a(5, "Beta - Salary"))
        assertEquals(4L, MainAccounts.spending(l)?.id); assertEquals(5L, MainAccounts.income(l)?.id)
        assertEquals("else the first bank", 3L, MainAccounts.spending(l.filter { it.id != 4L })?.id); assertNull(MainAccounts.spending(emptyList()))
    }
}
