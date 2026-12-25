package com.kharcha.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Savings
import com.kharcha.app.ui.ios.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.kharcha.app.ui.screens.AccountDetailScreen
import com.kharcha.app.ui.screens.AccountsScreen
import com.kharcha.app.ui.screens.LoanDetailScreen
import com.kharcha.app.ui.screens.MapAccountsScreen
import com.kharcha.app.ui.screens.LoanEditScreen
import com.kharcha.app.ui.screens.LoansScreen
import com.kharcha.app.ui.screens.AddEditTxnScreen
import com.kharcha.app.ui.screens.BillsScreen
import com.kharcha.app.ui.screens.BudgetsScreen
import com.kharcha.app.ui.screens.CategoriesScreen
import com.kharcha.app.ui.screens.CategoryDetailScreen
import com.kharcha.app.ui.screens.DetectedScreen
import com.kharcha.app.ui.screens.HomeScreen
import com.kharcha.app.ui.screens.HouseholdScreen
import com.kharcha.app.ui.screens.MoreScreen
import com.kharcha.app.ui.screens.SearchScreen
import com.kharcha.app.ui.screens.SyncScreen
import com.kharcha.app.ui.screens.StatsScreen

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Home", Icons.Rounded.ReceiptLong),
    Tab("stats", "Insights", Icons.Rounded.PieChart),
    Tab("budgets", "Budgets", Icons.Rounded.Savings),
    Tab("accounts", "Accounts", Icons.Rounded.AccountBalanceWallet),
    Tab("more", "More", Icons.Rounded.MoreHoriz),
)

object Routes {
    fun txn(
        id: Long = 0, pending: Long = 0, type: String = "EXPENSE", account: Long = 0, bill: Long = 0, to: Long = 0, amount: Double = 0.0,
        /** Expense id the new income pays back (a reimbursement). */
        reimburse: Long = 0,
    ) = "txn?id=$id&pending=$pending&type=$type&account=$account&bill=$bill&to=$to&amount=$amount&reimburse=$reimburse"

    fun search(cat: Long = 0, acc: Long = 0, period: Boolean = false) = "search?cat=$cat&acc=$acc&period=$period"
    fun account(id: Long) = "account/$id"
    fun category(id: Long) = "category/$id"
}

fun NavHostController.goTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun AppRoot(
    startRoute: String?,
    onRouteConsumed: () -> Unit,
    onEnableLock: (Boolean, (Boolean) -> Unit) -> Unit,
) {
    val vm: MainViewModel = viewModel()
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination

    // Ask once for notification permission (bill reminders & SMS alerts) on Android 13+.
    val context = androidx.compose.ui.platform.LocalContext.current
    val notifLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) {}
    LaunchedEffect(Unit) {
        val sp = context.getSharedPreferences("kharcha_prefs", android.content.Context.MODE_PRIVATE)
        if (android.os.Build.VERSION.SDK_INT >= 33 && !sp.getBoolean("askedNotif", false)) {
            sp.edit().putBoolean("askedNotif", true).apply()
            notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(startRoute) {
        if (startRoute != null) {
            when (startRoute) {
                "home" -> nav.goTab("home")
                else -> nav.navigate(startRoute) { launchSingleTop = true }
            }
            onRouteConsumed()
        }
    }

    var lost by remember { androidx.compose.runtime.mutableStateOf(vm.prefs.dataLost) }
    if (lost) com.kharcha.app.ui.ios.AlertDialog(
        onDismissRequest = {},
        title = { Text("Your data couldn't be unlocked") },
        text = { Text("The phone no longer has the key that Kharcha's data was encrypted with, so the app has started empty. To get your data back, use More → Restore from backup, or turn sync on again.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { vm.prefs.dataLost = false; lost = false }) { Text("OK") } },
    )

    val showBar = tabs.any { t -> current?.hierarchy?.any { it.route == t.route } == true }
    Scaffold(
        bottomBar = {
            if (showBar) IosTabBar { tabs.forEach { t ->
                val selected = current?.hierarchy?.any { it.route == t.route } == true
                IosTabItem(t.label, t.icon, selected) { nav.goTab(t.route) }
            } }
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
    ) { pad ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(pad)) {
            composable("home") { HomeScreen(vm, nav) }
            composable("stats") { StatsScreen(vm, nav) }
            composable("budgets") { BudgetsScreen(vm, nav) }
            composable("accounts") { AccountsScreen(vm, nav) }
            composable("more") { MoreScreen(vm, nav, onEnableLock) }
            composable(
                "txn?id={id}&pending={pending}&type={type}&account={account}&bill={bill}&to={to}&amount={amount}&reimburse={reimburse}",
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("pending") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("type") { type = NavType.StringType; defaultValue = "EXPENSE" },
                    navArgument("account") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("bill") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("to") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("amount") { type = NavType.StringType; defaultValue = "0.0" },
                    navArgument("reimburse") { type = NavType.LongType; defaultValue = 0L },
                )
            ) { e ->
                val a = e.arguments!!
                AddEditTxnScreen(
                    vm, nav, a.getLong("id"), a.getLong("pending"), a.getString("type") ?: "EXPENSE", a.getLong("account"),
                    a.getLong("bill"), a.getLong("to"), a.getString("amount")?.toDoubleOrNull() ?: 0.0, a.getLong("reimburse"),
                )
            }
            composable(
                "search?cat={cat}&acc={acc}&period={period}",
                arguments = listOf(
                    navArgument("cat") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("acc") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("period") { type = NavType.BoolType; defaultValue = false },
                )
            ) { e ->
                val a = e.arguments!!
                SearchScreen(vm, nav, a.getLong("cat"), a.getLong("acc"), a.getBoolean("period"))
            }
            composable("account/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                AccountDetailScreen(vm, nav, e.arguments!!.getLong("id"))
            }
            composable("category/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                CategoryDetailScreen(vm, nav, e.arguments!!.getLong("id"))
            }
            composable("bills") { BillsScreen(vm, nav) }
            composable("loans") { LoansScreen(vm, nav) }
            composable("loan/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                LoanDetailScreen(vm, nav, e.arguments!!.getLong("id"))
            }
            composable("loan/edit/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                LoanEditScreen(vm, nav, e.arguments!!.getLong("id"))
            }
            composable("detected") { DetectedScreen(vm, nav) }
            composable("transfers") { com.kharcha.app.ui.screens.TransfersScreen(vm, nav) }
            composable("duplicates") { com.kharcha.app.ui.screens.DuplicatesScreen(vm, nav) }
            composable("alerts") { com.kharcha.app.ui.screens.PaymentAlertsScreen(vm, nav) }
            composable("forecast") { com.kharcha.app.ui.screens.ForecastScreen(vm, nav) }
            composable("regular") { com.kharcha.app.ui.screens.RegularScreen(vm, nav) }
            composable("checks") { com.kharcha.app.ui.screens.ChecksScreen(vm, nav) }
            composable("balances") { com.kharcha.app.ui.screens.BalancesScreen(vm, nav) }
            composable("split") { com.kharcha.app.ui.screens.SplitScreen(vm, nav) }
            composable("cover") { com.kharcha.app.ui.screens.CoverScreen(vm, nav) }
            composable("covermap") { com.kharcha.app.ui.screens.CoverMapScreen(vm, nav) }
            composable("mapaccounts") { MapAccountsScreen(vm, nav) }
            composable("categories") { CategoriesScreen(vm, nav) }
            composable("sync") { SyncScreen(vm, nav) }
            composable("household") { HouseholdScreen(vm, nav) }
        }
    }
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.Lock, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Kharcha is locked", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onUnlock) { Text("Unlock") }
    }
}


/** iPhone tab bar: hairline on top, icon above a small label, tint colour for the selected tab. */
@Composable
private fun IosTabBar(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val ios = com.kharcha.app.ui.theme.LocalIos.current
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth().background(if (ios.dark) Color(0xFF121212) else Color(0xFFF9F9F9))
    ) {
        androidx.compose.material3.HorizontalDivider(thickness = 0.5.dp, color = ios.separator)
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().height(50.dp)
                .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.navigationBars.only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal)),
            content = content,
        )
        androidx.compose.foundation.layout.Spacer(Modifier.windowInsetsBottomHeight(androidx.compose.foundation.layout.WindowInsets.navigationBars))
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.IosTabItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val ios = com.kharcha.app.ui.theme.LocalIos.current
    val color = if (selected) MaterialTheme.colorScheme.primary else if (ios.dark) Color(0xFF8E8E93) else Color(0xFF999999)
    androidx.compose.foundation.layout.Column(
        Modifier.weight(1f).fillMaxHeight().clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onClick,
        ).semantics { this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(26.dp), tint = color)
        Text(label, color = color, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
