package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.model.CommissionSource
import com.example.data.model.TestDepartment
import com.example.domain.DateUtils
import com.example.domain.MoneyUtils
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.str

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EntryActionRowCard(
    item: PatientEntryWithDetails,
    subtitleLine1: String,
    subtitleLine2: String,
    isLocked: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDeleteClick: () -> Unit,
    cardTestTag: String,
    trashTestTag: String,
    lockTestTag: String,
    checkboxTestTag: String,
    modifier: Modifier = Modifier
) {
    val currentIsLocked by rememberUpdatedState(isLocked)
    val currentIsSelectionMode by rememberUpdatedState(isSelectionMode)
    val currentOnDeleteClick by rememberUpdatedState(onDeleteClick)

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { targetValue ->
            if (targetValue == SwipeToDismissBoxValue.EndToStart &&
                !currentIsLocked &&
                !currentIsSelectionMode
            ) {
                currentOnDeleteClick()
            }
            // Never auto-dismiss on swipe; row snaps back cleanly while confirmation dialog opens.
            false
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier.fillMaxWidth(),
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = !isLocked && !isSelectionMode,
        gesturesEnabled = !isLocked && !isSelectionMode,
        backgroundContent = {
            val isEndToStart = dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (isEndToStart) MaterialTheme.colorScheme.errorContainer
                        else Color.Transparent
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                if (isEndToStart) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = str(R.string.delete_action),
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            },
            border = if (isSelected) {
                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            },
            tonalElevation = 1.dp,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = if (!isLocked && !isSelectionMode) onLongClick else null
                )
                .testTag(cardTestTag)
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isSelectionMode) {
                    Checkbox(
                        checked = isSelected && !isLocked,
                        onCheckedChange = { if (!isLocked) onClick() },
                        enabled = !isLocked,
                        modifier = Modifier
                            .semantics(mergeDescendants = true) {}
                            .testTag(checkboxTestTag)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "#${item.entry.serialNo}",
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.entry.patientName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitleLine1,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitleLine2.isNotBlank()) {
                        Text(
                            text = subtitleLine2,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = MoneyUtils.formatPaise(item.entry.finalCollectedPaise),
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Comm ${MoneyUtils.formatPaise(item.entry.totalCommissionPaise)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMono,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                if (isLocked) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .semantics(mergeDescendants = true) {}
                            .testTag(lockTestTag),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = str(R.string.month_locked_badge),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else if (!isSelectionMode) {
                    IconButton(
                        onClick = onDeleteClick,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag(trashTestTag)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = str(R.string.delete_entry),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(8.dp))
                }
            }
        }
    }
}

@Composable
fun EntrySelectionBar(
    selectedCount: Int,
    isDeleting: Boolean,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("entry_selection_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                enabled = !isDeleting,
                modifier = Modifier.testTag("selection_close_btn")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = str(R.string.exit_selection),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Text(
                text = str(R.string.n_selected_fmt, selectedCount),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .weight(1f)
                    .testTag("selection_count_text"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            TextButton(
                onClick = onSelectAll,
                enabled = !isDeleting,
                modifier = Modifier.testTag("selection_select_all_btn")
            ) {
                Text(
                    text = str(R.string.select_all),
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Button(
                onClick = onDeleteSelected,
                enabled = selectedCount > 0 && !isDeleting,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("selection_delete_btn")
            ) {
                if (isDeleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onError
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = str(R.string.delete_selected),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun SingleDeleteEntryDialog(
    item: PatientEntryWithDetails,
    hasActiveAutoPayment: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val testsSummary = remember(item.tests) {
        item.tests.joinToString(", ") { it.testNameSnapshot }.ifBlank { "No tests" }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.delete_entry)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = str(
                        R.string.delete_entry_confirm_fmt,
                        item.entry.serialNo,
                        item.entry.patientName,
                        testsSummary,
                        MoneyUtils.formatPaise(item.entry.finalCollectedPaise),
                        MoneyUtils.formatPaise(item.entry.totalCommissionPaise)
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (hasActiveAutoPayment) {
                    Text(
                        text = str(R.string.delete_entry_auto_pay_note),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("confirm_single_delete_btn")
            ) {
                Text(str(R.string.delete_action))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_single_delete_btn")
            ) {
                Text(str(R.string.cancel))
            }
        }
    )
}

@Composable
fun MultiDeleteEntriesDialog(
    items: List<PatientEntryWithDetails>,
    hasAnyAutoPayment: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val totalAmountPaise = remember(items) { items.sumOf { it.entry.finalCollectedPaise } }
    val totalCommissionPaise = remember(items) { items.sumOf { it.entry.totalCommissionPaise } }
    val previewItems = remember(items) { items.take(5) }
    val extraCount = (items.size - previewItems.size).coerceAtLeast(0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.delete_selected)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = str(
                        R.string.delete_entries_multi_confirm_fmt,
                        items.size,
                        MoneyUtils.formatPaise(totalAmountPaise),
                        MoneyUtils.formatPaise(totalCommissionPaise)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                previewItems.forEach { entryItem ->
                    Text(
                        text = "• #${entryItem.entry.serialNo} ${entryItem.entry.patientName}",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (extraCount > 0) {
                    Text(
                        text = str(R.string.delete_entries_and_more_fmt, extraCount),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (hasAnyAutoPayment) {
                    Text(
                        text = str(R.string.delete_entries_auto_pay_note),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("confirm_multi_delete_btn")
            ) {
                Text(str(R.string.delete_action))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_multi_delete_btn")
            ) {
                Text(str(R.string.cancel))
            }
        }
    )
}

@Composable
fun ReceiptDetailSheet(
    item: PatientEntryWithDetails,
    resolvedDoctorName: String,
    isMonthLocked: Boolean,
    onAddTests: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val commByTestId = remember(item) { item.commissions.associateBy { it.entryTestId } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .testTag("receipt_detail_sheet"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = str(R.string.lab_brand_name).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${str(R.string.entry_receipt)} • #${item.entry.serialNo}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = DateUtils.formatDisplayDate(item.entry.entryDate),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMono
            )
        }

        HorizontalDivider()

        Text(
            text = "${item.entry.patientName} (${item.entry.patientAge?.let { "$it yrs, " } ?: ""}${item.entry.patientGender.name})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        if (item.entry.patientMobile.isNotBlank()) {
            Text("Mobile: ${item.entry.patientMobile}", style = MaterialTheme.typography.bodySmall)
        }
        Text(
            text = "${str(R.string.referring_doctor)}: $resolvedDoctorName",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider()

        item.tests.forEach { t ->
            val comm = commByTestId[t.id]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            t.testNameSnapshot,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        DepartmentBadge(department = t.departmentSnapshot)
                    }
                    val detailSub = buildString {
                        if (t.departmentSnapshot == TestDepartment.USG) {
                            append("${t.levelSnapshot.name} • ")
                        }
                        append(comm?.sourceRule?.name ?: "")
                    }
                    Text(
                        text = detailSub,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        MoneyUtils.formatPaise(t.entryPricePaise),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = JetBrainsMono
                    )
                    if (t.listPricePaise != t.entryPricePaise) {
                        Text(
                            "List ${MoneyUtils.formatPaise(t.listPricePaise)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMono,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "Comm ${MoneyUtils.formatPaise(comm?.commissionPaise ?: 0L)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMono,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (comm?.commissionSource == CommissionSource.MANUAL) {
                            ManualCommissionBadge()
                        }
                    }
                }
            }
        }

        HorizontalDivider()

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(str(R.string.original_total), style = MaterialTheme.typography.bodySmall)
            Text(MoneyUtils.formatPaise(item.entry.totalOriginalPricePaise), fontFamily = JetBrainsMono)
        }
        if (item.entry.discountPaise > 0L) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(str(R.string.discount_rs), style = MaterialTheme.typography.bodySmall)
                Text("-${MoneyUtils.formatPaise(item.entry.discountPaise)}", fontFamily = JetBrainsMono)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(str(R.string.final_collected), fontWeight = FontWeight.Bold)
            Text(MoneyUtils.formatPaise(item.entry.finalCollectedPaise), fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(str(R.string.total_commission), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(
                MoneyUtils.formatPaise(item.entry.totalCommissionPaise),
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (isMonthLocked) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = str(R.string.month_locked_banner),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onAddTests,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("entry_detail_add_tests_btn")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = str(R.string.add_tests_action))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.add_tests_action))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onEdit,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = str(R.string.edit_action))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(str(R.string.edit_action))
                    }
                    Button(
                        onClick = onDelete,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = str(R.string.delete_action))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(str(R.string.delete_action))
                    }
                }
            }
        }
    }
}
