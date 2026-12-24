package com.kharcha.app.ui.screens

import com.kharcha.app.ui.Lookup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import com.kharcha.app.ui.ios.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import com.kharcha.app.ui.ios.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.TxnType
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.Routes
import com.kharcha.app.ui.components.EmptyState
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.TxnRow
import com.kharcha.app.util.Fmt

/** Search + filter. [catFilter] = category id, -1 = uncategorised, 0 = any. */
@Composable
fun SearchScreen(vm: MainViewModel, nav: NavHostController, catFilter: Long, accFilter: Long, periodOnly: Boolean) {
    val all by vm.allTxns.collectAsStateWithLifecycle()
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf<TxnType?>(null) }
    var cat by rememberSaveable { mutableStateOf(catFilter) }
    var acc by rememberSaveable { mutableStateOf(accFilter) }
    var thisPeriod by rememberSaveable { mutableStateOf(periodOnly) }

    val q = query.trim()
    val results = remember(all, q, type, cat, acc, thisPeriod, period, lookup) { all.filter { t ->
        (type == null || t.type == type) &&
            (cat == 0L || (cat == -1L && t.categoryId == null && t.type != TxnType.TRANSFER) || t.categoryId == cat || t.subCategoryId == cat) &&
            (acc == 0L || t.accountId == acc || t.toAccountId == acc) &&
            (!thisPeriod || (t.timestamp >= period.startMillis && t.timestamp < period.endMillis)) &&
            (q.isEmpty() || listOfNotNull(
                t.merchant, t.note, t.tags, Fmt.plain(t.amount),
                t.categoryId?.let { lookup.cats[it]?.name }, t.subCategoryId?.let { lookup.cats[it]?.name },
                lookup.accs[t.accountId]?.name,
            ).any { it.contains(q, ignoreCase = true) })
    } }
    val catName = when (cat) { 0L -> null; -1L -> "Uncategorised"; else -> lookup.cats[cat]?.name }

    ScreenScaffold(title = catName ?: "Search", onBack = { nav.popBackStack() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                OutlinedTextField(
                    query, { query = it },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    placeholder = { Text("Merchant, note, tag, amount…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(thisPeriod, { thisPeriod = !thisPeriod }, { Text(if (thisPeriod) period.label() else "All time") }) }
                    items(TxnType.entries) { t ->
                        FilterChip(type == t, { type = if (type == t) null else t }, { Text(t.name.lowercase().replaceFirstChar { it.uppercase() }) })
                    }
                    if (catName != null) item {
                        InputChip(true, { cat = 0 }, { Text(catName) }, trailingIcon = { Icon(Icons.Filled.Close, "Clear") })
                    }
                    if (acc != 0L) item {
                        InputChip(true, { acc = 0 }, { Text(lookup.accs[acc]?.name ?: "Account") }, trailingIcon = { Icon(Icons.Filled.Close, "Clear") })
                    }
                }
            }
            item {
                val exp = results.filter { it.type == TxnType.EXPENSE }.sumOf { it.amount }
                val inc = results.filter { it.type == TxnType.INCOME }.sumOf { it.amount }
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text("${results.size} result(s)", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    if (exp > 0) Text("Spent ${Fmt.money(exp)}  ", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    if (inc > 0) Text("In ${Fmt.money(inc)}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
            if (results.isEmpty()) item { EmptyState(Icons.Filled.Search, "No matches", "Try a different search or remove filters.") }
            items(Lookup.fold(results), key = { it.first.id }) { (t, folded) ->
                TxnRow(t, lookup.cats, lookup.accs, onClick = { nav.navigate(Routes.txn(id = t.id)) }, showDate = true, owner = lookup.ownerTag(t),
                    paidBack = lookup.paidBack(t), folded = folded)
            }
        }
    }
}
