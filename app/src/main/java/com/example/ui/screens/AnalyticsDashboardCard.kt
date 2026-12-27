package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.TransferRecord
import com.example.data.model.TransferStage
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RoyalPurple
import com.example.ui.theme.VioletPulse
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val RANGE_OPTIONS = listOf("7D" to 7, "30D" to 30, "ALL" to 0)

@Composable
fun AnalyticsDashboardSection(
    receipts: List<TransferRecord>,
    isVendorMode: Boolean,
    modifier: Modifier = Modifier
) {
    var selectedRangeIndex by remember { mutableIntStateOf(1) }
    val daysWindow = RANGE_OPTIONS[selectedRangeIndex].second

    val filtered = remember(receipts, daysWindow) {
        if (daysWindow == 0) {
            receipts
        } else {
            val cutoff = System.currentTimeMillis() - daysWindow * 86_400_000L
            receipts.filter { it.createdAtMillis >= cutoff }
        }
    }

    val completed = remember(filtered) { filtered.filter { it.stage == TransferStage.COMPLETED } }
    val totalVolumeKes = remember(completed) { completed.sumOf { it.netAmountKes } }
    val totalFeesKes = remember(completed) { completed.sumOf { it.feeAmountKes } }
    val successRate = remember(filtered, completed) {
        if (filtered.isEmpty()) 0 else ((completed.size * 100f) / filtered.size).toInt()
    }

    val chartBuckets = remember(completed) {
        val dayFmt = SimpleDateFormat("MMM d", Locale.US)
        val grouped = completed
            .groupBy { dayFmt.format(Date(it.createdAtMillis)) }
            .entries
            .toList()
            .takeLast(7)
        grouped.map { (label, items) -> label to items.sumOf { it.netAmountKes } }
    }

    val tierCounts = remember(completed) {
        val t1 = completed.count { it.netAmountKes < 100 }
        val t2 = completed.count { it.netAmountKes in 100..1_000 }
        val t3 = completed.count { it.netAmountKes in 1_001..10_000 }
        val t4 = completed.count { it.netAmountKes > 10_000 }
        listOf(
            "< KES 100 (0.1%)" to t1,
            "100–1,000 (1%)" to t2,
            "1,001–10,000 (2%)" to t3,
            "> 10,000 (5%)" to t4
        )
    }

    val topRecipients = remember(completed) {
        completed
            .groupBy { it.toPhone }
            .mapValues { (_, list) -> list.sumOf { it.netAmountKes } to list.size }
            .entries
            .sortedByDescending { it.value.first }
            .take(5)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("analytics_dashboard_section"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = if (isVendorMode) "Revenue & Fee Insights" else "Spending & Volume Analytics",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${completed.size} completed · ${filtered.size} total transfers",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RANGE_OPTIONS.forEachIndexed { idx, (label, _) ->
                    FilterChip(
                        selected = selectedRangeIndex == idx,
                        onClick = { selectedRangeIndex = idx },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                }
            }
        }

        // KPI Trio
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnalyticsKpiCard(
                label = "Volume",
                value = String.format(Locale.US, "%,d", totalVolumeKes),
                sub = "KES net",
                accent = NeonCyan,
                modifier = Modifier.weight(1f)
            )
            AnalyticsKpiCard(
                label = "Fees",
                value = String.format(Locale.US, "%,d", totalFeesKes),
                sub = "KES total",
                accent = VioletPulse,
                modifier = Modifier.weight(1f)
            )
            AnalyticsKpiCard(
                label = "Success",
                value = "$successRate%",
                sub = "rate",
                accent = if (successRate >= 70) NeonCyan else MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.weight(1f)
            )
        }

        if (completed.isEmpty()) {
            EmptyCloudStateCard(
                icon = Icons.Filled.BarChart,
                title = "No completed transfers yet",
                subtitle = "Run a live or Demo Mode transfer and your charts, fee tiers, and top recipients appear here automatically."
            )
        } else {
            // Glowing bar chart card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Recent Volume Trend (KES)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val maxVal = chartBuckets.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
                    val trackColor = MaterialTheme.colorScheme.surfaceVariant
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                    ) {
                        val count = chartBuckets.size.coerceAtLeast(1)
                        val gap = 14.dp.toPx()
                        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(12f)
                        chartBuckets.forEachIndexed { idx, (_, value) ->
                            val x = idx * (barWidth + gap)
                            drawRoundRect(
                                color = trackColor,
                                topLeft = Offset(x, 0f),
                                size = Size(barWidth, size.height),
                                cornerRadius = CornerRadius(12f, 12f)
                            )
                            val frac = (value.toFloat() / maxVal.toFloat()).coerceIn(0.08f, 1f)
                            val barH = size.height * frac
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(NeonCyan, VioletPulse, RoyalPurple)
                                ),
                                topLeft = Offset(x, size.height - barH),
                                size = Size(barWidth, barH),
                                cornerRadius = CornerRadius(12f, 12f)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        chartBuckets.forEach { (label, _) ->
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Fee Tier Distribution
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Fee Tier Breakdown",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val totalTx = completed.size.coerceAtLeast(1)
                    tierCounts.forEach { (label, count) ->
                        val frac = count.toFloat() / totalTx.toFloat()
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "$count (${(frac * 100).toInt()}%)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(50.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                if (count > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(frac.coerceIn(0.05f, 1f))
                                            .clip(RoundedCornerShape(50.dp))
                                            .background(Brush.horizontalGradient(listOf(RoyalPurple, NeonCyan)))
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Top Recipients Leaderboard
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Top Recipients",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    topRecipients.forEachIndexed { idx, (phone, pair) ->
                        val (amt, txCount) = pair
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.width(28.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = phone,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$txCount transfer${if (txCount == 1) "" else "s"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = String.format(Locale.US, "KES %,d", amt),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsKpiCard(
    label: String,
    value: String,
    sub: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
