package com.kharcha.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapVert
import com.kharcha.app.ui.ios.AlertDialog
import com.kharcha.app.ui.ios.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.kharcha.app.ui.ios.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.kharcha.app.ui.ios.OutlinedCard
import com.kharcha.app.ui.ios.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.ExpensePickerSheet
import com.kharcha.app.ui.components.ReimbursementSourceSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.PendingStatus
import com.kharcha.app.data.MainAccounts
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.components.AccountPickerSheet
import com.kharcha.app.ui.components.AppIcons
import com.kharcha.app.ui.components.CategoryPickerSheet
import com.kharcha.app.ui.components.DatePickDialog
import com.kharcha.app.ui.components.IconBadge
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.TimePickDialog
import com.kharcha.app.ui.components.amountColor
import com.kharcha.app.ui.components.parseAmount
import com.kharcha.app.util.Fmt
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddEditTxnScreen(
    vm: MainViewModel,
    nav: NavHostController,
    txnId: Long,
    pendingId: Long,
    initialType: String,
    presetAccount: Long,
    billId: Long,
    /** Destination for a transfer, e.g. the card when paying a card bill. */
    presetTo: Long = 0,
    presetAmount: Double = 0.0,
    /** Start as money received that pays back this expense. */
    reimburse: Long = 0,
) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val balances by vm.balances.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()

    var loaded by rememberSaveable { mutableStateOf(false) }
    // What the form held once the transaction had loaded: going back with anything different saves it.
    var ready by rememberSaveable { mutableStateOf(false) }
    var baseline by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(runCatching { TxnType.valueOf(initialType) }.getOrDefault(TxnType.EXPENSE)) }
    var amount by rememberSaveable { mutableStateOf("") }
    var catId by rememberSaveable { mutableStateOf<Long?>(null) }
    var subId by rememberSaveable { mutableStateOf<Long?>(null) }
    var accountId by rememberSaveable { mutableStateOf<Long?>(if (presetAccount > 0) presetAccount else null) }
    var toAccountId by rememberSaveable { mutableStateOf<Long?>(if (presetTo > 0) presetTo else null) }
    // Money back for a purchase: saved as a negative expense so it comes off that category's spending.
    var refund by rememberSaveable { mutableStateOf(false) }
    // Income that pays back an expense (reimbursement): the expense's id, and the expense itself once loaded.
    var reimbFor by rememberSaveable { mutableStateOf<Long?>(if (reimburse > 0) reimburse else null) }
    var reimbExpense by remember { mutableStateOf<Txn?>(null) }
    var editing by remember { mutableStateOf<Txn?>(null) }
    var showExpensePick by remember { mutableStateOf(false) }
    // "Add reimbursement": pick a credit SMS found, or enter it by hand.
    var showSourcePick by remember { mutableStateOf(false) }
    var smsCredits by remember { mutableStateOf<List<com.kharcha.app.data.SmsCredit>>(emptyList()) }
    var reimbursable by remember { mutableStateOf<List<Txn>>(emptyList()) }
    // For an expense being edited: the reimbursements recorded against it.
    var paidBackList by remember { mutableStateOf<List<Txn>>(emptyList()) }
    val scope = rememberCoroutineScope()
    var date by rememberSaveable { mutableStateOf(LocalDate.now()) }
    var time by rememberSaveable { mutableStateOf(LocalTime.now().truncatedTo(ChronoUnit.MINUTES)) }
    var merchant by rememberSaveable { mutableStateOf("") }
    // The name (and code) the merchant had when the screen opened: renaming it offers to rename the others too.
    var origMerchant by rememberSaveable { mutableStateOf("") }
    var merchantCode by rememberSaveable { mutableStateOf("") }
    var renameAsk by remember { mutableStateOf<RenameAsk?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var tags by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("MANUAL") }
    var smsBody by rememberSaveable { mutableStateOf("") }
    var smsFrom by rememberSaveable { mutableStateOf("") }
    var smsKind by rememberSaveable { mutableStateOf("SMS") }
    /** Other alerts about the same payment, merged into this one. */
    var alsoFrom by remember { mutableStateOf<List<com.kharcha.app.data.PendingSms>>(emptyList()) }
    var owner by rememberSaveable { mutableStateOf("") }
    // The user chose the category themselves, so typing a merchant must not change it.
    var catTouched by rememberSaveable { mutableStateOf(false) }
    var autoPicked by rememberSaveable { mutableStateOf(false) }

    var showCat by remember { mutableStateOf(false) }
    // A purchase split across categories: one part per category, the parts adding up to the amount.
    val parts = remember { androidx.compose.runtime.mutableStateListOf<SplitUi>() }
    var splitMode by remember { mutableStateOf(false) }
    var splitGroup by remember { mutableStateOf("") }
    var pickPart by remember { mutableStateOf(-1) }
    var showAcc by remember { mutableStateOf(false) }
    var showToAcc by remember { mutableStateOf(false) }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // Going back, which saves the changes first.
    /** For a transfer the app joined from two messages: the one about the money arriving. */
    var arrival by remember { mutableStateOf<com.kharcha.app.data.PendingSms?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val amountFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        if (loaded) return@LaunchedEffect
        loaded = true
        when {
            txnId > 0 -> vm.repo.getTxn(txnId)?.let { t ->
                editing = t
                // A reimbursement is shown as income linked to its expense.
                type = if (t.isReimbursement) TxnType.INCOME else t.type
                if (t.isReimbursement) reimbFor = vm.repo.getTxnByUid(t.reimburses)?.id
                amount = Fmt.plain(kotlin.math.abs(t.amount)); refund = t.isRefund; catId = t.categoryId; subId = t.subCategoryId
                accountId = t.accountId; toAccountId = t.toAccountId
                Fmt.toDateTime(t.timestamp).let { date = it.toLocalDate(); time = it.toLocalTime().truncatedTo(ChronoUnit.MINUTES) }
                merchant = t.merchant; note = t.note; tags = t.tags; source = t.source; owner = t.owner
                origMerchant = t.merchant; merchantCode = t.rawMerchant.ifEmpty { t.merchant }
                vm.repo.smsFor(t)?.let { smsBody = it.body; smsFrom = it.sender; smsKind = it.source() }
                if (t.splitGroup.isNotEmpty()) {
                    val rows = vm.repo.splitOf(t)
                    parts.clear(); parts.addAll(rows.map { SplitUi(it.categoryId, it.subCategoryId, Fmt.plain(it.amount)) })
                    splitMode = rows.size >= 2; splitGroup = t.splitGroup
                    amount = Fmt.plain(rows.sumOf { it.amount }); catId = null; subId = null
                }
            }
            pendingId > 0 -> vm.repo.getPending(pendingId)?.let { p ->
                type = p.type; amount = Fmt.plain(kotlin.math.abs(p.amount)); refund = p.amount < 0; catId = p.categoryId; subId = p.subCategoryId
                accountId = p.accountId ?: accountId; toAccountId = p.toAccountId
                Fmt.toDateTime(p.timestamp).let { date = it.toLocalDate(); time = it.toLocalTime().truncatedTo(ChronoUnit.MINUTES) }
                merchant = p.merchant; source = "SMS"; smsBody = p.body; smsFrom = p.sender; smsKind = p.source()
                origMerchant = p.merchant; merchantCode = p.rawMerchant.ifEmpty { p.merchant }
            }
            billId > 0 -> vm.repo.getBill(billId)?.let { b ->
                type = b.type; amount = Fmt.plain(b.amount); catId = b.categoryId; subId = b.subCategoryId
                accountId = b.accountId; toAccountId = b.toAccountId; merchant = b.name; note = b.note; source = "BILL"
            }
            presetAmount > 0 -> amount = Fmt.plain(presetAmount)
            reimburse > 0 -> type = TxnType.INCOME
            else -> runCatching { amountFocus.requestFocus() }
        }
        ready = true
    }

    LaunchedEffect(txnId) { if (txnId > 0) vm.repo.getTxn(txnId)?.let { alsoFrom = vm.repo.alsoReported(it); arrival = vm.repo.arrivalOf(it) } }

    // The expense being paid back; a new reimbursement starts with what is still owed.
    LaunchedEffect(reimbFor) {
        reimbExpense = reimbFor?.let { vm.repo.getTxn(it) }
        val e = reimbExpense ?: return@LaunchedEffect
        if (txnId == 0L && amount.isEmpty() && pendingId == 0L) {
            val left = e.amount - lookup.paidBack(e)
            if (left > 0) amount = Fmt.plain(left)
        }
    }

    // Re-runs once the transaction has loaded, and whenever a reimbursement is added or removed.
    LaunchedEffect(editing, lookup.reimbursed) {
        val t = editing ?: return@LaunchedEffect
        paidBackList = if (t.type == TxnType.EXPENSE && !t.isMoneyBack) vm.repo.reimbursementsOf(t) else emptyList()
    }

    // Default account once accounts are loaded.
    LaunchedEffect(balances, type) {
        if (accountId == null && balances.isNotEmpty()) {
            val all = balances.map { it.account }
            accountId = (if (type == TxnType.INCOME) MainAccounts.income(all) else MainAccounts.spending(all))?.id ?: all.first().id
        }
    }

    // Remember what you chose for a merchant: next time the same (or a similar) name fills the category in.
    LaunchedEffect(merchant, type, categories) {
        if (txnId > 0 || pendingId > 0 || billId > 0 || catTouched || type == TxnType.TRANSFER) return@LaunchedEffect
        if (merchant.trim().length < 3 || categories.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(250)
        val (c, s) = com.kharcha.app.sms.CategoryGuesser.guess(merchant, "", type, categories, vm.repo.rules())
        val picked = c?.let { lookup.cats[it] ?: categories.firstOrNull { x -> x.id == it } }
        if (picked != null && picked.type == type) { catId = picked.id; subId = s; autoPicked = true }
        else if (autoPicked) { catId = null; subId = null; autoPicked = false }
    }

    val amtColor = if (type == TxnType.EXPENSE && refund) com.kharcha.app.ui.theme.AppColors.income else amountColor(type)
    val cat = catId?.let { lookup.cats[it] }
    val subs = categories.filter { it.parentId != null && it.parentId == catId && !it.archived }

    fun snapshot() = listOf(
        type, amount, catId, subId, accountId, toAccountId, refund, reimbFor, date, time, merchant, note, tags, splitMode,
        parts.joinToString(";") { "${it.cat}/${it.sub}/${it.amount}" },
    ).joinToString("|")

    LaunchedEffect(ready) { if (ready && baseline.isEmpty()) baseline = snapshot() }
    val changed = txnId > 0 && ready && baseline.isNotEmpty() && snapshot() != baseline

    fun save() {
        val amt = parseAmount(amount)
        when {
            amt == null || amt <= 0 -> { error = "Enter an amount"; return }
            accountId == null -> { error = "Choose an account"; return }
        }
        val linked = reimbExpense
        if (type == TxnType.INCOME && linked != null) {
            // Money received for an expense: only the part not paid back stays as the user's spending.
            scope.launch {
                val err = withContext(Dispatchers.IO) {
                    vm.repo.saveReimbursement(
                        linked, amt!!, accountId!!, Fmt.millis(date.atTime(time)), note.trim(),
                        replacing = editing, fromPending = pendingId, merchant = merchant.trim(),
                    )
                }
                if (err != null) error = err else nav.popBackStack()
            }
            return
        }
        when {
            type == TxnType.TRANSFER && (toAccountId == null || toAccountId == accountId) -> { error = "Choose a different destination account"; return }
        }
        val t = Txn(
            id = if (txnId > 0) txnId else 0,
            type = type, amount = if (type == TxnType.EXPENSE && refund) -amt!! else amt!!,
            categoryId = if (type == TxnType.TRANSFER) null else catId,
            subCategoryId = if (type == TxnType.TRANSFER) null else subId,
            accountId = accountId!!, toAccountId = if (type == TxnType.TRANSFER) toAccountId else null,
            timestamp = Fmt.millis(date.atTime(time)),
            merchant = merchant.trim(), note = note.trim(),
            tags = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(","),
            source = source, billId = if (billId > 0) billId else null,
            owner = owner,
        )
        if (splitMode && type == TxnType.EXPENSE) {
            val amounts = parts.map { parseAmount(it.amount) ?: 0.0 }
            when {
                parts.any { it.cat == null } -> { error = "Choose a category for every part"; return }
                kotlin.math.abs(amounts.sum() - amt!!) > 0.005 -> { error = "The parts must add up to ${Fmt.money(amt)}"; return }
            }
            scope.launch {
                val err = withContext(Dispatchers.IO) {
                    vm.repo.saveSplit(
                        t.copy(id = if (txnId > 0) txnId else 0, splitGroup = splitGroup, categoryId = null, subCategoryId = null),
                        parts.mapIndexed { i, p -> com.kharcha.app.data.Repository.SplitPart(p.cat, p.sub, amounts[i]) },
                        fromPending = pendingId,
                    )
                }
                if (err != null) error = err else nav.popBackStack()
            }
            return
        }
        if (splitGroup.isNotEmpty() && !splitMode) {
            // A split turned back into one purchase.
            scope.launch {
                val keep = withContext(Dispatchers.IO) { vm.repo.collapseSplit(splitGroup) }
                withContext(Dispatchers.IO) { vm.repo.saveFromForm(t.copy(id = keep?.id ?: t.id, uid = keep?.uid.orEmpty(), splitGroup = "")) }
                nav.popBackStack()
            }
            return
        }
        val newName = merchant.trim()
        if (type != TxnType.TRANSFER && newName.isNotEmpty() && origMerchant.isNotBlank() && newName != origMerchant &&
            (txnId > 0 || pendingId > 0)
        ) {
            // The merchant was renamed: ask whether the same code elsewhere (past and future) should follow.
            scope.launch {
                val others = withContext(Dispatchers.IO) { vm.repo.renameCount(merchantCode, newName, txnId, pendingId) }
                if (others > 0 || source == "SMS") renameAsk = RenameAsk(t, merchantCode, newName, others)
                else { vm.io { vm.repo.saveFromForm(t, fromPending = pendingId, fromBill = billId) }; nav.popBackStack() }
            }
            return
        }
        vm.io { vm.repo.saveFromForm(t, fromPending = pendingId, fromBill = billId) }
        nav.popBackStack()
    }

    fun commitRename(ask: RenameAsk, all: Boolean) {
        renameAsk = null
        vm.io {
            vm.repo.saveFromForm(ask.txn, fromPending = pendingId, fromBill = billId)
            if (all) vm.repo.renameMerchant(ask.code, ask.name)
        }
        nav.popBackStack()
    }

    // Leaving an edited transaction saves it. If it can't be saved (no amount, say) a dialog says why.
    fun leave() {
        if (!changed) { nav.popBackStack(); return }
        if (leaving && error == null) return // Back pressed twice: the first one is still saving.
        error = null; leaving = true
        save()
    }
    androidx.activity.compose.BackHandler(enabled = changed) { leave() }

    ScreenScaffold(
        title = when {
            txnId > 0 && editing?.isReimbursement == true -> "Edit reimbursement"
            reimburse > 0 && txnId > 0 -> "Link reimbursement"
            reimburse > 0 -> "Add reimbursement"
            txnId > 0 -> "Edit transaction"
            pendingId > 0 -> "Review SMS transaction"
            billId > 0 || (presetTo > 0 && presetAmount > 0) -> "Pay bill"
            else -> "Add transaction"
        },
        onBack = { leave() },
        actions = {
            if (txnId > 0) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete") }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            com.kharcha.app.ui.ios.SegmentedControl(
                TxnType.entries.map { t -> t.name.lowercase().replaceFirstChar { it.uppercase() } },
                TxnType.entries.indexOf(type),
                { i ->
                    val t = TxnType.entries[i]
                    if (type != t) {
                        type = t
                        if (cat != null && cat.type != t) { catId = null; subId = null }
                    }
                },
                Modifier.padding(top = 4.dp),
            )

            TextField(
                value = amount,
                onValueChange = { v -> if (v.isEmpty() || v.matches(Regex("""\d{0,10}(\.\d{0,2})?"""))) amount = v },
                placeholder = { Text("0", style = TextStyle(fontSize = 40.sp)) },
                prefix = { Text(Fmt.currency, style = TextStyle(fontSize = 40.sp, color = amtColor)) },
                textStyle = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold, color = amtColor),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(amountFocus),
            )

            if (type == TxnType.INCOME) {
                val e = reimbExpense
                PickerRow(
                    icon = AppIcons.of(e?.categoryId?.let { lookup.cats[it]?.icon } ?: "category"),
                    color = e?.categoryId?.let { lookup.cats[it] }?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline,
                    label = "Pays back an expense?",
                    value = e?.let { "${it.merchant.ifBlank { lookup.cats[it.categoryId ?: -1]?.name ?: "Expense" }} · ${Fmt.money(it.amount)} · ${Fmt.date(it.timestamp)}" }
                        ?: "No — regular income",
                ) {
                    scope.launch {
                        reimbursable = withContext(Dispatchers.IO) { vm.repo.reimbursableExpenses() }
                        showExpensePick = true
                    }
                }
                if (e != null) {
                    val others = lookup.paidBack(e) - (editing?.takeIf { it.isReimbursement }?.let { -it.amount } ?: 0.0)
                    val left = (e.amount - others).coerceAtLeast(0.0)
                    val after = (left - (parseAmount(amount) ?: 0.0)).coerceAtLeast(0.0)
                    Text(
                        "${Fmt.money(left)} of ${Fmt.money(e.amount)} is still to be paid back. " +
                            "After this, ${Fmt.money(after)} stays as your spending in ${lookup.cats[e.categoryId ?: -1]?.name ?: "its category"}.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (type != TxnType.TRANSFER && !(type == TxnType.INCOME && reimbExpense != null) && !splitMode) {
                PickerRow(
                    icon = cat?.let { AppIcons.of(it.icon) } ?: AppIcons.of("category"),
                    color = cat?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline,
                    label = "Category",
                    value = (cat?.name ?: "Choose category") + if (autoPicked && cat != null) "  ·  auto" else "",
                ) { showCat = true }
                if (subs.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        subs.forEach { s ->
                            FilterChip(subId == s.id, { subId = if (subId == s.id) null else s.id; catTouched = true }, { Text(s.name) })
                        }
                    }
                }
            }

            if (type == TxnType.EXPENSE && !refund && editing?.isReimbursement != true && paidBackList.isEmpty()) {
                if (!splitMode) {
                    TextButton(onClick = {
                        parts.clear()
                        parts.add(SplitUi(catId, subId, amount)); parts.add(SplitUi(null, null, ""))
                        splitMode = true
                    }) { Text("Split across categories") }
                } else {
                    val total = parseAmount(amount) ?: 0.0
                    val assigned = parts.sumOf { parseAmount(it.amount) ?: 0.0 }
                    Text("SPLIT ACROSS CATEGORIES", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    parts.forEachIndexed { i, p ->
                        val pc = p.cat?.let { lookup.cats[it] }
                        PickerRow(
                            icon = pc?.let { AppIcons.of(it.icon) } ?: AppIcons.of("category"),
                            color = pc?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline,
                            label = "Part ${i + 1}", value = pc?.name ?: "Choose category",
                        ) { pickPart = i }
                        val psubs = categories.filter { it.parentId != null && it.parentId == p.cat && !it.archived }
                        if (psubs.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            psubs.forEach { s -> FilterChip(p.sub == s.id, { parts[i] = p.copy(sub = if (p.sub == s.id) null else s.id) }, { Text(s.name) }) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            com.kharcha.app.ui.components.AmountField(p.amount, { parts[i] = p.copy(amount = it) }, "Amount", Modifier.weight(1f))
                            if (parts.size > 2) IconButton(onClick = { parts.removeAt(i) }) { Icon(androidx.compose.material.icons.Icons.Filled.Delete, "Remove part") }
                        }
                    }
                    val left = total - assigned
                    Text(
                        if (kotlin.math.abs(left) < 0.005) "All of ${Fmt.money(total)} is assigned"
                        else if (left > 0) "${Fmt.money(left)} still to assign of ${Fmt.money(total)}" else "${Fmt.money(-left)} more than the total",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (kotlin.math.abs(left) < 0.005) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                    Row {
                        TextButton(onClick = {
                            parts.add(SplitUi(null, null, if (left > 0.005) Fmt.plain(left) else ""))
                        }) { Text("Add category") }
                        TextButton(onClick = {
                            catId = parts.firstOrNull()?.cat; subId = parts.firstOrNull()?.sub; catTouched = true
                            splitMode = false
                        }) { Text("Remove split") }
                    }
                }
            }

            if (type == TxnType.EXPENSE) {
                androidx.compose.material3.Surface(shape = RoundedCornerShape(12.dp), color = com.kharcha.app.ui.theme.LocalIos.current.cell) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Refund", style = MaterialTheme.typography.bodyLarge)
                            Text("Money back for a purchase. Takes it off this category's spending.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        com.kharcha.app.ui.ios.Switch(refund, { refund = it })
                    }
                }
            }

            if (lookup.shared) {
                Text("Paid by", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val selected = owner.ifEmpty { lookup.me }
                    lookup.people.sortedBy { if (it.uid == lookup.me) 0 else 1 }.forEach { p ->
                        FilterChip(selected == p.uid, { owner = p.uid }, { Text(lookup.nameOf(p.uid)) },
                            leadingIcon = { com.kharcha.app.ui.components.PersonDot(lookup.nameOf(p.uid), p.color, 18.dp) })
                    }
                }
            }

            val acc = accountId?.let { lookup.accs[it] }
            PickerRow(
                icon = acc?.let { AppIcons.account(it.type) } ?: AppIcons.account(com.kharcha.app.data.AccountType.BANK),
                color = acc?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline,
                label = if (type == TxnType.TRANSFER) "From account" else if (type == TxnType.INCOME) "To account" else "Paid from",
                value = acc?.name ?: "Choose account",
            ) { showAcc = true }

            if (type == TxnType.TRANSFER) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    IconButton(onClick = { val a = accountId; accountId = toAccountId; toAccountId = a }) {
                        Icon(Icons.Filled.SwapVert, "Swap accounts")
                    }
                }
                val to = toAccountId?.let { lookup.accs[it] }
                PickerRow(
                    icon = to?.let { AppIcons.account(it.type) } ?: AppIcons.account(com.kharcha.app.data.AccountType.BANK),
                    color = to?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline,
                    label = "To account",
                    value = to?.name ?: "Choose account",
                ) { showToAcc = true }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedCard(Modifier.weight(1f).clickable { showDate = true }, shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CalendarMonth, null); Spacer(Modifier.width(8.dp)); Text(Fmt.date(date))
                    }
                }
                OutlinedCard(Modifier.weight(1f).clickable { showTime = true }, shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Schedule, null); Spacer(Modifier.width(8.dp))
                        Text(Fmt.time(Fmt.millis(date.atTime(time))))
                    }
                }
            }

            OutlinedTextField(
                merchant, { merchant = it },
                label = { Text(if (type == TxnType.INCOME) "Received from" else "Paid to / merchant") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
            OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            OutlinedTextField(tags, { tags = it }, label = { Text("Tags (comma separated)") }, singleLine = true,
                placeholder = { Text("e.g. trip-goa, office") }, modifier = Modifier.fillMaxWidth())

            if (type == TxnType.EXPENSE && !refund && !splitMode) {
                val by = com.kharcha.app.money.RefundTag.date(tags)
                var pickRefund by remember { mutableStateOf(false) }
                com.kharcha.app.ui.components.SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable(enabled = by != null) { pickRefund = true }) {
                            Text("Waiting for a refund", style = MaterialTheme.typography.bodyLarge)
                            Text(if (by == null) "Get told if it doesn't arrive" else "Expected by ${Fmt.date(by)} · tap to change", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        com.kharcha.app.ui.ios.Switch(checked = by != null, onCheckedChange = { on -> tags = com.kharcha.app.money.RefundTag.set(tags, if (on) LocalDate.now().plusDays(10) else null) })
                    }
                }
                if (pickRefund) com.kharcha.app.ui.components.DatePickDialog(by ?: LocalDate.now(), { pickRefund = false }) { tags = com.kharcha.app.money.RefundTag.set(tags, it); pickRefund = false }
            }

            val ed = editing
            if (ed != null && ed.type == TxnType.EXPENSE && !ed.isMoneyBack && type == TxnType.EXPENSE && !refund) {
                ReimbursementsSection(
                    ed, paidBackList, lookup,
                    onOpen = { nav.navigate(Routes.txn(id = it.id)) },
                    onAdd = {
                        scope.launch {
                            smsCredits = withContext(Dispatchers.IO) { vm.repo.smsCreditsFor(ed) }
                            showSourcePick = true
                        }
                    },
                )
            }

            if (smsBody.isNotEmpty()) {
                com.kharcha.app.ui.components.SectionCard {
                    Text("Read from this $smsKind" + if (smsFrom.isNotEmpty()) " · $smsFrom" else "", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(smsBody, style = MaterialTheme.typography.bodyMedium)
                    com.kharcha.app.sms.UpiAddress.find(smsBody.replace('\n', ' '))?.let {
                        Text("UPI address: $it", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            arrival?.let { a ->
                com.kharcha.app.ui.components.SectionCard {
                    Text("Money arrived · ${a.source()} · ${a.sender}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (a.body.isNotEmpty()) Text(a.body, style = MaterialTheme.typography.bodyMedium)
                    // Money moved for card bills is undone where it was recorded.
                    if (source != "COVER") TextButton(onClick = {
                        vm.io { vm.repo.splitTransfer(txnId) }
                        nav.popBackStack()
                    }) { Text("Not a transfer") }
                    if (source != "COVER") Text("Brings back the payment and the income as two entries.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            alsoFrom.forEach { a ->
                com.kharcha.app.ui.components.SectionCard {
                    Text("Also reported by ${a.source()} · ${a.sender}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(a.body, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = {
                        alsoFrom = alsoFrom - a
                        vm.io { vm.repo.separate(a) }
                    }) { Text("This is a different payment") }
                }
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = ::save, modifier = Modifier.fillMaxWidth()) {
                Text(if (txnId > 0) "Save changes" else "Save", fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (pickPart >= 0) CategoryPickerSheet(categories, TxnType.EXPENSE, onDismiss = { pickPart = -1 }) {
        parts[pickPart] = parts[pickPart].copy(cat = it.id, sub = null); pickPart = -1
    }
    if (showCat) CategoryPickerSheet(categories, type, onDismiss = { showCat = false }) {
        if (catId != it.id) subId = null
        catId = it.id; showCat = false; catTouched = true; autoPicked = false
    }
    if (showAcc) AccountPickerSheet(balances, accountId, onDismiss = { showAcc = false }) { accountId = it.id; showAcc = false }
    if (showToAcc) AccountPickerSheet(balances, toAccountId, onDismiss = { showToAcc = false }) { toAccountId = it.id; showToAcc = false }
    if (showDate) DatePickDialog(date, { showDate = false }) { date = it }
    val exp = editing
    if (showSourcePick && exp != null) ReimbursementSourceSheet(
        smsCredits, lookup, left = exp.amount - lookup.paidBack(exp),
        onDismiss = { showSourcePick = false },
        onManual = { showSourcePick = false; nav.navigate(Routes.txn(type = "INCOME", reimburse = exp.id)) },
        onPick = { c ->
            showSourcePick = false
            when {
                c.pending != null -> nav.navigate(Routes.txn(pending = c.pending.id, type = "INCOME", reimburse = exp.id))
                c.recorded != null -> nav.navigate(Routes.txn(id = c.recorded.id, reimburse = exp.id))
            }
        },
    )
    if (showExpensePick) ExpensePickerSheet(reimbursable, lookup, reimbExpense, onDismiss = { showExpensePick = false }) { e ->
        showExpensePick = false
        reimbFor = e?.id
        if (e == null) reimbExpense = null
    }
    if (showTime) TimePickDialog(time, { showTime = false }) { time = it }
    renameAsk?.let { ask ->
        AlertDialog(
            onDismissRequest = { renameAsk = null; leaving = false },
            title = { Text("Use \"${ask.name}\" everywhere?") },
            text = {
                Text(
                    (if (ask.others > 0) "Rename ${ask.others} other transaction(s) from \"${ask.code}\" to \"${ask.name}\", and " else "") +
                        (if (ask.others > 0) "name" else "Name") + " future ones from \"${ask.code}\" the same automatically."
                )
            },
            confirmButton = { TextButton(onClick = { commitRename(ask, true) }) { Text(if (ask.others > 0) "Rename all" else "Yes") } },
            dismissButton = { TextButton(onClick = { commitRename(ask, false) }) { Text("Only this one") } },
        )
    }
    if (leaving && error != null) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text("Changes can't be saved") },
        text = { Text(error.orEmpty()) },
        confirmButton = { TextButton(onClick = { leaving = false }) { Text("Keep editing") } },
        dismissButton = {
            TextButton(onClick = { leaving = false; nav.popBackStack() }) { Text("Discard changes", color = MaterialTheme.colorScheme.error) }
        },
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete transaction?") },
        text = {
            Text(
                if (paidBackList.isNotEmpty()) "Its ${paidBackList.size} reimbursement(s) are deleted too. This can't be undone."
                else "This can't be undone."
            )
        },
        confirmButton = {
            TextButton(onClick = {
                vm.io { vm.repo.deleteTxn(txnId) }
                confirmDelete = false
                nav.popBackStack()
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun PickerRow(icon: ImageVector, color: Color, label: String, value: String, onClick: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, color, 36.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** On an expense: what has been paid back so far, and a way to record more. */
@Composable
private fun ReimbursementsSection(expense: Txn, list: List<Txn>, lookup: com.kharcha.app.ui.Lookup, onOpen: (Txn) -> Unit, onAdd: () -> Unit) {
    val back = -list.sumOf { it.amount }
    val left = (expense.amount - back).coerceAtLeast(0.0)
    Text("REIMBURSEMENTS", style = MaterialTheme.typography.titleSmall, color = com.kharcha.app.ui.theme.LocalIos.current.secondaryLabel,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp))
    com.kharcha.app.ui.ios.ListGroup {
        if (list.isNotEmpty()) {
            Text(
                "${Fmt.money(back)} paid back · ${Fmt.money(left)} is your own spending",
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp),
            )
            com.kharcha.app.ui.ios.Separator(start = 16.dp)
        }
        list.forEach { r ->
            com.kharcha.app.ui.ios.ListRow(
                "+" + Fmt.money(-r.amount),
                subtitle = "${Fmt.date(r.timestamp)} · ${lookup.accs[r.accountId]?.name ?: ""}" + if (r.note.isNotBlank()) " · ${r.note}" else "",
                titleColor = com.kharcha.app.ui.theme.AppColors.income,
                onClick = { onOpen(r) },
            )
        }
        if (left > 0.005) com.kharcha.app.ui.ios.ListRow(
            "Add reimbursement", titleColor = MaterialTheme.colorScheme.primary, chevron = false, divider = false, onClick = onAdd,
            subtitle = if (list.isEmpty()) "Money you got back for this, e.g. from your office" else null,
        )
    }
}

/** A merchant rename waiting for the user's answer: [txn] is the edited transaction, [code] the name the SMS gave. */
private class RenameAsk(val txn: Txn, val code: String, val name: String, val others: Int)

/** One category's part of a split purchase, as typed in the edit screen. */
private data class SplitUi(val cat: Long?, val sub: Long?, val amount: String)
