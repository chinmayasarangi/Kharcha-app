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
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import com.kharcha.app.data.AccountType
import com.kharcha.app.money.Money
import com.kharcha.app.money.Planned
import com.kharcha.app.ui.ios.OutlinedButton
import com.kharcha.app.ui.ios.Switch
import com.kharcha.app.work.MoneyAlerts
import java.time.LocalDate

/** Safe to spend, how it is worked out, and where the money is heading over the next weeks. */
@Composable
fun ForecastScreen(vm: MainViewModel, nav: NavHostController) {
    val money by vm.money.collectAsStateWithLifecycle()
    var choosing by remember { mutableStateOf(false) }
    ScreenScaffold(title = "Safe to spend", onBack = { nav.popBackStack() }) { pad ->
        val m = money ?: return@ScreenScaffold
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { SafeSum(m) }
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Accounts counted", style = MaterialTheme.typography.titleSmall)
                            Text(m.books.live.filter { it.id in m.safe.counted }.joinToString { it.name }.ifEmpty { "None" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { choosing = !choosing }) { Text(if (choosing) "Done" else "Change") }
                    }
                    if (choosing) m.books.live.filter { it.type != AccountType.CREDIT_CARD }.forEach { a ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(a.name, style = MaterialTheme.typography.bodyLarge)
                                Text(Fmt.money(m.books.balances[a.id] ?: 0.0), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = a.id in m.safe.counted, onCheckedChange = { on ->
                                val now = m.books.live.filter { it.id in m.safe.counted }.map { it.uid }.toSet()
                                vm.app.moneyPrefs.update { it.copy(counted = if (on) now + a.uid else now - a.uid) }
                            })
                        }
                    }
                }
            }
            item { SectionTitle("Next ${m.outlook.days.size} days") }
            m.outlook.shortfalls.forEach { s ->
                item(key = "short${s.account.id}") {
                    SectionCard {
                        Text(if (s.certain) "${s.account.name} may run short" else "${s.account.name} could run low", style = MaterialTheme.typography.titleMedium, color = AppColors.expense)
                        Text(MoneyAlerts.shortText(s) + if (s.certain) "" else " This includes your usual everyday spending.", style = MaterialTheme.typography.bodyMedium)
                        s.moveFrom?.let { from ->
                            TextButton(onClick = { nav.navigate(Routes.txn(type = "TRANSFER", account = from.id, to = s.account.id, amount = Math.ceil(s.short))) }) { Text("Record a transfer from ${from.name}") }
                            Text("Move the money in your bank's app first. Kharcha only records it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item {
                SectionCard {
                    Text("Bank accounts and cash together", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BalanceLine(m.outlook.total)
                    Row(Modifier.fillMaxWidth()) {
                        Text("Today\n${Fmt.money(Math.rint(m.outlook.total.first()))}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Text("${Fmt.date(m.outlook.days.last())}\n${Fmt.money(Math.rint(m.outlook.total.last()))}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (m.outlook.everyday >= 1) Text("Includes everyday spending of about ${Fmt.money(Math.rint(m.outlook.everyday))} a day, from your last 60 days. An estimate, not a promise.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (m.outlook.unknown.isNotEmpty()) item {
                SectionCard {
                    Text("Not in the forecast: ${m.outlook.unknown.joinToString { it.name }}", style = MaterialTheme.typography.titleSmall)
                    Text("The balance is below zero in Kharcha, so it can't be right. Set the opening balance to include it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { nav.navigate(Routes.account(m.outlook.unknown.first().id)) }) { Text("Open ${m.outlook.unknown.first().name}") }
                }
            }
            if (m.outlook.notEntered.isNotEmpty()) item {
                SectionCard {
                    Text("No balance yet: ${m.outlook.notEntered.joinToString { it.name }}", style = MaterialTheme.typography.titleSmall)
                    Text("Payments are due from here, but no balance has been entered. It joins the forecast once you enter one.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { nav.navigate("balances") }) { Text("Enter balances") }
                }
            }
            if (m.outlook.low.isNotEmpty()) item {
                SectionCard {
                    Text("Lowest point", style = MaterialTheme.typography.titleSmall)
                    m.outlook.low.forEach { (a, p) -> Line("${a.name} · ${Fmt.date(p.first)}", Fmt.money(Math.rint(p.second)), p.second < 0) }
                }
            }
            if (m.outlook.planned.isNotEmpty()) item {
                SectionCard {
                    Text("What is coming", style = MaterialTheme.typography.titleSmall)
                    m.outlook.planned.forEach { PlannedLine(it) }
                }
            }
        }
    }
}

@Composable
private fun SafeSum(m: Money) = SectionCard {
    val s = m.safe
    val out = s.upcoming.filter { it.from in s.counted }
    val inn = s.upcoming.filter { it.from !in s.counted }
    val end = if (s.untilSalary) "salary day, ${Fmt.date(s.until)}" else Fmt.date(s.until)
    if (m.books.nothingEntered) {
        Text("Enter your balances first", style = MaterialTheme.typography.headlineSmall)
        Text("No account has a balance yet, so what is safe to spend can't be worked out. Go to More, then Enter balances.", style = MaterialTheme.typography.bodyMedium)
    } else if (s.wrong.isNotEmpty()) {
        Text("Check your balances first", style = MaterialTheme.typography.headlineSmall)
        Text("${s.wrong.joinToString { it.name }} ${if (s.wrong.size == 1) "is" else "are"} below zero in Kharcha, so what is safe to spend can't be worked out. Correct the opening balance under Accounts, or leave the account out below.", style = MaterialTheme.typography.bodyMedium)
    } else if (s.total > 0) {
        Text("${Fmt.money(s.perDay)} a day", style = MaterialTheme.typography.headlineLarge, color = AppColors.income)
        Text("${Fmt.money(Math.floor(s.total))} for ${s.days} day${if (s.days == 1) "" else "s"}, until $end", style = MaterialTheme.typography.bodyMedium)
    } else {
        Text("Nothing spare", style = MaterialTheme.typography.headlineMedium, color = AppColors.expense)
        Text("What is planned before $end needs ${Fmt.money(Math.ceil(-s.total))} more than the counted accounts hold.", style = MaterialTheme.typography.bodyMedium)
    }
    Spacer(Modifier.height(10.dp))
    Line("In the counted accounts", Fmt.money(s.available), s.available < 0)
    out.forEach { PlannedLine(it) }
    inn.forEach { PlannedLine(it) }
    if (s.setAside > 0) Text("Not counted: ${Fmt.money(s.setAside)} in pots and other accounts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (inn.isNotEmpty()) Text("Money that comes in later doesn't cover what is due before it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("This is only as right as your account balances.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Line(label: String, value: String, bad: Boolean = false) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = if (bad) AppColors.expense else MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun PlannedLine(p: Planned) {
    val sign = if (p.from == null) "+" else if (p.to == null || p.kind == Planned.Kind.CARD) "-" else ""
    Line("${shortDate(p.day)} · ${p.name}", sign + Fmt.money(p.amount))
}

private fun shortDate(d: LocalDate) = if (d == LocalDate.now()) "Today" else Fmt.date(d).substringBeforeLast(' ')

/** The balance over time, with a dashed line at zero when it gets that low. */
@Composable
private fun BalanceLine(values: List<Double>) {
    val line = MaterialTheme.colorScheme.primary
    val zero = AppColors.expense
    val max = maxOf(values.max(), 0.0); val min = minOf(values.min(), 0.0)
    val span = (max - min).takeIf { it > 0 } ?: 1.0
    Canvas(Modifier.fillMaxWidth().height(130.dp).padding(vertical = 8.dp)) {
        fun y(v: Double) = ((max - v) / span * size.height).toFloat()
        val step = size.width / (values.size - 1).coerceAtLeast(1)
        drawLine(if (min < 0) zero else line.copy(alpha = 0.3f), Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        val path = Path()
        values.forEachIndexed { i, v ->
            // Balances jump on a day; they don't slope between two.
            if (i == 0) path.moveTo(0f, y(v)) else { path.lineTo(i * step, y(values[i - 1])); path.lineTo(i * step, y(v)) }
        }
        drawPath(path, line, style = Stroke(5f))
    }
}

