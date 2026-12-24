package com.kharcha.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class Slice(val label: String, val value: Double, val color: Color)

@Composable
fun DonutChart(
    slices: List<Slice>,
    centerTop: String,
    centerBottom: String,
    modifier: Modifier = Modifier,
    size: Dp = 200.dp,
) {
    val anim = remember(slices) { Animatable(0f) }
    LaunchedEffect(slices) { anim.animateTo(1f, tween(450)) }
    val total = slices.sumOf { it.value }.takeIf { it > 0 } ?: 1.0
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = this.size.minDimension * 0.14f
            val d = this.size.minDimension - stroke
            val topLeft = Offset((this.size.width - d) / 2, (this.size.height - d) / 2)
            drawArc(track, 0f, 360f, false, topLeft, Size(d, d), style = Stroke(stroke))
            var start = -90f
            val gap = if (slices.size > 1) 1.5f else 0f
            slices.forEach { s ->
                val sweep = (s.value / total * 360f).toFloat() * anim.value
                if (sweep > gap) drawArc(s.color, start + gap / 2, sweep - gap, false, topLeft, Size(d, d), style = Stroke(stroke))
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(centerTop, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(centerBottom, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** Simple vertical bar chart. [highlight] index is drawn in the primary colour, others muted. */
@Composable
fun BarChart(
    values: List<Double>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    height: Dp = 160.dp,
    highlight: Int = -1,
    budgetLine: Double? = null,
    valueLabel: (Double) -> String = { "" },
) {
    val max = (values.maxOrNull() ?: 0.0).coerceAtLeast(budgetLine ?: 0.0).takeIf { it > 0 } ?: 1.0
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    val warn = MaterialTheme.colorScheme.error
    val anim = remember(values) { Animatable(0f) }
    LaunchedEffect(values) { anim.animateTo(1f, tween(400)) }
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(height)) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(if (values.size > 15) 2.dp else 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                values.forEachIndexed { i, v ->
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                        if (values.size <= 12 && v > 0) {
                            Text(valueLabel(v), fontSize = 9.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                        val frac = (v / max).toFloat() * anim.value
                        Box(
                            Modifier.fillMaxWidth().fillMaxHeight(frac.coerceIn(0.005f, 1f) * 0.88f)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(
                                    when {
                                        budgetLine != null && v > budgetLine -> warn
                                        i == highlight || highlight < 0 -> primary
                                        else -> muted
                                    }
                                )
                        )
                    }
                }
            }
            if (budgetLine != null && budgetLine > 0) {
                val lineColor = MaterialTheme.colorScheme.outline
                Canvas(Modifier.fillMaxSize()) {
                    val y = this.size.height - (budgetLine / max).toFloat() * this.size.height * 0.88f
                    drawLine(lineColor, Offset(0f, y), Offset(this.size.width, y), strokeWidth = 2f,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (values.size > 15) 2.dp else 6.dp)) {
            labels.forEach {
                Text(it, Modifier.weight(1f), fontSize = 10.sp, textAlign = TextAlign.Center, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Horizontal stacked bar used for the 50/30/20 split. */
@Composable
fun StackedBar(parts: List<Slice>, modifier: Modifier = Modifier) {
    val total = parts.sumOf { it.value }.takeIf { it > 0 } ?: 1.0
    Row(modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        parts.filter { it.value > 0 }.forEach {
            Box(Modifier.weight((it.value / total).toFloat()).fillMaxHeight().background(it.color))
        }
    }
}
