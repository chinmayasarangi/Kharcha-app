package com.kharcha.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kharcha.app.data.Account
import com.kharcha.app.data.AccountType
import com.kharcha.app.data.Category
import com.kharcha.app.data.Txn
import com.kharcha.app.data.TxnType
import com.kharcha.app.ui.theme.AppColors
import com.kharcha.app.ui.theme.Warn
import com.kharcha.app.util.Fmt

object AppIcons {
    val all: Map<String, ImageVector> = linkedMapOf(
        "home" to Icons.Filled.Home, "bolt" to Icons.Filled.Bolt, "cleaning" to Icons.Filled.CleaningServices,
        "grocery" to Icons.Filled.LocalGroceryStore, "restaurant" to Icons.Filled.Restaurant, "car" to Icons.Filled.DirectionsCar,
        "bike" to Icons.Filled.TwoWheeler, "salon" to Icons.Filled.ContentCut, "medical" to Icons.Filled.LocalHospital,
        "news" to Icons.Filled.Newspaper, "receipt" to Icons.Filled.Receipt, "misc" to Icons.Filled.MoreHoriz,
        "shopping" to Icons.Filled.ShoppingBag, "fitness" to Icons.Filled.FitnessCenter, "cricket" to Icons.Filled.SportsCricket,
        "school" to Icons.Filled.MenuBook, "flight" to Icons.Filled.Flight, "invest" to Icons.Filled.Savings,
        "child" to Icons.Filled.ChildCare, "shield" to Icons.Filled.Shield, "salary" to Icons.Filled.Payments,
        "percent" to Icons.Filled.Percent, "refund" to Icons.Filled.CurrencyExchange, "income" to Icons.Filled.AccountBalanceWallet,
        "gift" to Icons.Filled.CardGiftcard, "phone" to Icons.Filled.PhoneAndroid, "movie" to Icons.Filled.Movie,
        "tv" to Icons.Filled.LiveTv, "water" to Icons.Filled.WaterDrop, "pets" to Icons.Filled.Pets,
        "family" to Icons.Filled.FamilyRestroom, "work" to Icons.Filled.Work, "build" to Icons.Filled.Build,
        "cafe" to Icons.Filled.LocalCafe, "fuel" to Icons.Filled.LocalGasStation, "category" to Icons.Filled.Category,
    )

    fun of(key: String): ImageVector = all[key] ?: Icons.Filled.Category

    fun account(t: AccountType): ImageVector = when (t) {
        AccountType.BANK -> Icons.Filled.AccountBalance
        AccountType.CREDIT_CARD -> Icons.Filled.CreditCard
        AccountType.CASH -> Icons.Filled.Money
        AccountType.WALLET -> Icons.Filled.AccountBalanceWallet
    }
}

val palette = listOf(
    0xFFE53935, 0xFFD81B60, 0xFF8E24AA, 0xFF5E35B1, 0xFF3949AB, 0xFF1E88E5, 0xFF039BE5, 0xFF00ACC1,
    0xFF00897B, 0xFF43A047, 0xFF7CB342, 0xFFC0CA33, 0xFFFDD835, 0xFFFFB300, 0xFFFB8C00, 0xFFF4511E,
    0xFF6D4C41, 0xFF757575, 0xFF546E7A, 0xFF1E6B52,
)

@Composable
fun IconBadge(icon: ImageVector, color: Color, size: Dp = 40.dp) {
    // iOS style: white glyph on a solid rounded square (like the Settings and Wallet apps).
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.26f)).background(color),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.58f))
    }
}

@Composable
fun MonthSelector(label: String, onPrev: () -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        val tint = MaterialTheme.colorScheme.primary
        IconButton(onClick = onPrev) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month", Modifier.size(30.dp), tint = tint) }
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.widthIn(min = 150.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton(onClick = onNext) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month", Modifier.size(30.dp), tint = tint) }
    }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // iOS "inset grouped" cell: white (dark: #1C1C1E) rounded rectangle, no border or shadow.
    Card(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = com.kharcha.app.ui.theme.LocalIos.current.cell),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(com.kharcha.app.ui.theme.LocalOnCell provides true) {
            Column(Modifier.padding(16.dp)) { content() }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    // iOS grouped-table section header: small grey capitals, lined up with the text inside the cards.
    Row(modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text.uppercase(), style = MaterialTheme.typography.titleSmall, color = com.kharcha.app.ui.theme.LocalIos.current.secondaryLabel,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

@Composable
fun BudgetBar(
    spent: Double, budget: Double, modifier: Modifier = Modifier, height: Dp = 8.dp,
    colorOverride: Color? = null, trackOverride: Color? = null,
) {
    val frac = if (budget <= 0) 0f else (spent / budget).toFloat()
    val color = when {
        frac > 1f -> AppColors.expense
        frac > 0.85f -> Warn
        else -> MaterialTheme.colorScheme.primary
    }
    LinearProgressIndicator(
        progress = { frac.coerceIn(0f, 1f) },
        modifier = modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)),
        color = colorOverride ?: color,
        trackColor = trackOverride ?: com.kharcha.app.ui.theme.LocalIos.current.fill,
        strokeCap = StrokeCap.Round,
        drawStopIndicator = {},
    )
}

@Composable
fun amountColor(type: TxnType): Color = when (type) {
    TxnType.EXPENSE -> AppColors.expense
    TxnType.INCOME -> AppColors.income
    TxnType.TRANSFER -> AppColors.transfer
}

@Composable
fun TxnRow(
    t: Txn,
    cats: Map<Long, Category>,
    accs: Map<Long, Account>,
    onClick: () -> Unit,
    showDate: Boolean = false,
    /** Shown as a coloured initial when the household has more than one person. */
    owner: Pair<String, Long>? = null,
    /** For an expense: how much of it has been reimbursed in all. */
    paidBack: Double = 0.0,
    /** The part of [paidBack] whose rows were folded into this one (see [com.kharcha.app.ui.Lookup.fold]): shown net of it. */
    folded: Double = 0.0,
) {
    val shownAmount = kotlin.math.abs(t.amount - folded)
    val cat = t.categoryId?.let { cats[it] }
    val sub = t.subCategoryId?.let { cats[it] }
    val cardBill = t.type == TxnType.TRANSFER && t.toAccountId?.let { accs[it] }?.type == com.kharcha.app.data.AccountType.CREDIT_CARD
    val title = when {
        cardBill -> "Card bill payment"
        t.type == TxnType.TRANSFER -> "Transfer"
        t.merchant.isNotBlank() -> t.merchant
        sub != null -> sub.name
        cat != null -> cat.name
        else -> "Uncategorised"
    }
    val subtitle = buildString {
        if (t.type == TxnType.TRANSFER) {
            append(accs[t.accountId]?.name ?: "?"); append(" → "); append(t.toAccountId?.let { accs[it]?.name } ?: "?")
        } else {
            if (t.isRefund) append("Refund · ")
            if (t.isReimbursement) append("Reimbursement · ")
            if (t.splitGroup.isNotEmpty()) append(if (cat == null) "Split across categories" else "Part of a split · ")
            if (t.splitGroup.isEmpty() || cat != null) append(listOfNotNull(cat?.name, sub?.name).joinToString(" · ").ifEmpty { "Uncategorised" })
            append("  •  "); append(accs[t.accountId]?.name ?: "")
        }
        if (showDate) { append("  •  "); append(Fmt.date(t.timestamp)) }
    }
    val icon = when {
        t.type == TxnType.TRANSFER -> Icons.Filled.SwapHoriz
        t.splitGroup.isNotEmpty() && cat == null -> Icons.Filled.CallSplit
        cat != null -> AppIcons.of(cat.icon)
        else -> Icons.Filled.HelpOutline
    }
    val color = when {
        t.type == TxnType.TRANSFER -> AppColors.transfer
        cat != null -> Color(cat.color)
        else -> MaterialTheme.colorScheme.outline
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, color, 38.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (owner != null) {
                    Spacer(Modifier.width(6.dp))
                    PersonDot(owner.first, owner.second, 16.dp)
                }
                if (t.source == "SMS") {
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Filled.Sms, "From a bank alert", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.outline)
                } else if (t.source == "SCHEDULED" || t.source == "BILL") {
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Filled.EventRepeat, "Scheduled", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.outline)
                }
            }
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = com.kharcha.app.ui.theme.LocalIos.current.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (t.note.isNotBlank()) {
                Text(t.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                when {
                    t.isMoneyBack -> "+"
                    shownAmount < 0.005 -> ""
                    t.type == TxnType.EXPENSE -> "-"
                    t.type == TxnType.INCOME -> "+"
                    else -> ""
                } + Fmt.money(shownAmount),
                color = when {
                    t.isMoneyBack -> AppColors.income
                    t.type == TxnType.EXPENSE -> MaterialTheme.colorScheme.onSurface
                    else -> amountColor(t.type)
                },
                style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
            )
            if (paidBack > 0) {
                // Only the part not paid back is the user's own spending.
                Text(
                    if (shownAmount < 0.005) "Fully reimbursed" else "${Fmt.money(paidBack)} reimbursed",
                    style = MaterialTheme.typography.bodySmall, color = AppColors.income,
                )
            } else {
                Text(Fmt.time(t.timestamp), style = MaterialTheme.typography.bodySmall, color = com.kharcha.app.ui.theme.LocalIos.current.secondaryLabel)
            }
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun StatPill(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
