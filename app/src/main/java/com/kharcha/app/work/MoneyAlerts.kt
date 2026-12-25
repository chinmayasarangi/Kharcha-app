package com.kharcha.app.work

import com.kharcha.app.KharchaApp
import com.kharcha.app.money.Money
import com.kharcha.app.util.Fmt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.temporal.ChronoUnit

/** Tells the user, once each, about unusual payments, an account about to run short, price rises, renewals and an arrived salary. */
object MoneyAlerts {
    class Alert(val key: String, val title: String, val text: String, val route: String)

    private const val SHORT_DAYS = 7L

    /** Everything worth a notification now. [from]: payments before this are history, not news. */
    fun due(m: Money, from: Long): List<Alert> {
        val today = m.books.today
        val fromDay = Fmt.toDate(from)
        val out = ArrayList<Alert>()
        m.findings.filter { !it.day.isBefore(fromDay) && it.day.isAfter(today.minusDays(3)) && (it.kind == com.kharcha.app.money.Finding.Kind.REFUND_LATE || it.txn.timestamp >= from) }
            .forEach { out += Alert(it.id, it.title, it.detail, "checks") }
        m.outlook.shortfalls.filter { it.certain && ChronoUnit.DAYS.between(today, it.day) <= SHORT_DAYS }.forEach { s ->
            out += Alert("short|${s.account.uid}|${s.cause?.name}|${s.day}", "${s.account.name} may run short", shortText(s), "forecast")
        }
        m.regulars.filter { !it.cancelled }.forEach { r ->
            r.rise?.takeIf { !it.on.isBefore(fromDay) && it.on.isAfter(today.minusDays(3)) }?.let {
                out += Alert("rise|${r.last.uid}", "${r.name} costs more now", "${Fmt.money(it.from)} before, ${Fmt.money(it.to)} now.", "regular")
            }
            // Weekly and monthly ones come too often to announce each time.
            if (r.dueSoon(today) && r.every.ordinal >= com.kharcha.app.data.Frequency.QUARTERLY.ordinal)
                out += Alert("renew|${r.key}|${r.next}", "${r.name} renews soon", "About ${Fmt.money(r.amount)} around ${Fmt.date(r.next)}.", "regular")
        }
        m.split?.takeIf { it.salary.timestamp >= from }?.let {
            out += Alert("salary|${it.salary.uid}", "Salary of ${Fmt.money(it.salary.amount)} arrived", "See how to split it between your accounts.", "split")
        }
        m.cover?.takeIf { it.time && it.total > 0 && it.payer != null }?.let { c ->
            out += Alert("cover|${java.time.YearMonth.from(c.today)}", "Move ${Fmt.money(c.total)} to ${c.payer!!.name}",
                "For what your pots should pay: " + c.banks.joinToString { "${Fmt.money(it.total)} from ${it.account.name}" } + ".", "cover")
        }
        return out
    }

    fun shortText(s: com.kharcha.app.money.Shortfall): String =
        "On ${Fmt.date(s.day)}, ${s.account.name} falls ${Fmt.money(Math.ceil(s.short))} short" + (s.cause?.let { " for ${it.name}" } ?: "") + "." +
            (s.moveFrom?.let { " ${it.name} has enough to cover it." } ?: "")

    private val lock = Mutex()

    suspend fun check(app: KharchaApp) = lock.withLock {
        if (!app.prefs.current.moneyAlerts) return@withLock
        val prefs = app.moneyPrefs
        if (prefs.state.value.alertsFrom == 0L) prefs.update { it.copy(alertsFrom = System.currentTimeMillis()) }
        val new = due(Money.load(app), prefs.state.value.alertsFrom).filter { it.key !in prefs.state.value.notified }
        if (new.isEmpty()) return@withLock
        prefs.update { s -> s.copy(notified = s.notified + new.map { it.key }) }
        new.forEach { Notifier.money(app, it) }
    }
}
