package com.kharcha.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LoanMathTest {
    private fun loan(p: Double = 120_000.0, rate: Double = 12.0, months: Int = 12, first: LocalDate = LocalDate.of(2026, 1, 31)) =
        Loan(name = "Test", principal = p, annualRate = rate, tenureMonths = months, emi = LoanMath.emi(p, rate, months), firstDue = first.toEpochDay(), accountId = 1)

    @Test fun emiMatchesTheStandardFormula() {
        assertEquals(10_662.0, LoanMath.emi(120_000.0, 12.0, 12), 0.0)
        assertEquals(10_000.0, LoanMath.emi(120_000.0, 0.0, 12), 0.0)
        assertEquals(0.0, LoanMath.emi(0.0, 10.0, 12), 0.0)
    }

    @Test fun scheduleEndsAtZeroAndPrincipalAddsUp() {
        val l = loan()
        val s = LoanMath.schedule(l)
        assertEquals(12, s.size)
        assertEquals(0.0, s.last().balance, 0.001)
        assertEquals(l.principal, s.sumOf { it.principal }, 0.01)
        assertTrue(s.zipWithNext().all { (a, b) -> b.balance < a.balance })
        // The first month's interest is a month of the rate on the whole amount.
        assertEquals(1_200.0, s.first().interest, 0.01)
    }

    @Test fun dueDatesKeepTheDayOfMonthWithoutDrifting() {
        val s = LoanMath.schedule(loan())
        assertEquals(LocalDate.of(2026, 1, 31), s[0].due)
        assertEquals(LocalDate.of(2026, 2, 28), s[1].due)
        assertEquals(LocalDate.of(2026, 3, 31), s[2].due)
    }

    @Test fun statusAfterSomePayments() {
        val l = loan()
        val st = LoanMath.status(l, 3)
        assertEquals(3, st.paid); assertEquals(12, st.total)
        assertEquals(LoanMath.schedule(l)[2].balance, st.outstanding, 0.001)
        assertEquals(4, st.next!!.no)
        assertEquals(l.principal, LoanMath.status(l, 0).outstanding, 0.001)
        val done = LoanMath.status(l, 12)
        assertTrue(done.closed); assertNull(done.next); assertEquals(0.0, done.outstanding, 0.001)
        // More payments than instalments cannot go past the end.
        assertEquals(12, LoanMath.status(l, 40).paid)
    }

    @Test fun overdueDaysCountFromTheNextDueDate() {
        val st = LoanMath.status(loan(first = LocalDate.of(2026, 1, 10)), 0)
        assertEquals(5, st.overdueDays(LocalDate.of(2026, 1, 15)))
        assertEquals(0, st.overdueDays(LocalDate.of(2026, 1, 5)))
    }

    @Test fun smsDebitsCloseToTheEmiAreRecognised() {
        val l = loan()
        assertTrue(LoanMath.looksLikeEmi(l, l.emi + 0.5))
        assertTrue(!LoanMath.looksLikeEmi(l, l.emi + 50))
    }
}
