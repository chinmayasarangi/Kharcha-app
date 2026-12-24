package com.kharcha.app.ui.screens

import com.kharcha.app.ui.Lookup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.Category
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.BudgetBar
import com.kharcha.app.ui.components.MonthSelector
import com.kharcha.app.ui.components.ScopeBar
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.ui.components.Slice
import com.kharcha.app.ui.components.StackedBar
import com.kharcha.app.ui.components.TxnRow
import com.kharcha.app.ui.components.palette
import com.kharcha.app.util.Fmt
import java.util.Locale

private class SubRow(val sub: Category?, val amount: Double, val count: Int, val color: Color)

/** One category for the selected month: how much went to each sub-category, plus the latest transactions. */
@Composable
fun CategoryDetailScreen(vm: MainViewModel, nav: NavHostController, catId: Long) {
    val period by vm.period.collectAsStateWithLifecycle()
    val txns by vm.periodTxns.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()

    val cat = lookup.cats[catId]
    val inCat = remember(txns, catId, cat) { txns.filter { it.categoryId == catId && it.type == (cat?.type ?: it.type) && it.type != com.kharcha.app.data.TxnType.TRANSFER } }
    val total = inCat.sumOf { it.amount }
    val rows = remember(inCat, categories, catId) {
        val bySub = inCat.groupBy { it.subCategoryId }
        val subs = categories.filter { it.parentId == catId && !it.archived }
        val list = subs.mapIndexed { i, s ->
            SubRow(s, bySub[s.id]?.sumOf { it.amount } ?: 0.0, bySub[s.id]?.size ?: 0, Color(palette[i % palette.size]))
        }.toMutableList()
        // Money spent in this category without choosing a sub-category.
        bySub[null]?.let { list += SubRow(null, it.sumOf { t -> t.amount }, it.size, Color.Gray) }
        list.sortedWith(compareByDescending<SubRow> { it.amount }.thenBy { it.sub?.name ?: "~" })
    }
    val maxAmount = rows.maxOfOrNull { it.amount }?.takeIf { it > 0 } ?: 1.0

    ScreenScaffold(title = cat?.name ?: "Category", onBack = { nav.popBackStack() }) { pad ->
        LazyColumn(
            Modifier.padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { MonthSelector(period.label(), vm::prevMonth, vm::nextMonth) }
            item { ScopeBar(vm, inset = 0.dp) }
            item {
                SectionCard {
                    Text("Spent in ${period.label()}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Fmt.money(total), style = MaterialTheme.typography.headlineLarge)
                    if (cat != null && cat.budget > 0) {
                        Spacer(Modifier.height(10.dp))
                        BudgetBar(total, cat.budget)
                        Spacer(Modifier.height(6.dp))
                        val left = cat.budget - total
                        Text(
                            if (left >= 0) "${Fmt.money(left)} left of ${Fmt.money(cat.budget)}" else "${Fmt.money(-left)} over budget of ${Fmt.money(cat.budget)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (total > 0) {
                        Spacer(Modifier.height(14.dp))
                        StackedBar(rows.filter { it.amount > 0 }.map { Slice(it.sub?.name ?: "Other", it.amount, it.color) })
                    }
                }
            }
            item {
                SectionCard {
                    Text("Sub-categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    if (rows.isEmpty()) Text("No sub-categories yet. Add them under More → Categories & budgets.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    rows.forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Column(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                                .clickable { nav.navigate(Routes.search(cat = r.sub?.id ?: -1, period = true)) }
                                .padding(vertical = 10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(r.color))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(r.sub?.name ?: "No sub-category chosen", fontWeight = FontWeight.Medium)
                                    Text(
                                        if (r.count == 0) "Nothing this month"
                                        else "${r.count} txn${if (r.count == 1) "" else "s"} · ${String.format(Locale.US, "%.1f", if (total > 0) r.amount / total * 100 else 0.0)}%",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(Fmt.money(r.amount), fontWeight = FontWeight.SemiBold,
                                    color = if (r.amount == 0.0) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface)
                            }
                            if (r.amount > 0) {
                                Spacer(Modifier.height(6.dp))
                                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                                    Box(Modifier.fillMaxWidth((r.amount / maxAmount).toFloat()).fillMaxHeight().clip(RoundedCornerShape(50)).background(r.color))
                                }
                            }
                        }
                    }
                }
            }
            if (inCat.isNotEmpty()) {
                item { SectionTitle("Transactions") { TextButton(onClick = { nav.navigate(Routes.search(cat = catId, period = true)) }) { Text("See all") } } }
                item {
                    SectionCard {
                        Lookup.fold(inCat, splits = false).take(15).forEachIndexed { i, (t, folded) ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            TxnRow(t, lookup.cats, lookup.accs, onClick = { nav.navigate(Routes.txn(id = t.id)) }, showDate = true, owner = lookup.ownerTag(t), paidBack = lookup.paidBack(t), folded = folded)
                        }
                    }
                }
            }
        }
    }
}
