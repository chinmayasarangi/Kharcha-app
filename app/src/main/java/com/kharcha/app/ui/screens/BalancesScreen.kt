package com.kharcha.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.AccountBalance
import com.kharcha.app.data.AccountType
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.components.AmountField
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.parseAmount
import com.kharcha.app.ui.ios.Button
import com.kharcha.app.util.Fmt

/** Every account and pot on one page, to type in what each holds now. */
@Composable
fun BalancesScreen(vm: MainViewModel, nav: NavHostController) {
    val balances by vm.balances.collectAsStateWithLifecycle()
    // Only what the user has typed and isn't saved yet, by account id. Everything else shows the current balance.
    val typed = remember { mutableStateMapOf<Long, String>() }
    val live = balances.filter { !it.account.archived }
    val uids = live.map { it.account.uid }.toSet()
    val (cards, others) = live.partition { it.account.type == AccountType.CREDIT_CARD }
    val tops = others.filter { it.account.parentUid.isEmpty() || it.account.parentUid !in uids }

    fun amount(b: AccountBalance): Double {
        val v = typed[b.account.id]?.let(::parseAmount) ?: return b.balance
        return if (b.account.type == AccountType.CREDIT_CARD) -v else v
    }

    fun save() {
        val now = typed.toMap()
        val amounts = live.filter { b -> now[b.account.id]?.let(::parseAmount) != null }.associate { it.account.id to amount(it) }
        if (amounts.isNotEmpty()) vm.io {
            vm.repo.setBalances(amounts)
            amounts.keys.forEach { if (typed[it] == now[it]) typed.remove(it) }
        }
    }
    // Also when the user goes to their bank's app to look a balance up.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { save() }
    fun leave() { save(); nav.popBackStack() }
    BackHandler { leave() }

    @Composable
    fun Field(b: AccountBalance, label: String, modifier: Modifier = Modifier.padding(top = 8.dp)) {
        val shown = if (b.account.type == AccountType.CREDIT_CARD) -b.balance else b.balance
        AmountField(typed[b.account.id] ?: if (kotlin.math.abs(shown) < 0.005) "" else Fmt.plain(shown), { typed[b.account.id] = it }, label, modifier)
    }

    ScreenScaffold(title = "Enter balances", onBack = { leave() }) { pad ->
        LazyColumn(
            Modifier.padding(pad).imePadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text("Type what each account holds right now. It is saved when you leave this page, and payments after that are counted on top.",
                    Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(tops, key = { it.account.id }) { b ->
                val pots = others.filter { it.account.parentUid.isNotEmpty() && it.account.parentUid == b.account.uid }
                SectionCard {
                    if (pots.isEmpty()) Field(b, b.account.name, Modifier) else {
                        Text(b.account.name, style = MaterialTheme.typography.titleMedium)
                        pots.forEach { Field(it, it.account.name) }
                        Field(b, "Rest of the account (not in a pot)")
                        Text("Together ${Fmt.money(amount(b) + pots.sumOf { amount(it) })}. This should match your bank.",
                            Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (cards.isNotEmpty()) item {
                SectionCard {
                    Text("Credit cards: what you owe now", style = MaterialTheme.typography.titleMedium)
                    cards.forEach { Field(it, it.account.name) }
                }
            }
            item { Button(onClick = { leave() }, modifier = Modifier.fillMaxWidth()) { Text("Save balances") } }
        }
    }
}
