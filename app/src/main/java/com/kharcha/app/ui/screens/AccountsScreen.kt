package com.kharcha.app.ui.screens

import com.kharcha.app.ui.Lookup
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import com.kharcha.app.data.Pots
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import com.kharcha.app.ui.ios.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.kharcha.app.data.AccountBalance
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.CardStatus
import com.kharcha.app.data.Cards
import java.time.format.DateTimeFormatter
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.AccountEditDialog
import com.kharcha.app.ui.components.AppIcons
import com.kharcha.app.ui.components.BudgetBar
import com.kharcha.app.ui.components.EmptyState
import com.kharcha.app.ui.components.IconBadge
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.ui.components.StatPill
import com.kharcha.app.ui.components.TxnRow
import com.kharcha.app.ui.theme.AppColors
import com.kharcha.app.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AccountsScreen(vm: MainViewModel, nav: NavHostController) {
    val balances by vm.balances.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val allTxns by remember { vm.repo.allTxns }.collectAsStateWithLifecycle(emptyList())
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    // Main accounts with pots show one row; tapping it opens the pots underneath.
    val open = remember { androidx.compose.runtime.mutableStateMapOf<Long, Boolean>() }

    val visible = balances.filter { showArchived || !it.account.archived }
    val counted = balances.filter { it.account.includeInTotal && !it.account.archived }
    val assets = counted.filter { it.account.type != AccountType.CREDIT_CARD }.sumOf { it.balance }
    val cardDue = counted.filter { it.account.type == AccountType.CREDIT_CARD }.sumOf { -it.balance }.coerceAtLeast(0.0)

    ScreenScaffold(
        title = "Accounts",
        tab = true,
        actions = {
            IconButton(onClick = { showArchived = !showArchived }) {
                Icon(Icons.Filled.Inventory2, if (showArchived) "Hide archived" else "Show archived",
                    tint = if (showArchived) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        fab = { FloatingActionButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, "Add account") } },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                Card(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Text("Net worth", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(Fmt.money(assets - cardDue), style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Spacer(Modifier.height(10.dp))
                        Row {
                            StatPill("Bank, cash & wallets", Fmt.money(assets), AppColors.income, Modifier.weight(1f))
                            StatPill("Card dues", Fmt.money(cardDue), AppColors.expense, Modifier.weight(1f))
                        }
                    }
                }
            }
            val groupable = Pots.bankGroups(balances.map { it.account })
            if (groupable.isNotEmpty()) item(key = "groupBanks") {
                SectionCard {
                    Text("Group accounts by bank", style = MaterialTheme.typography.titleSmall)
                    Text(groupable.joinToString(", ") { "${it.bank} (${it.members.size})" } +
                        " — keep each bank's accounts as pots inside one account, with the combined balance.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { vm.io { vm.repo.groupByBank() } }) { Text("Group them") }
                }
            }
            AccountType.entries.forEach { type ->
                val list = visible.filter { it.account.type == type }
                if (list.isNotEmpty()) {
                    item(key = "h$type") {
                        SectionTitle(if (type == AccountType.CASH) type.label else type.label + "s") {
                            Text(Fmt.money(list.sumOf { it.balance }), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (type == AccountType.CREDIT_CARD) item(key = "l$type") {
                        // Cards that share one bill are shown together: the bill and limit once, then each card's share.
                        val groups = Cards.groups(balances.map { it.account }, includeArchived = showArchived)
                        com.kharcha.app.ui.ios.ListGroup {
                            groups.forEachIndexed { i, g ->
                                if (i > 0) com.kharcha.app.ui.ios.Separator(start = 62.dp)
                                val st = Cards.status(g, allTxns)
                                CardGroupRow(st) { nav.navigate(Routes.account(g.main.id)) }
                                if (g.isShared) g.cards.forEach { c ->
                                    com.kharcha.app.ui.ios.Separator(start = 62.dp)
                                    LinkedCardRow(c, st.byCard[c.id] ?: 0.0) { nav.navigate(Routes.account(c.id)) }
                                }
                            }
                        }
                    }
                    // One grouped list per account type, rows separated by hairlines (iOS inset grouped table).
                    else item(key = "l$type") {
                        com.kharcha.app.ui.ios.ListGroup {
                            // A pot is listed right under the account it is inside; the main account shows the combined balance.
                            val uids = list.map { it.account.uid }.toSet()
                            val tops = list.filter { it.account.parentUid.isEmpty() || it.account.parentUid !in uids }
                            tops.forEachIndexed { i, ab ->
                                if (i > 0) com.kharcha.app.ui.ios.Separator(start = 62.dp)
                                val pots = list.filter { it.account.parentUid.isNotEmpty() && it.account.parentUid == ab.account.uid }
                                val isOpen = open[ab.account.id] == true
                                AccountRow(ab, pots = pots, expanded = if (pots.isEmpty()) null else isOpen) {
                                    if (pots.isEmpty()) nav.navigate(Routes.account(ab.account.id)) else open[ab.account.id] = !isOpen
                                }
                                if (isOpen) {
                                    // The money kept outside any pot is its own line, so the main account's page is one tap away.
                                    com.kharcha.app.ui.ios.Separator(start = 62.dp)
                                    PotRow(ab, label = "Main account (not in a pot)") { nav.navigate(Routes.account(ab.account.id)) }
                                    pots.forEach { p ->
                                        com.kharcha.app.ui.ios.Separator(start = 62.dp)
                                        PotRow(p) { nav.navigate(Routes.account(p.account.id)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (adding) AccountEditDialog(Account(name = ""), allAccounts = balances.map { it.account }, categories = potCategories(lookup), onDismiss = { adding = false }, onSave = {
        vm.io { vm.repo.saveAccount(it) }; adding = false
    })
}

/** The main expense categories a pot can be given, for routing SMS spends. */
private fun potCategories(lookup: Lookup) =
    lookup.cats.values.filter { it.parentId == null && it.type == com.kharcha.app.data.TxnType.EXPENSE && !it.archived }.sortedBy { it.sortOrder }

/** One line about the bill: what is left to pay and by when, or that it is paid. */
fun billLine(s: CardStatus): String {
    val due = s.dueDate?.let { " by " + it.format(DateTimeFormatter.ofPattern("d MMM")) } ?: ""
    return when {
        s.statementDate == null && s.outstanding < 1 -> "No dues"
        s.statementDate == null -> "${Fmt.money(s.outstanding)} to pay$due"
        s.dueNow >= 1 -> "${Fmt.money(s.dueNow)} to pay$due"
        s.statementAmount >= 1 -> "Bill paid"
        else -> "No bill this month"
    }
}

@Composable
private fun CardGroupRow(s: CardStatus, onClick: () -> Unit) {
    val a = s.group.main
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(AppIcons.account(a.type), Color(a.color), 34.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(a.name + if (a.archived) " (archived)" else "", style = MaterialTheme.typography.bodyLarge)
                val sub = buildList {
                    if (s.group.isShared) add("${s.group.cards.size} cards · one bill")
                    else if (a.last4.isNotEmpty()) add("•••• ${a.last4}")
                    add(billLine(s))
                }.joinToString(" · ")
                Text(sub, style = MaterialTheme.typography.bodySmall,
                    color = if (s.dueNow >= 1 && s.dueDate != null && !s.dueDate.isAfter(java.time.LocalDate.now().plusDays(3))) AppColors.expense
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.money(s.outstanding), fontWeight = FontWeight.SemiBold,
                    color = if (s.outstanding >= 1) AppColors.expense else MaterialTheme.colorScheme.onSurface)
                Text(if (s.outstanding >= 1) "outstanding" else "no dues", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }
        if (s.limit > 0) {
            Spacer(Modifier.height(8.dp))
            BudgetBar(s.outstanding, s.limit, Modifier.padding(start = 46.dp), height = 6.dp)
            Text((if (s.group.isShared) "Shared limit " else "Limit ") + "${Fmt.money(s.limit)} · available ${Fmt.money(s.available)}",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(start = 46.dp))
        }
    }
}

@Composable
private fun LinkedCardRow(c: Account, owed: Double, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 62.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(c.name, style = MaterialTheme.typography.bodyMedium)
            if (c.last4.isNotEmpty()) Text("•••• ${c.last4}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
        Text(Fmt.money(owed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PotRow(p: AccountBalance, label: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 62.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label ?: (p.account.name + if (p.account.archived) " (archived)" else ""), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(Fmt.money(p.balance), style = MaterialTheme.typography.bodyMedium,
            color = if (p.balance < 0) AppColors.expense else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AccountRow(ab: AccountBalance, pots: List<AccountBalance> = emptyList(), expanded: Boolean? = null, onClick: () -> Unit) {
    val a = ab.account
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(AppIcons.account(a.type), Color(a.color), 34.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(a.name + if (a.archived) " (archived)" else "", style = MaterialTheme.typography.bodyLarge)
                val sub = buildList {
                    if (a.last4.isNotEmpty()) add("•••• ${a.last4}")
                    if (a.type == AccountType.CREDIT_CARD && a.dueDay > 0) add("due on ${a.dueDay}")
                    if (pots.isNotEmpty()) add("${pots.size} pot" + (if (pots.size > 1) "s" else ""))
                }.joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (a.type == AccountType.CREDIT_CARD) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(if (ab.balance < 0) Fmt.money(-ab.balance) else Fmt.money(ab.balance),
                        fontWeight = FontWeight.SemiBold, color = if (ab.balance < 0) AppColors.expense else MaterialTheme.colorScheme.onSurface)
                    Text(if (ab.balance < 0) "outstanding" else "no dues", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            } else {
                val shown = ab.balance + pots.sumOf { it.balance }
                Text(Fmt.money(shown), fontWeight = FontWeight.SemiBold, color = if (shown < 0) AppColors.expense else MaterialTheme.colorScheme.onSurface)
                if (expanded != null) Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (expanded) "Hide pots" else "Show pots",
                    Modifier.padding(start = 4.dp), tint = MaterialTheme.colorScheme.outline,
                )
            }
        }
        if (a.type == AccountType.CREDIT_CARD && a.creditLimit > 0) {
            Spacer(Modifier.height(8.dp))
            BudgetBar((-ab.balance).coerceAtLeast(0.0), a.creditLimit, height = 6.dp)
            Text("Limit ${Fmt.money(a.creditLimit)} · available ${Fmt.money(a.creditLimit + ab.balance.coerceAtMost(0.0))}",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
fun AccountDetailScreen(vm: MainViewModel, nav: NavHostController, id: Long) {
    val balances by vm.balances.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val txns by remember(id) { vm.repo.txnsForAccount(id) }.collectAsStateWithLifecycle(emptyList())
    val ab = balances.firstOrNull { it.account.id == id }
    val isCard = ab?.account?.type == AccountType.CREDIT_CARD
    val allTxns by remember { vm.repo.allTxns }.collectAsStateWithLifecycle(emptyList())
    val card = if (isCard) Cards.groupOf(id, balances.map { it.account })?.let { Cards.status(it, allTxns) } else null
    var editing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val main = ab?.account
    val reported = if (card == null && main != null && main.parentUid.isEmpty())
        remember(main.uid, txns.size) { (ctx.applicationContext as com.kharcha.app.KharchaApp).bankBalances.get(main.uid) } else null

    ScreenScaffold(
        title = ab?.account?.name ?: "Account",
        onBack = { nav.popBackStack() },
        actions = { IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Edit, "Edit account") } },
        fab = {
            FloatingActionButton(onClick = { nav.navigate(Routes.txn(account = id)) }) { Icon(Icons.Filled.Add, "Add transaction") }
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(bottom = 96.dp)) {
            if (card != null) item {
                CardStatementCard(card, id, lookup.accs,
                    onPay = { amt -> nav.navigate(Routes.txn(type = "TRANSFER", to = id, amount = amt)) },
                    onOpen = { nav.navigate(Routes.account(it)) },
                    onEdit = { editing = true })
            }
            if (card == null) item {
                SectionCard(Modifier.padding(horizontal = 16.dp)) {
                    Text("Current balance", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Fmt.money(ab?.balance ?: 0.0), style = MaterialTheme.typography.headlineLarge)
                    val inflow = txns.sumOf { com.kharcha.app.data.Cards.effect(it, id).coerceAtLeast(0.0) }
                    val outflow = txns.sumOf { (-com.kharcha.app.data.Cards.effect(it, id)).coerceAtLeast(0.0) }
                    Spacer(Modifier.height(8.dp))
                    Row {
                        StatPill("Money in", Fmt.money(inflow), AppColors.income, Modifier.weight(1f))
                        StatPill("Money out", Fmt.money(outflow), AppColors.expense, Modifier.weight(1f))
                    }
                    message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                }
            }
            if (main != null && reported != null) item {
                val check = com.kharcha.app.data.Reconcile.check(main, balances.map { it.account }, allTxns, reported)
                ReconcileCard(check, hasPots = balances.any { it.account.parentUid == main.uid && it.account.parentUid.isNotEmpty() }) {
                    vm.io { vm.repo.saveAccount(main.copy(openingBalance = main.openingBalance + check.diff)) }
                }
            }
            if (card != null) item { SectionTitle(if (card.group.isShared) "This card's transactions" else "Transactions") }
            if (txns.isEmpty()) item { EmptyState(Icons.Filled.ReceiptLong, "No transactions", "Transactions for this account appear here.") }
            items(Lookup.fold(txns), key = { it.first.id }) { (t, folded) ->
                TxnRow(t, lookup.cats, lookup.accs, onClick = { nav.navigate(Routes.txn(id = t.id)) }, showDate = true, owner = lookup.ownerTag(t),
                    paidBack = lookup.paidBack(t), folded = folded)
            }
        }
    }

    if (editing && ab != null) AccountEditDialog(
        ab.account, allAccounts = balances.map { it.account },
        categories = potCategories(lookup),
        onDismiss = { editing = false },
        onSave = { vm.io { vm.repo.saveAccount(it) }; editing = false },
        onDelete = {
            editing = false
            scope.launch {
                val deleted = withContext(Dispatchers.IO) { vm.repo.deleteOrArchiveAccount(ab.account) }
                if (deleted) nav.popBackStack() else message = "Account has transactions, so it was archived instead of deleted."
            }
        },
    )
}

/** What the bank last said the balance was, against what the app adds up to, with a one-tap fix for a difference. */
@Composable
private fun ReconcileCard(c: com.kharcha.app.data.Reconcile.Check, hasPots: Boolean, onAdjust: () -> Unit) {
    val whenText = java.time.Instant.ofEpochMilli(c.at).atZone(java.time.ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM, h:mm a"))
    SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text("Bank balance check", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("The bank said ${Fmt.money(c.bank)} on $whenText", style = MaterialTheme.typography.bodyLarge)
        Text("The app adds up to ${Fmt.money(c.app)}" + if (hasPots) " (with pots)" else "",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        if (c.matches) {
            Text("Matches the bank", color = AppColors.income, fontWeight = FontWeight.SemiBold)
        } else {
            Text((if (c.diff > 0) "Bank has ${Fmt.money(c.diff)} more" else "App has ${Fmt.money(-c.diff)} more") +
                " — a missing transaction or opening balance",
                color = AppColors.expense, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onAdjust) { Text("Match the bank (adjust opening balance)") }
        }
    }
}

/** Card page: the last bill, what's paid and left, what goes on the next bill, the limit, and the cards that share it. */
@Composable
private fun CardStatementCard(
    s: CardStatus, thisId: Long, accs: Map<Long, Account>,
    onPay: (Double) -> Unit, onOpen: (Long) -> Unit, onEdit: () -> Unit,
) {
    val fmt = DateTimeFormatter.ofPattern("d MMM yyyy")
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionCard {
            if (s.statementDate != null) {
                Text("Bill of ${s.statementDate.format(fmt)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(Fmt.money(s.dueNow), style = MaterialTheme.typography.headlineLarge,
                    color = if (s.dueNow >= 1) AppColors.expense else MaterialTheme.colorScheme.onSurface)
                Text(
                    when {
                        s.dueNow >= 1 -> "left to pay" + (s.dueDate?.let { " · due ${it.format(fmt)}" } ?: "")
                        s.statementAmount >= 1 -> "Paid in full"
                        else -> "Nothing was billed"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row {
                    StatPill("Bill", Fmt.money(s.statementAmount), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                    StatPill("Paid", Fmt.money(s.paidSinceStatement), AppColors.income, Modifier.weight(1f))
                    StatPill("Next bill so far", Fmt.money(s.unbilled), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                }
            } else {
                Text("Outstanding", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(Fmt.money(s.outstanding), style = MaterialTheme.typography.headlineLarge,
                    color = if (s.outstanding >= 1) AppColors.expense else MaterialTheme.colorScheme.onSurface)
                s.dueDate?.let { Text("Due ${it.format(fmt)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(
                    "Set the statement day to see each month's bill separately from new spends.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp).clickable(onClick = onEdit),
                )
            }
            if (s.limit > 0) {
                Spacer(Modifier.height(12.dp))
                BudgetBar(s.outstanding, s.limit, height = 6.dp)
                Text((if (s.group.isShared) "Shared limit " else "Limit ") +
                    "${Fmt.money(s.limit)} · used ${Fmt.money(s.outstanding)} · available ${Fmt.money(s.available)}",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            val toPay = if (s.statementDate != null) s.dueNow else s.outstanding
            Spacer(Modifier.height(12.dp))
            com.kharcha.app.ui.ios.Button(onClick = { onPay(toPay) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (toPay >= 1) "Pay bill · ${Fmt.money(toPay)}" else "Record a payment", fontWeight = FontWeight.SemiBold)
            }
        }
        if (s.group.isShared) {
            SectionTitle("Cards on this bill")
            com.kharcha.app.ui.ios.ListGroup {
                s.group.cards.forEachIndexed { i, c ->
                    if (i > 0) com.kharcha.app.ui.ios.Separator(start = 16.dp)
                    com.kharcha.app.ui.ios.ListRow(
                        c.name + if (c.id == s.group.main.id) " (main)" else "",
                        subtitle = c.last4.takeIf { it.isNotEmpty() }?.let { "•••• $it" },
                        value = Fmt.money(s.byCard[c.id] ?: 0.0),
                        chevron = c.id != thisId, divider = false,
                        onClick = if (c.id != thisId) ({ onOpen(c.id) }) else null,
                    )
                }
            }
        }
    }
}
