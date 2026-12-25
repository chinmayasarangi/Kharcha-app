package com.kharcha.app.util

import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

object Fmt {
    private val inLocale = Locale("en", "IN")
    var currency: String = "₹"

    private val whole = NumberFormat.getNumberInstance(inLocale).apply { maximumFractionDigits = 0 }
    private val twoDp = NumberFormat.getNumberInstance(inLocale).apply {
        minimumFractionDigits = 2; maximumFractionDigits = 2
    }

    /** ₹1,23,456 (Indian grouping). */
    fun money(v: Double, signed: Boolean = false): String {
        val s = if (abs(v - Math.round(v)) < 0.005) whole.format(abs(v)) else twoDp.format(abs(v))
        val sign = when {
            v < 0 -> "-"
            signed && v > 0 -> "+"
            else -> ""
        }
        return "$sign$currency$s"
    }

    /** Compact: ₹1.2L, ₹45K */
    fun compact(v: Double): String {
        val a = abs(v)
        val sign = if (v < 0) "-" else ""
        return sign + currency + when {
            a >= 1_00_00_000 -> String.format(Locale.US, "%.1fCr", a / 1_00_00_000)
            a >= 1_00_000 -> String.format(Locale.US, "%.1fL", a / 1_00_000)
            a >= 1_000 -> String.format(Locale.US, "%.1fK", a / 1_000)
            else -> whole.format(a)
        }
    }

    fun plain(v: Double): String =
        if (abs(v - Math.round(v)) < 0.005) Math.round(v).toString() else String.format(Locale.US, "%.2f", v)

    val zone: ZoneId get() = ZoneId.systemDefault()

    fun toDateTime(ts: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ts), zone)
    fun toDate(ts: Long): LocalDate = toDateTime(ts).toLocalDate()
    fun millis(dt: LocalDateTime): Long = dt.atZone(zone).toInstant().toEpochMilli()
    fun millis(d: LocalDate): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()

    private val dayHeader = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)
    private val dayFull = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val time = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
    private val monthShort = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

    fun dayHeader(d: LocalDate): String {
        val today = LocalDate.now()
        return when (d) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> d.format(dayHeader)
        }
    }

    fun date(d: LocalDate): String = d.format(dayFull)
    fun date(ts: Long): String = toDate(ts).format(dayFull)
    fun time(ts: Long): String = toDateTime(ts).format(time)
    fun month(m: YearMonth): String = m.format(monthFmt)
    fun monthShort(m: YearMonth): String = m.format(monthShort)
}

/**
 * A budget month. When the cycle starts on e.g. the 25th (salary day), "January" runs 25 Jan .. 24 Feb.
 */
data class Period(val month: YearMonth, val startDay: Int) {
    val start: LocalDate = month.atDay(startDay.coerceIn(1, month.lengthOfMonth()))
    val endExclusive: LocalDate = month.plusMonths(1).let { it.atDay(startDay.coerceIn(1, it.lengthOfMonth())) }
    val startMillis: Long get() = Fmt.millis(start)
    val endMillis: Long get() = Fmt.millis(endExclusive)
    val days: Int get() = (endExclusive.toEpochDay() - start.toEpochDay()).toInt()

    fun label(): String = if (startDay == 1) Fmt.month(month)
    else "${Fmt.date(start)} – ${Fmt.date(endExclusive.minusDays(1))}"

    fun contains(d: LocalDate) = !d.isBefore(start) && d.isBefore(endExclusive)

    /** Days remaining including today, or 0 if the period is over; full length if in the future. */
    fun daysLeft(today: LocalDate = LocalDate.now()): Int = when {
        today.isBefore(start) -> days
        !today.isBefore(endExclusive) -> 0
        else -> (endExclusive.toEpochDay() - today.toEpochDay()).toInt()
    }

    companion object {
        fun current(startDay: Int, today: LocalDate = LocalDate.now()): Period {
            val ym = YearMonth.from(today)
            val p = Period(ym, startDay)
            return if (today.isBefore(p.start)) Period(ym.minusMonths(1), startDay) else p
        }
    }
}
