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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateMapOf
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.money.Share
import com.kharcha.app.money.Split
import com.kharcha.app.ui.components.AmountField
import com.kharcha.app.ui.components.parseAmount
import com.kharcha.app.ui.ios.Button
import com.kharcha.app.ui.ios.OutlinedButton

/** The salary has arrived: what goes where. The user moves the money; this keeps track. */
@Composable
fun SplitScreen(vm: MainViewModel, nav: NavHostController) {
    val money by vm.money.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    val amounts = remember { mutableStateMapOf<String, String>() }
    ScreenScaffold(title = "Split your salary", onBack = { nav.popBackStack() }) { pad ->
        val m = money ?: return@ScreenScaffold
        val s = m.split
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s == null) {
                item { EmptyState(Icons.Filled.Check, "Nothing to split now", "When your next salary arrives in the Salary category, Kharcha suggests how to divide it between your pots and accounts.") }
                return@LazyColumn
            }
            item {
                SectionCard {
                    Text("${Fmt.money(s.salary.amount)} arrived in ${s.from.name}", style = MaterialTheme.typography.titleMedium)
                    Text(Fmt.date(s.salary.timestamp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!editing) {
                        Text(when (s.basis) {
                            Split.Basis.PLAN -> "Your own plan."
                            Split.Basis.SCHEDULED -> "From your scheduled monthly transfers."
                            Split.Basis.LAST_MONTH -> "From what you moved last month."
                            Split.Basis.NONE -> "Choose how much goes to each account. It is remembered for next month."
                        }, style = MaterialTheme.typography.bodyMedium)
                        if (s.left >= 0) Text("${Fmt.money(s.left)} stays in ${s.from.name}", style = MaterialTheme.typography.bodyMedium)
                        else Text("${Fmt.money(-s.left)} more than the salary", style = MaterialTheme.typography.bodyMedium, color = AppColors.expense)
                    }
                }
            }
            if (editing || s.basis == Split.Basis.NONE) {
                items(s.targets, key = { "e${it.id}" }) { a -> AmountField(amounts[a.uid] ?: "", { amounts[a.uid] = it }, a.name) }
                item {
                    val total = amounts.values.sumOf { parseAmount(it) ?: 0.0 }
                    Text(if (total <= s.salary.amount) "${Fmt.money(s.salary.amount - total)} stays in ${s.from.name}" else "${Fmt.money(total - s.salary.amount)} more than the salary",
                        color = if (total <= s.salary.amount) MaterialTheme.colorScheme.onSurfaceVariant else AppColors.expense)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = {
                        val plan = amounts.mapNotNull { (k, v) -> parseAmount(v)?.takeIf { it > 0 }?.let { k to it } }.toMap()
                        vm.app.moneyPrefs.update { it.copy(plan = plan) }
                        editing = false
                    }, modifier = Modifier.fillMaxWidth()) { Text("Save plan") }
                }
            } else {
                items(s.shares, key = { it.to.id }) { h -> ShareRow(h, settings.smsTracking, s.from.id) { vm.io { record(vm, s, h) } } }
                item {
                    Text("Move the money in your bank's app. Kharcha only keeps track of it.", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        amounts.clear(); s.shares.forEach { amounts[it.to.uid] = Fmt.plain(it.amount) }
                        editing = true
                    }, modifier = Modifier.fillMaxWidth()) { Text("Change the amounts") }
                    TextButton(onClick = { vm.app.moneyPrefs.update { it.copy(splitDone = s.salary.uid) }; nav.popBackStack() }, modifier = Modifier.fillMaxWidth()) { Text("Done for this month") }
                }
            }
        }
    }
}

@Composable
private fun ShareRow(h: Share, smsOn: Boolean, salaryAccount: Long, onRecord: () -> Unit) = SectionCard {
    val arrived = h.from.id != salaryAccount
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(h.to.name, style = MaterialTheme.typography.titleSmall)
            Text(Fmt.money(h.amount), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            // A transfer to another bank sends SMS, which record it. Recording it here as well would count it twice.
            val note = when {
                h.done || h.sameBank -> null
                arrived -> "The money has reached ${h.from.name}"
                !smsOn -> null
                h.to.parentUid.isNotEmpty() -> "When the bank's SMS has recorded the transfer, come back to put it in this pot"
                else -> "Recorded by itself when the bank's SMS arrives"
            }
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (h.done) { Icon(Icons.Filled.Check, null, tint = AppColors.income); Text("Moved", color = AppColors.income) }
        else TextButton(onClick = onRecord) { Text(if (arrived) "Put in pot" else if (h.sameBank || !smsOn) "I've moved it" else "Record now") }
    }
}

private suspend fun record(vm: MainViewModel, s: Split, h: Share) {
    val bill = h.bill
    if (bill != null && bill.accountId == h.from.id) vm.repo.payBill(bill, amount = h.amount)
    else vm.repo.saveTxn(Txn(type = TxnType.TRANSFER, amount = h.amount, accountId = h.from.id, toAccountId = h.to.id, timestamp = System.currentTimeMillis(), note = "Salary split"))
}
