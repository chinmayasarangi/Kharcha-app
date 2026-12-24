package com.kharcha.app.sms

import com.kharcha.app.data.Category
import com.kharcha.app.data.MerchantRule
import com.kharcha.app.data.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategoryLearningTest {
    private val cats = listOf(
        Category(id = 1, name = "Grocery/Food"), Category(id = 2, name = "Wants & Sinking Fund"),
        Category(id = 3, name = "Shopping", parentId = 2),
    )
    private fun guess(m: String, rules: List<MerchantRule>) = CategoryGuesser.guess(m, "", TxnType.EXPENSE, cats, rules)

    @Test fun learnedMerchantWinsOverKeywords() {
        // "amazon" would normally be Shopping; the user filed this one under Grocery.
        assertEquals(1L to null, guess("Amazon Fresh Corner", listOf(MerchantRule("amazonfreshcorner", 1, null))))
    }

    @Test fun similarNameUsesTheLearnedCategory() {
        val rules = listOf(MerchantRule("raju", 1, null).copy(merchantKey = "rajukirana"))
        assertEquals(1L to null, guess("Raju Kirana Store", rules))
    }

    @Test fun unrelatedNameGetsNoRule() {
        assertNull(guess("Zzz Unknown", listOf(MerchantRule("rajukirana", 1, null))).first)
    }

    @Test fun ruleForDeletedCategoryIsIgnored() {
        assertNull(guess("Qwerty Shop", listOf(MerchantRule("qwertyshop", 99, null))).first)
    }
}
