package com.kharcha.app.money

import com.kharcha.app.data.CategoryGroup
import com.kharcha.app.data.Duplicates
import com.kharcha.app.data.Repository
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.util.Fmt
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Something about a payment the user should look at. [id] stays the same, so one that was dismissed stays away. */
class Finding(val id: String, val kind: Kind, val txn: Txn, val title: String, val detail: String, val day: LocalDate) {
    enum class Kind { DOUBLE, LARGE, NEW_PAYEE, REFUND_LATE, CANCELLED }
}

/** A refund being waited for is a tag the user can see and edit: "refund by 3 Jan 2027". It syncs like any tag. */
object RefundTag {
    private val fmt = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val rx = Regex("""refund by (\d{1,2} [A-Za-z]{3} \d{4})""", RegexOption.IGNORE_CASE)

    fun of(by: LocalDate) = "refund by ${by.format(fmt)}"
    fun date(tags: String): LocalDate? = rx.find(tags)?.let { runCatching { LocalDate.parse(it.groupValues[1], fmt) }.getOrNull() }
    fun set(tags: String, by: LocalDate?): String {
        val rest = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() && !rx.matches(it) }
        return (if (by == null) rest else rest + of(by)).joinToString(", ")
    }
}

object Unusual {
    private const val HOUR = 3_600_000L
    const val SHOW_DAYS = 30L
    const val LARGE_FROM = 2_000.0
    private const val NEW_PAYEE_FROM = 2_000.0
    private const val NEW_PERSON_FROM = 500.0

    /**
     * [sameSoFar]: pairs the duplicate check already asks about, so they aren't raised twice. [toPerson]: transactions the bank says went to a
     * person rather than a shop.
     */
    fun find(b: Books, regulars: List<Regular>, sameSoFar: List<Pair<Txn, Txn>>, toPerson: Set<Long>, notes: Map<String, RegularNote>): List<Finding> {
        val since = Fmt.millis(b.today.minusDays(SHOW_DAYS))
        val spends = b.txns.filter { it.type == TxnType.EXPENSE && it.amount > 0 && it.uid.isNotEmpty() }.sortedBy { it.timestamp }
        val recent = spends.filter { it.timestamp >= since }
        val out = ArrayList<Finding>()
        val asked = sameSoFar.flatMapTo(HashSet()) { (x, y) -> listOf(x.id to y.id, y.id to x.id) }

        for ((_, l) in recent.filter { !Duplicates.vague(it.merchant) && it.splitGroup.isEmpty() && it.amount >= 100 }.groupBy { Repository.merchantKey(it.merchant) to Math.round(it.amount * 100) }) {
            for ((x, y) in l.zipWithNext()) {
                if (y.timestamp - x.timestamp > HOUR || (x.id to y.id) in asked || cameBack(b, y)) continue
                out += Finding("double|${x.uid}|${y.uid}", Finding.Kind.DOUBLE, y, "Charged twice? ${y.merchant}",
                    "${Fmt.money(y.amount)} at ${Fmt.time(x.timestamp)} and again at ${Fmt.time(y.timestamp)}.", Fmt.toDate(y.timestamp))
            }
        }

        val regular = regulars.map { it.key.substringBefore('#') }.toSet()
        val cats = b.categories.associateBy { it.id }
        val byCat = spends.groupBy { it.categoryId }
        for (t in recent) {
            if (t.amount < LARGE_FROM || t.loanUid.isNotEmpty() || t.billId != null || Repository.merchantKey(t.merchant) in regular) continue
            val cat = t.categoryId?.let { cats[it] } ?: continue
            if (cat.group == CategoryGroup.SAVINGS) continue
            val from = t.timestamp - 180 * 24 * HOUR
            val before = byCat[t.categoryId].orEmpty().filter { it.timestamp in from until t.timestamp }.map { it.amount }.sorted()
            if (before.size < 10) continue
            val usual = before[(before.size * 9) / 10]
            if (t.amount > 3 * usual) out += Finding("large|${t.uid}", Finding.Kind.LARGE, t, "Unusually large: ${Fmt.money(t.amount)}",
                "${t.merchant.ifEmpty { cat.name }}. Your ${cat.name} payments are usually under ${Fmt.money(Math.ceil(usual))}.", Fmt.toDate(t.timestamp))
        }

        // Needs some history, or everyone would look new.
        if (spends.count { it.timestamp < since } >= 30) {
            val old = spends.filter { it.timestamp < since }.mapTo(HashSet()) { Repository.merchantKey(it.merchant) }
            for (t in recent.filter { !Duplicates.vague(it.merchant) }) {
                val key = Repository.merchantKey(t.merchant)
                if (key.isEmpty() || !old.add(key)) continue
                val person = t.id in toPerson
                if (t.amount < (if (person) NEW_PERSON_FROM else NEW_PAYEE_FROM) || t.source == "MANUAL") continue
                if (old.any { it != key && Repository.sameMerchant(it, key) } || com.kharcha.app.sms.MerchantDirectory.find(t.merchant) != null) continue
                out += Finding("new|${t.uid}", Finding.Kind.NEW_PAYEE, t, "First payment to ${t.merchant}", "${Fmt.money(t.amount)}. Check it is who you meant to pay.", Fmt.toDate(t.timestamp))
            }
        }

        for (t in spends) {
            val by = RefundTag.date(t.tags) ?: continue
            if (by.isBefore(b.today) && !cameBack(b, t)) out += Finding("refund|${t.uid}|$by", Finding.Kind.REFUND_LATE, t, "Refund not received: ${t.merchant.ifEmpty { Fmt.money(t.amount) }}",
                "${Fmt.money(t.amount)} was expected back by ${Fmt.date(by)}.", by.plusDays(1))
        }

        for (r in regulars.filter { it.cancelled }) {
            val on = notes[r.key]?.day ?: continue
            val charged = Fmt.toDate(r.last.timestamp)
            if (charged.toEpochDay() > on) out += Finding("cancelled|${r.last.uid}", Finding.Kind.CANCELLED, r.last, "Still charging: ${r.name}",
                "${Fmt.money(r.amount)} was taken after you marked it as cancelled.", charged)
        }
        return out.sortedByDescending { it.day }
    }

    /** Money back for [t]: a refund from the same place afterwards, or a reimbursement recorded against it. */
    private fun cameBack(b: Books, t: Txn): Boolean = b.txns.any {
        it.isMoneyBack && ((it.reimburses.isNotEmpty() && it.reimburses == t.uid) ||
            (it.isRefund && it.timestamp >= t.timestamp && abs(-it.amount - t.amount) < 1 && (Duplicates.vague(it.merchant) || Repository.sameMerchant(Repository.merchantKey(it.merchant), Repository.merchantKey(t.merchant)))))
    }
}
