package com.kharcha.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.PlaylistAdd
import com.kharcha.app.ui.ios.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import com.kharcha.app.ui.ios.FilterChip
import com.kharcha.app.ui.ios.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.kharcha.app.ui.ios.OutlinedButton
import com.kharcha.app.ui.ios.OutlinedTextField
import com.kharcha.app.ui.ios.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.Account
import com.kharcha.app.data.Bill
import com.kharcha.app.data.Category
import com.kharcha.app.data.Frequency
import com.kharcha.app.data.TxnType
import com.kharcha.app.ui.Lookup
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.AccountPickerSheet
import com.kharcha.app.ui.components.AmountField
import com.kharcha.app.ui.components.AppIcons
import com.kharcha.app.ui.components.CategoryPickerSheet
import com.kharcha.app.ui.components.DatePickDialog
import com.kharcha.app.ui.components.Dropdown
import com.kharcha.app.ui.components.EmptyState
import com.kharcha.app.ui.components.IconBadge
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.ui.components.parseAmount
import com.kharcha.app.ui.theme.AppColors
import com.kharcha.app.ui.theme.Warn
import com.kharcha.app.util.Fmt
import java.time.LocalDate

@Composable
fun BillsScreen(vm: MainViewModel, nav: NavHostController) {
    val bills by vm.bills.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Bill?>(null) }
    var confirmTemplate by remember { mutableStateOf(false) }
    val today = LocalDate.now().toEpochDay()

    val active = bills.filter { it.active }
    val inactive = bills.filter { !it.active }

    fun newBill(): Bill {
        val acc = accounts.firstOrNull { it.name == com.kharcha.app.data.Seed.DEFAULT_EXPENSE_ACCOUNT } ?: accounts.firstOrNull()
        return Bill(name = "", amount = 0.0, accountId = acc?.id ?: 0, nextDue = today)
    }

    ScreenScaffold(
        title = "Bills & scheduled",
        onBack = { nav.popBackStack() },
        actions = {
            IconButton(onClick = { confirmTemplate = true }) { Icon(Icons.Filled.PlaylistAdd, "Add monthly plan") }
        },
        fab = { FloatingActionButton(onClick = { editing = newBill() }) { Icon(Icons.Filled.Add, "Add bill") } },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (bills.isEmpty()) item {
                EmptyState(Icons.Filled.EventNote, "No bills yet",
                    "Add bills to get reminders, or schedule recurring transfers that are recorded automatically.")
                FilledTonalButton(onClick = { confirmTemplate = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Add a monthly plan")
                }
            }
            if (active.isNotEmpty()) {
                val monthTotal = active.filter { it.nextDue - today in 0..31 }.sumOf { it.amount }
                item { SectionTitle("Upcoming") { Text("Next 30 days: ${Fmt.money(monthTotal)}", style = MaterialTheme.typography.labelLarge) } }
                items(active, key = { it.id }) { b ->
                    BillCard(b, lookup, today,
                        onClick = { editing = b },
                        onPay = { vm.io { vm.repo.payBill(b) } },
                        onEditPay = { nav.navigate(Routes.txn(bill = b.id)) },
                        onSkip = { vm.io { vm.repo.advanceBill(b) } },
                    )
                }
            }
            if (inactive.isNotEmpty()) {
                item { SectionTitle("Completed / paused") }
                items(inactive, key = { it.id }) { b ->
                    BillCard(b, lookup, today, onClick = { editing = b }, onPay = null, onEditPay = null, onSkip = null)
                }
            }
        }
    }

    editing?.let { b ->
        BillEditDialog(b, categories, lookup, vm,
            onDismiss = { editing = null },
            onSave = { vm.io { vm.repo.saveBill(it) }; editing = null },
            onDelete = if (b.id != 0L) ({ vm.io { vm.repo.deleteBill(b.id) }; editing = null }) else null,
        )
    }

    if (confirmTemplate) AlertDialog(
        onDismissRequest = { confirmTemplate = false },
        title = { Text("Add monthly plan?") },
        text = {
            Text("Adds the usual monthly bills and transfers as reminders due on the 1st. " +
                "You can edit amounts, switch on auto-record, or delete any of them.")
        },
        confirmButton = {
            TextButton(onClick = {
                confirmTemplate = false
                vm.io { addPlan(vm, categories, accounts) }
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = { confirmTemplate = false }) { Text("Cancel") } },
    )
}

private suspend fun addPlan(vm: MainViewModel, categories: List<Category>, accounts: List<Account>) {
    val due = LocalDate.now().withDayOfMonth(1).plusMonths(1).toEpochDay()
    fun acc(name: String) = accounts.firstOrNull { it.name == name }?.id
    val exp = acc(com.kharcha.app.data.Seed.DEFAULT_EXPENSE_ACCOUNT) ?: accounts.firstOrNull()?.id ?: return
    val salary = acc(com.kharcha.app.data.Seed.DEFAULT_INCOME_ACCOUNT) ?: exp
    vm.app.defaults.plan.forEach { e ->
        if (e.to.isNotEmpty()) {
            val to = acc(e.to) ?: return@forEach
            vm.repo.saveBill(Bill(name = e.name, amount = e.amount, type = TxnType.TRANSFER, accountId = salary, toAccountId = to, nextDue = due))
        } else {
            val c = categories.firstOrNull { it.parentId == null && it.name == e.category }
            vm.repo.saveBill(Bill(name = e.name, amount = e.amount, categoryId = c?.id,
                subCategoryId = categories.firstOrNull { c != null && it.parentId == c.id && it.name == e.sub }?.id, accountId = acc(e.from) ?: exp, nextDue = due))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BillCard(
    b: Bill, lookup: Lookup, today: Long,
    onClick: () -> Unit, onPay: (() -> Unit)?, onEditPay: (() -> Unit)?, onSkip: (() -> Unit)?,
) {
    val cat = b.categoryId?.let { lookup.cats[it] }
    val left = b.nextDue - today
    SectionCard(Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(
                if (b.type == TxnType.TRANSFER) Icons.Filled.EventRepeat else AppIcons.of(cat?.icon ?: "receipt"),
                cat?.let { Color(it.color) } ?: AppColors.transfer, 40.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(b.name, fontWeight = FontWeight.Medium)
                val accText = if (b.type == TxnType.TRANSFER)
                    "${lookup.accs[b.accountId]?.name ?: "?"} → ${b.toAccountId?.let { lookup.accs[it]?.name } ?: "?"}"
                else lookup.accs[b.accountId]?.name ?: ""
                Text("${b.frequency.label} · $accText", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(Fmt.money(b.amount), fontWeight = FontWeight.SemiBold)
        }
        if (b.active) {
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                val (label, color) = when {
                    left < 0 -> "Overdue ${-left}d" to AppColors.expense
                    left == 0L -> "Due today" to Warn
                    left <= b.remindDaysBefore -> "Due in ${left}d" to Warn
                    else -> "Due ${Fmt.date(LocalDate.ofEpochDay(b.nextDue))}" to MaterialTheme.colorScheme.onSurfaceVariant
                }
                AssistChip(onClick = onClick, label = { Text(label, color = color) })
                if (b.autoAdd) AssistChip(onClick = onClick, label = { Text("Auto-record") })
                if (onPay != null) FilledTonalButton(onClick = onPay) { Text(if (b.type == TxnType.TRANSFER) "Done" else "Mark paid") }
                if (onEditPay != null) OutlinedButton(onClick = onEditPay) { Text("Edit & pay") }
                if (onSkip != null && b.frequency != Frequency.ONCE) TextButton(onClick = onSkip) { Text("Skip") }
            }
        }
    }
}

@Composable
private fun BillEditDialog(
    initial: Bill,
    categories: List<Category>,
    lookup: Lookup,
    vm: MainViewModel,
    onDismiss: () -> Unit,
    onSave: (Bill) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val balances by vm.balances.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var amount by rememberSaveable { mutableStateOf(if (initial.amount == 0.0) "" else Fmt.plain(initial.amount)) }
    var type by rememberSaveable { mutableStateOf(initial.type) }
    var catId by rememberSaveable { mutableStateOf(initial.categoryId) }
    var subId by rememberSaveable { mutableStateOf(initial.subCategoryId) }
    var accountId by rememberSaveable { mutableStateOf(initial.accountId) }
    var toAccountId by rememberSaveable { mutableStateOf(initial.toAccountId) }
    var freq by rememberSaveable { mutableStateOf(initial.frequency) }
    var due by rememberSaveable { mutableStateOf(LocalDate.ofEpochDay(initial.nextDue)) }
    var remind by rememberSaveable { mutableStateOf(initial.remindDaysBefore.toString()) }
    var autoAdd by rememberSaveable { mutableStateOf(initial.autoAdd) }
    var active by rememberSaveable { mutableStateOf(initial.active) }
    var note by rememberSaveable { mutableStateOf(initial.note) }
    var pick by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "New bill / scheduled" else "Edit bill") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(TxnType.EXPENSE, TxnType.TRANSFER, TxnType.INCOME).forEach { t ->
                            FilterChip(type == t, { type = t }, { Text(t.name.lowercase().replaceFirstChar { it.uppercase() }) })
                        }
                    }
                }
                item { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                item { AmountField(amount, { amount = it }, "Amount") }
                if (type != TxnType.TRANSFER) item {
                    val c = catId?.let { lookup.cats[it] }
                    val s = subId?.let { lookup.cats[it] }
                    OutlinedButton(onClick = { pick = "cat" }, modifier = Modifier.fillMaxWidth()) {
                        Text(listOfNotNull(c?.name, s?.name).joinToString(" · ").ifEmpty { "Choose category" })
                    }
                }
                if (type != TxnType.TRANSFER && catId != null) {
                    val subs = categories.filter { it.parentId == catId }
                    if (subs.isNotEmpty()) item {
                        Dropdown("Sub-category", listOf<Long?>(null) + subs.map { it.id }, subId,
                            { id -> id?.let { lookup.cats[it]?.name } ?: "None" }, { subId = it })
                    }
                }
                item {
                    OutlinedButton(onClick = { pick = "from" }, modifier = Modifier.fillMaxWidth()) {
                        Text((if (type == TxnType.INCOME) "To: " else "From: ") + (lookup.accs[accountId]?.name ?: "Choose account"))
                    }
                }
                if (type == TxnType.TRANSFER) item {
                    OutlinedButton(onClick = { pick = "to" }, modifier = Modifier.fillMaxWidth()) {
                        Text("To: " + (toAccountId?.let { lookup.accs[it]?.name } ?: "Choose account"))
                    }
                }
                item { Dropdown("Repeats", Frequency.entries, freq, { it.label }, { freq = it }) }
                item {
                    OutlinedButton(onClick = { pick = "date" }, modifier = Modifier.fillMaxWidth()) { Text("Next due: ${Fmt.date(due)}") }
                }
                item {
                    OutlinedTextField(remind, { if (it.length <= 2 && it.all(Char::isDigit)) remind = it },
                        label = { Text("Remind days before") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Auto-record on due date")
                            Text("Adds the transaction automatically", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(autoAdd, { autoAdd = it })
                    }
                }
                if (initial.id != 0L) item {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Active", Modifier.weight(1f)); Switch(active, { active = it }) }
                }
                item { OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth()) }
                if (onDelete != null) item {
                    HorizontalDivider()
                    TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            val amt = parseAmount(amount)
            TextButton(
                enabled = name.isNotBlank() && amt != null && amt > 0 && accountId != 0L &&
                    (type != TxnType.TRANSFER || (toAccountId != null && toAccountId != accountId)),
                onClick = {
                    onSave(initial.copy(
                        name = name.trim(), amount = amt!!, type = type,
                        categoryId = if (type == TxnType.TRANSFER) null else catId,
                        subCategoryId = if (type == TxnType.TRANSFER) null else subId,
                        accountId = accountId, toAccountId = if (type == TxnType.TRANSFER) toAccountId else null,
                        frequency = freq, nextDue = due.toEpochDay(), remindDaysBefore = remind.toIntOrNull() ?: 2,
                        autoAdd = autoAdd, active = active, note = note.trim(),
                    ))
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    when (pick) {
        "cat" -> CategoryPickerSheet(categories, if (type == TxnType.INCOME) TxnType.INCOME else TxnType.EXPENSE, { pick = "" }) {
            if (catId != it.id) subId = null
            catId = it.id; pick = ""
        }
        "from" -> AccountPickerSheet(balances, accountId, { pick = "" }) { accountId = it.id; pick = "" }
        "to" -> AccountPickerSheet(balances, toAccountId, { pick = "" }) { toAccountId = it.id; pick = "" }
        "date" -> DatePickDialog(due, { pick = "" }) { due = it }
    }
}
