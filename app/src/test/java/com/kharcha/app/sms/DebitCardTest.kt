package com.kharcha.app.sms

import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.TxnType
import org.junit.Assert.*
import org.junit.Test

/** What is paid with a debit card belongs to its bank account. Real wordings, made-up numbers and shops. */
class DebitCardTest {
    private val hdfc = Account(id = 1, uid = "h", name = "HDFC", last4 = "1111", debitCards = "4141, 4242")
    private val hdfcCard = Account(id = 2, uid = "hc", name = "HDFC Card", type = AccountType.CREDIT_CARD, last4 = "2222")
    private val sbiA = Account(id = 3, uid = "sa", name = "SBI One", last4 = "3333")
    private val sbiB = Account(id = 4, uid = "sb", name = "SBI Two", last4 = "4444", debitCards = "5555")
    private val pot = Account(id = 5, uid = "p", name = "HDFC - Holiday", parentUid = "h")
    private val kotak = Account(id = 6, uid = "k", name = "Kotak", debitCards = "4141")
    // Credit cards and the pot first, so nothing passes by luck of the order.
    private val all = listOf(hdfcCard, pot, sbiA, hdfc, sbiB, kotak)

    private fun account(sender: String, body: String): Long? =
        SmsProcessor.matchAccount(sender, body, SmsParser.parse(body)!!.last4, all)

    private val debit = listOf(
        "Alert!You've spent Rs500.00 On HDFC Bank Debit Card xx4141 At BIG STORE On 2026-12-10:10:00:00 Avl bal: 9000.00 Not you?Call 18000000000",
        "ALERT:You've withdrawn Rs.2000.00 via Debit Card xx4141 at +MAIN ROAD on 2026-12-10:10:00:00.Avl Bal Rs.9000.00.Not you?Call 18000000000.",
        "Spent Rs.500 From HDFC Bank Card x4141 At BIG STORE On 2026-12-10:10:00:00 Bal Rs.9000 Not You? Call 18000000000/SMS BLOCK DC 4141 to 7000000000",
        "Withdrawn Rs.2000 From HDFC Bank Card x4141 At MAIN ROAD On 2026-12-10:10:00:00 Bal Rs.9000 Not You? Call 18000000000/SMS BLOCK DC  4141 to 7000000000",
    )

    @Test fun everyWordingGoesToTheAccountOfTheCard() {
        for (b in debit) {
            val p = SmsParser.parse(b)!!
            assertTrue(b, SmsParser.isDebitCard(b))
            assertEquals(b, "4141", p.last4); assertEquals(TxnType.EXPENSE, p.type); assertEquals(SmsKind.NORMAL, p.kind)
            assertEquals(b, 1L, account("AX-HDFCBK", b))
        }
    }
    @Test fun aCardNotListedGoesToTheBankAndNeverToTheCreditCardOrAPot() {
        for (b in debit) assertEquals(b, 1L, account("AX-HDFCBK", b.replace("4141", "9090")))
        assertEquals(null, SmsProcessor.matchAccount("AX-HDFCBK", debit[2], "9090", listOf(hdfcCard)))
        // The shop's name mentions another bank: the sender counts.
        assertEquals(1L, account("AX-HDFCBK", debit[0].replace("4141", "9090").replace("BIG STORE", "SBI MART")))
    }
    @Test fun theCardDecidesBetweenTwoAccountsOfOneBank() {
        assertEquals(4L, account("VM-ATMSBI", "Dear Customer, transaction number 1234 for Rs500.00 by SBI Debit Card X5555 done at 6001 on 10Dec26 at 10:00:00. Your updated available balance is Rs9000."))
    }
    @Test fun cardsOfTwoBanksCanEndAlike() {
        assertEquals(6L, account("AX-KOTAKB", "Rs500.00 spent via Kotak Debit Card XX4141 at BIG STORE on 10/12/2026. Avl bal Rs9000 Not you?Tap https://kotak.com/KBANKT/Fraud"))
    }
    @Test fun creditCardsStayCreditCards() {
        val credit = listOf(
            "Spent Rs.500 On HDFC Bank Card 2222 At BIG STORE On 2026-12-10:10:00:00.Not You? To Block+Reissue Call 18000000000/SMS BLOCK CC 2222 to 7000000000",
            "Spent Rs.500 On HDFC Bank Card 2222 At Shop  Debit Card Walle On 2026-12-10:10:00:00.Not You? To Block+Reissue Call 18000000000/SMS BLOCK CC 2222 to 7000000000",
            "INR 500.00 spent using HDFC Bank Card XX2222 on 10-Dec-26 on BIG STORE. Avl Limit: INR 90,000.00",
            "Rs 500 spent on your HDFC credit card ending 2222 at BIG STORE on 10-12-26. Avl bal 90,000",
            "Rs 500 spent on HDFC card ending 2222 at BIG STORE on 10-12-26. Avl bal 90,000",
        )
        for (b in credit) assertEquals(b, 2L, account("AX-HDFCBK", b))
    }
    @Test fun thankYouForUsingACardIsAPayment() {
        val p = SmsParser.parse("HSBC:Thank you for using HSBC Debit Card XXXXX6666 for INR 500.00 on 10DEC at BIG STORE .To report fraudulent transaction call 18000000000 (local)")!!
        assertEquals(TxnType.EXPENSE, p.type); assertEquals("6666", p.last4)
    }
    @Test fun aCreditCardBillPaidByDebitCardComesFromThatAccount() {
        val p = SmsParser.parse("Rs.5000 spent via Debit Card xx4141 at CRED CLUB on 2026-12-10. Avl Bal Rs.9000")!!
        assertEquals(SmsKind.CARD_PAYMENT, p.kind); assertEquals("4141", p.last4); assertEquals("", p.cardLast4)
        assertEquals(1L, SmsProcessor.matchBank("AX-HDFCBK", p.last4, all))
    }

    private fun m(sender: String, body: String) = AccountScan.Msg(sender, body, 1000)
    @Test fun theScanFindsDebitCardsAndWhoseTheyAre() {
        val f = AccountScan.scan(listOf(m("AX-HDFCBK", debit[2].replace("4141", "9090")),
            m("AX-SBIDGT", "Dear Customer, Your A/C ending with 3333 has been debited for INR 295 on 10-12-26 towards annual maintenance charges for your SBI Debit Card ending with 7070")))
        assertEquals(setOf("HDFC|DEBIT_CARD|9090", "SBI|DEBIT_CARD|7070"), f.map { it.key }.toSet())
        val s = AccountScan.suggest(f, all)
        assertEquals("h", s["HDFC|DEBIT_CARD|9090"]); assertEquals("sa", s["SBI|DEBIT_CARD|7070"])
        // Two accounts and nothing that tells them apart: the user picks.
        val unsure = AccountScan.scan(listOf(m("VM-ATMSBI", "Dear Customer, transaction number 1234 for Rs500.00 by SBI Debit Card X8080 done at 6001 on 10Dec26 at 10:00:00. Your updated available balance is Rs9000.")))
        assertEquals("8080", unsure.single().last4); assertTrue(AccountScan.suggest(unsure, all).isEmpty())
        // A number once taken for a credit card can still be put right.
        assertEquals(1, AccountScan.unmapped(f, listOf(hdfcCard.copy(last4 = "9090"), sbiA.copy(debitCards = "7070"))).size)
    }
    @Test fun readsWhatTheUserTypes() {
        assertEquals(listOf("1234", "5678"), Account.cardNumbers(" 1234,5678 , 12, 1234, 99999"))
    }
}
