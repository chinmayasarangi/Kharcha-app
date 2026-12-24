package com.kharcha.app.ui.screens

import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.provider.Settings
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.alerts.AppKind
import com.kharcha.app.alerts.PaymentApp
import com.kharcha.app.alerts.PaymentApps
import com.kharcha.app.alerts.PaymentListener
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.ios.Button
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reads payment notifications from UPI, bank and email apps, for payments the bank sends no SMS about. */
@Composable
fun PaymentAlertsScreen(vm: MainViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val prefs = vm.app.alertPrefs
    val state by prefs.ui.collectAsStateWithLifecycle()
    val sync by vm.app.syncState.ui.collectAsStateWithLifecycle()
    var apps by remember { mutableStateOf<List<PaymentApp>>(emptyList()) }
    var showAll by remember { mutableStateOf(false) }
    var askShare by remember { mutableStateOf(false) }
    var askForget by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { PaymentApps.installed(context) } }

    fun openSettings() {
        val me = ComponentName(context, PaymentListener::class.java).flattenToString()
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, me)
        // Straight to Kharcha's own switch where the phone supports it, otherwise the list of apps.
        val ok = Build.VERSION.SDK_INT >= 30 && runCatching { context.startActivity(detail) }.isSuccess
        if (!ok) runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            .onFailure { scope.launch { snackbar.showSnackbar("Open Settings and search for \"notification access\"") } }
    }

    if (askShare) AlertDialog(
        onDismissRequest = { askShare = false },
        title = { Text("Include these payments in sync?") },
        text = { Text("The amount, name, date and category of payments found in notifications will be uploaded to your sync folder and shown on the other phones. What has been shared can't be called back.") },
        confirmButton = { TextButton(onClick = {
            askShare = false
            prefs.setShare(true)
            vm.io { vm.repo.releaseAppTxns() }
        }) { Text("Include") } },
        dismissButton = { TextButton(onClick = { askShare = false }) { Text("Keep on this phone") } },
    )
    if (askForget) AlertDialog(
        onDismissRequest = { askForget = false },
        title = { Text("Delete saved notification text?") },
        text = { Text("Your transactions stay. Only the text each one was read from is deleted.") },
        confirmButton = { TextButton(onClick = {
            askForget = false
            vm.io { vm.repo.db.pending().forgetAppText() }
            scope.launch { snackbar.showSnackbar("Deleted") }
        }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { askForget = false }) { Text("Cancel") } },
    )

    ScreenScaffold(title = "Payment notifications", onBack = { nav.popBackStack() }, snackbar = snackbar) { pad ->
        val (known, others) = apps.partition { PaymentApps.find(it.pkg) != null }
        val picked = others.filter { state.reads(it.pkg) }
        LazyColumn(
            Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SectionCard {
                    Text(
                        "Banks may stop sending SMS for payments of ₹500 or less from January 2027. Kharcha can record them from the " +
                            "notifications of your UPI, bank and email apps instead. A payment that also came by SMS is counted once.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Android's permission covers every app's notifications. Kharcha only reads the apps switched on below, on this phone, " +
                            "and keeps only the text of completed payments. The text is never sent anywhere.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    if (state.granted) {
                        Text("Notification access is on", style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = ::openSettings) { Text("Change in phone settings") }
                    } else {
                        Button(onClick = ::openSettings, modifier = Modifier.fillMaxWidth()) { Text("Give notification access") }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "If the switch is greyed out: phone Settings → Apps → Kharcha → ⋮ → Allow restricted settings, then try again.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.lost) TextButton(onClick = prefs::dismissLost) { Text("I turned it off, don't remind me") }
                    }
                }
            }
            for ((kind, title, note) in listOf(
                Triple(AppKind.UPI, "UPI apps", "Many only notify when you receive money. Payments you make then come from your bank's app or email."),
                Triple(AppKind.BANK, "Bank apps", ""),
                Triple(AppKind.MAIL, "Email apps", "Only alerts from banks. One that doesn't name an account you have added waits under Detected for your OK, as emails can be faked."),
            )) {
                val list = known.filter { it.kind == kind }
                if (list.isNotEmpty()) item(key = kind.name) { AppCard(title, note, list, state::reads, prefs::setApp) }
            }
            item(key = "others") {
                AppCard(
                    "Other apps", if (picked.isEmpty() && !showAll) "None. Add your bank or UPI app if it isn't listed above." else "",
                    if (showAll) others else picked, state::reads, prefs::setApp,
                )
                TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show fewer" else "Choose another app") }
            }
            if (sync.enabled) item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Include in sync", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (state.shareInSync) "Payments found in notifications go to your synced phones. The text never does."
                                else "Payments found only in notifications, and names learned from them, stay on this phone. Payments that also came by SMS sync as before.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = state.shareInSync, onCheckedChange = { on -> if (on) askShare = true else prefs.setShare(false) })
                    }
                }
            }
            item { OutlinedButton(onClick = { askForget = true }, modifier = Modifier.fillMaxWidth()) { Text("Delete saved notification text") } }
        }
    }
}

@Composable
private fun AppCard(title: String, note: String, apps: List<PaymentApp>, reads: (String) -> Boolean, set: (String, Boolean) -> Unit) = SectionCard {
    Text(title, style = MaterialTheme.typography.titleSmall)
    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    apps.forEach { a ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(a.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = reads(a.pkg), onCheckedChange = { set(a.pkg, it) })
        }
    }
}
