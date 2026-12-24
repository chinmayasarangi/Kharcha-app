package com.kharcha.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import com.kharcha.app.ui.ios.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.Category
import com.kharcha.app.data.CategoryGroup
import com.kharcha.app.data.TxnType
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.AmountField
import com.kharcha.app.ui.components.AppIcons
import com.kharcha.app.ui.components.BudgetBar
import com.kharcha.app.ui.components.IconBadge
import com.kharcha.app.ui.components.MonthSelector
import com.kharcha.app.ui.components.ScopeBar
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.ui.components.StatPill
import com.kharcha.app.ui.components.parseAmount
import com.kharcha.app.ui.theme.AppColors
import com.kharcha.app.util.Fmt

@Composable
fun BudgetsScreen(vm: MainViewModel, nav: NavHostController) {
    val period by vm.period.collectAsStateWithLifecycle()
    val txns by vm.periodTxns.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Category?>(null) }

    val tops = categories.filter { it.parentId == null && it.type == TxnType.EXPENSE && !it.archived }
    val spentBy = txns.filter { it.type == TxnType.EXPENSE }.groupBy { it.categoryId }.mapValues { (_, l) -> l.sumOf { it.amount } }
    val totalBudget = tops.sumOf { it.budget }
    val totalSpent = spentBy.values.sum()
    val daysLeft = period.daysLeft()

    ScreenScaffold(title = "Budgets", tab = true) { pad ->
        LazyColumn(
            Modifier.padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item { MonthSelector(period.label(), vm::prevMonth, vm::nextMonth) }
            item { ScopeBar(vm, inset = 0.dp) }
            item {
                SectionCard {
                    Text("Monthly budget", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Fmt.money(totalBudget), style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(12.dp))
                    BudgetBar(totalSpent, totalBudget, height = 12.dp)
                    Spacer(Modifier.height(12.dp))
                    Row {
                        StatPill("Spent", Fmt.money(totalSpent), AppColors.expense, Modifier.weight(1f))
                        val left = totalBudget - totalSpent
                        StatPill(if (left >= 0) "Left" else "Over", Fmt.money(kotlin.math.abs(left)),
                            if (left >= 0) AppColors.income else AppColors.expense, Modifier.weight(1f))
                        if (daysLeft > 0 && left > 0) StatPill("Per day", Fmt.money(kotlin.math.floor(left / daysLeft)), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                    }
                    if (daysLeft > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text("$daysLeft day(s) left in this cycle", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            listOf(CategoryGroup.NEEDS, CategoryGroup.WANTS, CategoryGroup.SAVINGS).forEach { g ->
                val inGroup = tops.filter { it.group == g }
                if (inGroup.isNotEmpty()) {
                    val gb = inGroup.sumOf { it.budget }
                    val gs = inGroup.sumOf { spentBy[it.id] ?: 0.0 }
                    item(key = "g$g") {
                        SectionTitle(g.label) {
                            Text("${Fmt.money(gs)} / ${Fmt.money(gb)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    item(key = "l$g") {
                        com.kharcha.app.ui.ios.ListGroup {
                            inGroup.forEachIndexed { i, c ->
                                if (i > 0) com.kharcha.app.ui.ios.Separator(start = 64.dp)
                                BudgetCard(c, spentBy[c.id] ?: 0.0, onEdit = { editing = c }) {
                                    nav.navigate(Routes.category(c.id))
                                }
                            }
                        }
                    }
                }
            }
            val uncategorised = spentBy[null] ?: 0.0
            if (uncategorised > 0) item {
                SectionTitle("Uncategorised")
                SectionCard(Modifier.clickable { nav.navigate(Routes.search(cat = -1, period = true)) }) {
                    Row { Text("Uncategorised spending", Modifier.weight(1f)); Text(Fmt.money(uncategorised), fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }

    editing?.let { c ->
        var value by remember(c.id) { mutableStateOf(if (c.budget == 0.0) "" else Fmt.plain(c.budget)) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Budget for ${c.name}") },
            text = { AmountField(value, { value = it }, "Monthly budget") },
            confirmButton = {
                TextButton(onClick = {
                    vm.io { vm.repo.saveCategory(c.copy(budget = parseAmount(value) ?: 0.0)) }
                    editing = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun BudgetCard(c: Category, spent: Double, onEdit: () -> Unit, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(AppIcons.of(c.icon), Color(c.color), 34.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (c.budget > 0) "${Fmt.money(spent)} of ${Fmt.money(c.budget)}" else "${Fmt.money(spent)} · no budget",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (c.budget > 0) {
                val left = c.budget - spent
                Text(
                    if (left >= 0) "${Fmt.money(left)} left" else "${Fmt.money(-left)} over",
                    color = if (left >= 0) MaterialTheme.colorScheme.onSurface else AppColors.expense,
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                )
            }
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, "Edit budget", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) }
        }
        if (c.budget > 0) {
            Spacer(Modifier.height(6.dp))
            BudgetBar(spent, c.budget, Modifier.padding(start = 48.dp, end = 12.dp), height = 6.dp)
        }
    }
}
