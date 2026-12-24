package com.kharcha.app.data

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

/** Reducing-balance loan arithmetic: the EMI, the instalment schedule and where a loan stands. */
object LoanMath {
    data class Installment(val no: Int, val due: LocalDate, val emi: Double, val interest: Double, val principal: Double, val balance: Double)

    /** The standard EMI for a loan, rounded to the rupee. */
    fun emi(principal: Double, annualRatePct: Double, months: Int): Double {
        if (principal <= 0 || months <= 0) return 0.0
        val r = annualRatePct / 12 / 100
        val raw = if (r == 0.0) principal / months else principal * r * (1 + r).pow(months) / ((1 + r).pow(months) - 1)
        return round(raw)
    }

    private fun money(x: Double) = round(x * 100) / 100

    fun dueDate(firstDue: LocalDate, index: Int): LocalDate = firstDue.plusMonths(index.toLong())

    /** Every instalment of [loan]. The last one is adjusted so the balance ends at exactly zero. */
    fun schedule(loan: Loan): List<Installment> {
        val first = LocalDate.ofEpochDay(loan.firstDue)
        val r = loan.annualRate / 12 / 100
        var balance = loan.principal
        val out = ArrayList<Installment>(loan.tenureMonths)
        for (k in 1..loan.tenureMonths) {
            val interest = money(balance * r)
            var principalPart = loan.emi - interest
            if (k == loan.tenureMonths || principalPart > balance) principalPart = balance
            principalPart = money(principalPart)
            balance = money(balance - principalPart)
            out += Installment(k, dueDate(first, k - 1), money(interest + principalPart), interest, principalPart, balance.coerceAtLeast(0.0))
        }
        return out
    }

    /** Where a loan stands once [paid] instalments are paid. */
    data class Status(
        val paid: Int, val total: Int, val outstanding: Double, val next: Installment?,
        val interestTotal: Double, val interestPaid: Double, val paidAmount: Double,
    ) {
        val closed: Boolean get() = paid >= total
        fun overdueDays(today: LocalDate): Long = next?.let { (today.toEpochDay() - it.due.toEpochDay()).coerceAtLeast(0) } ?: 0
    }

    fun status(loan: Loan, paid: Int): Status {
        val s = schedule(loan)
        val n = paid.coerceIn(0, s.size)
        return Status(
            paid = n, total = s.size,
            outstanding = if (n == 0) loan.principal else s[n - 1].balance,
            next = s.getOrNull(n),
            interestTotal = money(s.sumOf { it.interest }),
            interestPaid = money(s.take(n).sumOf { it.interest }),
            paidAmount = money(s.take(n).sumOf { it.emi }),
        )
    }

    /** True when [amount] is close enough to the loan's EMI to be taken for it (a rupee, as banks round). */
    fun looksLikeEmi(loan: Loan, amount: Double) = abs(amount - loan.emi) <= 1.0
}
