package com.kharcha.app.sms

import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Made-up examples of common SMS patterns: CRED payment ids, NEFT to a card's number, everyday merchant names. */
class EverydaySmsTest {
    private val accounts = listOf(
        Account(id = 1, name = "HSBC - Emergency", type = AccountType.BANK, last4 = "1111"),
        Account(id = 2, name = "StanChart card", type = AccountType.CREDIT_CARD, last4 = "2222"),
        Account(id = 3, name = "HDFC card", type = AccountType.CREDIT_CARD, last4 = "3333"),
    )

    @Test fun credVariantsAreCardPayments() {
        for (body in listOf(
            "Rs 1,500.00 debited from A/c XX1111 to CRED CCBP on 10-12-26. UPI Ref 123",
            "INR 1,200.50 debited from A/c XX4444 to CREDCLUB1 on 10-12-26",
        )) assertEquals(body, SmsKind.CARD_PAYMENT, SmsParser.parse(body)!!.kind)
    }

    @Test fun neftToTheCardsNumberNamesTheCard() {
        val body = "INR 4,000.75 debited from A/c XX1111 for NEFT VIA ONLINE TO CATB A/C ***2222 on 10-12-26"
        assertEquals(2L, SmsProcessor.cardNamedIn(body, "1111", accounts))
        assertNull(SmsProcessor.cardNamedIn("INR 500 debited from A/c XX1111 to VPA shop@upi", "1111", accounts))
    }

    @Test fun everydayMerchantsGetACategory() {
        val cats = com.kharcha.app.data.Seed.categories.flatMapIndexed { i, c ->
            val pid = (i + 1) * 100L
            listOf(com.kharcha.app.data.Category(id = pid, name = c.name, type = c.type)) +
                c.subs.mapIndexed { j, s -> com.kharcha.app.data.Category(id = pid + j + 1, name = s, type = c.type, parentId = pid) }
        }
        fun cat(m: String) = CategoryGuesser.guess(m, m, TxnType.EXPENSE, cats, emptyList()).first?.let { id -> cats.first { it.id == id }.name }
        assertEquals("Grocery/Food", cat("ETERNAL LIMITED"))
        assertEquals("Zomato", MerchantDirectory.displayName("ETERNAL LIMITED"))
        assertEquals("Blinkit", MerchantDirectory.displayName("BLINKMERCEPVTLTD"))
        assertEquals("Some Person", MerchantDirectory.displayName("Some Person"))
        assertEquals("Medical Expenses", cat("City Health Labs"))
        assertEquals("Transportation", cat("HP PAY"))
        assertEquals("Medical Expenses", cat("CITY CHEMIST"))
        assertEquals("Travel", cat("AGODA"))
        assertEquals("Investments & Insurance", cat("GODIGIT GENERAL INSURANCE"))
    }
}
