package com.kharcha.app.money

import com.kharcha.app.data.*
import com.kharcha.app.util.Fmt
import com.kharcha.app.work.MoneyAlerts
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

private val today: LocalDate = LocalDate.of(2027, 1, 10)
private val salaryCat = Category(id = 1, uid = "sal", name = "Salary", type = TxnType.INCOME)
private val food = Category(id = 2, uid = "food", name = "Food", type = TxnType.EXPENSE, group = CategoryGroup.WANTS)
private val saving = Category(id = 3, uid = "sav", name = "Savings", type = TxnType.EXPENSE, group = CategoryGroup.SAVINGS)
private val needs = Category(id = 4, uid = "rent", name = "Rent", type = TxnType.EXPENSE, group = CategoryGroup.NEEDS)
private val bankA = Account(id = 1, uid = "a", name = "Bank A", openingBalance = 10_000.0)
private val bankB = Account(id = 2, uid = "b", name = "Bank B", openingBalance = 50_000.0)
private val pot = Account(id = 3, uid = "p", name = "Bank A - Trip", parentUid = "a", openingBalance = 5_000.0)
private val card = Account(id = 4, uid = "c", name = "Card", type = AccountType.CREDIT_CARD, statementDay = 5, dueDay = 20)

private var nextId = 100L
private fun at(d: LocalDate, hour: Int = 12, min: Int = 0) = Fmt.millis(d) + (hour * 60 + min) * 60_000L
private fun spend(d: LocalDate, amount: Double, who: String, cat: Long? = 2, account: Long = 1, hour: Int = 12, min: Int = 0, tags: String = "", source: String = "SMS", bill: Long? = null) =
    (nextId++).let { Txn(id = it, uid = "t$it", type = TxnType.EXPENSE, amount = amount, merchant = who, accountId = account, categoryId = cat, timestamp = at(d, hour, min), tags = tags, source = source, billId = bill) }
private fun salary(d: LocalDate, amount: Double = 80_000.0, account: Long = 1) =
    (nextId++).let { Txn(id = it, uid = "t$it", type = TxnType.INCOME, amount = amount, accountId = account, categoryId = 1, timestamp = at(d)) }
private fun move(d: LocalDate, amount: Double, from: Long, to: Long) =
    (nextId++).let { Txn(id = it, uid = "t$it", type = TxnType.TRANSFER, amount = amount, accountId = from, toAccountId = to, timestamp = at(d)) }
private fun books(txns: List<Txn> = emptyList(), bills: List<Bill> = emptyList(), loans: List<Loan> = emptyList(), accounts: List<Account> = listOf(bankA, bankB, pot, card), day: LocalDate = today) =
    Books(accounts, txns, listOf(salaryCat, food, saving, needs), bills, loans, "me", 1, day)
private fun bill(name: String, amount: Double, due: LocalDate, account: Long = 1, to: Long? = null, type: TxnType = TxnType.EXPENSE) =
    Bill(id = nextId++, uid = "bill$name", name = name, amount = amount, type = type, accountId = account, toAccountId = to, nextDue = due.toEpochDay())
private fun find(t: List<Txn>, notes: Map<String, RegularNote> = emptyMap(), day: LocalDate = today) = Regulars.find(t, listOf(food, needs), notes, day)
/** One charge a month, the latest on 5 Jan 2027, oldest first. */
private fun monthly(who: String, vararg amounts: Double, cat: Long = 2) =
    amounts.mapIndexed { i, a -> spend(LocalDate.of(2027, 1, 5).minusMonths((amounts.size - 1 - i).toLong()), a, who, cat) }

class RegularsTest {
    @Test fun findsAMonthlySubscription() {
        val r = find(monthly("Streamly", 199.0, 199.0, 199.0)).single()
        assertEquals(Frequency.MONTHLY, r.every); assertEquals(LocalDate.of(2027, 2, 5), r.next)
        assertEquals(2388.0, r.yearly, 0.01); assertNull(r.rise)
    }
    @Test fun twoMonthsAreNotEnough() = assertTrue(find(monthly("Streamly", 199.0, 199.0)).isEmpty())
    @Test fun flagsAPriceRise() {
        val r = find(monthly("Streamly", 199.0, 199.0, 199.0, 249.0)).single()
        assertEquals(199.0, r.rise!!.from, 0.0); assertEquals(249.0, r.rise!!.to, 0.0)
    }
    @Test fun billsThatVaryAreNotPriceRises() = assertNull(find(monthly("Power Co", 910.0, 1040.0, 980.0, 1100.0)).single().rise)
    @Test fun irregularShoppingIsNotRegular() {
        val d = listOf(0L, 3, 11, 30, 31, 47).map { spend(today.minusDays(it), 250.0, "Corner Shop") }
        assertTrue(find(d).isEmpty())
    }
    @Test fun findsASubscriptionAtAShopThatSellsOtherThings() {
        val other = listOf(2L, 9, 20, 44, 51).mapIndexed { i, d -> spend(today.minusDays(d), 700.0 + 113 * i, "Bazaar") }
        assertEquals(299.0, find(monthly("Bazaar", 299.0, 299.0, 299.0) + other).single().amount, 0.0)
    }
    @Test fun yearlyNeedsTwoAndIsAnnouncedEarly() {
        val r = find(listOf(spend(LocalDate.of(2025, 1, 20), 1499.0, "Shop Prime"), spend(LocalDate.of(2026, 1, 20), 1499.0, "Shop Prime"))).single()
        assertEquals(Frequency.YEARLY, r.every); assertTrue(r.dueSoon(today))
    }
    @Test fun stoppedOnesDisappear() = assertTrue(find(monthly("Streamly", 199.0, 199.0, 199.0), day = LocalDate.of(2027, 3, 1)).isEmpty())
    @Test fun ignoredOnesStayAway() {
        val t = monthly("Streamly", 199.0, 199.0, 199.0)
        assertTrue(find(t, mapOf(find(t).single().key to RegularNote(RegularChoice.IGNORE, 0))).isEmpty())
    }
    @Test fun asksAfterHalfAYearUntilAnswered() {
        val t = monthly("Streamly", *DoubleArray(8) { 199.0 })
        val r = find(t).single()
        assertTrue(r.worthAsking(today))
        assertFalse(find(t, mapOf(r.key to RegularNote(RegularChoice.KEEP, today.toEpochDay()))).single().worthAsking(today))
    }
    @Test fun rentIsNeverQuestioned() = assertFalse(find(monthly("Landlord", *DoubleArray(9) { 15_000.0 }, cat = 4)).single().worthAsking(today))
}

class ForecastTest {
    @Test fun safeToSpendLeavesBillsAndPotsAlone() {
        val s = Forecast.safe(books(listOf(salary(LocalDate.of(2026, 12, 31), 0.01)), listOf(bill("Rent", 6_000.0, today.plusDays(5)))), emptyList(), setOf("a"))
        assertEquals(LocalDate.of(2027, 1, 31), s.until); assertEquals(21, s.days)
        assertEquals(4_000.0, s.total, 0.02); assertEquals(190.0, s.perDay, 0.0)
        assertEquals(55_000.0, s.setAside, 0.0)
    }
    @Test fun potsAndCardsAreNotCountedByDefault() = assertEquals(setOf(1L, 2L), Forecast.defaultCounted(listOf(bankA, bankB, pot, card)))
    @Test fun laterIncomeDoesNotCoverAnEarlierBill() {
        val b = books(bills = listOf(bill("Rent", 12_000.0, today.plusDays(3)), bill("Payout", 9_000.0, today.plusDays(9), type = TxnType.INCOME)))
        val s = Forecast.safe(b, emptyList(), setOf("a"))
        assertEquals(-2_000.0, s.total, 0.01); assertEquals(0.0, s.perDay, 0.0)
    }
    @Test fun billsAfterPaydayDontCount() {
        val b = books(listOf(salary(LocalDate.of(2026, 12, 15), 0.01)), listOf(bill("Rent", 6_000.0, LocalDate.of(2027, 1, 16))))
        assertEquals(10_000.0, Forecast.safe(b, emptyList(), setOf("a")).total, 0.02)
    }
    @Test fun aTransferBetweenCountedAccountsChangesNothing() {
        val b = books(bills = listOf(bill("Move", 3_000.0, today.plusDays(2), to = 2, type = TxnType.TRANSFER)))
        assertEquals(60_000.0, Forecast.safe(b, emptyList(), setOf("a", "b")).total, 0.0)
        assertEquals(7_000.0, Forecast.safe(b, emptyList(), setOf("a")).total, 0.0)
    }
    @Test fun cardDueIsTakenOffOnce() {
        val t = listOf(spend(LocalDate.of(2026, 12, 28), 2_000.0, "Shoes", account = 4), spend(LocalDate.of(2027, 1, 8), 700.0, "Books", account = 4))
        val p = Forecast.planned(books(t, listOf(bill("Card bill", 2_000.0, today.plusDays(9), to = 4, type = TxnType.TRANSFER))), emptyList(), LocalDate.of(2027, 2, 1))
        val due = p.single()
        assertEquals(2_000.0, due.amount, 0.0); assertEquals(LocalDate.of(2027, 1, 20), due.day); assertEquals(Planned.Kind.CARD, due.kind)
    }
    @Test fun aBillPaidButNotTickedOffIsNotCountedAgain() {
        val b = books(listOf(spend(today.minusDays(1), 6_000.0, "Landlord")), listOf(bill("Rent", 6_000.0, today)))
        assertTrue(Forecast.planned(b, emptyList(), today.plusDays(10)).isEmpty())
    }
    @Test fun aBillMissedForMonthsCountsOnce() {
        val p = Forecast.planned(books(bills = listOf(bill("Gym", 500.0, today.minusMonths(6)))), emptyList(), today.plusDays(5))
        assertEquals(1, p.count { it.day == today })
    }
    @Test fun emisContinueAfterThePaidOnes() {
        val l = Loan(id = 1, uid = "l", name = "Bike", principal = 12_000.0, annualRate = 0.0, tenureMonths = 12, emi = 1_000.0, firstDue = LocalDate.of(2026, 11, 15).toEpochDay(), paidBefore = 2, accountId = 1)
        val p = Forecast.planned(books(loans = listOf(l)), emptyList(), LocalDate.of(2027, 2, 1)).single()
        assertEquals(LocalDate.of(2027, 1, 15), p.day)
    }
    @Test fun aSubscriptionThatIsAlsoABillCountsOnce() {
        val t = monthly("Streamly", 199.0, 199.0, 199.0)
        val until = LocalDate.of(2027, 2, 10)
        assertEquals(1, Forecast.planned(books(t), find(t), until).size)
        assertEquals(1, Forecast.planned(books(t, listOf(bill("Streamly", 199.0, LocalDate.of(2027, 2, 5)))), find(t), until).size)
    }
    @Test fun warnsAndSuggestsAnAccountWithEnough() {
        val o = Forecast.outlook(books(bills = listOf(bill("Fees", 18_200.0, today.plusDays(4)))), emptyList())
        val s = o.shortfalls.single()
        // The pot is part of the same bank account, so its 5,000 is there to pay with.
        assertEquals(3_200.0, s.short, 0.01); assertEquals(today.plusDays(4), s.day); assertEquals("Bank B", s.moveFrom?.name); assertTrue(s.certain)
        assertEquals("On 14 Jan 2027, Bank A falls ₹3,200 short for Fees. Bank B has enough to cover it.", MoneyAlerts.shortText(s))
    }
    @Test fun everydaySpendingAloneIsOnlyALikelyShortfall() {
        val t = (1L..30).map { spend(today.minusDays(it), 900.0, "Shop $it") }
        val a = bankA.copy(openingBalance = 28_000.0)
        val o = Forecast.outlook(books(t, accounts = listOf(a, bankB)), emptyList())
        assertFalse(o.shortfalls.single().certain); assertEquals(900.0, o.everyday, 1.0)
    }
    @Test fun anAccountWithNoBalanceEnteredIsNotCalledShort() {
        val empty = bankA.copy(openingBalance = 0.0)
        val fees = listOf(bill("Fees", 5_000.0, today.plusDays(5)))
        fun look(vararg a: Account, t: List<Txn> = emptyList(), bills: List<Bill> = fees) = Forecast.outlook(books(t, bills, accounts = a.toList()), emptyList())
        val o = look(empty, bankB)
        assertTrue(o.shortfalls.isEmpty()); assertEquals("Bank A", o.notEntered.single().name)
        assertTrue("nothing due, nothing to ask", look(empty, bankB, bills = emptyList()).notEntered.isEmpty())
        // Known again as soon as it, or a pot in it, has a balance or a transaction.
        assertEquals(4_000.0, look(empty.copy(openingBalance = 1_000.0), bankB).shortfalls.single().short, 0.01)
        assertTrue(look(empty, pot.copy(openingBalance = 9_000.0), bankB).let { it.notEntered.isEmpty() && it.shortfalls.isEmpty() })
        assertEquals(1, look(empty, bankB, t = listOf(move(today, 1_000.0, 2, 1))).shortfalls.size)
        // What it sends to another account is not new money.
        val sends = look(empty, bankB, bills = listOf(bill("Save", 2_000.0, today.plusDays(3), to = 2, type = TxnType.TRANSFER)))
        assertEquals("Bank A", sends.notEntered.single().name); assertTrue(sends.total.all { it == 50_000.0 })
        assertTrue(books(accounts = listOf(empty)).nothingEntered); assertFalse(books(accounts = listOf(empty, bankB)).nothingEntered)
        // Every account left out: still no crash.
        assertTrue(look(empty).total.all { it == 0.0 })
    }
    @Test fun anImpossibleBalanceIsLeftOut() {
        val o = Forecast.outlook(books(accounts = listOf(bankA.copy(openingBalance = -500.0), bankB)), emptyList())
        assertEquals("Bank A", o.unknown.single().name); assertTrue(o.shortfalls.isEmpty()); assertEquals(50_000.0, o.total.first(), 0.0)
    }
    @Test fun lateSalaryIsExpectedAnyDay() {
        val s = salary(LocalDate.of(2026, 12, 8))
        assertEquals(today.plusDays(1), books(listOf(s)).nextPayday(s))
    }
    @Test fun saysWhenABalanceCantBeRight() {
        val b = books(accounts = listOf(bankA.copy(openingBalance = -500.0), bankB))
        assertEquals("Bank A", Forecast.safe(b, emptyList(), null).wrong.single().name)
        assertTrue("not counted, not a problem", Forecast.safe(b, emptyList(), setOf("b")).wrong.isEmpty())
        assertTrue("the pot covers it", Forecast.safe(books(accounts = listOf(bankA.copy(openingBalance = -500.0), pot)), emptyList(), null).wrong.isEmpty())
    }
    @Test fun nothingAtAllDoesNotCrash() {
        val b = books(accounts = emptyList())
        assertEquals(0.0, Forecast.safe(b, emptyList(), null).perDay, 0.0); assertEquals(Forecast.DAYS, Forecast.outlook(b, emptyList()).total.size)
    }
}

class UnusualTest {
    private fun check(t: List<Txn>, dup: List<Pair<Txn, Txn>> = emptyList(), person: Set<Long> = emptySet(), notes: Map<String, RegularNote> = emptyMap()) =
        Unusual.find(books(t), find(t, notes), dup, person, notes)
    private val history = (0L until 40).map { spend(today.minusDays(40 + it), 200.0 + it, "Cafe ${'A' + (it % 20).toInt()}lpha") }
    private fun List<Finding>.of(k: Finding.Kind) = filter { it.kind == k }

    @Test fun sameAmountTwiceWithinAnHour() {
        val a = spend(today, 450.0, "Pizza Place", hour = 12); val b = spend(today, 450.0, "Pizza Place", hour = 12, min = 20)
        assertEquals(1, check(listOf(a, b)).of(Finding.Kind.DOUBLE).size)
        assertTrue("the duplicate check already asks", check(listOf(a, b), dup = listOf(b to a)).isEmpty())
        val back = spend(today, -450.0, "Pizza Place", hour = 15)
        assertTrue("already refunded", check(listOf(a, b, back)).of(Finding.Kind.DOUBLE).isEmpty())
    }
    @Test fun sameAmountLaterInTheDayIsFine() = assertTrue(check(listOf(spend(today, 450.0, "Pizza Place", hour = 9), spend(today, 450.0, "Pizza Place", hour = 14))).isEmpty())
    @Test fun farAboveTheUsual() {
        assertEquals(1, check(history + spend(today, 5_000.0, "Cafe Alpha")).of(Finding.Kind.LARGE).size)
        assertTrue(check(history + spend(today, 600.0, "Cafe Alpha")).of(Finding.Kind.LARGE).isEmpty())
        assertTrue("savings are meant to be large", check(history.map { it.copy(categoryId = 3) } + spend(today, 9_000.0, "Cafe Alpha", cat = 3)).of(Finding.Kind.LARGE).isEmpty())
    }
    @Test fun firstPaymentToAPerson() {
        val t = spend(today, 900.0, "Asha Verma")
        assertEquals(1, check(history + t, person = setOf(t.id)).of(Finding.Kind.NEW_PAYEE).size)
        assertTrue("small payments to a new shop are normal", check(history + t).of(Finding.Kind.NEW_PAYEE).isEmpty())
        assertTrue("no history yet", check(listOf(t), person = setOf(t.id)).isEmpty())
        val before = spend(today.minusDays(60), 100.0, "Asha Verma")
        assertTrue(check(history + before + t, person = setOf(t.id)).of(Finding.Kind.NEW_PAYEE).isEmpty())
    }
    @Test fun refundThatNeverCame() {
        val t = spend(today.minusDays(15), 1_200.0, "Shoe Shop", tags = RefundTag.of(today.minusDays(2)))
        assertEquals(1, check(listOf(t)).of(Finding.Kind.REFUND_LATE).size)
        assertTrue(check(listOf(t, spend(today.minusDays(1), -1_200.0, "Shoe Shop"))).isEmpty())
        assertTrue(check(listOf(t.copy(tags = RefundTag.of(today)))).isEmpty())
    }
    @Test fun chargedAfterCancelling() {
        val t = monthly("Streamly", 199.0, 199.0, 199.0)
        val key = find(t).single().key
        assertEquals(1, check(t, notes = mapOf(key to RegularNote(RegularChoice.CANCELLED, LocalDate.of(2026, 12, 20).toEpochDay()))).of(Finding.Kind.CANCELLED).size)
        assertTrue(check(t, notes = mapOf(key to RegularNote(RegularChoice.CANCELLED, today.toEpochDay()))).isEmpty())
    }
    @Test fun refundTagKeepsOtherTags() {
        val tags = RefundTag.set("goa, trip", today)
        assertEquals("goa, trip, refund by 10 Jan 2027", tags); assertEquals(today, RefundTag.date(tags)); assertEquals("goa, trip", RefundTag.set(tags, null))
        assertNull(RefundTag.date("refund by 45 Foo 2027"))
    }
}

class SalarySplitTest {
    private val pay = salary(today.minusDays(1))
    @Test fun usesTheSavedPlanFirst() {
        val s = SalarySplit.suggest(books(listOf(pay)), mapOf("p" to 5_000.0, "b" to 20_000.0))!!
        assertEquals(Split.Basis.PLAN, s.basis); assertEquals(55_000.0, s.left, 0.0)
        assertTrue(s.shares.first { it.to.uid == "p" }.sameBank); assertFalse(s.shares.first { it.to.uid == "b" }.sameBank)
    }
    @Test fun elseScheduledTransfersElseLastMonth() {
        val b = bill("To B", 7_000.0, today, to = 2, type = TxnType.TRANSFER)
        assertEquals(Split.Basis.SCHEDULED, SalarySplit.suggest(books(listOf(pay), listOf(b)), emptyMap())!!.basis)
        val s = SalarySplit.suggest(books(listOf(pay, move(today.minusDays(20), 3_000.0, 1, 3))), emptyMap())!!
        assertEquals(Split.Basis.LAST_MONTH, s.basis); assertEquals(3_000.0, s.shares.single().amount, 0.0)
        assertEquals(Split.Basis.NONE, SalarySplit.suggest(books(listOf(pay)), emptyMap())!!.basis)
    }
    @Test fun ticksWhatHasBeenMoved() {
        val s = SalarySplit.suggest(books(listOf(pay, move(today, 5_000.0, 1, 3))), mapOf("p" to 5_000.0, "b" to 20_000.0))!!
        assertTrue(s.shares.first { it.to.uid == "p" }.done); assertTrue(s.open)
        assertFalse(SalarySplit.suggest(books(listOf(pay, move(today, 5_000.0, 1, 3))), mapOf("p" to 5_000.0))!!.open)
    }
    @Test fun moneyThatReachedTheOtherBankGoesOnToItsPot() {
        val far = Account(id = 5, uid = "bp", name = "Bank B - Gym", parentUid = "b")
        val far2 = Account(id = 6, uid = "bq", name = "Bank B - Books", parentUid = "b")
        val all = listOf(bankA, bankB, pot, far, far2)
        val plan = mapOf("bp" to 2_000.0, "bq" to 1_000.0)
        fun from(vararg t: Txn) = SalarySplit.suggest(books(listOf(pay) + t, accounts = all), plan)!!.shares.associate { it.to.uid to it.from.uid }
        assertEquals(mapOf("bp" to "a", "bq" to "a"), from())
        val arrived = move(today, 3_000.0, 1, 2)
        assertEquals(mapOf("bp" to "b", "bq" to "b"), from(arrived))
        assertEquals("only 1,000 is left", mapOf("bp" to "a", "bq" to "b"), from(arrived, move(today, 2_000.0, 2, 5)))
    }
    @Test fun onlyForAFreshSalaryOfThisUser() {
        assertNull(SalarySplit.suggest(books(listOf(salary(today.minusDays(20)))), emptyMap()))
        assertNull(SalarySplit.suggest(books(listOf(pay.copy(owner = "someone"))), emptyMap()))
    }
}

class MoneyAlertsTest {
    private fun due(t: List<Txn>, bills: List<Bill> = emptyList(), from: LocalDate) =
        MoneyAlerts.due(Money.of(books(t, bills), MoneyState(), emptyList(), emptySet()), at(from, 0))

    @Test fun oldFindingsAreNotNews() {
        val t = listOf(spend(today, 450.0, "Pizza Place", hour = 9), spend(today, 450.0, "Pizza Place", hour = 9, min = 5))
        assertEquals(1, due(t, from = today).size); assertTrue(due(t, from = today.plusDays(1)).isEmpty())
    }
    @Test fun everyRouteIsAllowed() {
        val t = listOf(salary(today)) + monthly("Streamly", 199.0, 199.0, 199.0, 249.0).map { it.copy(timestamp = it.timestamp + 5 * 86_400_000L) } +
            spend(today, 450.0, "Pizza Place", hour = 9) + spend(today, 450.0, "Pizza Place", hour = 9, min = 5)
        val a = due(t, listOf(bill("Fees", 200_000.0, today.plusDays(3))), today.minusDays(5))
        assertEquals(setOf("checks", "forecast", "regular", "split"), a.map { it.route }.toSet())
        assertEquals(a.size, a.map { it.key }.toSet().size)
    }
    @Test fun farAwayShortfallsWait() = assertTrue(due(emptyList(), listOf(bill("Fees", 30_000.0, today.plusDays(20))), today).isEmpty())
}
