package com.kharcha.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kharcha.app.KharchaApp
import com.kharcha.app.data.Cards
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/** Daily: records due scheduled transactions and posts bill reminders. */
class BillWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as KharchaApp
        app.alertPrefs.refresh()
        // A failed run (e.g. the database busy during an update) is retried later instead of being lost.
        return runCatching { runChecks(app) }.fold({ Result.success() }, { Result.retry() })
    }

    companion object {
        private const val NAME = "bill-check"

        /** [renew]: replace the schedule an older app version made. Otherwise the existing one is left alone. */
        fun schedule(context: Context, renew: Boolean) {
            val req = PeriodicWorkRequestBuilder<BillWorker>(24, TimeUnit.HOURS, 4, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, if (renew) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /** App start and the daily job can overlap; one run at a time, so a scheduled payment is recorded once. */
        private val lock = Mutex()

        suspend fun runChecks(app: KharchaApp, remind: Boolean = true) = lock.withLock { runChecksLocked(app, remind) }

        private suspend fun runChecksLocked(app: KharchaApp, remind: Boolean) {
            val repo = app.repo
            val today = LocalDate.now().toEpochDay()
            for (bill in repo.db.bills().active()) {
                var b = bill
                if (b.autoAdd) {
                    // Catch up on every missed occurrence.
                    var guard = 0
                    while (b.active && b.nextDue <= today && guard++ < 60) {
                        repo.payBill(b, onDueDate = true)
                        Notifier.scheduledAdded(app, b)
                        b = repo.db.bills().get(b.id) ?: break
                    }
                } else if (remind && app.prefs.current.billReminders) {
                    val left = b.nextDue - today
                    if (left <= b.remindDaysBefore) Notifier.billDue(app, b, left)
                }
            }
            if (remind && app.prefs.current.billReminders) { remindCards(app); remindLoans(app) }
            if (remind) { BudgetAlerts.check(app); MoneyAlerts.check(app) }
        }

        /** Loan EMIs: remind from [Loan.remindDaysBefore] days before the due date until it is paid. */
        private suspend fun remindLoans(app: KharchaApp) {
            val today = LocalDate.now()
            for (l in app.repo.db.loans().all().filter { it.active }) {
                val next = com.kharcha.app.data.LoanMath.status(l, app.repo.paidCount(l)).next ?: continue
                val left = next.due.toEpochDay() - today.toEpochDay()
                if (left <= l.remindDaysBefore) Notifier.loanDue(app, l, next.no, left)
            }
        }

        /** Credit card bills: remind from [CARD_REMIND_DAYS] days before the due date until a week after, while unpaid. */
        private suspend fun remindCards(app: KharchaApp) {
            val accounts = app.repo.db.accounts().all()
            val groups = Cards.groups(accounts)
            if (groups.isEmpty()) return
            val txns = app.repo.db.txns().all()
            val today = LocalDate.now()
            for (g in groups) {
                val s = Cards.status(g, txns, today)
                val due = s.dueDate ?: continue
                if (s.dueNow < 1.0) continue
                val left = ChronoUnit.DAYS.between(today, due)
                if (left in -7..CARD_REMIND_DAYS) {
                    val name = if (g.isShared) "${g.main.name} (+${g.cards.size - 1} card${if (g.cards.size > 2) "s" else ""})" else g.main.name
                    Notifier.cardDue(app, g.main.id, name, s.dueNow, left)
                }
            }
        }

        const val CARD_REMIND_DAYS = 3L
    }
}
