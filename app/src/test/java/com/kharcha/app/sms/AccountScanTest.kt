package com.kharcha.app.sms

import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import org.junit.Assert.*
import org.junit.Test

class AccountScanTest {
    private fun m(sender: String, body: String, t: Long = 1000) = AccountScan.Msg(sender, body, t)
    private val bankSms = List(6) { m("AX-HDFCBK", "Rs.${100 + it}.00 debited from A/c XX1111 to VPA shop$it@ybl on 10-12-26. UPI Ref 2$it") }
    private val cardSms = List(5) { m("AX-HDFCBK", "Rs.${500 + it}.00 spent on your HDFC credit card ending 2222 at STORE$it on 10-12-26") }

    @Test fun findsAccountAndCardNumbersPerBank() {
        val f = AccountScan.scan(bankSms + cardSms + m("AX-HDFCBK", "Use OTP 123456 for card ending 3333"))
        assertEquals(setOf("HDFC|ACCOUNT|1111", "HDFC|CARD|2222"), f.map { it.key }.toSet())
        assertEquals(6, f.first { it.last4 == "1111" }.count)
    }
    @Test fun rareNumbersAndNonBankSendersAreIgnored() {
        val f = AccountScan.scan(listOf(bankSms[0], m("9876543210", bankSms[1].body)))
        assertTrue(f.isEmpty())
    }
    @Test fun numbersAlreadyOnAnAccountAreSkipped() {
        val f = AccountScan.scan(bankSms + cardSms)
        val accs = listOf(Account(id = 1, uid = "a", name = "HDFC", last4 = "1111"))
        assertEquals(listOf("2222"), AccountScan.unmapped(f, accs).map { it.last4 })
    }
    @Test fun suggestsBankAccountsForTheBankAndEachOnlyOnce() {
        val f = AccountScan.scan(bankSms + cardSms)
        val accs = listOf(
            Account(id = 1, uid = "h", name = "HDFC", type = AccountType.BANK),
            Account(id = 2, uid = "x", name = "Axis", type = AccountType.BANK),
            Account(id = 3, uid = "hc", name = "HDFC Card", type = AccountType.CREDIT_CARD),
            Account(id = 4, uid = "pot", name = "HDFC - Holiday", parentUid = "h"),
        )
        val s = AccountScan.suggest(f, accs)
        assertEquals("h", s["HDFC|ACCOUNT|1111"]); assertEquals("hc", s["HDFC|CARD|2222"])
    }
    @Test fun busyRecentNumbersWithNoAccountAreSuggestedAsNew() {
        val busy = List(12) { m("AX-HDFCBK", "Rs.${100 + it}.00 debited from A/c XX7777 to VPA s$it@ybl on 10-12-26. UPI Ref 3$it", t = 5000) }
        val f = AccountScan.scan(busy)
        assertEquals("NEW", AccountScan.suggest(f, emptyList(), now = 6000)["HDFC|ACCOUNT|7777"])
        assertNull(AccountScan.suggest(f, emptyList(), now = 5000 + 400L * 24 * 3600 * 1000)["HDFC|ACCOUNT|7777"])
    }
    @Test fun readsBackupFileKeepingOnlyRecentReceivedMessages() {
        val json = """{"listSms":[{"adress":"AX-HDFCBK","body":"x","time":5000,"type":1},{"adress":"AX-HDFCBK","body":"y","time":5000,"type":2},{"adress":"AX-HDFCBK","body":"z","time":10,"type":1}]}"""
        assertEquals(listOf("x"), AccountScan.parseBackup(json, since = 1000).map { it.body })
    }

    private fun plan(msgs: List<AccountScan.Msg>, accs: List<Account> = emptyList(), seen: Set<String> = emptySet(), now: Long = 6000) =
        AccountScan.plan(AccountScan.scan(msgs, minCount = 1), accs, seen, now)
    private fun AccountScan.Plan.text() = picks.map { "${it.bank} ${if (it.debitCard) "debit" else if (it.card) "card" else "account"} ${it.last4} ${it.target}" }.toSet()

    @Test fun addsTheUsersOwnAccountsAndCards() {
        assertEquals(setOf("HDFC account 1111 NEW", "HDFC card 2222 NEW"), plan(bankSms + cardSms).text())
        val other = List(3) { m("VM-PNBSMS", "Rs.${10 + it}.00 debited from A/c XX4444 to VPA s$it@ybl on 10-12-26.") }
        assertEquals("a bank the app has no other hints for", setOf("PNB account 4444 NEW"), plan(other).text())
    }
    @Test fun othersNumbersOldOnesAndSingleMessagesAreNotAdded() {
        val credits = List(9) { m("AX-HDFCBK", "Rs.${100 + it}.00 credited to A/c XX5555 on 10-12-26 by NEFT") }
        assertTrue("money sent to somebody", plan(credits).picks.isEmpty())
        assertTrue(plan(bankSms.take(1)).picks.isEmpty())
        assertTrue("not used for half a year", plan(bankSms, now = 1000 + 200L * 24 * 3600 * 1000).picks.isEmpty())
    }
    @Test fun knownArchivedAndDeletedOnesDontComeBack() {
        assertTrue(plan(bankSms, listOf(Account(uid = "a", name = "Old", last4 = "1111", archived = true))).picks.isEmpty())
        assertTrue(plan(bankSms, seen = plan(bankSms).keys).picks.isEmpty())
    }
    @Test fun anAccountTheUserMadeGetsTheNumberAndDoubtIsLeftToThem() {
        val one = listOf(Account(uid = "h", name = "HDFC"))
        assertEquals(setOf("HDFC account 1111 h"), plan(bankSms, one).text())
        val two = plan(bankSms, one + Account(uid = "i", name = "HDFC Joint"))
        assertTrue(two.picks.isEmpty()); assertEquals(1, two.unclear)
    }
    @Test fun aDebitCardGoesToItsBanksOnlyAccount() {
        val debit = List(2) { m("AX-HDFCBK", "Rs.${40 + it}.00 spent on HDFC Bank Debit Card x6666 at STORE$it on 10-12-26") }
        assertEquals(setOf("HDFC account 1111 NEW", "HDFC debit 6666 NEW1111"), plan(bankSms + debit).text())
        val second = List(3) { m("AX-HDFCBK", "Rs.${70 + it}.00 debited from A/c XX7777 to VPA t$it@ybl on 10-12-26.") }
        assertEquals("two accounts: the user says which", 1, plan(bankSms + second + debit).unclear)
    }
}

class BoilerplateMerchantTest {
    @Test fun bankFraudLineIsNotTheMerchant() {
        val a = SmsParser.parse("Rs 250.00 debited from A/c XX1111 on 10-12-26. To report fraud call 1800-000-000. Avl bal Rs 5,000")!!
        assertFalse(a.merchant.contains("report", ignoreCase = true) || a.merchant.contains("fraud", ignoreCase = true))
        val b = SmsParser.parse("Rs 99.00 spent on card XX2222 at BIG STORE on 10-12-26. Not you? Report fraud at 1800-000-000")!!
        assertEquals("BIG Store", b.merchant)
    }
    @Test fun realMerchantsBeforeTheBoilerplateStillWork() {
        val c = SmsParser.parse("Rs 120.00 debited from A/c XX1111 to VPA tea@ybl on 10-12-26. If not you, report fraud on 1800")!!
        assertEquals("Tea", c.merchant)
    }
}
