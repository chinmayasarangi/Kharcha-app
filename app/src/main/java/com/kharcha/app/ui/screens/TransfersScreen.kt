package com.kharcha.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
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

/** Asks about a payment and an income of the same amount that may be one transfer between the user's own accounts. */
@Composable
fun TransfersScreen(vm: MainViewModel, nav: NavHostController) {
    val pairs by vm.transfers.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    ScreenScaffold(title = "Possible transfers", onBack = { nav.popBackStack() }, snackbar = snackbar) { pad ->
        LazyColumn(
            Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (pairs.isEmpty()) item { EmptyState(Icons.Filled.Check, "Nothing to decide", "Transfers between your own accounts are recorded as one entry.") }
            else item {
                Text("Is this a transfer between your accounts?", style = MaterialTheme.typography.titleMedium)
                Text("Until you decide, they count as spending and income.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(pairs, key = { "${it.first.id}-${it.second.id}" }) { (out, into) ->
                SectionCard {
                    for (t in listOf(out, into)) {
                        TxnRow(t, lookup.cats, lookup.accs, onClick = { nav.navigate(Routes.txn(id = t.id)) }, paidBack = lookup.paidBack(t))
                        Text(Fmt.date(t.timestamp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 66.dp, bottom = 6.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.repo.notTransfer(out, into) }, modifier = Modifier.weight(1f)) { Text("No") }
                        Button(
                            onClick = {
                                scope.launch {
                                    val err = withContext(Dispatchers.IO) { vm.repo.joinTransfer(out, into).also { com.kharcha.app.money.CoverMoves.check(vm.app) } }
                                    snackbar.showSnackbar(err ?: "Recorded as one transfer")
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Yes, transfer") }
                    }
                }
            }
        }
    }
}
