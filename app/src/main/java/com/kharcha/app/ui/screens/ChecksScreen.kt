package com.kharcha.app.ui.screens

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.EmptyState
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.ui.theme.AppColors
import com.kharcha.app.util.Fmt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import com.kharcha.app.money.Finding
import com.kharcha.app.money.Unusual

/** Payments that look wrong: charged twice, unusually large, someone new, a refund that is late. */
@Composable
fun ChecksScreen(vm: MainViewModel, nav: NavHostController) {
    val money by vm.money.collectAsStateWithLifecycle()
    ScreenScaffold(title = "Worth checking", onBack = { nav.popBackStack() }) { pad ->
        val list = money?.findings ?: return@ScreenScaffold
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (list.isEmpty()) item {
                EmptyState(Icons.Filled.Check, "Nothing looks wrong", "Payments from the last ${Unusual.SHOW_DAYS} days that look like a double charge, are unusually large or go to someone new are listed here.")
            }
            items(list, key = { it.id }) { f ->
                SectionCard {
                    Text(f.title, style = MaterialTheme.typography.titleMedium)
                    Text("${f.detail} (${Fmt.date(f.txn.timestamp)})", style = MaterialTheme.typography.bodyMedium)
                    if (f.kind == Finding.Kind.DOUBLE) Text("Two separate payments were reported. If only one was meant, ask the shop or your bank for the other back.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row {
                        TextButton(onClick = { nav.navigate(Routes.txn(id = f.txn.id)) }) { Text("Open") }
                        TextButton(onClick = { vm.app.moneyPrefs.dismiss(f.id) }) { Text(if (f.kind == Finding.Kind.REFUND_LATE) "Stop reminding" else "It's fine") }
                    }
                }
            }
        }
    }
}
