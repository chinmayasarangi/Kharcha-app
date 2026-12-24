package com.kharcha.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kharcha.app.data.SmsCredit
import com.kharcha.app.data.Txn
import com.kharcha.app.ui.Lookup
import com.kharcha.app.ui.ios.OutlinedTextField
import com.kharcha.app.ui.theme.AppColors
import com.kharcha.app.ui.theme.LocalIos
import com.kharcha.app.util.Fmt

/**
 * Choose the expense that money received pays back (office travel the employer reimburses, a dinner a friend paid
 * their share of). Fully paid-back expenses are left out, except [current], which is already linked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpensePickerSheet(
    expenses: List<Txn>,
    lookup: Lookup,
    current: Txn?,
    onDismiss: () -> Unit,
    onPick: (Txn?) -> Unit,
) {
    val ios = LocalIos.current
    var query by remember { mutableStateOf("") }
    val shown = expenses
        .filter { it.id == current?.id || it.amount - lookup.paidBack(it) > 0.005 }
        .filter { t ->
            query.isBlank() || listOfNotNull(t.merchant, t.note, t.categoryId?.let { lookup.cats[it]?.name }, Fmt.plain(t.amount))
                .any { it.contains(query.trim(), ignoreCase = true) }
        }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp), containerColor = ios.groupedBackground, tonalElevation = 0.dp,
    ) {
        Text("Which expense does it pay back?", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            query, { query = it }, placeholder = { Text("Search merchant, category or amount") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        LazyColumn(Modifier.navigationBarsPadding().padding(horizontal = 16.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().background(ios.cell, RoundedCornerShape(12.dp)).clickable { onPick(null) }.padding(16.dp),
                ) { Text("None — it's regular income", color = MaterialTheme.colorScheme.primary) }
                Spacer(Modifier.height(16.dp))
            }
            if (shown.isEmpty()) item {
                Text("No expenses in the last 6 months are waiting to be paid back.", style = MaterialTheme.typography.bodyMedium,
                    color = ios.secondaryLabel, modifier = Modifier.padding(8.dp))
            }
            items(shown, key = { it.id }) { t ->
                val cat = t.categoryId?.let { lookup.cats[it] }
                val left = t.amount - lookup.paidBack(t)
                Row(
                    Modifier.fillMaxWidth().background(ios.cell).clickable { onPick(t) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBadge(AppIcons.of(cat?.icon ?: "category"), cat?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline, 34.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.merchant.ifBlank { cat?.name ?: "Expense" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${Fmt.date(t.timestamp)} · ${cat?.name ?: "Uncategorised"}", style = MaterialTheme.typography.bodySmall,
                            color = ios.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Fmt.money(t.amount))
                        if (left < t.amount - 0.005) Text("${Fmt.money(left)} left", style = MaterialTheme.typography.bodySmall, color = AppColors.income)
                    }
                }
                com.kharcha.app.ui.ios.Separator(start = 62.dp)
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/**
 * First step of "Add reimbursement": money-received SMS that may be this repayment, or manual entry.
 * Picking one opens the form filled from it, linked to the expense, for a final check.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReimbursementSourceSheet(
    credits: List<SmsCredit>,
    lookup: Lookup,
    /** Amount of the expense not yet paid back. */
    left: Double,
    onDismiss: () -> Unit,
    onManual: () -> Unit,
    onPick: (SmsCredit) -> Unit,
) {
    val ios = LocalIos.current
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp), containerColor = ios.groupedBackground, tonalElevation = 0.dp,
    ) {
        Text("Add reimbursement", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text("${Fmt.money(left)} left to be paid back", style = MaterialTheme.typography.bodySmall, color = ios.secondaryLabel,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp))
        LazyColumn(Modifier.navigationBarsPadding().padding(horizontal = 16.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().background(ios.cell, RoundedCornerShape(12.dp)).clickable(onClick = onManual).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBadge(AppIcons.of("receipt"), MaterialTheme.colorScheme.primary, 34.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Enter manually", color = MaterialTheme.colorScheme.primary)
                        Text("Cash, or a credit with no SMS", style = MaterialTheme.typography.bodySmall, color = ios.secondaryLabel)
                    }
                }
                Text("CREDITS DETECTED FROM SMS", style = MaterialTheme.typography.titleSmall, color = ios.secondaryLabel,
                    modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 6.dp))
            }
            if (credits.isEmpty()) item {
                Text("No money-received SMS since this expense. Turn on SMS tracking or scan the inbox in More.",
                    style = MaterialTheme.typography.bodyMedium, color = ios.secondaryLabel, modifier = Modifier.padding(horizontal = 16.dp))
            }
            items(credits, key = { c -> c.pending?.let { "p${it.id}" } ?: "t${c.recorded?.id}" }) { c ->
                val acc = c.accountId?.let { lookup.accs[it]?.name }
                val tooMuch = c.amount > left + 0.005
                Row(
                    Modifier.fillMaxWidth().background(ios.cell).clickable { onPick(c) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBadge(AppIcons.of("refund"), AppColors.income, 34.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.merchant.ifBlank { "Money received" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(Fmt.date(c.timestamp), acc, if (c.recorded != null) "added as income" else "waiting in Detected")
                                .joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = ios.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("+" + Fmt.money(c.amount), color = AppColors.income)
                        if (tooMuch) Text("more than owed", style = MaterialTheme.typography.bodySmall, color = ios.secondaryLabel)
                    }
                }
                com.kharcha.app.ui.ios.Separator(start = 62.dp)
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
