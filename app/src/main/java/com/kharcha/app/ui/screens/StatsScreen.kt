package com.kharcha.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.CategoryGroup
import com.kharcha.app.data.TxnType
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.AppIcons
import com.kharcha.app.ui.components.BarChart
import com.kharcha.app.ui.components.DonutChart
import com.kharcha.app.ui.components.EmptyState
import com.kharcha.app.ui.components.IconBadge
import com.kharcha.app.ui.components.MonthSelector
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.ui.components.Slice
import com.kharcha.app.ui.components.StackedBar
import com.kharcha.app.ui.theme.AppColors
import com.kharcha.app.ui.components.PersonDot
import com.kharcha.app.ui.components.ScopeBar
import com.kharcha.app.util.Fmt
import java.util.Locale

private val groupColors = mapOf(
    CategoryGroup.NEEDS to Color(0xFF1E88E5),
    CategoryGroup.WANTS to Color(0xFFAB47BC),
    CategoryGroup.SAVINGS to Color(0xFF43A047),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(vm: MainViewModel, nav: NavHostController) {
    val period by vm.period.collectAsStateWithLifecycle()
    val txns by vm.periodTxns.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val trend by vm.trend.collectAsStateWithLifecycle()
    val household by vm.householdTxns.collectAsStateWithLifecycle()
    val scope by vm.scope.collectAsStateWithLifecycle()
    var type by rememberSaveable { mutableStateOf(TxnType.EXPENSE) }

    val list = txns.filter { it.type == type }
    val total = list.sumOf { it.amount }
    // Refunds are negative expenses: they lower the totals, but a category that only had refunds isn't charted.
    val byCat = list.groupBy { it.categoryId }.map { (id, l) -> id to l.sumOf { it.amount } }.filter { it.second > 0 }.sortedByDescending { it.second }
    val slices = byCat.map { (id, v) ->
        val c = id?.let { lookup.cats[it] }
        Slice(c?.name ?: "Uncategorised", v, c?.let { Color(it.color) } ?: Color.Gray)
    }
    val income = txns.filter { it.type == TxnType.INCOME }.sumOf { it.amount }
    val expenses = txns.filter { it.type == TxnType.EXPENSE }
    val byGroup = expenses.groupBy { e -> e.categoryId?.let { lookup.cats[it]?.group } ?: CategoryGroup.NEEDS }
        .mapValues { (_, l) -> l.sumOf { it.amount } }
    val totalBudget = categories.filter { it.parentId == null && it.type == TxnType.EXPENSE && !it.archived }.sumOf { it.budget }

    ScreenScaffold(title = "Insights", tab = true) { pad ->
        LazyColumn(
            Modifier.padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { MonthSelector(period.label(), vm::prevMonth, vm::nextMonth) }
            item { ScopeBar(vm, inset = 0.dp) }
            item {
                val types = listOf(TxnType.EXPENSE, TxnType.INCOME)
                com.kharcha.app.ui.ios.SegmentedControl(listOf("Spending", "Income"), types.indexOf(type), { type = types[it] })
            }
            if (list.isEmpty()) item {
                EmptyState(Icons.Filled.DonutLarge, "Nothing to show", "No ${if (type == TxnType.EXPENSE) "spending" else "income"} recorded for this month.")
            } else {
                item {
                    SectionCard {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            DonutChart(slices, if (type == TxnType.EXPENSE) "Total spent" else "Total income", Fmt.compact(total))
                        }
                        Spacer(Modifier.height(16.dp))
                        byCat.forEach { (id, v) ->
                            val c = id?.let { lookup.cats[it] }
                            Row(
                                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                                    .clickable { nav.navigate(if (id != null) Routes.category(id) else Routes.search(cat = -1, period = true)) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconBadge(AppIcons.of(c?.icon ?: "category"), c?.let { Color(it.color) } ?: Color.Gray, 36.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(c?.name ?: "Uncategorised", fontWeight = FontWeight.Medium)
                                    Text(
                                        "${list.count { it.categoryId == id }} txns · ${String.format(Locale.US, "%.1f", v / total * 100)}%",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(Fmt.money(v), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            val bySpender = household.filter { it.type == TxnType.EXPENSE }.groupBy { it.owner }
                .map { (o, l) -> o to l.sumOf { it.amount } }.sortedByDescending { it.second }
            if (lookup.shared && scope.isEmpty() && bySpender.isNotEmpty()) item {
                val all = bySpender.sumOf { it.second }
                SectionCard {
                    Text("Who spent what", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(12.dp))
                    StackedBar(bySpender.map { (o, v) -> Slice(lookup.nameOf(o), v, Color(lookup.colorOf(o.ifEmpty { lookup.me }))) })
                    Spacer(Modifier.height(8.dp))
                    bySpender.forEach { (o, v) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.setScope(o.ifEmpty { lookup.me }) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PersonDot(lookup.initialName(o), lookup.colorOf(o.ifEmpty { lookup.me }), 28.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(lookup.nameOf(o), Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            Text("${(v / all * 100).toInt()}%", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(12.dp))
                            Text(Fmt.money(v), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            if (income > 0 || expenses.isNotEmpty()) item {
                SectionCard {
                    Text("50 / 30 / 20 check", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (income > 0) "Share of this month's income (${Fmt.money(income)})" else "Add income to see shares of income",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    StackedBar(listOf(CategoryGroup.NEEDS, CategoryGroup.WANTS, CategoryGroup.SAVINGS).map {
                        Slice(it.label, byGroup[it] ?: 0.0, groupColors.getValue(it))
                    })
                    Spacer(Modifier.height(12.dp))
                    listOf(
                        Triple(CategoryGroup.NEEDS, 0.5, "max"),
                        Triple(CategoryGroup.WANTS, 0.3, "max"),
                        Triple(CategoryGroup.SAVINGS, 0.2, "min"),
                    ).forEach { (g, target, kind) ->
                        val v = byGroup[g] ?: 0.0
                        val pct = if (income > 0) v / income else 0.0
                        val ok = if (kind == "max") pct <= target else pct >= target
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(groupColors.getValue(g)))
                            Spacer(Modifier.width(8.dp))
                            Text("${g.label} ($kind ${(target * 100).toInt()}%)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text(Fmt.money(v), style = MaterialTheme.typography.bodyMedium)
                            if (income > 0) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "${(pct * 100).toInt()}%",
                                    color = if (ok) AppColors.income else AppColors.expense,
                                    fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    if (income > 0) {
                        val unallocated = income - expenses.sumOf { it.amount }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Left after spending & investing: ${Fmt.money(unallocated)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (expenses.isNotEmpty()) item {
                SectionCard {
                    Text("Daily spending", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(12.dp))
                    val days = period.days
                    val perDay = DoubleArray(days)
                    expenses.forEach {
                        val i = (Fmt.toDate(it.timestamp).toEpochDay() - period.start.toEpochDay()).toInt()
                        if (i in 0 until days) perDay[i] += it.amount
                    }
                    BarChart(
                        perDay.map { it.coerceAtLeast(0.0) },
                        (0 until days).map { i -> if (i % 5 == 0) period.start.plusDays(i.toLong()).dayOfMonth.toString() else "" },
                        height = 120.dp,
                    )
                    val avg = perDay.sum() / (days - period.daysLeft()).coerceAtLeast(1).coerceAtMost(days)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Average ${Fmt.money(avg)}/day · Highest ${Fmt.money(perDay.maxOrNull() ?: 0.0)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (trend.isNotEmpty()) item {
                SectionCard {
                    Text("6-month trend", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (totalBudget > 0) "Spending per month · dashed line = monthly budget" else "Spending per month",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    BarChart(
                        trend.map { (_, l) -> l.filter { it.type == TxnType.EXPENSE }.sumOf { it.amount } },
                        trend.map { (p, _) -> Fmt.monthShort(p.month) },
                        highlight = trend.size - 1,
                        budgetLine = totalBudget.takeIf { it > 0 },
                        valueLabel = { Fmt.compact(it) },
                    )
                    Spacer(Modifier.height(10.dp))
                    BarChart(
                        trend.map { (_, l) -> l.filter { it.type == TxnType.INCOME }.sumOf { it.amount } },
                        trend.map { (p, _) -> Fmt.monthShort(p.month) },
                        height = 90.dp,
                        highlight = trend.size - 1,
                        valueLabel = { Fmt.compact(it) },
                    )
                    Text("Income per month", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            val merchants = list.filter { it.merchant.isNotBlank() }.groupBy { it.merchant.trim().lowercase() }
                .map { (_, l) -> l.first().merchant to l.sumOf { it.amount } }.filter { it.second > 0 }.sortedByDescending { it.second }.take(6)
            if (merchants.isNotEmpty()) item {
                SectionCard {
                    Text(if (type == TxnType.EXPENSE) "Top merchants" else "Top sources", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    merchants.forEach { (m, v) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Text(m, Modifier.weight(1f)); Text(Fmt.money(v), fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            val byAccount = list.groupBy { it.accountId }.map { (id, l) -> id to l.sumOf { it.amount } }.filter { it.second > 0 }.sortedByDescending { it.second }
            if (byAccount.isNotEmpty()) item {
                SectionCard {
                    SectionTitle("By account")
                    byAccount.forEach { (id, v) ->
                        val a = lookup.accs[id]
                        Row(
                            Modifier.fillMaxWidth().clickable { nav.navigate(Routes.account(id)) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconBadge(AppIcons.account(a?.type ?: com.kharcha.app.data.AccountType.BANK), a?.let { Color(it.color) } ?: Color.Gray, 30.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(a?.name ?: "?", Modifier.weight(1f)); Text(Fmt.money(v), fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}
