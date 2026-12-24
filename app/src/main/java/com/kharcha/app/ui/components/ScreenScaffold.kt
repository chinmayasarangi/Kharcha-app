package com.kharcha.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kharcha.app.ui.theme.LocalIos

/**
 * Screen with an iPhone-style navigation bar. [tab] screens (the five tab roots) get a large title that shrinks
 * into the bar as the content scrolls; pushed screens get a small centred title and a "‹ Back" button.
 * [actions] sit at the right of the bar in the tint colour. [fab] is kept for compatibility; iOS screens put their
 * "+" in [actions] instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    tab: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    fab: @Composable () -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    content: @Composable (PaddingValues) -> Unit,
) {
    val barState = rememberTopAppBarState()
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(barState)
    Scaffold(
        modifier = if (tab) Modifier.nestedScroll(behavior.nestedScrollConnection) else Modifier,
        // iOS has no floating buttons: a screen's add button sits at the right end of the navigation bar.
        topBar = { IosNavBar(title, onBack, tab, { actions(); fab() }, barState) },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = LocalIos.current.groupedBackground,
        contentWindowInsets = if (tab) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IosNavBar(
    title: String, onBack: (() -> Unit)?, large: Boolean, actions: @Composable RowScope.() -> Unit, state: TopAppBarState,
) {
    val ios = LocalIos.current
    val tint = MaterialTheme.colorScheme.primary
    val fraction = if (large) state.collapsedFraction else 1f
    Column(Modifier.fillMaxWidth().background(ios.groupedBackground).windowInsetsPadding(WindowInsets.statusBars)) {
        Box(Modifier.fillMaxWidth().height(44.dp)) {
            if (onBack != null) {
                Row(
                    Modifier.align(Alignment.CenterStart).clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onBack,
                    ).padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBackIos, "Back", Modifier.size(20.dp), tint = tint)
                    Text("Back", color = tint, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Text(
                title, Modifier.align(Alignment.Center).widthIn(max = 230.dp).alpha(fraction),
                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(LocalContentColor provides tint) { actions() }
            }
        }
        if (large) {
            val density = LocalDensity.current
            val full = with(density) { 52.dp.toPx() }
            SideEffect { if (state.heightOffsetLimit != -full) state.heightOffsetLimit = -full }
            val h = with(density) { (full + state.heightOffset).coerceAtLeast(0f).toDp() }
            Box(Modifier.fillMaxWidth().height(h).clipToBounds()) {
                Text(
                    title, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 4.dp).alpha(1f - fraction),
                    style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, maxLines = 1,
                )
            }
        }
        if (large && fraction > 0.98f) HorizontalDivider(thickness = 0.5.dp, color = ios.separator)
    }
}
