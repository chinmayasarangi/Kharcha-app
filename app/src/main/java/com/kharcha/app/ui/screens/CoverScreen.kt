package com.kharcha.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.Account
import com.kharcha.app.data.Category
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.money.Cover
import com.kharcha.app.money.CoverBank
import com.kharcha.app.money.CoverMatch
import com.kharcha.app.money.CoverMove
import com.kharcha.app.money.CoverMoves
import com.kharcha.app.money.CoverPlan
import com.kharcha.app.money.CoverRow
import com.kharcha.app.money.Money
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.AmountField
import com.kharcha.app.ui.components.EmptyState
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.ui.components.parseAmount
import com.kharcha.app.ui.ios.AlertDialog
import com.kharcha.app.ui.ios.Button
import com.kharcha.app.ui.ios.OutlinedButton
import com.kharcha.app.ui.theme.AppColors
import com.kharcha.app.util.Fmt
import java.time.LocalDate

/** How much to move from each pot to the account that paid, by card or directly. The user moves it; this keeps track. */
@Composable
fun CoverScreen(vm: MainViewModel, nav: NavHostController) {
    val money by vm.money.collectAsStateWithLifecycle()
    var moving by remember { mutableStateOf<CoverBank?>(null) }
    var ignoring by remember { mutableStateOf<CoverBank?>(null) }
    var undo by remember { mutableStateOf<CoverMove?>(null) }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    ScreenScaffold(title = "Move from pots", onBack = { nav.popBackStack() }) { pad ->
        val m = money ?: return@ScreenScaffold
        val plan by vm.app.moneyPrefs.state.collectAsStateWithLifecycle()
        val c = m.cover
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (c?.payer == null) {
                item { EmptyState(Icons.Filled.Check, if (c == null) "Move money from your pots" else "The account you paid from is gone",
                    "Say which pot pays for what. Kharcha then shows how much to move from each pot for what you spent by credit card or straight from your expenses account.") }
                item { Button(onClick = { nav.navigate("covermap") }, modifier = Modifier.fillMaxWidth()) { Text("Choose pots") } }
                return@LazyColumn
            }
            item {
                SectionCard {
                    Text(if (c.total > 0) "Move ${Fmt.money(c.total)} to ${c.payer.name}" else "Nothing to move now", style = MaterialTheme.typography.titleMedium)
                    Text(if (c.total > 0) "For what you spent by credit card or from ${c.payer.name}, after refunds and what you already moved or ignored." else "Your pots owe nothing for what you spent by credit card or from ${c.payer.name}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (c.lostPot.isNotEmpty() || c.undecided.isNotEmpty()) item {
                SectionCard(Modifier.clickable { nav.navigate("covermap") }) {
                    if (c.lostPot.isNotEmpty()) Text("The pot for ${c.lostPot.joinToString { it.name }} is gone. Choose another one.", color = AppColors.expense)
                    if (c.undecided.isNotEmpty()) Text("New: ${c.undecided.joinToString { it.name }}. Choose which pot pays for it.")
                }
            }
            items(c.banks, key = { it.account.id }) { b ->
                SectionCard {
                    Text("${b.account.name} ${Fmt.money(b.total)}", style = MaterialTheme.typography.titleMedium)
                    b.rows.forEach { r ->
                        val shown = open == r.pot.id
                        Row(Modifier.fillMaxWidth().clickable { open = if (shown) null else r.pot.id }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.pot.name)
                                Text(r.parts.filter { it.amount > 0 }.joinToString { it.name }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (r.short >= 1) Text("Short by ${Fmt.money(r.short)}", style = MaterialTheme.typography.bodySmall, color = AppColors.expense)
                            }
                            Text(Fmt.money(r.need), fontWeight = FontWeight.SemiBold)
                            Icon(if (shown) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (shown) "Hide payments" else "Show payments", tint = MaterialTheme.colorScheme.outline)
                        }
                        if (shown) plan.cover?.let { p ->
                            Payments(Cover.payments(m.books, p, r), m, nav)
                        }
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { ignoring = b }, modifier = Modifier.weight(1f)) { Text("Ignore") }
                        Button(onClick = { moving = b }, modifier = Modifier.weight(1f)) { Text("Moved") }
                    }
                }
            }
            item {
                SectionCard {
                    Line("Not from a pot this month", Fmt.money(c.direct), open = if (c.directPayments.isEmpty()) null else open == DIRECT) { open = if (open == DIRECT) null else DIRECT }
                    if (open == DIRECT) Payments(c.directPayments, m, nav)
                    if (c.unsorted >= 1) {
                        Line("Payments with no category", Fmt.money(c.unsorted), AppColors.expense, open == UNSORTED) { open = if (open == UNSORTED) null else UNSORTED }
                        if (open == UNSORTED) Payments(c.unsortedPayments, m, nav)
                        Text("Give them a category first, so the right pot pays.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            val recent = c.moves.filter { !Fmt.toDate(it.timestamp).isBefore(c.today.withDayOfMonth(1).minusDays(7)) }
            if (recent.isNotEmpty()) {
                item { SectionTitle("Moved") }
                items(recent, key = { it.id }) { mv ->
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(Fmt.money(mv.total), fontWeight = FontWeight.SemiBold)
                                Text("${mv.parts.joinToString { m.books.byId[it.accountId]?.name.orEmpty() }} · ${Fmt.date(mv.timestamp)}" + if (mv.parts.any { it.smsRef.isNotEmpty() }) " · confirmed by SMS" else "",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { undo = mv }) { Text("Undo") }
                        }
                    }
                }
            }
            val ignored = c.skips.filter { !Fmt.toDate(it.at).isBefore(c.today.withDayOfMonth(1).minusDays(7)) }
            if (ignored.isNotEmpty()) {
                item { SectionTitle("Ignored") }
                items(ignored, key = { it.id }) { s ->
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(Fmt.money(s.total), fontWeight = FontWeight.SemiBold)
                                Text("${s.pots.keys.joinToString { p -> m.books.accounts.firstOrNull { it.uid == p }?.name.orEmpty() }} · ${Fmt.date(s.at)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { CoverMoves.undoIgnore(vm.app, s) }) { Text("Undo") }
                        }
                    }
                }
            }
            item {
                Text("Move the money in your bank's app. Kharcha only keeps track of it. What you neither move nor ignore stays on this list next month.", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { nav.navigate("covermap") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Change which pot pays") }
            }
        }
        val b = moving
        if (b != null && c != null) MovedDialog(b, c, onDismiss = { moving = null }) { amounts -> moving = null; vm.io { CoverMoves.moved(vm.app, c, b, amounts) } }
    }
    ignoring?.let { b -> IgnoreDialog(b, money?.cover?.payer?.name.orEmpty(), onDismiss = { ignoring = null }) { rows -> ignoring = null; CoverMoves.ignore(vm.app, rows) } }
    undo?.let { mv ->
        AlertDialog(
            onDismissRequest = { undo = null }, title = { Text("Undo ${Fmt.money(mv.total)}?") },
            text = { Text("The amount goes back on the list. If the bank's SMS confirmed it, the transfer is shown by itself again.") },
            confirmButton = { TextButton(onClick = { undo = null; vm.io { CoverMoves.undo(vm.app, mv) } }) { Text("Undo") } },
            dismissButton = { TextButton(onClick = { undo = null }) { Text("Cancel") } },
        )
    }
}

private const val MAX_SHOWN = 30
/** Which list is open, next to the ids of pots. */
private const val DIRECT = -1L
private const val UNSORTED = -2L

/** [open]: whether the payments behind it are shown; null when there are none. */
@Composable
private fun Line(label: String, value: String, color: Color = Color.Unspecified, open: Boolean?, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(enabled = open != null, onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = color)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = color)
        if (open != null) Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Hide payments" else "Show payments", tint = MaterialTheme.colorScheme.outline)
    }

@Composable
private fun Payments(list: List<Txn>, m: Money, nav: NavHostController) {
    val cats = remember(m) { m.books.categories.associateBy { it.id } }
    list.take(MAX_SHOWN).forEach { t ->
        Row(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.txn(id = t.id)) }.padding(start = 12.dp, top = 5.dp, bottom = 5.dp)) {
            Column(Modifier.weight(1f)) {
                Text("${Fmt.date(t.timestamp)} · ${t.merchant.ifBlank { "Payment" }}", style = MaterialTheme.typography.bodySmall)
                val what = listOfNotNull(cats[t.categoryId]?.name, cats[t.subCategoryId]?.name, m.books.byId[t.accountId]?.name).distinct().joinToString(" · ")
                if (what.isNotEmpty()) Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(Fmt.money(t.amount), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (list.size > MAX_SHOWN) Text("and ${list.size - MAX_SHOWN} more", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun MovedDialog(b: CoverBank, c: Cover, onDismiss: () -> Unit, onSave: (List<Double>) -> Unit) {
    val amounts = remember(b) { mutableStateListOf(*b.rows.map { Fmt.plain(it.need) }.toTypedArray()) }
    val values = amounts.map { parseAmount(it) ?: 0.0 }
    val ok = values.all { it >= 0 } && values.sum() > 0
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Moved from ${b.account.name}?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("To ${c.payer?.name}. Change an amount if you moved more or less.")
                b.rows.forEachIndexed { i, r -> AmountField(amounts[i], { amounts[i] = it }, r.pot.name, Modifier.fillMaxWidth()) }
                Text("Total ${Fmt.money(values.sum())}", fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(values) }, enabled = ok) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun IgnoreDialog(b: CoverBank, payer: String, onDismiss: () -> Unit, onSave: (List<CoverRow>) -> Unit) {
    val chosen = remember(b) { mutableStateListOf(*b.rows.toTypedArray()) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Ignore ${Fmt.money(Cover.round(chosen.sumOf { it.need }))}?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Takes it off the list without moving money, so $payer pays it. New spending is still listed.")
                if (b.rows.size > 1) b.rows.forEach { r ->
                    Row(Modifier.fillMaxWidth().clickable { if (!chosen.remove(r)) chosen.add(r) }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${r.pot.name} ${Fmt.money(r.need)}", Modifier.weight(1f))
                        Icon(if (r in chosen) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, if (r in chosen) "Will be ignored" else "Stays on the list",
                            tint = if (r in chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(chosen.toList()) }, enabled = chosen.isNotEmpty()) { Text("Ignore") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Which pot pays for which category. Starts from a suggestion; nothing is used until it is saved. */
@Composable
fun CoverMapScreen(vm: MainViewModel, nav: NavHostController) {
    val money by vm.money.collectAsStateWithLifecycle()
    var draft by remember { mutableStateOf<CoverPlan?>(null) }
    var picking by remember { mutableStateOf<Category?>(null) }
    var payerPick by remember { mutableStateOf(false) }
    var again by remember { mutableStateOf(false) }
    var none by remember { mutableStateOf(false) }
    val open = remember { mutableStateListOf<Long>() }
    val saved = vm.app.moneyPrefs.state.collectAsStateWithLifecycle().value.cover
    val m = money
    fun suggest(m: Money, replace: Boolean) = CoverMatch.plan(saved, m.books.accounts, m.books.categories, m.books.bills, Fmt.millis(LocalDate.now().withDayOfMonth(1)), replace)
    LaunchedEffect(m != null) {
        if (m == null || draft != null) return@LaunchedEffect
        val new = suggest(m, false)
        // Saved links stay as they are; only what is undecided, or whose pot is gone, gets a suggestion.
        val live = CoverMatch.sources(m.books.accounts).map { it.uid }.toSet()
        draft = if (saved == null || new == null) new
        else saved.copy(payer = new.payer, links = new.links.filterKeys { k -> k !in saved.links && (m.books.categories.firstOrNull { it.uid == k }?.parentId?.let { p -> m.books.categories.first { it.id == p }.uid !in saved.links } ?: true) } +
            saved.links.mapValues { (k, v) -> if (v.isEmpty() || v in live) v else new.links[k].orEmpty() })
        none = draft == null
    }
    ScreenScaffold(title = "Pot mapping", onBack = { nav.popBackStack() }) { pad ->
        if (none) { Column(Modifier.padding(pad)) { EmptyState(Icons.Filled.Check, "Add a bank account first", "Card bills and everyday payments are paid from a bank account or pot.") }; return@ScreenScaffold }
        val d = draft ?: return@ScreenScaffold
        val b = m?.books ?: return@ScreenScaffold
        val accounts = b.accounts.associateBy { it.uid }
        val cats = b.categories.filter { it.type == TxnType.EXPENSE && !it.archived }
        fun set(c: Category, to: String?) { draft = d.copy(links = if (to == null) d.links - c.uid else d.links + (c.uid to to), chosen = if (to == null) d.chosen - c.uid else d.chosen + c.uid) }
        fun label(uid: String?) = if (uid.isNullOrEmpty() || uid == d.payer) "No transfer" else accounts[uid]?.name ?: "No transfer"
        fun changed(c: Category) = saved != null && saved.links[c.uid].orEmpty() != d.links[c.uid].orEmpty()
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(if (saved == null) "Suggested from the names of your pots and categories. Tap a row to change it, then save." else "Tap a row to change which pot pays for it.",
                    Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item { SectionCard(Modifier.clickable { payerPick = true }) { MapRow("Expenses account (pays card bills too)", accounts[d.payer]?.name.orEmpty(), false) } }
            item { SectionTitle("Spending on") }
            items(cats.filter { it.parentId == null }, key = { it.id }) { top ->
                val subs = cats.filter { it.parentId == top.id }
                val own = subs.filter { it.uid in d.links }
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { picking = top }) { MapRow(top.name, label(d.links[top.uid]), changed(top)) }
                        if (subs.isNotEmpty()) IconButton(onClick = { if (!open.remove(top.id)) open.add(top.id) }) {
                            Icon(if (top.id in open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, "Subcategories of ${top.name}", tint = MaterialTheme.colorScheme.outline)
                        }
                    }
                    (if (top.id in open) subs else own).forEach { s ->
                        Column(Modifier.fillMaxWidth().clickable { picking = s }.padding(start = 16.dp, top = 6.dp)) {
                            MapRow(s.name, if (s.uid in d.links) label(d.links[s.uid]) else "Same as ${top.name}", changed(s))
                        }
                    }
                }
            }
            item {
                Button(onClick = { vm.app.moneyPrefs.update { it.copy(cover = d) }; nav.popBackStack() }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
                if (saved != null) TextButton(onClick = { again = true }, modifier = Modifier.fillMaxWidth()) { Text("Suggest again") }
            }
        }
        if (payerPick) PickDialog("Expenses account (pays card bills too)", CoverMatch.sources(b.accounts), d.payer, emptyList(), { payerPick = false }) { payerPick = false; it?.let { uid -> draft = d.copy(payer = uid) } }
        picking?.let { c ->
            val extra = listOfNotNull(if (c.parentId != null) null to "Same as its main category" else null, "" to "No transfer")
            PickDialog(c.name, CoverMatch.sources(b.accounts).filter { it.uid != d.payer }, d.links[c.uid], extra, { picking = null }) { picking = null; set(c, it) }
        }
        if (again) AlertDialog(
            onDismissRequest = { again = false }, title = { Text("Suggest again?") },
            text = { Text("Works out the pots again from their names. You see the result before saving.") },
            confirmButton = { TextButton(onClick = { again = false; suggest(m, false)?.let { draft = it } }) { Text("Keep the ones I set") } },
            dismissButton = { TextButton(onClick = { again = false; suggest(m, true)?.let { draft = it } }) { Text("Replace all") } },
        )
    }
}

@Composable
private fun MapRow(name: String, value: String, changed: Boolean) {
    Text(name)
    Text(value + if (changed) " · changed" else "", style = MaterialTheme.typography.bodyMedium, color = if (changed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PickDialog(title: String, options: List<Account>, selected: String?, extra: List<Pair<String?, String>>, onDismiss: () -> Unit, onPick: (String?) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss, title = { Text(title) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            (extra + options.map { it.uid to it.name }).forEach { (uid, name) ->
                Row(Modifier.fillMaxWidth().clickable { onPick(uid) }.padding(vertical = 11.dp)) {
                    Text(name, Modifier.weight(1f))
                    if (uid == selected) Icon(Icons.Filled.Check, "Chosen", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
)
