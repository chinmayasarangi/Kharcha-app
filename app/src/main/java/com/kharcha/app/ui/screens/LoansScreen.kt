package com.kharcha.app.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.Loan
import com.kharcha.app.data.LoanMath
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.components.AccountPickerSheet
import com.kharcha.app.ui.components.AppIcons
import com.kharcha.app.ui.components.BudgetBar
import com.kharcha.app.ui.components.CategoryPickerSheet
import com.kharcha.app.ui.components.DatePickDialog
import com.kharcha.app.ui.components.EmptyState
import com.kharcha.app.ui.components.IconBadge
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.ui.components.StatPill
import com.kharcha.app.ui.components.parseAmount
import com.kharcha.app.ui.ios.AlertDialog
import com.kharcha.app.ui.ios.Button
import com.kharcha.app.ui.ios.FloatingActionButton
import com.kharcha.app.ui.theme.AppColors
import com.kharcha.app.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Every loan with what is left to pay and the next EMI. */
@Composable
fun LoansScreen(vm: MainViewModel, nav: NavHostController) {
    val loans by vm.loans.collectAsStateWithLifecycle()
    val allTxns by vm.repo.allTxns.collectAsStateWithLifecycle(emptyList())
    val paidBy = allTxns.filter { it.loanUid.isNotEmpty() && !it.isMoneyBack }.groupingBy { it.loanUid }.eachCount()
    val statuses = loans.associate { it.id to LoanMath.status(it, it.paidBefore + (paidBy[it.uid] ?: 0)) }
    val open = loans.filter { it.active && statuses[it.id]?.closed != true }
    val outstanding = open.sumOf { statuses[it.id]?.outstanding ?: 0.0 }
    val emiPerMonth = open.sumOf { it.emi }

    ScreenScaffold(
        title = "Loans & EMIs", onBack = { nav.popBackStack() },
        fab = { FloatingActionButton(onClick = { nav.navigate("loan/edit/0") }) { Icon(Icons.Filled.Add, "Add loan") } },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (loans.isEmpty()) item {
                EmptyState(Icons.Filled.AccountBalance, "No loans yet", "Add a loan to see what is left to pay, get EMI reminders, and have EMI debits from SMS recognised.")
            } else {
                item {
                    SectionCard {
                        Text("Still to repay", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Fmt.money(outstanding), style = MaterialTheme.typography.headlineLarge)
                        Spacer(Modifier.height(8.dp))
                        Row {
                            StatPill("EMIs a month", Fmt.money(emiPerMonth), AppColors.expense, Modifier.weight(1f))
                            StatPill("Open loans", "${open.size}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                        }
                    }
                }
                items(loans, key = { it.id }) { l ->
                    val st = statuses.getValue(l.id)
                    val overdue = st.overdueDays(LocalDate.now())
                    SectionCard(Modifier.clickable { nav.navigate("loan/${l.id}") }) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            IconBadge(Icons.Filled.AccountBalance, MaterialTheme.colorScheme.primary, 36.dp)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(l.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                Text(
                                    if (st.closed) "Fully repaid" else "${Fmt.money(l.emi)} a month · ${st.paid} of ${st.total} paid",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(Fmt.money(st.outstanding), fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(8.dp))
                        BudgetBar(st.paid.toDouble(), st.total.toDouble().coerceAtLeast(1.0), colorOverride = MaterialTheme.colorScheme.primary)
                        st.next?.takeIf { !st.closed && l.active }?.let {
                            Text(
                                if (overdue > 0) "EMI ${it.no} overdue by $overdue day(s)" else "Next EMI ${Fmt.date(it.due)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (overdue > 0) AppColors.expense else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One loan: where it stands, the whole schedule, and a button to record the next EMI. */
@Composable
fun LoanDetailScreen(vm: MainViewModel, nav: NavHostController, id: Long) {
    val loans by vm.loans.collectAsStateWithLifecycle()
    val loan = loans.firstOrNull { it.id == id }
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val payments by (loan?.uid?.let { vm.repo.loanPayments(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsStateWithLifecycle(emptyList())

    ScreenScaffold(
        title = loan?.name ?: "Loan", onBack = { nav.popBackStack() },
        actions = {
            if (loan != null) {
                IconButton(onClick = { nav.navigate("loan/edit/$id") }) { Icon(Icons.Filled.Edit, "Edit loan") }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete loan") }
            }
        },
    ) { pad ->
        if (loan == null) return@ScreenScaffold
        val paid = loan.paidBefore + payments.count { !it.isMoneyBack }
        val st = LoanMath.status(loan, paid)
        val schedule = LoanMath.schedule(loan)
        LazyColumn(
            Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                SectionCard {
                    Text("Still to repay", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Fmt.money(st.outstanding), style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(8.dp))
                    BudgetBar(st.paid.toDouble(), st.total.toDouble().coerceAtLeast(1.0), height = 10.dp)
                    Text("${st.paid} of ${st.total} EMIs paid", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(8.dp))
                    Row {
                        StatPill("EMI", Fmt.money(loan.emi), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                        StatPill("Interest paid", Fmt.money(st.interestPaid), AppColors.expense, Modifier.weight(1f))
                        StatPill("Total interest", Fmt.money(st.interestTotal), MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f))
                    }
                    val sub = listOfNotNull(loan.lender.takeIf { it.isNotBlank() }, "${loan.annualRate}% a year", "${loan.tenureMonths} months").joinToString(" · ")
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                }
            }
            item {
                val next = st.next
                if (next == null) Text("This loan is fully repaid.", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(8.dp))
                else {
                    val overdue = st.overdueDays(LocalDate.now())
                    Button(
                        onClick = { scope.launch { message = if (withContext(Dispatchers.IO) { vm.repo.payLoanEmi(loan) }) "EMI ${next.no} recorded" else "Already recorded" } },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Record EMI ${next.no} · ${Fmt.money(loan.emi)}") }
                    Text(
                        if (overdue > 0) "Due ${Fmt.date(next.due)} — overdue by $overdue day(s)" else "Due ${Fmt.date(next.due)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (overdue > 0) AppColors.expense else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                    )
                }
                message?.let { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, top = 2.dp)) }
            }
            item { SectionTitle("SCHEDULE") }
            items(schedule, key = { it.no }) { i ->
                val done = i.no <= st.paid
                SectionCard {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        if (done) Icon(Icons.Filled.Check, "Paid", tint = MaterialTheme.colorScheme.primary) else Spacer(Modifier.padding(12.dp))
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text("EMI ${i.no} · ${Fmt.date(i.due)}", fontWeight = if (i.no == st.paid + 1) FontWeight.SemiBold else FontWeight.Normal)
                            Text("Interest ${Fmt.money(i.interest)} · Principal ${Fmt.money(i.principal)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                            Text(Fmt.money(i.emi), fontWeight = FontWeight.Medium)
                            Text("left ${Fmt.money(i.balance)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    if (confirmDelete && loan != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${loan.name}?") },
        text = { Text("The loan and its schedule are removed. The EMI payments already recorded stay in your transactions.") },
        confirmButton = {
            TextButton(onClick = { vm.io { vm.repo.deleteLoan(loan.id) }; confirmDelete = false; nav.popBackStack() }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

/** Add or change a loan. The EMI is worked out from the amount, rate and months unless the lender's own figure is typed in. */
@Composable
fun LoanEditScreen(vm: MainViewModel, nav: NavHostController, id: Long) {
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val balances by vm.balances.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var loaded by remember { mutableStateOf(id == 0L) }
    var existing by remember { mutableStateOf<Loan?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var lender by rememberSaveable { mutableStateOf("") }
    var principal by rememberSaveable { mutableStateOf("") }
    var rate by rememberSaveable { mutableStateOf("") }
    var months by rememberSaveable { mutableStateOf("") }
    var emi by rememberSaveable { mutableStateOf("") }
    var emiTouched by rememberSaveable { mutableStateOf(false) }
    var firstDue by rememberSaveable { mutableStateOf(LocalDate.now().plusMonths(1)) }
    var paidBefore by rememberSaveable { mutableStateOf("0") }
    var remind by rememberSaveable { mutableStateOf("3") }
    var accountId by rememberSaveable { mutableStateOf<Long?>(null) }
    var catId by rememberSaveable { mutableStateOf<Long?>(null) }
    var subId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showAcc by remember { mutableStateOf(false) }
    var showCat by remember { mutableStateOf(false) }
    var showDate by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(id) {
        if (id > 0) vm.repo.getLoan(id)?.let { l ->
            existing = l; name = l.name; lender = l.lender; principal = Fmt.plain(l.principal); rate = l.annualRate.toString()
            months = l.tenureMonths.toString(); emi = Fmt.plain(l.emi); emiTouched = true
            firstDue = LocalDate.ofEpochDay(l.firstDue); paidBefore = l.paidBefore.toString(); remind = l.remindDaysBefore.toString()
            accountId = l.accountId; catId = l.categoryId; subId = l.subCategoryId
        }
        loaded = true
    }
    LaunchedEffect(accounts) {
        if (accountId == null && id == 0L) accountId = accounts.firstOrNull { it.name == com.kharcha.app.data.Seed.DEFAULT_EXPENSE_ACCOUNT }?.id ?: accounts.firstOrNull()?.id
    }
    val p = parseAmount(principal); val r = rate.toDoubleOrNull(); val m = months.toIntOrNull()
    val calculated = if (p != null && r != null && m != null) LoanMath.emi(p, r, m) else 0.0
    LaunchedEffect(calculated, emiTouched) { if (!emiTouched && calculated > 0) emi = Fmt.plain(calculated) }

    fun save() {
        val e = parseAmount(emi)
        when {
            name.isBlank() -> { error = "Give the loan a name"; return }
            p == null || p <= 0 -> { error = "Enter the loan amount"; return }
            r == null || r < 0 -> { error = "Enter the interest rate (0 if none)"; return }
            m == null || m <= 0 -> { error = "Enter the number of months"; return }
            e == null || e <= 0 -> { error = "Enter the EMI"; return }
            accountId == null -> { error = "Choose the account the EMI is paid from"; return }
        }
        val paid = (paidBefore.toIntOrNull() ?: 0).coerceIn(0, m!!)
        val loan = (existing ?: Loan(name = "", principal = 0.0, annualRate = 0.0, tenureMonths = 0, emi = 0.0, firstDue = 0, accountId = 0)).copy(
            name = name.trim(), lender = lender.trim(), principal = p!!, annualRate = r!!, tenureMonths = m, emi = e!!,
            firstDue = firstDue.toEpochDay(), paidBefore = paid, accountId = accountId!!, categoryId = catId, subCategoryId = subId,
            remindDaysBefore = (remind.toIntOrNull() ?: 3).coerceIn(0, 30),
        )
        vm.io { vm.repo.saveLoan(loan) }
        nav.popBackStack()
    }

    ScreenScaffold(title = if (id > 0) "Edit loan" else "Add loan", onBack = { nav.popBackStack() }) { pad ->
        if (!loaded) return@ScreenScaffold
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.material3.OutlinedTextField(name, { name = it }, label = { Text("Name (e.g. Home loan)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            androidx.compose.material3.OutlinedTextField(lender, { lender = it }, label = { Text("Lender (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            com.kharcha.app.ui.components.AmountField(principal, { principal = it }, "Loan amount", Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    rate, { rate = it }, label = { Text("Interest % a year") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                androidx.compose.material3.OutlinedTextField(
                    months, { months = it.filter(Char::isDigit) }, label = { Text("Months") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            com.kharcha.app.ui.components.AmountField(emi, { emi = it; emiTouched = true }, "EMI per month", Modifier.fillMaxWidth())
            if (emiTouched && calculated > 0 && parseAmount(emi) != calculated) TextButton(onClick = { emi = Fmt.plain(calculated); emiTouched = false }) {
                Text("Use the calculated ${Fmt.money(calculated)}")
            }
            Row(Modifier.fillMaxWidth().clickable { showDate = true }.padding(vertical = 8.dp)) {
                Text("First EMI due", Modifier.weight(1f)); Text(Fmt.date(firstDue), fontWeight = FontWeight.Medium)
            }
            androidx.compose.material3.OutlinedTextField(
                paidBefore, { paidBefore = it.filter(Char::isDigit) }, label = { Text("EMIs already paid before adding") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            val acc = accounts.firstOrNull { it.id == accountId }
            Row(Modifier.fillMaxWidth().clickable { showAcc = true }.padding(vertical = 8.dp)) {
                Text("Paid from", Modifier.weight(1f)); Text(acc?.name ?: "Choose account", fontWeight = FontWeight.Medium)
            }
            val cat = categories.firstOrNull { it.id == catId }
            Row(Modifier.fillMaxWidth().clickable { showCat = true }.padding(vertical = 8.dp)) {
                Text("Category", Modifier.weight(1f)); Text(cat?.name ?: "None", fontWeight = FontWeight.Medium)
            }
            androidx.compose.material3.OutlinedTextField(
                remind, { remind = it.filter(Char::isDigit) }, label = { Text("Remind me days before") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = ::save, modifier = Modifier.fillMaxWidth()) { Text(if (id > 0) "Save changes" else "Add loan") }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (showAcc) AccountPickerSheet(balances, accountId, { showAcc = false }) { accountId = it.id; showAcc = false }
    if (showCat) CategoryPickerSheet(categories, com.kharcha.app.data.TxnType.EXPENSE, { showCat = false }) { catId = it.id; subId = null; showCat = false }
    if (showDate) DatePickDialog(firstDue, { showDate = false }) { firstDue = it; showDate = false }
}
