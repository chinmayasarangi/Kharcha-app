package com.kharcha.app.ui.screens

import com.kharcha.app.ui.Lookup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import com.kharcha.app.ui.components.ScopeBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import com.kharcha.app.ui.ios.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.TxnType
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.goTab
import com.kharcha.app.ui.components.BudgetBar
import com.kharcha.app.ui.components.EmptyState
import com.kharcha.app.ui.components.MonthSelector
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.StatPill
import com.kharcha.app.ui.components.TxnRow
import com.kharcha.app.ui.theme.AppColors
import com.kharcha.app.util.Fmt
import java.time.LocalDate

@Composable
fun HomeScreen(vm: MainViewModel, nav: NavHostController) {
    val period by vm.period.collectAsStateWithLifecycle()
    val sync by vm.app.syncState.ui.collectAsStateWithLifecycle()
    val txns by vm.periodTxns.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val duplicates by vm.duplicates.collectAsStateWithLifecycle()
    val transfers by vm.transfers.collectAsStateWithLifecycle()
    val alerts by vm.app.alertPrefs.ui.collectAsStateWithLifecycle()
    val bills by vm.bills.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<TxnType?>(null) }

    val money by vm.money.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val foundAccounts by com.kharcha.app.sms.AccountFinder.result.collectAsStateWithLifecycle()
    val smsLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[android.Manifest.permission.READ_SMS] == true) vm.prefs.update { it.copy(smsTracking = true) }
    }
    val scope by vm.scope.collectAsStateWithLifecycle()

    val totals = remember(txns) {
        Pair(txns.filter { it.type == TxnType.EXPENSE }.sumOf { it.amount }, txns.filter { it.type == TxnType.INCOME }.sumOf { it.amount })
    }
    val (spent, income) = totals
    val budget = remember(categories) {
        categories.filter { it.parentId == null && it.type == TxnType.EXPENSE && !it.archived }.sumOf { it.budget }
    }
    val today = LocalDate.now().toEpochDay()
    val dueSoon = remember(bills, today) { bills.filter { it.active && it.nextDue - today <= 7 } }

    val grouped = remember(txns, filter) {
        Lookup.fold(if (filter == null) txns else txns.filter { it.type == filter }).groupBy { Fmt.toDate(it.first.timestamp) }.entries.toList()
    }

    ScreenScaffold(
        title = "Kharcha",
        tab = true,
        actions = {
            IconButton(onClick = { nav.navigate(Routes.search()) }) { Icon(Icons.Filled.Search, "Search") }
            IconButton(onClick = { nav.navigate("bills") }) { Icon(Icons.Filled.EventNote, "Bills") }
            IconButton(onClick = { nav.navigate(Routes.txn()) }) { Icon(Icons.Filled.Add, "Add transaction", Modifier.size(30.dp)) }
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { MonthSelector(period.label(), vm::prevMonth, vm::nextMonth) }
            item { ScopeBar(vm) }
            item {
                val onHero = Color.White
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(20.dp)).background(AppColors.hero),
                ) {
                    Column(Modifier.padding(22.dp)) {
                        val who = if (scope.isEmpty()) (if (lookup.shared) "Spent together" else "Spent this month")
                        else "Spent by ${lookup.nameOf(scope)}"
                        Text(who, style = MaterialTheme.typography.labelLarge, color = onHero.copy(alpha = 0.85f))
                        Text(Fmt.money(spent), style = MaterialTheme.typography.headlineLarge, color = onHero)
                        Spacer(Modifier.height(14.dp))
                        Row {
                            HeroStat("Income", Fmt.money(income), Modifier.weight(1f))
                            HeroStat("Net", Fmt.money(income - spent, signed = true), Modifier.weight(1f))
                        }
                        if (budget > 0) {
                            Spacer(Modifier.height(16.dp))
                            BudgetBar(spent, budget, trackOverride = onHero.copy(alpha = 0.25f), colorOverride = onHero)
                            Spacer(Modifier.height(8.dp))
                            val left = budget - spent
                            val daysLeft = period.daysLeft()
                            Text(
                                if (left >= 0) "${Fmt.money(left)} left of ${Fmt.money(budget)}" +
                                    (if (daysLeft > 0) " · ${Fmt.money(kotlin.math.floor(left / daysLeft))}/day for $daysLeft days" else "")
                                else "${Fmt.money(-left)} over budget of ${Fmt.money(budget)}",
                                style = MaterialTheme.typography.bodySmall, color = onHero.copy(alpha = 0.9f),
                            )
                        }
                    }
                }
            }
            // A new user: nothing set up yet, by hand or from SMS.
            if (!settings.smsTracking && accounts.isNotEmpty() && accounts.all { it.last4.isEmpty() && it.updatedAt == 0L }) item {
                com.kharcha.app.ui.components.SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                    Text("Set up from your SMS", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Kharcha can read your bank SMS to add your accounts and credit cards, and to record payments as they arrive. " +
                            "Messages are read on this phone. If you turn on sync or make a backup, recorded payments are included.",
                        style = MaterialTheme.typography.bodyMedium, color = com.kharcha.app.ui.theme.LocalIos.current.secondaryLabel,
                    )
                    Spacer(Modifier.height(8.dp))
                    com.kharcha.app.ui.ios.Button(
                        onClick = { smsLauncher.launch(arrayOf(android.Manifest.permission.READ_SMS, android.Manifest.permission.RECEIVE_SMS)) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Find my accounts") }
                }
            }
            foundAccounts?.let { f -> item {
                Banner(Icons.Filled.Sms, f.title, f.detail) {
                    com.kharcha.app.sms.AccountFinder.seen()
                    if (f.toMatch > 0) nav.navigate("mapaccounts") else if (f.accounts + f.cards > 0) nav.goTab("accounts")
                }
            } }
            money?.let { m ->
                val short = m.outlook.shortfalls.firstOrNull { it.certain }
                if (m.safe.wrong.isNotEmpty()) item {
                    Banner(Icons.Filled.Savings, "See what is safe to spend", "Correct the balance of ${m.safe.wrong.joinToString { it.name }} first", MaterialTheme.colorScheme.primary) { nav.navigate("forecast") }
                }
                // "Runs short" already says that nothing is spare.
                // A new user has nothing recorded yet, so there is nothing to say.
                else if (m.safe.total > 0 || (short == null && m.books.txns.isNotEmpty())) item {
                    val s = m.safe
                    val until = if (s.untilSalary) "until salary day" else "until ${Fmt.date(s.until)}"
                    Banner(
                        Icons.Filled.Savings, if (s.total > 0) "${Fmt.money(s.perDay)} a day is safe to spend" else "Nothing spare $until",
                        if (s.total > 0) "${Fmt.money(kotlin.math.floor(s.total))} $until" else "See what is planned", if (s.total > 0) AppColors.income else AppColors.expense,
                    ) { nav.navigate("forecast") }
                }
                short?.let { s -> item {
                    Banner(Icons.Filled.Warning, "${s.account.name} may run short", "${Fmt.money(kotlin.math.ceil(s.short))} short on ${Fmt.date(s.day)}", AppColors.expense) { nav.navigate("forecast") }
                } }
                m.split?.let { sp -> item {
                    Banner(Icons.Filled.CallSplit, "Your salary has arrived", "See how to split ${Fmt.money(sp.salary.amount)}", MaterialTheme.colorScheme.tertiary) { nav.navigate("split") }
                } }
                val c = m.cover
                if (c != null && c.payer != null && c.time && c.total > 0) item {
                    Banner(Icons.Filled.SwapHoriz, "Move ${Fmt.money(c.total)} to ${c.payer.name}", "For spending from your pots, ${c.banks.size} transfer(s) left", AppColors.transfer) { nav.navigate("cover") }
                }
                // Not set up yet, but there are pots and card payments it would be about. (Which account pays is only known after that.)
                else if (c == null && com.kharcha.app.money.Cover.isTime(m.books.today) && m.books.live.any { it.parentUid.isNotEmpty() } &&
                    m.books.txns.any { it.type == TxnType.EXPENSE && m.books.isCard(it.accountId) && Fmt.toDate(it.timestamp).let { d -> d.year == m.books.today.year && d.month == m.books.today.month } }) item {
                    Banner(Icons.Filled.SwapHoriz, "Move money from your pots", "See how much to move from each pot", AppColors.transfer) { nav.navigate("covermap") }
                }
                if (m.findings.isNotEmpty()) item {
                    Banner(Icons.Filled.Warning, if (m.findings.size == 1) m.findings[0].title else "${m.findings.size} payments worth checking", m.findings.first().detail, AppColors.expense) { nav.navigate("checks") }
                }
            }
            if (sync.requests.isNotEmpty()) item {
                val who = sync.requests.joinToString { it.label() }
                Banner(Icons.Filled.Group, "$who wants to share expenses", "Tap to approve or decline") { nav.navigate("sync") }
            }
            if (pending.isNotEmpty()) item {
                Banner(Icons.Filled.Sms, "${pending.size} new transaction(s) from SMS", "Review and add them") { nav.navigate("detected") }
            }
            if (transfers.isNotEmpty()) item {
                Banner(Icons.Filled.SwapHoriz, "${transfers.size} possible transfer(s)", "Between your own accounts?", AppColors.transfer) { nav.navigate("transfers") }
            }
            if (duplicates.isNotEmpty()) item {
                Banner(Icons.Filled.ContentCopy, "${duplicates.size} possible duplicate(s)", "The same payment may be counted twice", AppColors.expense) { nav.navigate("duplicates") }
            }
            if (alerts.lost) item {
                Banner(Icons.Filled.NotificationsOff, "Payment notifications are off", "Give notification access again", AppColors.expense) { nav.navigate("alerts") }
            }
            if (dueSoon.isNotEmpty()) item {
                val overdue = dueSoon.count { it.nextDue < today }
                Banner(
                    Icons.Filled.EventNote,
                    "${dueSoon.size} bill(s) due this week" + if (overdue > 0) " · $overdue overdue" else "",
                    dueSoon.take(3).joinToString { "${it.name} ${Fmt.money(it.amount)}" },
                    if (overdue > 0) AppColors.expense else MaterialTheme.colorScheme.tertiary,
                ) { nav.navigate("bills") }
            }
            item {
                val types = listOf(null) + TxnType.entries
                com.kharcha.app.ui.ios.SegmentedControl(
                    listOf("All", "Expense", "Income", "Transfer"), types.indexOf(filter), { filter = types[it] },
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
            if (grouped.isEmpty()) item {
                EmptyState(Icons.Filled.ReceiptLong, "No transactions", "Tap + to record an expense, or turn on SMS tracking in More.")
            }
            items(grouped, key = { "d${it.key}" }) { (date, list) ->
                val dayExp = list.filter { it.first.type == TxnType.EXPENSE }.sumOf { (t, folded) -> t.amount - folded }
                val ios = com.kharcha.app.ui.theme.LocalIos.current
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)) {
                        Text(Fmt.dayHeader(date).uppercase(), style = MaterialTheme.typography.titleSmall, color = ios.secondaryLabel, modifier = Modifier.weight(1f))
                        if (dayExp > 0) Text("-${Fmt.money(dayExp)}", style = MaterialTheme.typography.titleSmall, color = ios.secondaryLabel)
                    }
                    Card(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = ios.cell),
                    ) {
                        Column {
                            list.forEachIndexed { i, (t, folded) ->
                                if (i > 0) com.kharcha.app.ui.ios.Separator(start = 66.dp)
                                TxnRow(t, lookup.cats, lookup.accs, onClick = { nav.navigate(Routes.txn(id = t.id)) },
                                    owner = if (scope.isEmpty()) lookup.ownerTag(t) else null, paidBack = lookup.paidBack(t), folded = folded)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
        Text(value, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1)
    }
}

@Composable
fun Banner(icon: ImageVector, title: String, subtitle: String, color: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit) {
    // iOS notification-style card: white cell, coloured square icon, chevron.
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = com.kharcha.app.ui.theme.LocalIos.current.cell),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            com.kharcha.app.ui.ios.SquareIcon(icon, color, 30.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = com.kharcha.app.ui.theme.LocalIos.current.secondaryLabel, maxLines = 1)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = com.kharcha.app.ui.theme.LocalIos.current.tertiaryLabel)
        }
    }
}
