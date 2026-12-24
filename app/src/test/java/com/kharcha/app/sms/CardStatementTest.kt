package com.kharcha.app.sms

import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Cards
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class CardStatementTest {
    private val utc = ZoneOffset.UTC
    private fun at(d: String) = LocalDate.parse(d).atTime(12, 0).toInstant(utc).toEpochMilli()

    private val bank = Account(id = 1, uid = "bank", name = "Axis", type = AccountType.BANK)
    private val card = Account(id = 2, uid = "hdfc", name = "HDFC Card", type = AccountType.CREDIT_CARD,
        creditLimit = 100_000.0, statementDay = 15, dueDay = 5)
    private val addOn = Account(id = 3, uid = "addon", name = "HDFC Add-on", type = AccountType.CREDIT_CARD, cardGroup = "hdfc")

    private fun spend(acc: Long, amt: Double, d: String) = Txn(type = TxnType.EXPENSE, amount = amt, accountId = acc, timestamp = at(d))
    private fun pay(to: Long, amt: Double, d: String) = Txn(type = TxnType.TRANSFER, amount = amt, accountId = 1, toAccountId = to, timestamp = at(d))

    @Test fun billIsWhatWasSpentUpToTheStatementDay() {
        val txns = listOf(spend(2, 10_000.0, "2026-11-20"), spend(2, 5_000.0, "2026-12-10"), spend(2, 2_000.0, "2026-12-16"))
        val s = Cards.status(Cards.groups(listOf(bank, card)).single(), txns, LocalDate.parse("2026-12-20"), utc)
        assertEquals(LocalDate.parse("2026-12-15"), s.statementDate)
        assertEquals(15_000.0, s.statementAmount, 0.01)
        assertEquals(15_000.0, s.dueNow, 0.01)
        assertEquals(LocalDate.parse("2027-01-05"), s.dueDate)
        assertEquals(2_000.0, s.unbilled, 0.01)
        assertEquals(17_000.0, s.outstanding, 0.01)
        assertEquals(83_000.0, s.available, 0.01)
    }

    @Test fun paymentsAndRefundsAfterTheStatementPayTheBillFirst() {
        val txns = listOf(
            spend(2, 15_000.0, "2026-12-10"), spend(2, 2_000.0, "2026-12-16"),
            pay(2, 10_000.0, "2026-12-18"), spend(2, -1_000.0, "2026-12-19"),
        )
        val s = Cards.status(Cards.groups(listOf(card)).single(), txns, LocalDate.parse("2026-12-20"), utc)
        assertEquals(11_000.0, s.paidSinceStatement, 0.01)
        assertEquals(4_000.0, s.dueNow, 0.01)
        assertEquals(2_000.0, s.unbilled, 0.01)
    }

    @Test fun overpayingClearsTheBill() {
        val txns = listOf(spend(2, 5_000.0, "2026-12-10"), pay(2, 6_000.0, "2026-12-18"))
        val s = Cards.status(Cards.groups(listOf(card)).single(), txns, LocalDate.parse("2026-12-20"), utc)
        assertEquals(0.0, s.dueNow, 0.01)
        assertEquals(0.0, s.outstanding, 0.01)
    }

    @Test fun addOnCardSharesTheMainCardsBillAndLimit() {
        val groups = Cards.groups(listOf(bank, card, addOn))
        val g = groups.single()
        assertEquals(card.id, g.main.id)
        assertEquals(2, g.cards.size)
        val txns = listOf(spend(2, 6_000.0, "2026-12-01"), spend(3, 4_000.0, "2026-12-12"), pay(3, 3_000.0, "2026-12-17"))
        val s = Cards.status(g, txns, LocalDate.parse("2026-12-20"), utc)
        assertEquals(10_000.0, s.statementAmount, 0.01)
        assertEquals(7_000.0, s.dueNow, 0.01)
        assertEquals(7_000.0, s.outstanding, 0.01)
        assertEquals(100_000.0, s.limit, 0.01)
        assertEquals(6_000.0, s.byCard[2]!!, 0.01)
        assertEquals(1_000.0, s.byCard[3]!!, 0.01)
    }

    @Test fun moneyMovedBetweenCardsOfOneBillChangesNothing() {
        val g = Cards.groups(listOf(card, addOn)).single()
        val move = Txn(type = TxnType.TRANSFER, amount = 500.0, accountId = 2, toAccountId = 3, timestamp = at("2026-12-18"))
        val s = Cards.status(g, listOf(spend(2, 5_000.0, "2026-12-10"), move), LocalDate.parse("2026-12-20"), utc)
        assertEquals(5_000.0, s.dueNow, 0.01)
    }

    @Test fun linkToAMissingCardMeansItStandsAlone() {
        val orphan = addOn.copy(cardGroup = "gone")
        assertEquals(2, Cards.groups(listOf(card, orphan)).size)
    }

    @Test fun withoutAStatementDayEverythingOutstandingIsDue() {
        val plain = card.copy(statementDay = 0)
        val s = Cards.status(Cards.groups(listOf(plain)).single(), listOf(spend(2, 3_000.0, "2026-12-10")), LocalDate.parse("2026-12-20"), utc)
        assertNull(s.statementDate)
        assertEquals(3_000.0, s.dueNow, 0.01)
        assertEquals(LocalDate.parse("2027-01-05"), s.dueDate)
    }

    @Test fun shortMonthsUseTheirLastDay() {
        assertEquals(LocalDate.parse("2027-02-28"), Cards.lastOccurrence(31, LocalDate.parse("2027-03-10")))
        assertEquals(LocalDate.parse("2027-02-28"), Cards.nextOccurrence(30, LocalDate.parse("2027-01-31")))
    }

    // ---- recognising a bill payment by its amount ----

    private val other = Account(id = 4, uid = "icici", name = "ICICI Card", type = AccountType.CREDIT_CARD, statementDay = 1, dueDay = 20)
    private val today = LocalDate.parse("2026-12-20")
    private val history = listOf(spend(2, 15_000.0, "2026-12-10"), spend(2, 2_000.0, "2026-12-16"), spend(4, 3_456.0, "2026-11-25"))

    @Test fun amountDueFindsTheCard() {
        assertEquals(2L, Cards.billMatching(15_000.0, listOf(bank, card, other), history, today, zone = utc)!!.main.id)
        assertEquals(4L, Cards.billMatching(3_456.0, listOf(bank, card, other), history, today, zone = utc)!!.main.id)
    }

    @Test fun roundedOrFullOutstandingAlsoMatches() {
        assertEquals(2L, Cards.billMatching(15_000.6, listOf(card, other), history, today, zone = utc)!!.main.id)
        assertEquals(2L, Cards.billMatching(17_000.0, listOf(card, other), history, today, zone = utc)!!.main.id)
    }

    @Test fun otherAmountsDoNotMatch() {
        assertNull(Cards.billMatching(9_999.0, listOf(card, other), history, today, zone = utc))
        assertNull(Cards.billMatching(0.5, listOf(card, other), history, today, zone = utc))
    }

    @Test fun aPaidBillNoLongerMatches() {
        val paid = history + listOf(pay(2, 17_000.0, "2026-12-18"))
        assertNull(Cards.billMatching(15_000.0, listOf(card, other), paid, today, zone = utc))
    }

    @Test fun twoCardsOwingTheSameIsAmbiguous() {
        val same = listOf(spend(2, 5_000.0, "2026-12-10"), spend(4, 5_000.0, "2026-11-25"))
        assertNull(Cards.billMatching(5_000.0, listOf(card, other), same, today, zone = utc))
        // ...unless the SMS named the card.
        assertEquals(4L, Cards.billMatching(5_000.0, listOf(card, other), same, today, among = 4, zone = utc)!!.main.id)
    }

    @Test fun addOnCardPaymentMatchesTheSharedBill() {
        val txns = listOf(spend(2, 4_000.0, "2026-12-01"), spend(3, 6_000.0, "2026-12-05"))
        assertEquals(2L, Cards.billMatching(10_000.0, listOf(card, addOn), txns, today, among = 3, zone = utc)!!.main.id)
    }
}
