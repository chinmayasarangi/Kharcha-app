package com.kharcha.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultsTest {
    @Test fun readsAPrivateFile() {
        val d = Defaults.parse("""{"categories":[{"name":"Food","group":"NEEDS","budget":10.0,"icon":"cart","color":"FF2E7D32","subs":["Eating out"],"income":false}],
            "accounts":[{"name":"Bank","type":"BANK","color":"FF97144D"}],"plan":[{"name":"Rent","amount":5.0,"category":"Food","sub":"x"},{"name":"Move","amount":1.0,"to":"Bank"}],
            "vendors":[{"name":"My Shop","category":"Food","sub":null,"keys":["myshop"]}]}""")
        assertEquals("Food", d.categories.single().name); assertEquals(0xFF2E7D32, d.categories.single().color)
        assertEquals(AccountType.BANK, d.accounts.single().type); assertEquals(listOf("", "Bank"), d.plan.map { it.to }); assertEquals("My Shop", d.vendors.single().name)
    }

    @Test fun theSampleSaysNothingAboutAnyone() {
        assertTrue(Seed.sample.categories.all { it.budget == 0.0 }); assertTrue(Seed.sample.vendors.isEmpty())
    }
}
