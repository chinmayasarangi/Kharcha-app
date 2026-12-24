package com.kharcha.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import com.kharcha.app.ui.ios.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kharcha.app.ui.MainViewModel

/** Small coloured circle with a person's initial. */
@Composable
fun PersonDot(name: String, color: Long, size: Dp = 20.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Color(color)), contentAlignment = Alignment.Center) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "?" },
            color = Color.White, fontSize = (size.value * 0.55f).sp, fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * "Together | Me | Partner" switcher. It only appears once a second person has joined the household, and it
 * changes what Home, Insights, Budgets and Search show.
 */
@Composable
fun ScopeBar(vm: MainViewModel, modifier: Modifier = Modifier, inset: Dp = 16.dp) {
    val lookup by vm.lookup.collectAsStateWithLifecycle()
    val scope by vm.scope.collectAsStateWithLifecycle()
    if (!lookup.shared) return
    val ordered = lookup.people.sortedBy { if (it.uid == lookup.me) 0 else 1 }
    val ids = listOf("") + ordered.map { it.uid }
    // iOS segmented control: Together | Me | Partner.
    com.kharcha.app.ui.ios.SegmentedControl(
        listOf("Together") + ordered.map { lookup.nameOf(it.uid) },
        ids.indexOf(scope).coerceAtLeast(0),
        { vm.setScope(ids[it]) },
        modifier.padding(horizontal = inset, vertical = 4.dp),
        leading = { i -> if (i > 0) PersonDot(lookup.initialName(ids[i]), ordered[i - 1].color, 16.dp) },
    )
}
