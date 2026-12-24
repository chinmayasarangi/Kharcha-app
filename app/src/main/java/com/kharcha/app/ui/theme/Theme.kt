package com.kharcha.app.ui.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// Apple's system colours (light / dark variants), so the app reads like a native iPhone app.
val IosBlue = Color(0xFF007AFF)
val IosBlueDark = Color(0xFF0A84FF)
val ExpenseRed = Color(0xFFFF3B30)
val IncomeGreen = Color(0xFF34C759)
val TransferBlue = IosBlue
val Warn = Color(0xFFFF9500)

/** Extra iOS colours Material's scheme has no slot for. */
data class IosColors(
    val groupedBackground: Color,
    val cell: Color,
    val separator: Color,
    val fill: Color,          // tertiarySystemFill: segmented-control track, search field, chips
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val switchOn: Color,
    val dark: Boolean,
)

private val LightIos = IosColors(
    groupedBackground = Color(0xFFF2F2F7), cell = Color.White, separator = Color(0xFFC6C6C8),
    fill = Color(0x1F767680), secondaryLabel = Color(0x993C3C43), tertiaryLabel = Color(0x4D3C3C43),
    switchOn = Color(0xFF34C759), dark = false,
)
private val DarkIos = IosColors(
    groupedBackground = Color.Black, cell = Color(0xFF1C1C1E), separator = Color(0xFF38383A),
    fill = Color(0x3D767680), secondaryLabel = Color(0x99EBEBF5), tertiaryLabel = Color(0x4DEBEBF5),
    switchOn = Color(0xFF30D158), dark = true,
)

val LocalIos = staticCompositionLocalOf { LightIos }

/** True inside a white card or alert, where form fields must be grey to stand out (white on the grey background). */
val LocalOnCell = staticCompositionLocalOf { false }

private val Light = lightColorScheme(
    primary = IosBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE5F1FF),
    onPrimaryContainer = Color(0xFF00224D),
    secondary = Color(0xFF8E8E93),
    secondaryContainer = Color(0x1F767680),
    onSecondaryContainer = Color.Black,
    tertiary = Warn,
    background = LightIos.groupedBackground,
    onBackground = Color.Black,
    surface = LightIos.groupedBackground,
    onSurface = Color.Black,
    onSurfaceVariant = Color(0xFF8A8A8E),
    surfaceVariant = Color(0xFFE5E5EA),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE5E5EA),
    outline = Color(0xFFC7C7CC),
    outlineVariant = LightIos.separator,
    error = ExpenseRed,
)

private val Dark = darkColorScheme(
    primary = IosBlueDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF0B2A4D),
    onPrimaryContainer = Color(0xFFD6E8FF),
    secondary = Color(0xFF8E8E93),
    secondaryContainer = Color(0x3D767680),
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFFFF9F0A),
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    onSurfaceVariant = Color(0xFF8D8D93),
    surfaceVariant = Color(0xFF2C2C2E),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF1C1C1E),
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF2C2C2E),
    surfaceContainerHighest = Color(0xFF3A3A3C),
    outline = Color(0xFF545458),
    outlineVariant = DarkIos.separator,
    error = Color(0xFFFF453A),
)

// iOS dark mode already uses a pure black background, so "Black" and "Dark" look the same here.
private val Black = Dark

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(14.dp),
)

// Apple's text styles (Large Title 34, Title 1 28, Title 2 22, Headline 17, Body 17, Subhead 15, Footnote 13, Caption 12).
private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.37.sp),
    headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.37.sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.36.sp),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.35.sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.38.sp),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.41).sp),
    titleSmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.08).sp),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-0.41).sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = (-0.24).sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = (-0.08).sp),
    labelLarge = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.41).sp),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.08).sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.07.sp),
)

/**
 * iOS-style touch feedback: the touched row briefly turns grey instead of showing Android's ripple.
 * Cheap to draw, so it also saves a little power.
 */
private class Highlight(private val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = HighlightNode(interactionSource, color)
    override fun equals(other: Any?) = other is Highlight && other.color == color
    override fun hashCode() = color.hashCode()
}

private class HighlightNode(private val source: InteractionSource, private val color: Color) : Modifier.Node(), DrawModifierNode {
    private var pressed = false
    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect {
                val now = when (it) {
                    is PressInteraction.Press -> true
                    is PressInteraction.Release, is PressInteraction.Cancel -> false
                    else -> pressed
                }
                if (now != pressed) { pressed = now; invalidateDraw() }
            }
        }
    }
    override fun ContentDrawScope.draw() {
        drawContent()
        if (pressed) drawRect(color)
    }
}

/** [themeMode]: 0 = follow system, 1 = light, 2 = dark, 3 = black (saves battery on OLED). */
@Composable
fun KharchaTheme(themeMode: Int, content: @Composable () -> Unit) {
    val dark = when (themeMode) { 1 -> false; 2, 3 -> true; else -> isSystemInDarkTheme() }
    val scheme = when (themeMode) { 3 -> Black; else -> if (dark) Dark else Light }
    val ios = if (dark) DarkIos else LightIos
    MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes) {
        CompositionLocalProvider(
            LocalIos provides ios,
            LocalIndication provides Highlight(if (dark) Color(0x33FFFFFF) else Color(0x1F000000)),
            content = content,
        )
    }
}

object AppColors {
    private val dark: Boolean @Composable @ReadOnlyComposable get() = LocalIos.current.dark
    val expense: Color @Composable @ReadOnlyComposable get() = if (dark) Color(0xFFFF453A) else ExpenseRed
    val income: Color @Composable @ReadOnlyComposable get() = if (dark) Color(0xFF30D158) else Color(0xFF248A3D)
    val transfer: Color @Composable @ReadOnlyComposable get() = if (dark) IosBlueDark else IosBlue

    /** Behind the headline card on Home: a deep blue, like a payment card in Wallet. */
    val hero: Brush @Composable @ReadOnlyComposable get() =
        if (dark) Brush.linearGradient(listOf(Color(0xFF1C3D7A), Color(0xFF0E1F45)))
        else Brush.linearGradient(listOf(Color(0xFF2F7BF6), Color(0xFF1B4FC4)))
}
