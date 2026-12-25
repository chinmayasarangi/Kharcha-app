package com.kharcha.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Sms
import com.kharcha.app.ui.ios.AlertDialog
import com.kharcha.app.ui.ios.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.kharcha.app.ui.ios.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import com.kharcha.app.ui.ios.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.PendingStatus
import com.kharcha.app.data.MainAccounts
import com.kharcha.app.data.TxnType
import com.kharcha.app.sms.SmsProcessor
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.AppIcons
import com.kharcha.app.ui.components.EmptyState
import com.kharcha.app.ui.components.IconBadge
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.amountColor
import com.kharcha.app.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DetectedScreen(vm: MainViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val pending by vm.pending.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { SmsProcessor.scanSeen() } }
    val scan by SmsProcessor.scan.collectAsStateWithLifecycle()
    val scanning = scan?.left != null
    var expanded by remember { mutableStateOf<Long?>(null) }

    val fallbackAccount = MainAccounts.spending(accounts)?.id ?: 0L

    var pendingDays by remember { mutableStateOf(30) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.READ_SMS] == true) {
            vm.prefs.update { it.copy(smsTracking = res[Manifest.permission.RECEIVE_SMS] == true || it.smsTracking) }
            SmsProcessor.startScan(vm.app, pendingDays)
        } else scope.launch { snackbar.showSnackbar("SMS permission is needed to detect transactions") }
    }
    fun hasSms() = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    fun requestScan(days: Int) {
        pendingDays = days
        if (hasSms()) SmsProcessor.startScan(vm.app, days)
        else permLauncher.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
    }

    ScreenScaffold(
        title = "Detected from SMS",
        onBack = { nav.popBackStack() },
        snackbar = snackbar,
        actions = {
            if (pending.isNotEmpty()) IconButton(onClick = {
                val list = pending
                vm.io { list.forEach { vm.repo.acceptPending(it, fallbackAccount) } }
            }) { Icon(Icons.Filled.DoneAll, "Add all") }
        },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Automatic SMS tracking", fontWeight = FontWeight.SemiBold)
                            Text("Reads bank, card & UPI alerts on this phone. Nothing leaves the device.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(settings.smsTracking, { on ->
                            if (on && !hasSms()) permLauncher.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
                            else vm.prefs.update { it.copy(smsTracking = on) }
                        })
                    }
                }
            }
            item {
                SectionCard {
                    Text("Read past SMS now", fontWeight = FontWeight.SemiBold)
                    Text("Adds every payment from the period that isn't recorded, also ones you deleted or that are from before you started fresh. " +
                        "Payments from before you started fresh don't change your balances.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    listOf(listOf(7, 15, 30), listOf(90, 180)).forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { d -> OutlinedButton(onClick = { requestScan(d) }, enabled = !scanning, modifier = Modifier.weight(1f)) { Text("$d days") } }
                        }
                    }
                    scan?.let { s ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (s.left != null) { CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)) }
                            Text(when {
                                s.left != null -> "Reading the last ${s.days} days: ${s.left} messages left, ${s.added} added"
                                s.failed -> "Couldn't read your SMS. ${s.added} added before it stopped."
                                s.added > 0 -> "${s.added} added from the last ${s.days} days"
                                s.read > 0 -> "Nothing to add: the ${s.read} payment messages of the last ${s.days} days are already recorded or were ignored"
                                else -> "No payment messages in the last ${s.days} days"
                            }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (pending.isEmpty()) item {
                EmptyState(Icons.Filled.Sms, "All caught up", "New bank SMS transactions will show up here for review.")
            }
            items(pending, key = { it.id }) { p ->
                val cat = p.categoryId?.let { lookup.cats[it] }
                val sub = p.subCategoryId?.let { lookup.cats[it] }
                val acc = p.accountId?.let { lookup.accs[it] }
                val card = p.toAccountId?.let { lookup.accs[it] }
                val isCardBill = p.type == TxnType.TRANSFER
                SectionCard(Modifier.clickable { expanded = if (expanded == p.id) null else p.id }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isCardBill) IconBadge(AppIcons.account(com.kharcha.app.data.AccountType.CREDIT_CARD), card?.let { Color(it.color) } ?: com.kharcha.app.ui.theme.AppColors.transfer, 40.dp)
                        else IconBadge(AppIcons.of(cat?.icon ?: "category"), cat?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (isCardBill) "Card bill payment"
                                else p.merchant.ifBlank { if (p.type == TxnType.INCOME) "Money received" else "Payment" },
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                if (isCardBill) (acc?.name ?: "Paid from: choose bank") + " → " + (card?.name ?: "choose card")
                                else (if (p.amount < 0) "Refund · " else "") +
                                    listOfNotNull(cat?.name, sub?.name).joinToString(" · ").ifEmpty { "Uncategorised" } +
                                    "  •  " + (acc?.name ?: if (p.last4.isNotEmpty()) "a/c ••${p.last4}" else p.sender),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text("${Fmt.date(p.timestamp)}, ${Fmt.time(p.timestamp)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                        Text(
                            when { isCardBill -> ""; p.type == TxnType.INCOME || p.amount < 0 -> "+"; else -> "-" } + Fmt.money(kotlin.math.abs(p.amount)),
                            color = if (p.amount < 0) com.kharcha.app.ui.theme.AppColors.income else amountColor(p.type), fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(p.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded == p.id) 20 else 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { vm.io { vm.repo.setPendingStatus(p.id, PendingStatus.IGNORED) } }) { Text("Ignore") }
                        Spacer(Modifier.weight(1f))
                        // Money received may be an expense being paid back (office claim, a friend's share).
                        if (p.type == TxnType.INCOME) TextButton(onClick = { nav.navigate(Routes.txn(pending = p.id)) }) { Text("Reimbursement?") }
                        OutlinedButton(onClick = { nav.navigate(Routes.txn(pending = p.id)) }) { Text("Edit") }
                        // A card bill payment can only be added once we know which card was paid.
                        FilledTonalButton(onClick = {
                            if (isCardBill && card == null) nav.navigate(Routes.txn(pending = p.id))
                            else vm.io { vm.repo.acceptPending(p, fallbackAccount) }
                        }) { Text("Add") }
                    }
                }
            }
            if (pending.size > 1) item {
                TextButton(onClick = { vm.io { vm.repo.ignoreAllPending() } }, modifier = Modifier.fillMaxWidth()) { Text("Ignore all") }
            }
        }
    }
}
