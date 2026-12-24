package com.kharcha.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import com.kharcha.app.ui.ios.AlertDialog
import com.kharcha.app.ui.ios.Button
import androidx.compose.material3.MaterialTheme
import com.kharcha.app.ui.ios.OutlinedButton
import com.kharcha.app.ui.ios.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.Person
import com.kharcha.app.data.Repository
import com.kharcha.app.data.TxnType
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.components.PersonDot
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.util.Fmt

@Composable
fun HouseholdScreen(vm: MainViewModel, nav: NavHostController) {
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val txns by vm.householdTxns.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val sync by vm.app.syncState.ui.collectAsStateWithLifecycle()

    val me = lookup.me
    val mine = lookup.peopleById[me]
    var name by remember(mine?.name) { mutableStateOf(mine?.name.orEmpty()) }
    var color by remember(mine?.color) { mutableStateOf(mine?.color ?: Repository.PERSON_COLORS[0]) }
    var adopting by remember { mutableStateOf<Person?>(null) }
    val spentBy = remember(txns) { txns.filter { it.type == TxnType.EXPENSE }.groupBy { it.owner }.mapValues { (_, l) -> l.sumOf { it.amount } } }

    fun save() = vm.io { vm.repo.savePerson(Person(me, name.trim(), color)) }

    ScreenScaffold(title = "Household", onBack = { nav.popBackStack() }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard {
                Text("About you", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Your partner sees this name next to the transactions you add.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    name, { if (it.length <= 20) name = it }, label = { Text("Your name") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Repository.PERSON_COLORS.forEach { c ->
                        Box2(c, selected = c == color) { color = c }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = { save() }, enabled = name.trim() != mine?.name.orEmpty() || color != mine?.color) { Text("Save") }
            }

            SectionTitle("Members · ${period.label()}")
            if (lookup.people.size <= 1) {
                SectionCard {
                    Text("Just you so far", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "To share expenses with your partner:\n" +
                            "1. Install the same app on their phone.\n" +
                            "2. On both phones open More → Sync between phones and use the same shared Drive folder (works with different Google accounts).\n" +
                            "3. Set each person's name here.\n\n" +
                            "Home, Insights and Budgets then get a Together / Me / Partner switch, so you can look at " +
                            "everything combined or each person separately.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = { nav.navigate("sync") }) { Text(if (sync.enabled) "Sync is on" else "Set up sync") }
                }
            } else {
                SectionCard {
                    lookup.people.sortedBy { if (it.uid == me) 0 else 1 }.forEach { p ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            PersonDot(lookup.initialName(p.uid), p.color, 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(lookup.nameOf(p.uid) + if (p.uid == me) " (this phone)" else "", fontWeight = FontWeight.Medium)
                                Text(
                                    "Spent ${Fmt.money(spentBy[p.uid] ?: 0.0)} this month",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (p.uid != me) TextButton(onClick = { adopting = p }) { Text("This is me") }
                        }
                    }
                }
                Text(
                    "Tip: new phone? Open the app there, connect Google Drive, then tap “This is me” next to your name so your old transactions stay yours.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    adopting?.let { p ->
        AlertDialog(
            onDismissRequest = { adopting = null },
            title = { Text("Use ${lookup.nameOf(p.uid)} on this phone?") },
            text = { Text("New transactions here will be added as ${lookup.nameOf(p.uid)}. Use this only when this is your own new phone.") },
            confirmButton = {
                TextButton(onClick = {
                    val previous = vm.prefs.personId
                    vm.prefs.adoptPerson(p.uid)
                    vm.setScope("")
                    vm.io { vm.repo.switchSelf(p.uid, previous) }
                    adopting = null
                }) { Text("Yes, that's me") }
            },
            dismissButton = { TextButton(onClick = { adopting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Box2(color: Long, selected: Boolean, onClick: () -> Unit) {
    val ring = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent
    Row(
        Modifier.size(34.dp).clip(CircleShape).border(2.dp, ring, CircleShape).padding(4.dp)
            .clip(CircleShape).background(Color(color)).clickable(onClick = onClick),
    ) {}
}
