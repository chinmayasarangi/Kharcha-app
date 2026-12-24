package com.kharcha.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.EmptyState
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.ui.theme.AppColors
import com.kharcha.app.util.Fmt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.kharcha.app.data.Bill
import com.kharcha.app.data.Repository
import com.kharcha.app.money.Regular
import com.kharcha.app.money.RegularChoice
import java.time.LocalDate

/** Subscriptions and other payments that repeat, found from past transactions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RegularScreen(vm: MainViewModel, nav: NavHostController) {
    val money by vm.money.collectAsStateWithLifecycle()
    val bills by vm.bills.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    ScreenScaffold(title = "Regular payments", onBack = { nav.popBackStack() }) { pad ->
        val list = money?.regulars ?: return@ScreenScaffold
        val on = list.filter { !it.cancelled }
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (list.isEmpty()) item {
                EmptyState(Icons.Filled.AutoMode, "None found yet", "A payment to the same place shows up here after about three evenly spaced charges.")
            } else item {
                SectionCard {
                    Text("${Fmt.money(Math.rint(on.sumOf { it.yearly }))} a year", style = MaterialTheme.typography.headlineMedium)
                    Text("${Fmt.money(Math.rint(on.sumOf { it.yearly } / 12))} a month across ${on.size} regular payment${if (on.size == 1) "" else "s"}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(list, key = { it.key }) { r ->
                SectionCard {
                    Row {
                        Column(Modifier.weight(1f)) {
                            Text(r.name, style = MaterialTheme.typography.titleMedium)
                            Text("${r.every.label} · ${if (r.cancelled) "marked as cancelled" else "next about ${Fmt.date(r.next)}"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(Fmt.money(r.amount), fontWeight = FontWeight.SemiBold)
                    }
                    r.rise?.let { Text("Price went up from ${Fmt.money(it.from)} to ${Fmt.money(it.to)} on ${Fmt.date(it.on)}", style = MaterialTheme.typography.bodyMedium, color = AppColors.expense) }
                    if (r.dueSoon(today)) Text("Renews ${when (val d = r.daysToNext(today)) { 0L -> "today"; 1L -> "tomorrow"; else -> "in $d days" }}", style = MaterialTheme.typography.bodyMedium, color = AppColors.expense)
                    if (r.worthAsking(today)) Text("${r.count} payments since ${Fmt.date(r.since)}. Do you still use it?", style = MaterialTheme.typography.bodyMedium)
                    FlowRow {
                        fun note(c: RegularChoice?) = vm.app.moneyPrefs.note(r.key, c, today.toEpochDay())
                        if (r.cancelled) TextButton(onClick = { note(null) }) { Text("Not cancelled") }
                        else {
                            if (r.worthAsking(today)) TextButton(onClick = { note(RegularChoice.KEEP) }) { Text("Still using it") }
                            TextButton(onClick = { note(RegularChoice.CANCELLED) }) { Text("I cancelled it") }
                            TextButton(onClick = { note(RegularChoice.IGNORE) }) { Text("Not regular") }
                            if (!hasBill(bills, r)) TextButton(onClick = {
                                vm.io { vm.repo.saveBill(Bill(name = r.name, amount = r.amount, categoryId = r.last.categoryId, subCategoryId = r.last.subCategoryId, accountId = r.last.accountId, frequency = r.every, nextDue = r.next.toEpochDay())) }
                            }) { Text("Remind me") }
                        }
                    }
                }
            }
            if (list.any { !it.cancelled }) item {
                Text("\"I cancelled it\" doesn't cancel anything with the company. It makes Kharcha warn you if they charge you again.", Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun hasBill(bills: List<Bill>, r: Regular) = bills.any { it.active && Repository.sameMerchant(Repository.merchantKey(it.name), Repository.merchantKey(r.name)) }
