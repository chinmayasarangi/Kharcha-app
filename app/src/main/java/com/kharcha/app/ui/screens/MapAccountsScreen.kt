package com.kharcha.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Telephony
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Repository
import com.kharcha.app.sms.AccountScan
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.components.Dropdown
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.ios.Button
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val SCAN_DAYS = 365

/**
 * Finds the account and card numbers in the user's bank SMS and lets them say which app account each belongs to.
 * The numbers then match future SMS (and old ones, when scanned) to the right account.
 */
@Composable
fun MapAccountsScreen(vm: MainViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<List<AccountScan.Found>?>(null) }
    var scanning by remember { mutableStateOf(false) }
    val picks = remember { mutableStateMapOf<String, String>() }

    fun show(list: List<AccountScan.Found>) {
        val now = vm.accounts.value
        val todo = AccountScan.unmapped(list, now)
        picks.clear(); picks.putAll(AccountScan.suggest(todo, now))
        found = todo
        scope.launch { snackbar.showSnackbar(if (todo.isEmpty()) "No new account numbers found" else "${todo.size} number(s) found") }
    }

    fun scanInbox() {
        scanning = true
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching {
                    val since = System.currentTimeMillis() - SCAN_DAYS * 24L * 3600 * 1000
                    val msgs = ArrayList<AccountScan.Msg>()
                    context.contentResolver.query(
                        Uri.parse("content://sms/inbox"), arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                        "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()), null,
                    )?.use { c -> while (c.moveToNext()) msgs += AccountScan.Msg(c.getString(0) ?: "", c.getString(1) ?: "", c.getLong(2)) }
                    AccountScan.toMatch(msgs)
                }.getOrNull()
            }
            scanning = false
            if (list == null) snackbar.showSnackbar("Couldn't read SMS") else show(list)
        }
    }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) scanInbox()
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scanInbox() else scope.launch { snackbar.showSnackbar("SMS permission is needed to read your bank messages") }
    }
    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scanning = true
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                    val since = System.currentTimeMillis() - SCAN_DAYS * 24L * 3600 * 1000
                    AccountScan.toMatch(AccountScan.parseBackup(text, since))
                }.getOrNull()
            }
            scanning = false
            if (list == null) snackbar.showSnackbar("That doesn't look like an SMS backup file") else show(list)
        }
    }

    ScreenScaffold(title = "Match accounts from SMS", onBack = { nav.popBackStack() }, snackbar = snackbar) { pad ->
        LazyColumn(
            Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                SectionCard {
                    Text(
                        "Your bank SMS carry the last digits of each account, credit card and debit card. Tell the app which of its accounts each number is, " +
                            "and every SMS after that goes to the right account. Only the last 4 digits are kept, on this phone.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) scanInbox()
                            else permLauncher.launch(Manifest.permission.READ_SMS)
                        },
                        enabled = !scanning, modifier = Modifier.fillMaxWidth(),
                    ) { Text("Scan my SMS (last year)") }
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.material3.TextButton(onClick = { fileLauncher.launch(arrayOf("*/*")) }, enabled = !scanning) {
                        Text("Or open an SMS backup file")
                    }
                }
            }
            val list = found
            if (scanning) item { Text("Reading messages…", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (list != null && list.isNotEmpty()) {
                items(list, key = { it.key }) { f ->
                    val options = listOf("") + AccountScan.candidates(f, accounts).map { it.uid } +
                        accounts.filter { a -> !a.archived && a.parentUid.isEmpty() && a.last4.isEmpty() && AccountScan.candidates(f, accounts).none { it.uid == a.uid } && a.type == AccountScan.typeFor(f.kind) }.map { it.uid } +
                        (if (f.kind == AccountScan.Kind.DEBIT_CARD) accounts.filter { a -> !a.archived && a.parentUid.isEmpty() && a.type == AccountType.BANK }.map { it.uid } else emptyList()) +
                        Repository.NEW
                    SectionCard {
                        Text("${f.bank} ${f.kind.label} ••${f.last4}", style = MaterialTheme.typography.titleSmall)
                        Text("${f.count} message${if (f.count == 1) "" else "s"} · last " + Instant.ofEpochMilli(f.last).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy")),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Dropdown(if (f.kind == AccountScan.Kind.DEBIT_CARD) "Takes money from" else "This is", options.distinct(), picks[f.key] ?: "",
                            { v -> when (v) { "" -> "Not one of mine (skip)"; Repository.NEW -> "Add as a new account"; else -> accounts.first { it.uid == v }.name } },
                            { picks[f.key] = it })
                    }
                }
                item {
                    val n = list.count { !picks[it.key].isNullOrEmpty() }
                    Button(
                        onClick = {
                            val chosen = list.filter { !picks[it.key].isNullOrEmpty() }.map {
                                Repository.AccountPick(it.bank, it.kind == AccountScan.Kind.CARD, it.last4, picks[it.key]!!, it.kind == AccountScan.Kind.DEBIT_CARD)
                            }
                            vm.io { vm.repo.mapAccounts(chosen) }
                            found = null
                            scope.launch { snackbar.showSnackbar("${chosen.size} account(s) matched") }
                        },
                        enabled = n > 0, modifier = Modifier.fillMaxWidth(),
                    ) { Text("Save $n match" + if (n == 1) "" else "es") }
                }
            }
        }
    }
}
