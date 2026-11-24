package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.MoneyUtils
import com.example.ui.DayCountPoint
import com.example.ui.DoctorBarPoint
import com.example.ui.MonthCommissionPoint
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str

@Composable
fun EntriesPerDayChartCard(
    data: List<DayCountPoint>,
    totalCount: Int,
    peakCount: Int,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val todayColor = MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = str(R.string.chart_entries_30_days),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricChip(label = "${str(R.string.total_label)}: $totalCount")
                    MetricChip(label = "${str(R.string.peak_label)}: $peakCount")
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            if (totalCount == 0) {
                ChartEmptyBox(str(R.string.no_data_yet))
            } else {
                val maxVal = peakCount.coerceAtLeast(1)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                ) {
                    val count = data.size.coerceAtLeast(1)
                    val gap = 3.dp.toPx()
                    val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
                    data.forEachIndexed { idx, pt ->
                        val x = idx * (barW + gap)
                        drawRoundRect(
                            color = trackColor.copy(alpha = 0.5f),
                            topLeft = Offset(x, 0f),
                            size = Size(barW, size.height),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                        val ratio = pt.count.toFloat() / maxVal.toFloat()
                        val barH = (size.height * ratio).coerceAtLeast(if (pt.count > 0) 6f else 0f)
                        if (barH > 0f) {
                            drawRoundRect(
                                color = if (pt.isToday) todayColor else primaryColor,
                                topLeft = Offset(x, size.height - barH),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = data.firstOrNull()?.dateIso?.takeLast(5) ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Today",
                        style = MaterialTheme.typography.labelSmall,
                        color = todayColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun MonthlyCommissionChartCard(
    data: List<MonthCommissionPoint>,
    modifier: Modifier = Modifier
) {
    val barColor = MaterialTheme.colorScheme.secondary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val total = data.sumOf { it.commissionPaise }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = str(R.string.chart_monthly_commission),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                MetricChip(label = MoneyUtils.formatPaise(total))
            }
            Spacer(modifier = Modifier.height(14.dp))
            if (total == 0L) {
                ChartEmptyBox(str(R.string.no_data_yet))
            } else {
                val maxVal = data.maxOfOrNull { it.commissionPaise }?.coerceAtLeast(1L) ?: 1L
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                ) {
                    val n = data.size.coerceAtLeast(1)
                    val slotW = size.width / n
                    val barW = (slotW * 0.54f).coerceAtMost(36.dp.toPx())
                    data.forEachIndexed { idx, item ->
                        val left = idx * slotW + (slotW - barW) / 2f
                        drawRoundRect(
                            color = trackColor.copy(alpha = 0.45f),
                            topLeft = Offset(left, 0f),
                            size = Size(barW, size.height),
                            cornerRadius = CornerRadius(10f, 10f)
                        )
                        val ratio = item.commissionPaise.toFloat() / maxVal.toFloat()
                        val barH = (size.height * ratio).coerceAtLeast(if (item.commissionPaise > 0) 8f else 0f)
                        if (barH > 0f) {
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(left, size.height - barH),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(10f, 10f)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    data.forEach { pt ->
                        Text(
                            text = pt.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TopDoctorsChartCard(
    doctors: List<DoctorBarPoint>,
    modifier: Modifier = Modifier
) {
    val barColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = str(R.string.chart_top_doctors),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(12.dp))
            if (doctors.isEmpty()) {
                ChartEmptyBox(str(R.string.no_data_yet))
            } else {
                val maxVal = doctors.maxOfOrNull { it.commissionPaise }?.coerceAtLeast(1L) ?: 1L
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    doctors.forEach { doc ->
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = doc.doctorName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = MoneyUtils.formatPaise(doc.commissionPaise),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            val ratio = (doc.commissionPaise.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                            ) {
                                drawRoundRect(
                                    color = trackColor,
                                    size = size,
                                    cornerRadius = CornerRadius(8f, 8f)
                                )
                                drawRoundRect(
                                    color = barColor,
                                    size = Size(size.width * ratio, size.height),
                                    cornerRadius = CornerRadius(8f, 8f)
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
fun PaidVsPendingDoughnutCard(
    paidPaise: Long,
    pendingPaise: Long,
    modifier: Modifier = Modifier
) {
    val paidColor = MedicoEmerald
    val pendingColor = MedicoAmberTertiary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val total = (paidPaise.coerceAtLeast(0L) + pendingPaise.coerceAtLeast(0L))

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = str(R.string.chart_paid_vs_pending),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(12.dp))
            if (total == 0L) {
                ChartEmptyBox(str(R.string.no_data_yet))
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Box(
                        modifier = Modifier.size(118.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val paidSweep = 360f * (paidPaise.toFloat() / total.toFloat())
                        val pendingSweep = 360f - paidSweep
                        Canvas(modifier = Modifier.size(110.dp)) {
                            val strokeW = 18.dp.toPx()
                            drawArc(
                                color = trackColor,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = strokeW)
                            )
                            if (paidSweep > 0f) {
                                drawArc(
                                    color = paidColor,
                                    startAngle = -90f,
                                    sweepAngle = paidSweep,
                                    useCenter = false,
                                    style = Stroke(width = strokeW, cap = StrokeCap.Butt)
                                )
                            }
                            if (pendingSweep > 0f) {
                                drawArc(
                                    color = pendingColor,
                                    startAngle = -90f + paidSweep,
                                    sweepAngle = pendingSweep,
                                    useCenter = false,
                                    style = Stroke(width = strokeW, cap = StrokeCap.Butt)
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = str(R.string.total_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = MoneyUtils.formatPaise(total),
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LegendRow(
                            color = paidColor,
                            label = str(R.string.paid_label),
                            value = MoneyUtils.formatPaise(paidPaise)
                        )
                        LegendRow(
                            color = pendingColor,
                            label = str(R.string.pending_label),
                            value = MoneyUtils.formatPaise(pendingPaise)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendRow(color: Color, label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(color, CircleShape)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = label, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = JetBrainsMono,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun MetricChip(label: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMono,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ChartEmptyBox(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
