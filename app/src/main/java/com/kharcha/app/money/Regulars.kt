package com.kharcha.app.money

import com.kharcha.app.data.Category
import com.kharcha.app.data.CategoryGroup
import com.kharcha.app.data.Duplicates
import com.kharcha.app.data.Frequency
import com.kharcha.app.data.Repository
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.util.Fmt
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** What the user said about a regular payment, and when. */
enum class RegularChoice { KEEP, IGNORE, CANCELLED }
data class RegularNote(val choice: RegularChoice, val day: Long)

/** A payment that repeats by itself: a subscription, a membership, rent. */
class Regular(
    val key: String, val name: String, val amount: Double, val every: Frequency, val last: Txn, val next: LocalDate,
    /** Charges in the unbroken run, and when it began. */
    val count: Int, val since: LocalDate,
    val rise: Rise?, val note: RegularNote?, private val needs: Boolean,
) {
    class Rise(val from: Double, val to: Double, val on: LocalDate)

    val yearly: Double get() = amount * when (every) {
        Frequency.WEEKLY -> 52; Frequency.MONTHLY -> 12; Frequency.QUARTERLY -> 4; Frequency.HALF_YEARLY -> 2; else -> 1
    }
    val cancelled get() = note?.choice == RegularChoice.CANCELLED
    fun daysToNext(today: LocalDate) = ChronoUnit.DAYS.between(today, next)
    fun dueSoon(today: LocalDate) = !cancelled && daysToNext(today) in 0..(if (every == Frequency.WEEKLY || every == Frequency.MONTHLY) 3L else 14L)

    /** Paid for half a year without a word from the user. The app can't see whether something is used, so it asks. */
    fun worthAsking(today: LocalDate): Boolean = !needs && !cancelled && ChronoUnit.DAYS.between(since, today) >= 180 &&
        (note?.choice != RegularChoice.KEEP || today.toEpochDay() - note.day >= 180)
}

/** Finds payments that repeat at a steady interval for a steady amount. */
object Regulars {
    private class Rhythm(val every: Frequency, val days: LongRange, val atLeast: Int, val grace: Long)

    private val rhythms = listOf(
        Rhythm(Frequency.WEEKLY, 6L..8L, 4, 4), Rhythm(Frequency.MONTHLY, 26L..35L, 3, 12), Rhythm(Frequency.QUARTERLY, 84L..98L, 3, 20),
        Rhythm(Frequency.HALF_YEARLY, 175L..190L, 2, 25), Rhythm(Frequency.YEARLY, 355L..376L, 2, 30),
    )

    private fun close(a: Double, b: Double, part: Double) = abs(a - b) <= part * maxOf(a, b)

    fun find(txns: List<Txn>, categories: List<Category>, notes: Map<String, RegularNote>, today: LocalDate): List<Regular> {
        val cats = categories.associateBy { it.id }
        val spends = txns.filter { it.type == TxnType.EXPENSE && it.amount > 0 && it.loanUid.isEmpty() && it.splitGroup.isEmpty() && !Duplicates.vague(it.merchant) }
        val out = ArrayList<Regular>()
        for ((key, list) in spends.groupBy { Repository.merchantKey(it.merchant) }) {
            if (key.isEmpty() || list.size < 2) continue
            val sorted = list.sortedBy { it.timestamp }
            val whole = run(sorted, whole = true)
            if (whole != null) { make(key, whole, cats, notes, today)?.let(out::add); continue }
            // One shop can sell both a subscription and other things: look at each exact amount by itself.
            for ((amount, same) in sorted.groupBy { Math.round(it.amount * 100) }) {
                run(same, whole = false)?.let { make("$key#$amount", it, cats, notes, today) }?.let(out::add)
            }
        }
        return out.sortedBy { it.next }
    }

    /** The latest unbroken run of evenly spaced charges, if there are enough of them. */
    private fun run(sorted: List<Txn>, whole: Boolean): Pair<Rhythm, List<Txn>>? {
        if (sorted.size < 2) return null
        val days = sorted.map { Fmt.toDate(it.timestamp).toEpochDay() }
        val lastGap = days.last() - days[days.size - 2]
        val r = rhythms.firstOrNull { lastGap in it.days } ?: return null
        var from = sorted.size - 2
        while (from > 0 && days[from] - days[from - 1] in r.days) from--
        val run = sorted.subList(from, sorted.size)
        if (run.size < r.atLeast) return null
        val amounts = run.map { it.amount }
        val median = amounts.sorted()[amounts.size / 2]
        val steady = when {
            r.every == Frequency.WEEKLY -> amounts.all { close(it, median, 0.05) }
            // Two charges a year apart prove little, so they must be the shop's only ones and nearly equal.
            run.size == 2 -> close(amounts[0], amounts[1], 0.2) && (!whole || sorted.size == 2) && amounts[0] >= 100
            else -> amounts.all { close(it, median, 0.35) } || amounts.map { Math.round(it) }.distinct().size <= 2
        }
        return if (steady) r to run else null
    }

    private fun make(key: String, found: Pair<Rhythm, List<Txn>>, cats: Map<Long, Category>, notes: Map<String, RegularNote>, today: LocalDate): Regular? {
        val (r, run) = found
        val note = notes[key]
        if (note?.choice == RegularChoice.IGNORE) return null
        val last = run.last()
        val next = LocalDate.ofEpochDay(Repository.nextDue(Fmt.toDate(last.timestamp).toEpochDay(), r.every))
        // Well past its date: it has stopped.
        if (today.isAfter(next.plusDays(r.grace))) return null
        return Regular(
            key, last.merchant, last.amount, r.every, last, next, run.size, Fmt.toDate(run.first().timestamp), rise(run), note,
            needs = last.categoryId?.let { cats[it]?.group } == CategoryGroup.NEEDS,
        )
    }

    /** A step up in a price that had been fixed, in the last two charges. Bills that vary every time don't count. */
    private fun rise(run: List<Txn>): Regular.Rise? {
        for (i in run.lastIndex downTo maxOf(2, run.lastIndex - 1)) {
            val old = run[i - 1].amount; val new = run[i].amount
            if (new - old < 5 || new < old * 1.02 || !close(old, run[i - 2].amount, 0.005)) continue
            if ((i + 1..run.lastIndex).all { close(run[it].amount, new, 0.005) }) return Regular.Rise(old, new, Fmt.toDate(run[i].timestamp))
        }
        return null
    }
}
