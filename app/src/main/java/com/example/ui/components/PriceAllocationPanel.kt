package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/**
 * Compact 3-line totals & "Total amount received" auto-split block:
 *  - Line 1: "List ₹1,200" (+ optional discount / Reset when active)
 *  - Line 2: Received box + Proportional / Manual lock chips side by side
 *  - Line 3: "Total ₹1,200 • Commission ₹600"
 * Chips and per-test preview stay hidden until the received box is focused or has a value.
 */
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
    modifier: Modifier = Modifier,
    finalTotalPaise: Long = allocationResult.adjustedTotalPaise,
    extraDiscountPaise: Long = 0L
) {
    var isReceivedFocused by remember { mutableStateOf(false) }
    val showExpandedControls = isReceivedFocused ||
        receivedTotalText.isNotBlank() ||
        allocationResult.isActive ||
        allocationResult.hasError
    val hasAdjustedLines = allocationResult.isActive ||
        receivedTotalText.isNotBlank() ||
        allocationResult.adjustedPricesByLineId.any { (id, adj) ->
            val orig = previewLines.firstOrNull { it.lineId == id }?.listPricePaise
            orig != null && orig != adj
        }
    val displayDiscountPaise = when {
        allocationResult.isActive && !allocationResult.hasError -> allocationResult.discountPaise
        else -> extraDiscountPaise.coerceAtLeast(0L)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f),
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Line 1: List ₹1,200 (+ optional discount + Reset)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = str(R.string.list_short_fmt, MoneyUtils.formatPaise(allocationResult.listTotalPaise)),
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("${testTagPrefix}_list_total")
                    )
                    if (displayDiscountPaise > 0L) {
                        Text(
                            text = str(R.string.discount_amount_fmt, MoneyUtils.formatPaise(displayDiscountPaise)),
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.SemiBold,
                            color = MedicoAmberTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("${testTagPrefix}_discount_line")
                        )
                    }
                }
                if (showExpandedControls && hasAdjustedLines) {
                    TextButton(
                        onClick = onResetToListPrices,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.testTag("${testTagPrefix}_reset_list_btn")
                    ) {
                        Text(
                            text = str(R.string.reset_short_btn),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }

            // Line 2: Received box + Proportional / Manual lock chips side by side
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DenseOutlinedTextField(
                    value = receivedTotalText,
                    onValueChange = onReceivedTotalTextChange,
                    label = str(R.string.received_short_label),
                    placeholder = str(R.string.received_short_hint),
                    isError = allocationResult.hasError,
                    keyboardType = KeyboardType.Decimal,
                    fontFamily = JetBrainsMono,
                    modifier = (if (showExpandedControls) Modifier.width(120.dp) else Modifier.fillMaxWidth())
                        .onFocusChanged { isReceivedFocused = it.isFocused }
                        .testTag("${testTagPrefix}_received_input")
                )

                if (showExpandedControls) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = allocationMode == PriceAllocationMode.PROPORTIONAL,
                            onClick = { onAllocationModeChange(PriceAllocationMode.PROPORTIONAL) },
                            label = {
                                Text(
                                    text = str(R.string.split_mode_proportional),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("${testTagPrefix}_mode_proportional")
                        )
                        FilterChip(
                            selected = allocationMode == PriceAllocationMode.MANUAL_LOCK,
                            onClick = { onAllocationModeChange(PriceAllocationMode.MANUAL_LOCK) },
                            label = {
                                Text(
                                    text = str(R.string.split_mode_manual_lock),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("${testTagPrefix}_mode_manual_lock")
                        )
                    }
                }
            }

            if (showExpandedControls && allocationResult.hasError) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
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
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (showExpandedControls && allocationResult.hasOverchargeWarning && !allocationResult.hasError) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MedicoAmberTertiary.copy(alpha = 0.18f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${testTagPrefix}_overcharge_warning")
                ) {
                    Text(
                        text = str(R.string.overcharge_warning),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MedicoAmberTertiary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (showExpandedControls && !resplitNote.isNullOrBlank()) {
                Text(
                    text = resplitNote,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("${testTagPrefix}_resplit_note")
                )
            }

            if (showExpandedControls && allocationResult.isActive && !allocationResult.hasError) {
                val changedLines = previewLines.filter { it.listPricePaise != it.adjustedPricePaise }
                if (changedLines.isNotEmpty()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                        modifier = Modifier.testTag("${testTagPrefix}_preview_lines")
                    ) {
                        changedLines.forEach { pLine ->
                            val lockSuffix = if (pLine.isLocked) " [${str(R.string.price_locked_tag)}]" else ""
                            Text(
                                text = "${pLine.testName} ${MoneyUtils.formatPaise(pLine.listPricePaise)} -> ${MoneyUtils.formatPaise(pLine.adjustedPricePaise)}$lockSuffix",
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontFamily = JetBrainsMono,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Line 3: Total ₹1,200 • Commission ₹600
            Text(
                text = str(
                    R.string.total_and_comm_line_fmt,
                    MoneyUtils.formatPaise(finalTotalPaise),
                    MoneyUtils.formatPaise(totalCommissionPaise)
                ),
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                color = MedicoEmerald,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("${testTagPrefix}_commission_line")
            )
        }
    }
}
