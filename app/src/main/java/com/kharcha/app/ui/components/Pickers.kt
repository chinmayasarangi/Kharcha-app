package com.kharcha.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import com.kharcha.app.ui.ios.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.kharcha.app.ui.ios.OutlinedTextField
import com.kharcha.app.ui.ios.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountBalance
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Category
import com.kharcha.app.data.CategoryGroup
import com.kharcha.app.data.TxnType
import com.kharcha.app.util.Fmt
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryPickerSheet(
    categories: List<Category>,
    type: TxnType,
    onDismiss: () -> Unit,
    onPick: (Category) -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state,
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
        containerColor = com.kharcha.app.ui.theme.LocalIos.current.groupedBackground,
        tonalElevation = 0.dp,
    ) {
        Text("Choose Category", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        val tops = categories.filter { it.parentId == null && it.type == type && !it.archived }
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).navigationBarsPadding(),
        ) {
            items(tops, key = { it.id }) { c ->
                Column(
                    Modifier.clip(RoundedCornerShape(12.dp)).clickable { onPick(c) }.padding(vertical = 10.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    IconBadge(AppIcons.of(c.icon), Color(c.color), 52.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(c.name, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 14.sp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountPickerSheet(
    balances: List<AccountBalance>,
    selected: Long?,
    onDismiss: () -> Unit,
    onPick: (Account) -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state,
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
        containerColor = com.kharcha.app.ui.theme.LocalIos.current.groupedBackground,
        tonalElevation = 0.dp,
    ) {
        Text("Choose Account", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.navigationBarsPadding()) {
            AccountType.entries.forEach { type ->
                val list = balances.filter { it.account.type == type && !it.account.archived }
                if (list.isNotEmpty()) {
                    item(key = "h$type") {
                        Text(type.label.uppercase(), style = MaterialTheme.typography.titleSmall, color = com.kharcha.app.ui.theme.LocalIos.current.secondaryLabel,
                            modifier = Modifier.padding(start = 32.dp, top = 16.dp, bottom = 6.dp))
                    }
                    items(list, key = { it.account.id }) { ab ->
                        Row(
                            Modifier.padding(horizontal = 16.dp).fillMaxWidth().background(com.kharcha.app.ui.theme.LocalIos.current.cell)
                                .clickable { onPick(ab.account) }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconBadge(AppIcons.account(ab.account.type), Color(ab.account.color), 30.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(ab.account.name, Modifier.weight(1f))
                            Text(Fmt.money(ab.balance), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            if (ab.account.id == selected) {
                                Spacer(Modifier.width(8.dp))
                                Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickDialog(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val st = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                st.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) { DatePicker(st) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val st = rememberTimePickerState(initial.hour, initial.minute, false)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(st.hour, st.minute)); onDismiss() }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = { TimePicker(st) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Dropdown(
    label: String,
    options: List<T>,
    selected: T,
    text: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = text(selected), onValueChange = {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor().fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(text(o)) }, onClick = { onSelect(o); open = false })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPicker(selected: Long, onPick: (Long) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        palette.forEach { c ->
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                    .border(if (c == selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                    .clickable { onPick(c) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IconPicker(selected: String, color: Color, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AppIcons.all.forEach { (k, v) ->
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .background(if (k == selected) color.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onPick(k) },
                contentAlignment = Alignment.Center,
            ) { Icon(v, k, tint = if (k == selected) color else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp)) }
        }
    }
}

fun parseAmount(s: String): Double? = s.replace(",", "").trim().toDoubleOrNull()

@Composable
fun AmountField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> if (v.isEmpty() || v.matches(Regex("""-?\d{0,10}(\.\d{0,2})?"""))) onChange(v) },
        label = { Text(label) },
        prefix = { Text(Fmt.currency) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun AccountEditDialog(
    initial: Account,
    onDismiss: () -> Unit,
    onSave: (Account) -> Unit,
    onDelete: (() -> Unit)? = null,
    /** Every account, so a card can be linked to the main card it shares a bill and limit with. */
    allAccounts: List<Account> = emptyList(),
    /** Main categories, so a pot can be given the categories whose SMS spends go to it. */
    categories: List<Category> = emptyList(),
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var type by rememberSaveable { mutableStateOf(initial.type) }
    var opening by rememberSaveable { mutableStateOf(if (initial.openingBalance == 0.0) "" else Fmt.plain(initial.openingBalance)) }
    var last4 by rememberSaveable { mutableStateOf(initial.last4) }
    var debitCards by rememberSaveable { mutableStateOf(initial.debitCards) }
    var limit by rememberSaveable { mutableStateOf(if (initial.creditLimit == 0.0) "" else Fmt.plain(initial.creditLimit)) }
    var dueDay by rememberSaveable { mutableStateOf(if (initial.dueDay == 0) "" else initial.dueDay.toString()) }
    var stmtDay by rememberSaveable { mutableStateOf(if (initial.statementDay == 0) "" else initial.statementDay.toString()) }
    var cardGroup by rememberSaveable { mutableStateOf(initial.cardGroup) }
    // A card that others are linked to is itself a main card, so it can't be linked to another one.
    val isMainForOthers = initial.uid.isNotEmpty() && allAccounts.any { it.cardGroup == initial.uid && it.id != initial.id && !it.archived }
    val mainChoices = allAccounts.filter {
        it.type == AccountType.CREDIT_CARD && !it.archived && it.id != initial.id && it.cardGroup.isEmpty() && it.uid.isNotEmpty()
    }
    var parentUid by rememberSaveable { mutableStateOf(initial.parentUid) }
    var routeCats by rememberSaveable { mutableStateOf(initial.routeCats) }
    // An account that has pots is itself the main account, so it can't become a pot of another one.
    val hasPots = initial.uid.isNotEmpty() && allAccounts.any { it.parentUid == initial.uid && it.id != initial.id && !it.archived }
    val parentChoices = allAccounts.filter {
        it.type != AccountType.CREDIT_CARD && !it.archived && it.id != initial.id && it.parentUid.isEmpty() && it.uid.isNotEmpty()
    }
    var color by rememberSaveable { mutableStateOf(initial.color) }
    var include by rememberSaveable { mutableStateOf(initial.includeInTotal) }
    var archived by rememberSaveable { mutableStateOf(initial.archived) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "New account" else "Edit account") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                item { Dropdown("Type", AccountType.entries, type, { it.label }, { type = it }) }
                item {
                    AmountField(opening, { opening = it },
                        if (type == AccountType.CREDIT_CARD) "Opening outstanding (negative = due)" else "Opening balance")
                }
                item {
                    OutlinedTextField(last4, { if (it.length <= 4 && it.all(Char::isDigit)) last4 = it },
                        label = { Text("Last 4 digits (for SMS matching)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                }
                if (type == AccountType.BANK && parentUid.isEmpty()) item {
                    OutlinedTextField(debitCards, { v -> if (v.length <= 40 && v.all { it.isDigit() || it == ',' || it == ' ' }) debitCards = v },
                        label = { Text("Debit cards: last 4 digits") }, singleLine = true,
                        supportingText = { Text("Payments with these cards go to this account. Several: 1234, 5678") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                }
                if (type != AccountType.CREDIT_CARD && !hasPots && parentChoices.isNotEmpty()) {
                    item {
                        Dropdown(
                            "Pot inside", listOf("") + parentChoices.map { it.uid }, parentUid,
                            { uid -> if (uid.isEmpty()) "No, a separate account" else parentChoices.first { it.uid == uid }.name },
                            { parentUid = it },
                        )
                    }
                    if (parentUid.isNotEmpty()) {
                        item {
                            Text(
                                "Money in a pot is part of that account's balance, shown under it. Bank SMS name the main account, " +
                                    "so pick the categories whose spends should go to this pot.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (categories.isNotEmpty()) item {
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val on = routeCats.split(',').filter { it.isNotBlank() }.toSet()
                                categories.filter { it.uid.isNotEmpty() }.forEach { c ->
                                    androidx.compose.material3.FilterChip(
                                        selected = c.uid in on,
                                        onClick = { routeCats = (if (c.uid in on) on - c.uid else on + c.uid).joinToString(",") },
                                        label = { Text(c.name) },
                                    )
                                }
                            }
                        }
                    }
                }
                if (type == AccountType.CREDIT_CARD) {
                    if (!isMainForOthers && mainChoices.isNotEmpty()) item {
                        Dropdown(
                            "Shares one bill & limit with", listOf("") + mainChoices.map { it.uid }, cardGroup,
                            { uid -> if (uid.isEmpty()) "No, it has its own bill" else mainChoices.first { it.uid == uid }.name },
                            { cardGroup = it },
                        )
                    }
                    if (cardGroup.isNotEmpty()) item {
                        Text(
                            "This card's spends and payments go on the bill of the card above, and use its credit limit, " +
                                "statement day and due day.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        if (isMainForOthers) item {
                            Text(
                                "Other cards share this card's bill and limit. Set the limit and dates for all of them here.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        item { AmountField(limit, { limit = it }, if (isMainForOthers) "Shared credit limit" else "Credit limit") }
                        item {
                            OutlinedTextField(stmtDay, { if (it.length <= 2 && it.all(Char::isDigit)) stmtDay = it },
                                label = { Text("Statement day (1-31)") }, singleLine = true,
                                supportingText = { Text("The day each month the bill is generated") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                        }
                        item {
                            OutlinedTextField(dueDay, { if (it.length <= 2 && it.all(Char::isDigit)) dueDay = it },
                                label = { Text("Bill due day (1-31)") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Include in net worth", Modifier.weight(1f)); Switch(include, { include = it })
                    }
                }
                if (initial.id != 0L) item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Archived (hidden)", Modifier.weight(1f)); Switch(archived, { archived = it })
                    }
                }
                item { Text("Colour", style = MaterialTheme.typography.labelLarge) }
                item { ColorPicker(color) { color = it } }
                if (onDelete != null) item {
                    HorizontalDivider()
                    TextButton(onClick = onDelete) { Text("Delete account", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                val parent = parentChoices.firstOrNull { it.uid == parentUid }
                onSave(initial.copy(
                    parentUid = if (type != AccountType.CREDIT_CARD && !hasPots && parent != null) parentUid else "",
                    routeCats = if (type != AccountType.CREDIT_CARD && !hasPots && parent != null) routeCats else "",
                    name = name.trim(), type = parent?.type ?: type, openingBalance = parseAmount(opening) ?: 0.0, last4 = last4,
                    debitCards = if (type == AccountType.BANK && (hasPots || parent == null)) Account.cardNumbers(debitCards).joinToString(", ") else "",
                    creditLimit = parseAmount(limit) ?: 0.0, dueDay = dueDay.toIntOrNull()?.coerceIn(0, 31) ?: 0,
                    statementDay = stmtDay.toIntOrNull()?.coerceIn(0, 31) ?: 0,
                    cardGroup = if (type == AccountType.CREDIT_CARD && !isMainForOthers) cardGroup else "",
                    color = color, includeInTotal = include, archived = archived,
                ))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun CategoryEditDialog(
    initial: Category,
    onDismiss: () -> Unit,
    onSave: (Category) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val isSub = initial.parentId != null
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var group by rememberSaveable { mutableStateOf(initial.group) }
    var budget by rememberSaveable { mutableStateOf(if (initial.budget == 0.0) "" else Fmt.plain(initial.budget)) }
    var icon by rememberSaveable { mutableStateOf(initial.icon) }
    var color by rememberSaveable { mutableStateOf(initial.color) }
    var confirmDelete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) (if (isSub) "New sub-category" else "New category") else "Edit") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                if (!isSub && initial.type == TxnType.EXPENSE) {
                    item {
                        Dropdown("Group (50/30/20)", listOf(CategoryGroup.NEEDS, CategoryGroup.WANTS, CategoryGroup.SAVINGS), group, { it.label }, { group = it })
                    }
                    item { AmountField(budget, { budget = it }, "Monthly budget") }
                }
                if (!isSub) {
                    item { Text("Icon", style = MaterialTheme.typography.labelLarge) }
                    item { IconPicker(icon, Color(color)) { icon = it } }
                    item { Text("Colour", style = MaterialTheme.typography.labelLarge) }
                    item { ColorPicker(color) { color = it } }
                }
                if (onDelete != null) item {
                    HorizontalDivider()
                    if (!confirmDelete) TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    else Column {
                        Text(
                            "Transactions in this category become uncategorised." + if (!isSub) " Its sub-categories are deleted too." else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = onDelete) { Text("Yes, delete", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onSave(initial.copy(name = name.trim(), group = group, budget = parseAmount(budget) ?: 0.0, icon = icon, color = color))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
