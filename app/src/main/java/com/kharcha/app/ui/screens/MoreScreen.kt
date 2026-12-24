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
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.AutoMode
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

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let { run("Exported to CSV") { BackupManager.exportCsv(context, vm.repo.db, it) } }
    }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { run("Backup saved") { BackupManager.exportJson(context, vm.repo.db, it, vm.repo.notes.filledFromApps()) } }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { restoreUri = uri; dialog = "restore" }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.prefs.update { it.copy(billReminders = granted) }
    }
    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        vm.prefs.update { it.copy(smsTracking = res[Manifest.permission.RECEIVE_SMS] == true) }
    }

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
                    NavRow(Icons.Filled.EventNote, IosRed, "Bills & scheduled", "Reminders, auto-recorded transfers") { nav.navigate("bills") }
                    NavRow(com.kharcha.app.ui.components.AppIcons.account(com.kharcha.app.data.AccountType.BANK), IosIndigo, "Loans & EMIs", "What is left to pay, EMI reminders") { nav.navigate("loans") }
                    NavRow(Icons.Filled.Sms, IosTeal, "Detected from SMS", "Review bank alerts", badge = pending.size.takeIf { it > 0 }?.toString()) { nav.navigate("detected") }
                    NavRow(Icons.Filled.MarkChatUnread, IosRed, "Payment notifications", "UPI, bank and email apps",
                        value = if (alerts.granted) "On" else "Off") { nav.navigate("alerts") }
                    NavRow(Icons.Filled.ContentCopy, IosOrange, "Duplicates", "The same payment reported twice", badge = duplicates.size.takeIf { it > 0 }?.toString()) { nav.navigate("duplicates") }
                    NavRow(Icons.Filled.Link, IosBlueTint, "Match accounts from SMS", "Tell the app which account each bank number is") { nav.navigate("mapaccounts") }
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
                    NavRow(Icons.Filled.TableChart, IosGreen, "Export to CSV", "Open in Excel / Google Sheets") { csvLauncher.launch("kharcha-${LocalDate.now()}.csv") }
                    NavRow(Icons.Filled.Backup, IosBlueTint, "Back up", "Save all data to a file (e.g. Google Drive)") { backupLauncher.launch("kharcha-backup-${LocalDate.now()}.json") }
                    NavRow(Icons.Filled.Restore, IosOrange, "Restore from backup", "Replaces current data", last = true) { restoreLauncher.launch(arrayOf("application/json", "*/*")) }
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
                    if (uri != null) run("Backup restored") { BackupManager.importJson(context, vm.repo.db, uri, vm.prefs.personId, vm.repo.notes::setFilledFromApps) }
                }) { Text("Restore", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } },
        )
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
