package com.kharcha.app.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kharcha.app.MainActivity
import com.kharcha.app.R
import com.kharcha.app.data.Bill
import com.kharcha.app.data.PendingSms
import com.kharcha.app.data.TxnType
import com.kharcha.app.util.Fmt

object Notifier {
    const val CH_SMS = "sms"
    const val CH_BILLS = "bills"
    const val CH_HOUSEHOLD = "household"
    const val CH_MONEY = "money"
    const val EXTRA_ROUTE = "route"
    private val routeRx = Regex("sync|detected|home|bills|forecast|regular|checks|split|cover|(account|loan|category)/\\d{1,18}")

    /** The screen a notification asked for. Other apps can start the app too, so only the routes used here are followed. */
    fun routeOf(intent: android.content.Intent?): String? =
        runCatching { intent?.getStringExtra(EXTRA_ROUTE) }.getOrNull()?.takeIf(routeRx::matches)

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_SMS, "Detected transactions", NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_BILLS, "Bill reminders", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_HOUSEHOLD, "Household join requests", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_MONEY, "Money alerts", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun canPost(context: Context) =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun open(context: Context, route: String, code: Int): PendingIntent {
        val i = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_ROUTE, route)
        return PendingIntent.getActivity(context, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    @Suppress("MissingPermission")
    private fun post(context: Context, id: Int, channel: String, title: String, text: String, route: String) {
        if (!canPost(context)) return
        // A phone that hides sensitive content on its lock screen shows this instead of the shop and the amount.
        val hidden = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_launcher_foreground).setContentTitle("Kharcha").setContentText("Unlock to view").build()
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden)
            // Not copied to watches or other devices.
            .setLocalOnly(true)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open(context, route, id))
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }

    fun joinRequest(context: Context, who: String) = post(
        context, ("join" + who).hashCode(), CH_HOUSEHOLD, "$who wants to share expenses",
        "Open Kharcha to approve or decline. Until you approve, $who sees none of your household's entries.", "sync",
    )

    fun joinApproved(context: Context) = post(
        context, 7301, CH_HOUSEHOLD, "You're connected",
        "Your request was approved. Shared expenses are now on this phone.", "sync",
    )

    private fun verb(p: PendingSms) = when {
        p.type == TxnType.TRANSFER -> "card bill paid"
        p.amount < 0 -> "refunded"
        p.type == TxnType.INCOME -> "received"
        else -> "spent"
    }

    fun smsDetected(context: Context, p: PendingSms) = post(
        context, p.fingerprint.hashCode(), CH_SMS,
        "${Fmt.money(kotlin.math.abs(p.amount))} ${verb(p)}${if (p.merchant.isNotBlank()) " · ${p.merchant}" else ""}",
        "Tap to review and categorise this transaction.", "detected"
    )

    fun smsAdded(context: Context, p: PendingSms) = post(
        context, p.fingerprint.hashCode(), CH_SMS,
        "Added: ${Fmt.money(kotlin.math.abs(p.amount))} ${verb(p)}${if (p.merchant.isNotBlank()) " · ${p.merchant}" else ""}",
        "Recorded automatically from a bank alert. Tap to view.", "home"
    )

    /** A credit card (or card group) bill that still has money to pay. */
    fun cardDue(context: Context, accountId: Long, name: String, amount: Double, daysLeft: Long) = post(
        context, 20_000 + accountId.toInt(), CH_BILLS,
        "$name bill · ${Fmt.money(amount)} to pay",
        when {
            daysLeft < 0 -> "Overdue by ${-daysLeft} day(s). Pay it to avoid interest and late fees."
            daysLeft == 0L -> "Due today."
            else -> "Due in $daysLeft day(s)."
        },
        "account/$accountId",
    )

    fun billDue(context: Context, b: Bill, daysLeft: Long) = post(
        context, 10_000 + b.id.toInt(), CH_BILLS,
        "${b.name} · ${Fmt.money(b.amount)}",
        when {
            daysLeft < 0 -> "Overdue by ${-daysLeft} day(s)."
            daysLeft == 0L -> "Due today."
            else -> "Due in $daysLeft day(s)."
        },
        "bills"
    )

    fun loanDue(context: Context, l: com.kharcha.app.data.Loan, no: Int, daysLeft: Long) = post(
        context, 40_000 + l.id.toInt(), CH_BILLS,
        "${l.name} EMI · ${Fmt.money(l.emi)}",
        when {
            daysLeft < 0 -> "EMI $no is overdue by ${-daysLeft} day(s)."
            daysLeft == 0L -> "EMI $no is due today."
            else -> "EMI $no is due in $daysLeft day(s)."
        },
        "loan/${l.id}",
    )

    fun money(context: Context, a: MoneyAlerts.Alert) = post(context, a.key.hashCode(), CH_MONEY, a.title, a.text, a.route)

    /** A category reached 80% ([level] 80) or went over ([level] 100) of its budget for this cycle. */
    fun budget(context: Context, c: com.kharcha.app.data.Category, level: Int, spent: Double, budget: Double) = post(
        context, 30_000 + c.id.toInt() * 2 + if (level == 100) 1 else 0, CH_BILLS,
        if (level == 100) "${c.name} is over budget" else "${c.name} is at 80% of its budget",
        if (level == 100) "${Fmt.money(spent)} spent of ${Fmt.money(budget)} — ${Fmt.money(spent - budget)} over."
        else "${Fmt.money(spent)} spent of ${Fmt.money(budget)} — ${Fmt.money((budget - spent).coerceAtLeast(0.0))} left this cycle.",
        "category/${c.id}",
    )

    fun scheduledAdded(context: Context, b: Bill) = post(
        context, 20_000 + b.id.toInt(), CH_BILLS,
        "Recorded: ${b.name} · ${Fmt.money(b.amount)}",
        "Scheduled transaction added automatically.", "home"
    )
}
