package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.AllocationResult
import com.example.domain.MoneyUtils
import com.example.domain.PriceAllocationMode
import com.example.domain.PriceAllocator
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str

data class PricePreviewLine(
    val lineId: String,
    val testName: String,
    val listPricePaise: Long,
    val adjustedPricePaise: Long,
    val isLocked: Boolean = false
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PriceAllocationPanel(
    previewLines: List<PricePreviewLine>,
    allocationResult: AllocationResult,
    receivedTotalText: String,
    allocationMode: PriceAllocationMode,
    totalCommissionPaise: Long,
    resplitNote: String? = null,
    testTagPrefix: String = "alloc",
    onReceivedTotalTextChange: (String) -> Unit,
    onAllocationModeChange: (PriceAllocationMode) -> Unit,
    onResetToListPrices: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f),
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = str(R.string.list_total_fmt, MoneyUtils.formatPaise(allocationResult.listTotalPaise)),
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("${testTagPrefix}_list_total")
                )
                if (allocationResult.isActive || allocationResult.adjustedPricesByLineId.any { (id, adj) ->
                        val orig = previewLines.firstOrNull { it.lineId == id }?.listPricePaise
                        orig != null && orig != adj
                    }
                ) {
                    TextButton(
                        onClick = onResetToListPrices,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("${testTagPrefix}_reset_list_btn")
                    ) {
                        Text(str(R.string.reset_to_list_prices), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            OutlinedTextField(
                value = receivedTotalText,
                onValueChange = onReceivedTotalTextChange,
                label = { Text(str(R.string.total_amount_received_label)) },
                placeholder = { Text(str(R.string.total_amount_received_hint)) },
                isError = allocationResult.hasError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_received_input")
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = allocationMode == PriceAllocationMode.PROPORTIONAL,
                    onClick = { onAllocationModeChange(PriceAllocationMode.PROPORTIONAL) },
                    label = { Text(str(R.string.split_mode_proportional)) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("${testTagPrefix}_mode_proportional")
                )
                FilterChip(
                    selected = allocationMode == PriceAllocationMode.MANUAL_LOCK,
                    onClick = { onAllocationModeChange(PriceAllocationMode.MANUAL_LOCK) },
                    label = { Text(str(R.string.split_mode_manual_lock)) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("${testTagPrefix}_mode_manual_lock")
                )
            }

            if (allocationResult.hasError) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${testTagPrefix}_error_banner")
                ) {
                    val localizedErr = when (allocationResult.errorMessage) {
                        PriceAllocator.ERROR_NEGATIVE_TOTAL -> str(R.string.total_cannot_be_negative)
                        PriceAllocator.ERROR_LOCKED_EXCEEDS_TOTAL -> str(R.string.locked_prices_exceed_total)
                        else -> allocationResult.errorMessage ?: ""
                    }
                    Text(
                        text = localizedErr,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            if (allocationResult.hasOverchargeWarning && !allocationResult.hasError) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MedicoAmberTertiary.copy(alpha = 0.18f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${testTagPrefix}_overcharge_warning")
                ) {
                    Text(
                        text = str(R.string.overcharge_warning),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MedicoAmberTertiary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            if (!resplitNote.isNullOrBlank()) {
                Text(
                    text = resplitNote,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("${testTagPrefix}_resplit_note")
                )
            }

            if (allocationResult.isActive && !allocationResult.hasError) {
                if (allocationResult.discountPaise > 0L) {
                    Text(
                        text = str(R.string.discount_amount_fmt, MoneyUtils.formatPaise(allocationResult.discountPaise)),
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.SemiBold,
                        color = MedicoAmberTertiary,
                        modifier = Modifier.testTag("${testTagPrefix}_discount_line")
                    )
                }
                if (previewLines.isNotEmpty()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.testTag("${testTagPrefix}_preview_lines")
                    ) {
                        previewLines.forEach { pLine ->
                            val lockSuffix = if (pLine.isLocked) " [${str(R.string.price_locked_tag)}]" else ""
                            Text(
                                text = "${pLine.testName} ${MoneyUtils.formatPaise(pLine.listPricePaise)} -> ${MoneyUtils.formatPaise(pLine.adjustedPricePaise)}$lockSuffix",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMono,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Text(
                text = str(R.string.commission_on_received_fmt, MoneyUtils.formatPaise(totalCommissionPaise)),
                style = MaterialTheme.typography.labelLarge,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                color = MedicoEmerald,
                modifier = Modifier.testTag("${testTagPrefix}_commission_line")
            )
        }
    }
}
