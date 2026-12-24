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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.PendingSms
import com.kharcha.app.data.Repository
import com.kharcha.app.data.Txn
import com.kharcha.app.data.isApp
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.EmptyState
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.TxnRow
import com.kharcha.app.ui.ios.Button
import com.kharcha.app.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun PendingSms.source() = if (isApp) "notification" else "SMS"

/** Payments reported more than once: the doubtful ones to decide on, and the ones the app has already merged. */
@Composable
fun DuplicatesScreen(vm: MainViewModel, nav: NavHostController) {
    val pairs by vm.duplicates.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val changes by vm.repo.notes.changes.collectAsStateWithLifecycle()
    var merged by remember { mutableStateOf<List<Repository.AutoMerged>>(emptyList()) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(changes, pairs) {
        merged = withContext(Dispatchers.IO) { vm.repo.autoMerged(System.currentTimeMillis() - 90L * 24 * 3600 * 1000) }
    }

    @Composable
    fun Entry(t: Txn) {
        TxnRow(t, lookup.cats, lookup.accs, onClick = { nav.navigate(Routes.txn(id = t.id)) }, paidBack = lookup.paidBack(t))
        Text(
            Fmt.date(t.timestamp) + " · " + if (t.source == "SMS") "from a bank alert" else "added by hand",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 66.dp, bottom = 6.dp),
        )
    }

    ScreenScaffold(title = "Duplicates", onBack = { nav.popBackStack() }, snackbar = snackbar) { pad ->
        LazyColumn(
            Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (pairs.isEmpty() && merged.isEmpty()) item {
                EmptyState(Icons.Filled.Check, "No duplicates", "When a payment is reported twice, by SMS and by your UPI app for example, it is counted once and listed here.")
            }
            if (pairs.isNotEmpty()) item {
                Text("Are these the same payment?", style = MaterialTheme.typography.titleMedium)
                Text("Both are counted until you decide.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(pairs, key = { "p${it.first.id}-${it.second.id}" }) { (a, b) ->
                SectionCard {
                    Entry(a); Entry(b)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.repo.keepBoth(a, b) }, modifier = Modifier.weight(1f)) { Text("Keep both") }
                        Button(
                            onClick = {
                                scope.launch {
                                    val err = withContext(Dispatchers.IO) { vm.repo.mergeTxns(a, b) }
                                    snackbar.showSnackbar(err ?: "Merged into one")
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Same, merge") }
                    }
                }
            }
            if (merged.isNotEmpty()) item {
                Spacer(Modifier.height(6.dp))
                Text("Counted once", style = MaterialTheme.typography.titleMedium)
                Text("Reported more than once in the last 90 days. Open one to see every alert, or to undo the merge.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(merged, key = { "m${it.alert.id}" }) { m ->
                SectionCard {
                    Column(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.txn(id = m.txn.id)) }) {
                        TxnRow(m.txn, lookup.cats, lookup.accs, onClick = { nav.navigate(Routes.txn(id = m.txn.id)) }, paidBack = lookup.paidBack(m.txn))
                        Text(
                            "${Fmt.date(m.txn.timestamp)} · also reported by ${m.alert.source()} from ${m.alert.sender}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 66.dp, bottom = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
