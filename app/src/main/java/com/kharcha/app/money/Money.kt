package com.kharcha.app.money

import com.kharcha.app.KharchaApp
import com.kharcha.app.data.PendingSms
import com.kharcha.app.data.Txn
import com.kharcha.app.util.Fmt
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/** All the money features' results at one moment. */
class Money(val books: Books, val safe: Safe, val outlook: Outlook, val regulars: List<Regular>, val findings: List<Finding>, val split: Split?, val cover: Cover? = null) {
    companion object {
        /** A UPI alert marks a payment to a person (P2A) differently from one to a shop (P2M). */
        fun toPerson(txns: List<Txn>, alerts: List<PendingSms>): Set<Long> {
            val people = alerts.filter { it.body.contains("UPI/P2A/", ignoreCase = true) }.mapTo(HashSet()) { it.fingerprint }
            return txns.filter { it.smsRef in people }.mapTo(HashSet()) { it.id }
        }

        fun of(b: Books, s: MoneyState, duplicates: List<Pair<Txn, Txn>>, toPerson: Set<Long>): Money {
            val regulars = Regulars.find(b.txns, b.categories, s.regulars, b.today)
            return Money(
                b, Forecast.safe(b, regulars, s.counted), Forecast.outlook(b, regulars), regulars,
                Unusual.find(b, regulars, duplicates, toPerson, s.regulars).filter { it.id !in s.dismissed },
                SalarySplit.suggest(b, s.plan)?.takeIf { it.salary.uid != s.splitDone && it.open },
                s.cover?.let { Cover.of(b, it, s.coverFor, s.coverSkips) },
            )
        }

        suspend fun load(app: KharchaApp, today: LocalDate = LocalDate.now()): Money {
            val db = app.db
            val txns = db.txns().all()
            return of(
                Books(db.accounts().all(), txns, db.categories().all(), db.bills().all(), db.loans().all(), app.prefs.personId, app.prefs.current.monthStartDay, today),
                app.moneyPrefs.state.value, app.repo.possibleDuplicates.first(),
                toPerson(txns, db.pending().between(Fmt.millis(today.minusDays(Unusual.SHOW_DAYS)), Long.MAX_VALUE)),
            )
        }
    }
}
