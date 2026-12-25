package com.kharcha.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Warning
import com.kharcha.app.ui.ios.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.ui.graphics.Color
import com.kharcha.app.ui.ios.ListGroup
import com.kharcha.app.ui.ios.ListRow
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.kharcha.app.ui.ios.OutlinedTextField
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.backup.BackupManager
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private val themeNames = listOf("System default", "Light", "Dark", "Black (saves battery on OLED)")

@Composable
fun MoreScreen(vm: MainViewModel, nav: NavHostController, onEnableLock: (Boolean, (Boolean) -> Unit) -> Unit) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val sync by vm.app.syncState.ui.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf("") }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }

    fun run(ok: String, block: suspend () -> Unit) = scope.launch {
        val r = withContext(Dispatchers.IO) { runCatching { block() } }
        snackbar.showSnackbar(r.fold({ ok }, { "Failed: ${it.message}" }))
    }

    // Kept in memory only, and only until the file is written.
    var password by remember { mutableStateOf<String?>(null) }
    fun saveBackup(uri: android.net.Uri?) {
        val pw = password; password = null
        if (uri != null) run("Backup saved") { BackupManager.exportJson(context, vm.repo.db, uri, vm.repo.notes.filledFromApps(), vm.app.moneyPrefs.state.value.json(), pw?.toCharArray(), vm.prefs.freshStart) }
    }
    fun restore(uri: android.net.Uri, pw: String?) = run("Backup restored") {
        BackupManager.importJson(context, vm.repo.db, uri, vm.prefs.personId, pw?.toCharArray(), vm.repo.notes::setFilledFromApps,
            vm.prefs.freshStart, { vm.prefs.freshStart = it }) { o -> vm.app.moneyPrefs.update { com.kharcha.app.money.MoneyState.read(o) } }
        vm.prefs.dataLost = false
    }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let { run("Exported to CSV") { BackupManager.exportCsv(context, vm.repo.db, it) } }
    }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> saveBackup(uri) }
    val plainBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> saveBackup(uri) }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { restoreUri = uri; dialog = "restore" }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.prefs.update { it.copy(billReminders = granted) }
    }
    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        vm.prefs.update { it.copy(smsTracking = res[Manifest.permission.RECEIVE_SMS] == true) }
    }

    val money by vm.money.collectAsStateWithLifecycle()
    val duplicates by vm.duplicates.collectAsStateWithLifecycle()
    val alerts by vm.app.alertPrefs.ui.collectAsStateWithLifecycle()
    val version = remember { runCatching { vm.app.packageManager.getPackageInfo(vm.app.packageName, 0).versionName }.getOrNull().orEmpty() }

    com.kharcha.app.ui.components.ScreenScaffold(title = "More", tab = true, snackbar = snackbar) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item { SectionTitle("Manage") }
            item {
                ListGroup {
                    NavRow(Icons.Filled.Group, IosGreen, "Household",
                        if (lookup.shared) lookup.people.joinToString(" · ") { lookup.nameOf(it.uid) } else "Share expenses with your partner",
                    ) { nav.navigate("household") }
                    NavRow(Icons.Filled.Savings, IosGreen, "Safe to spend & forecast", "What is free until payday, and what is coming") { nav.navigate("forecast") }
                    NavRow(Icons.Filled.AutoMode, IosPurple, "Regular payments", "Subscriptions, price rises, renewals", badge = money?.regulars?.count { it.rise != null || it.worthAsking(LocalDate.now()) }?.takeIf { it > 0 }?.toString()) { nav.navigate("regular") }
                    NavRow(Icons.Filled.Warning, IosOrange, "Worth checking", "Double charges, unusual payments, late refunds", badge = money?.findings?.size?.takeIf { it > 0 }?.toString()) { nav.navigate("checks") }
                    NavRow(Icons.Filled.CallSplit, IosTeal, "Split your salary", "How much goes to each pot") { nav.navigate("split") }
                    NavRow(Icons.Filled.SwapHoriz, IosIndigo, "Set aside for card bills", "How much to move from each pot", value = money?.cover?.total?.takeIf { it > 0 }?.let { Fmt.money(it) }) { nav.navigate("cover") }
                    NavRow(Icons.Filled.Link, IosIndigo, "Card bill mapping", "Which pot pays for which category") { nav.navigate("covermap") }
                    NavRow(Icons.Filled.CurrencyRupee, IosBlueTint, "Enter balances", "What each account and pot holds now") { nav.navigate("balances") }
                    NavRow(Icons.Filled.EventNote, IosRed, "Bills & scheduled", "Reminders, auto-recorded transfers") { nav.navigate("bills") }
                    NavRow(com.kharcha.app.ui.components.AppIcons.account(com.kharcha.app.data.AccountType.BANK), IosIndigo, "Loans & EMIs", "What is left to pay, EMI reminders") { nav.navigate("loans") }
                    NavRow(Icons.Filled.Sms, IosTeal, "Detected from SMS", "Review bank alerts", badge = pending.size.takeIf { it > 0 }?.toString()) { nav.navigate("detected") }
                    NavRow(Icons.Filled.MarkChatUnread, IosRed, "Payment notifications", "UPI, bank and email apps",
                        value = if (alerts.granted) "On" else "Off") { nav.navigate("alerts") }
                    NavRow(Icons.Filled.ContentCopy, IosOrange, "Duplicates", "The same payment reported twice", badge = duplicates.size.takeIf { it > 0 }?.toString()) { nav.navigate("duplicates") }
                    NavRow(Icons.Filled.Link, IosBlueTint, "Match accounts from SMS", "Which account each bank number and debit card is") { nav.navigate("mapaccounts") }
                    NavRow(Icons.Filled.Category, IosOrange, "Categories & budgets", "What you spend on, and how much") { nav.navigate("categories") }
                    NavRow(Icons.Filled.Search, IosGray, "Search transactions", null, last = true) { nav.navigate(Routes.search()) }
                }
            }

            item { SectionTitle("Automation") }
            item {
                ListGroup {
                    SwitchRow(Icons.Filled.Sms, IosGreen, "SMS tracking", "Detect transactions from bank SMS", settings.smsTracking) { on ->
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
                        if (on && !granted) smsLauncher.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
                        else vm.prefs.update { it.copy(smsTracking = on) }
                    }
                    NavRow(Icons.Filled.Sms, IosTeal, "Read past SMS now", "Last 7, 15, 30, 90 or 180 days") { nav.navigate("detected") }
                    SwitchRow(Icons.Filled.AutoMode, IosPurple, "Auto-add SMS transactions", "Recorded straight away; edit any that are wrong", settings.autoAddSms) { on ->
                        vm.prefs.update { it.copy(autoAddSms = on) }
                        if (on) vm.io { vm.repo.addAllWaiting() }
                    }
                    SwitchRow(Icons.Filled.NotificationsActive, IosOrange, "Budget alerts", "At 80% and when a category goes over", settings.budgetAlerts) { on ->
                        val needs = Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        if (on && needs) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        vm.prefs.update { it.copy(budgetAlerts = on) }
                    }
                    SwitchRow(Icons.Filled.NotificationsActive, IosPurple, "Money alerts", "Unusual payments, low balances, renewals, salary", settings.moneyAlerts) { on ->
                        val needs = Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        if (on && needs) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        vm.prefs.update { it.copy(moneyAlerts = on) }
                    }
                    SwitchRow(Icons.Filled.NotificationsActive, IosRed, "Bill reminders", "Notify before bills are due", settings.billReminders, last = true) { on ->
                        val needs = Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        if (on && needs) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else vm.prefs.update { it.copy(billReminders = on) }
                    }
                }
            }

            item { SectionTitle("Preferences") }
            item {
                ListGroup {
                    SwitchRow(Icons.Filled.Fingerprint, IosRed, "App lock", "Fingerprint / face / screen lock", settings.appLock) { on ->
                        onEnableLock(on) { ok -> vm.prefs.update { it.copy(appLock = ok) } }
                    }
                    NavRow(Icons.Filled.DarkMode, IosIndigo, "Appearance", null, value = themeNames[settings.theme.coerceIn(0, 3)].substringBefore(" (")) { dialog = "theme" }
                    NavRow(Icons.Filled.CalendarMonth, IosRed, "Month starts on", "Set to your salary day for budget cycles", value = "Day ${settings.monthStartDay}") { dialog = "startDay" }
                    NavRow(Icons.Filled.CurrencyRupee, IosGreen, "Currency symbol", null, value = settings.currency, last = true) { dialog = "currency" }
                }
            }

            item { SectionTitle("Data") }
            item {
                ListGroup {
                    NavRow(
                        Icons.Filled.Cloud, IosBlueTint, "Sync between phones",
                        if (sync.enabled) when {
                            sync.requests.isNotEmpty() -> "${sync.requests.size} phone${if (sync.requests.size == 1) "" else "s"} asking to join · tap to answer"
                            sync.folderUri != null && sync.joinStatus == com.kharcha.app.sync.JoinStatus.WAITING -> "Waiting for approval"
                            sync.folderUri != null && sync.joinStatus != com.kharcha.app.sync.JoinStatus.MEMBER -> "Not connected"
                            sync.error != null -> "Needs attention"
                            else -> "On" + ((sync.folderName ?: sync.email)?.let { " · $it" } ?: "")
                        }
                        else "Shared folder or Google Drive",
                        badge = sync.requests.size.takeIf { it > 0 }?.toString(),
                    ) { nav.navigate("sync") }
                    ListRow("Data on this phone", icon = Icons.Filled.Lock, iconColor = IosGray, chevron = false,
                        subtitle = if (vm.app.storage.encrypted) "Encrypted with a key only this phone has" else "Not encrypted: this phone couldn't set it up",
                        value = if (vm.app.storage.encrypted) "On" else "Off")
                    NavRow(Icons.Filled.TableChart, IosGreen, "Export to CSV", "Readable by anyone who gets the file") { csvLauncher.launch("kharcha-${LocalDate.now()}.csv") }
                    NavRow(Icons.Filled.Backup, IosBlueTint, "Back up", "Save all data to a file, locked with a password") { dialog = "backup" }
                    NavRow(Icons.Filled.Restore, IosOrange, "Restore from backup", "Replaces current data") { restoreLauncher.launch(arrayOf("application/json", "*/*")) }
                    NavRow(Icons.Filled.DeleteForever, IosRed, "Start fresh", "Erase all transactions and saved SMS", last = true) { dialog = "fresh" }
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
            item {
                ListGroup {
                    NavRow(Icons.Filled.Info, IosGray, "About Kharcha", "Your data stays on your phone and your own Google Drive", value = version, last = true) { dialog = "about" }
                }
            }
        }
    }

    when (dialog) {
        "theme" -> ChoiceDialog("Theme", themeNames, settings.theme, { dialog = "" }) { i ->
            vm.prefs.update { it.copy(theme = i) }
        }
        "startDay" -> ChoiceDialog("Month starts on day", (1..28).map { it.toString() }, settings.monthStartDay - 1, { dialog = "" }) { i ->
            vm.prefs.update { it.copy(monthStartDay = i + 1) }
        }
        "currency" -> {
            var v by remember { mutableStateOf(settings.currency) }
            AlertDialog(
                onDismissRequest = { dialog = "" },
                title = { Text("Currency symbol") },
                text = { OutlinedTextField(v, { if (it.length <= 4) v = it }, singleLine = true) },
                confirmButton = {
                    TextButton(onClick = {
                        val s = v.ifBlank { "₹" }
                        Fmt.currency = s
                        vm.prefs.update { it.copy(currency = s) }
                        dialog = ""
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } },
            )
        }
        "restore" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Restore backup?") },
            text = {
                Text("All current transactions, accounts, categories and bills will be replaced by the backup's contents." +
                    if (sync.enabled) " Sync is on, so newer changes from your other phone will merge back in." else "")
            },
            confirmButton = {
                TextButton(onClick = {
                    val uri = restoreUri
                    dialog = ""
                    if (uri != null) scope.launch {
                        val locked = withContext(Dispatchers.IO) { runCatching { BackupManager.isEncrypted(context, uri) }.getOrDefault(false) }
                        if (locked) dialog = "restorePassword" else restore(uri, null)
                    }
                }) { Text("Restore", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } },
        )
        "fresh" -> FreshDialog(sync.enabled, onDismiss = { dialog = "" }, onBackup = { dialog = "backup" }) {
            dialog = "erasing"
            scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { com.kharcha.app.data.FreshStart.run(vm.app) } }
                dialog = ""
                val problem = r.fold({ it }, { "Nothing was erased: ${it.message}" })
                if (problem == null) nav.navigate("balances") else snackbar.showSnackbar(problem)
            }
        }
        "erasing" -> AlertDialog(onDismissRequest = {}, title = { Text("Erasing…") }, text = { Text("This takes a few seconds.") }, confirmButton = {})
        "backup" -> PasswordDialog(
            "Back up", "Choose a password. Without it nobody can open the file, and that includes you: it can't be recovered. Save it somewhere safe, not next to the backup.",
            confirm = true, action = "Continue", onDismiss = { dialog = "" },
            other = "Save without a password" to { dialog = "plainBackup" },
        ) { pw -> dialog = ""; password = pw; backupLauncher.launch("kharcha-backup-${LocalDate.now()}.kharcha") }
        "plainBackup" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Save without a password?") },
            text = { Text("Anyone who gets the file can read all your transactions and accounts. Only needed to go back to a version before 1.3.") },
            confirmButton = { TextButton(onClick = { dialog = ""; password = null; plainBackupLauncher.launch("kharcha-backup-${LocalDate.now()}.json") }) { Text("Save", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } },
        )
        "restorePassword" -> PasswordDialog("Backup password", "Enter the password this backup was saved with.", confirm = false, action = "Restore", onDismiss = { dialog = "" }) { pw ->
            dialog = ""; restoreUri?.let { restore(it, pw) }
        }
        "about" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Kharcha") },
            text = {
                Text("A personal expense tracker. Transactions are stored on this device, and in a private folder of your own Google Drive if you turn on sync. Use Back up to keep a copy.")
            },
            confirmButton = { TextButton(onClick = { dialog = "" }) { Text("OK") } },
        )
    }
}

private const val ERASE_WORD = "ERASE"

@Composable
private fun FreshDialog(syncOn: Boolean, onDismiss: () -> Unit, onBackup: () -> Unit, onErase: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start fresh?") },
        text = {
            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                Text("Erases every transaction, including ones you typed in, and every SMS and notification saved in Kharcha. All balances become 0 for you to enter again.")
                Text("Keeps accounts, pots, categories, budgets, bills, loans and settings. Your phone's own SMS app isn't touched.")
                if (syncOn) Text("Sync is on: transactions are erased and balances set to 0 on the other phones too.", color = MaterialTheme.colorScheme.error)
                Text("This can't be undone without a backup.")
                TextButton(onClick = onBackup) { Text("Back up first") }
                OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text("Type $ERASE_WORD to confirm") }, singleLine = true)
            }
        },
        confirmButton = {
            val ready = typed.trim().equals(ERASE_WORD, ignoreCase = true)
            TextButton(onClick = onErase, enabled = ready) { Text("Erase", color = if (ready) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PasswordDialog(
    title: String, message: String, confirm: Boolean, action: String, onDismiss: () -> Unit, other: Pair<String, () -> Unit>? = null, onPassword: (String) -> Unit,
) {
    var pw by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val min = com.kharcha.app.security.BackupCrypto.MIN_PASSWORD
    val problem = when {
        !confirm || pw.isEmpty() -> null
        pw.length < min -> "At least $min characters"
        again.isNotEmpty() && again != pw -> "The two don't match"
        else -> null
    }
    val ready = if (confirm) pw.length >= min && pw == again else pw.isNotEmpty()
    val hidden = androidx.compose.ui.text.input.PasswordVisualTransformation()
    val keys = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                Text(message)
                OutlinedTextField(pw, { pw = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = hidden, keyboardOptions = keys)
                if (confirm) OutlinedTextField(again, { again = it }, Modifier.fillMaxWidth(), label = { Text("Same password again") }, singleLine = true, visualTransformation = hidden, keyboardOptions = keys)
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                other?.let { (label, go) -> TextButton(onClick = go) { Text(label) } }
            }
        },
        confirmButton = { TextButton(onClick = { onPassword(pw) }, enabled = ready) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// Apple's system colours for Settings-style icons.
private val IosGreen = Color(0xFF34C759)
private val IosRed = Color(0xFFFF3B30)
private val IosOrange = Color(0xFFFF9500)
private val IosTeal = Color(0xFF30B0C7)
private val IosIndigo = Color(0xFF5856D6)
private val IosPurple = Color(0xFFAF52DE)
private val IosGray = Color(0xFF8E8E93)
private val IosBlueTint = Color(0xFF007AFF)

@Composable
private fun NavRow(
    icon: ImageVector, color: Color, title: String, subtitle: String?, badge: String? = null, value: String? = null,
    last: Boolean = false, onClick: () -> Unit,
) {
    ListRow(
        title, icon = icon, iconColor = color, subtitle = subtitle, value = value, divider = !last, onClick = onClick,
        trailing = badge?.let { b -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(containerColor = IosRed) { Text(b, color = Color.White) }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.padding(start = 4.dp), tint = com.kharcha.app.ui.theme.LocalIos.current.tertiaryLabel)
            }
        } },
    )
}

@Composable
private fun SwitchRow(icon: ImageVector, color: Color, title: String, subtitle: String, checked: Boolean, last: Boolean = false, onChange: (Boolean) -> Unit) {
    ListRow(
        title, icon = icon, iconColor = color, subtitle = subtitle, divider = !last, chevron = false,
        trailing = { Switch(checked, onChange) },
    )
}

@Composable
private fun ChoiceDialog(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn {
                items(options.size) { i ->
                    // iOS picker list: the chosen option gets a blue checkmark.
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(i); onDismiss() }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(options[i], style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (i == selected) Icon(Icons.Filled.Check, "Selected", tint = MaterialTheme.colorScheme.primary)
                    }
                    if (i < options.size - 1) com.kharcha.app.ui.ios.Separator(start = 0.dp)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
