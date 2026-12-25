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

/** Which pots pay for card spending. */
class CoverTest {
    private fun a(id: Long, name: String, parent: String = "", type: AccountType = AccountType.BANK, open: Double = 9_000.0) = Account(id = id, uid = "a$id", name = name, parentUid = parent, type = type, openingBalance = open)
    private fun c(id: Long, name: String, parent: Long? = null) = Category(id = id, uid = "c$id", name = name, type = TxnType.EXPENSE, parentId = parent)
    private val accs = listOf(
        a(1, "ICICI"), a(2, "ICICI - Expenses", "a1"), a(3, "ICICI - Income", "a1"), a(4, "BOB"), a(5, "BOB - Music", "a4"), a(6, "BOB - Fun&Treats", "a4"), a(7, "BOB - Extra", "a4"), a(8, "BOB - Junior", "a4"),
        a(9, "YES - Trekking"), a(10, "CITI"), a(11, "CITI - Yoga", "a10"), a(12, "CITI - Swimming", "a10"), a(13, "IDFC - Pension"), a(14, "IDFC X - Home"), a(15, "AU - Rainy Day"),
        a(20, "ICICI Card", type = AccountType.CREDIT_CARD), a(21, "IDFC Card", type = AccountType.CREDIT_CARD), a(22, "Cash", type = AccountType.CASH),
    )
    private val cats = listOf(
        c(1, "Music Lessons"), c(2, "Fun & Treats Fund"), c(3, "Toys", 2), c(4, "Trekking"), c(5, "Trekking", 4), c(6, "Pensions & Policies"), c(7, "Old Age", 6), c(8, "Swimming&Yoga"), c(9, "Swimming", 8), c(10, "Studio/yoga", 8),
        c(11, "Rainy Day"), c(12, "Nursery"), c(13, "Transportation"), c(14, "Extra", 13), c(15, "Bakery"), c(16, "Repairs"), c(17, "Miscellaneous"),
    )
    private val fees = Bill(id = 1, uid = "b1", name = "Fees", amount = 100.0, type = TxnType.EXPENSE, accountId = 8, categoryId = 12, nextDue = 0)
    private val start = Fmt.millis(LocalDate.of(2027, 1, 1))
    private val late = LocalDate.of(2027, 1, 28)
    private val plan = CoverMatch.plan(null, accs, cats, listOf(fees), start)!!
    private fun pay(amount: Double, top: Long?, sub: Long? = null, day: LocalDate = late, account: Long = 20) = spend(day, amount, "Shop", top, account).copy(subCategoryId = sub)
    private fun cover(t: List<Txn>, p: CoverPlan = plan, ledger: Map<String, Map<String, Double>> = emptyMap(), day: LocalDate = late, accounts: List<Account> = accs, categories: List<Category> = cats) =
        Cover.of(Books(accounts, t, categories, emptyList(), emptyList(), "me", 1, day), p, ledger)
    private fun moved(from: Long, amount: Double, n: Int = 0) = move(late, amount, from, 2).copy(uid = Cover.uid("m", n))

    @Test fun matchesPotsByName() {
        assertEquals("a2", plan.payer)
        assertEquals(mapOf("c1" to "a5", "c2" to "a6", "c4" to "a9", "c6" to "a13", "c9" to "a12", "c10" to "a11", "c11" to "a15", "c12" to "a8"), plan.links.filterValues { it.isNotEmpty() })
        assertEquals("every main category is decided", cats.filter { it.parentId == null }.map { it.uid }.toSet(), plan.links.keys.filter { k -> cats.first { it.uid == k }.parentId == null }.toSet())
    }
    @Test fun matchesTheStartingCategoriesToo() {
        val l = CoverMatch.suggest(listOf(a(1, "Bank Exp"), a(2, "Trips"), a(3, "Gym"), a(4, "Education"), a(5, "Savings")), listOf(c(1, "Travel"), c(2, "Fitness & Sports"), c(3, "Studies"), c(4, "Interest")), emptyList(), "a1")
        assertEquals(mapOf("c1" to "a2", "c2" to "a3", "c3" to "a4"), l)
    }
    @Test fun suggestingAgainKeepsWhatTheUserSet() {
        val mine = plan.copy(links = plan.links + ("c12" to "a7") + ("c4" to ""), chosen = setOf("c12", "c4"))
        val again = CoverMatch.plan(mine, accs, cats, listOf(fees), 5)!!
        assertEquals("a7", again.links["c12"]); assertEquals("", again.links["c4"]); assertEquals("a5", again.links["c1"]); assertEquals(start, again.from)
        assertEquals("a8", CoverMatch.plan(mine, accs, cats, listOf(fees), 5, replace = true)!!.links["c12"])
    }
    @Test fun addsUpPerPotAndBank() {
        val v = cover(listOf(pay(6000.0, 1), pay(200.0, 1), pay(-500.0, 1), pay(4850.0, 2, 3), pay(1200.0, 8, 9), pay(2500.0, 8, 10), pay(900.0, 15), pay(70.0, null), pay(300.0, 1, account = 5)))
        val hdfc = v.banks[0]
        assertEquals("BOB", hdfc.account.name); assertEquals(10_550.0, hdfc.total, 0.0); assertEquals(listOf(5700.0, 4850.0), hdfc.rows.map { it.need })
        assertEquals(3700.0, v.banks[1].total, 0.0); assertEquals(14_250.0, v.total, 0.0); assertEquals(900.0, v.direct, 0.0); assertEquals(70.0, v.unsorted, 0.0)
        assertEquals(3, Cover.payments(Books(accs, listOf(pay(1.0, 1), pay(2.0, 1), pay(3.0, 1), pay(4.0, 4)), cats, emptyList(), emptyList(), "me", 1, late), plan, hdfc.rows[0]).size)
    }
    @Test fun onlyWhatIsNewAfterMoving() {
        val first = pay(6000.0, 1); val row = cover(listOf(first)).banks[0].rows[0]
        val m = moved(5, 6000.0); val ledger = mapOf(m.uid to Cover.share(row, 6000.0))
        assertEquals(0.0, cover(listOf(first, m), ledger = ledger).total, 0.0)
        assertEquals(250.0, cover(listOf(first, m, pay(250.0, 1)), ledger = ledger).total, 0.0)
        assertEquals("moved already, so a new pot isn't asked for it again", 0.0, cover(listOf(first, m), plan.copy(links = plan.links + ("c1" to "a7")), ledger).total, 0.0)
        assertEquals("moved less", 1000.0, cover(listOf(first, m.copy(amount = 5000.0)), ledger = ledger).total, 0.0)
        assertEquals("carried into next month", 1000.0, cover(listOf(first, m.copy(amount = 5000.0)), ledger = ledger, day = LocalDate.of(2027, 2, 25)).total, 0.0)
        assertEquals("a refund after moving", 0.0, cover(listOf(first, m, pay(-400.0, 1)), ledger = ledger).total, 0.0)
        assertEquals("comes off the next", 100.0, cover(listOf(first, m, pay(-400.0, 1), pay(500.0, 1)), ledger = ledger).total, 0.0)
        assertEquals("without a record of what it was for", 0.0, cover(listOf(first, m)).total, 0.0)
    }
    @Test fun splitsRefundsShareEvenly() {
        val row = cover(listOf(pay(1000.0, 2, 3), pay(500.0, 2), pay(-300.0, 2))).banks[0].rows[0]
        assertEquals(1200.0, row.need, 0.0); assertEquals(600.0, Cover.share(row, 600.0).values.sum(), 0.001)
    }
    @Test fun shortPotsAndGonePots() {
        assertEquals(1000.0, cover(listOf(pay(10_000.0, 1))).banks[0].rows[0].short, 0.0)
        val gone = cover(listOf(pay(10.0, 1)), accounts = accs.map { if (it.id == 5L) it.copy(archived = true) else it })
        assertEquals(0.0, gone.total, 0.0); assertEquals(listOf("Music Lessons"), gone.lostPot.map { it.name })
        assertEquals(listOf("New"), cover(emptyList(), categories = cats + c(30, "New")).undecided.map { it.name })
    }
    @Test fun leavesOutOthersAndEarlier() {
        assertEquals(0.0, cover(listOf(pay(10.0, 1).copy(owner = "partner"), pay(10.0, 1, day = LocalDate.of(2026, 12, 31)))).total, 0.0)
    }
    @Test fun walletsAndCouponsPayNoCardBills() {
        val with = accs + a(40, "Bakery Coupon", type = AccountType.WALLET)
        assertFalse("a40" in CoverMatch.plan(null, with, cats, listOf(fees), start)!!.links.values); assertFalse(CoverMatch.sources(with).any { it.id == 40L })
        // As saved by 1.6.0.
        val v = cover(listOf(pay(572.0, 15), pay(100.0, 4)), plan.copy(links = plan.links + ("c15" to "a40")), accounts = with)
        assertEquals(100.0, v.total, 0.0); assertEquals(572.0, v.direct, 0.0); assertTrue(v.lostPot.isEmpty())
    }
    @Test fun aNumberAfterTheNameIsNotItsPurpose() =
        assertEquals(mapOf("c1" to "a2"), CoverMatch.suggest(listOf(a(1, "ICICI Expenses"), a(2, "BOB Music - 0011")), listOf(c(1, "Music Lessons"), c(2, "Trekking")), emptyList(), "a1"))
    @Test fun paiseHaveTwoDigits() { assertEquals("4,570.10", Fmt.money(4570.1).drop(1)); assertEquals("572", Fmt.money(572.0).drop(1)) }
    @Test fun ignoredAmountsStayOffTheList() {
        val t = listOf(pay(6000.0, 1), pay(4850.0, 2, 3)); val music = cover(t).banks[0].rows.first { it.pot.id == 5L }
        val skip = CoverSkip("s", 1, mapOf("a5" to Cover.share(music, music.need))); assertEquals(6000.0, skip.total, 0.0)
        fun left(x: List<Txn>) = Cover.of(Books(accs, x, cats, emptyList(), emptyList(), "me", 1, late), plan, emptyMap(), listOf(skip))
        assertEquals(4850.0, left(t).total, 0.0); assertEquals("later spending is listed", 5100.0, left(t + pay(250.0, 1)).total, 0.0)
    }
    @Test fun paidStraightFromTheExpensesAccount() {
        // By card, from the expenses account, and from the bank account it is in (as an alert without a pot is booked).
        val t = listOf(pay(1000.0, 4), pay(300.0, 4, account = 2), pay(50.0, 4, account = 1), pay(-20.0, 4, account = 2))
        val v = cover(t); assertEquals(1330.0, v.total, 0.0); assertEquals(4, Cover.payments(Books(accs, t, cats, emptyList(), emptyList(), "me", 1, late), plan, v.banks[0].rows[0]).size)
        assertEquals("the pot itself, another pot, another bank and cash", 0.0, cover(listOf(pay(1.0, 4, account = 9), pay(2.0, 4, account = 3), pay(4.0, 4, account = 14), pay(8.0, 4, account = 22))).total, 0.0)
        val own = cover(listOf(pay(90.0, 15, account = 2), pay(7.0, null, account = 2))); assertEquals(0.0, own.total, 0.0); assertEquals(90.0, own.direct, 0.0); assertEquals(7.0, own.unsorted, 0.0)
        assertEquals("a card bill isn't spending", 0.0, cover(listOf(move(late, 500.0, 2, 20))).total, 0.0)
    }
    @Test fun theLastSevenDays() {
        assertFalse(Cover.isTime(LocalDate.of(2026, 12, 24))); assertTrue(Cover.isTime(LocalDate.of(2026, 12, 25)))
        assertFalse(Cover.isTime(LocalDate.of(2027, 2, 21))); assertTrue(Cover.isTime(LocalDate.of(2027, 2, 22))); assertFalse(Cover.isTime(LocalDate.of(2027, 3, 1)))
    }
    @Test fun isSavedAndReadBack() {
        val s = MoneyState(cover = plan.copy(chosen = setOf("c1")), coverFor = mapOf("cover:m:0" to mapOf("c1" to 5.5)), coverNot = setOf("x"), coverSkips = listOf(CoverSkip("s", 7, mapOf("a5" to mapOf("c1" to 2.5)))))
        assertEquals(s, MoneyState.read(org.json.JSONObject(s.json().toString()))); assertNull(MoneyState.read(org.json.JSONObject("{}")).cover)
    }
}
