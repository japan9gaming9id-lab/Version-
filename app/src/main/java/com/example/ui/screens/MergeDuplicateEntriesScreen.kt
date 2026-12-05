package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Merge
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.DateUtils
import com.example.domain.DuplicateEntryGroupPlan
import com.example.domain.MoneyUtils
import com.example.ui.LabViewModel
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MergeDuplicateEntriesScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val scanResult by viewModel.duplicateEntriesScan.collectAsStateWithLifecycle()
    val isMerging by viewModel.isMergingDuplicateEntries.collectAsStateWithLifecycle()

    var selectedGroupIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showConfirm by remember { mutableStateOf(false) }
    var lastResultMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.scanDuplicateEntries()
    }

    LaunchedEffect(scanResult) {
        selectedGroupIds = scanResult?.groups
            ?.filter { it.checkedByDefault }
            ?.map { it.groupId }
            ?.toSet()
            ?: emptySet()
    }

    val actionableSelectedCount = scanResult?.groups
        ?.count { it.groupId in selectedGroupIds && !it.isMonthLocked }
        ?: 0

    val doneFmt = str(R.string.merge_dup_entries_done_fmt)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.merge_duplicate_entries_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("merge_dup_entries_back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.scanDuplicateEntries() },
                        enabled = !isMerging,
                        modifier = Modifier.testTag("merge_dup_entries_refresh")
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = str(R.string.scan_again))
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val current = scanResult
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (current == null) {
                                str(R.string.merge_dup_entries_scanning)
                            } else {
                                str(
                                    R.string.merge_dup_entries_summary_fmt,
                                    current.exactGroupsCount,
                                    current.unsureGroupsCount
                                )
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("merge_dup_entries_summary")
                        )
                        Text(
                            text = str(R.string.merge_duplicate_entries_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (!lastResultMessage.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MedicoEmerald.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("merge_dup_entries_done_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        tint = MedicoEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = lastResultMessage!!,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        if (!errorMessage.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = errorMessage!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    errorMessage = null
                                    viewModel.scanDuplicateEntries()
                                },
                                enabled = !isMerging,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("merge_dup_entries_scan_again_btn")
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(str(R.string.scan_again), maxLines = 1)
                            }
                            Button(
                                onClick = { showConfirm = true },
                                enabled = !isMerging && actionableSelectedCount > 0,
                                modifier = Modifier
                                    .weight(1.3f)
                                    .heightIn(min = 48.dp)
                                    .testTag("merge_dup_entries_confirm_open_btn")
                            ) {
                                if (isMerging) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Outlined.Merge, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = str(R.string.merge_dup_entries_selected_btn_fmt, actionableSelectedCount),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            val current = scanResult
            if (current != null && current.groups.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Outlined.CheckCircle,
                        title = str(R.string.merge_duplicate_entries_title),
                        subtitle = str(R.string.merge_dup_entries_empty)
                    )
                }
            } else if (current != null) {
                items(current.groups, key = { it.groupId }) { group ->
                    val checked = group.groupId in selectedGroupIds
                    DuplicateEntryGroupCard(
                        group = group,
                        checked = checked,
                        enabled = !isMerging && !group.isMonthLocked,
                        onToggle = { nextChecked ->
                            if (!group.isMonthLocked) {
                                selectedGroupIds = if (nextChecked) {
                                    selectedGroupIds + group.groupId
                                } else {
                                    selectedGroupIds - group.groupId
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text(str(R.string.merge_dup_entries_confirm_title)) },
            text = { Text(str(R.string.merge_dup_entries_confirm_msg_fmt, actionableSelectedCount)) },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirm = false
                        errorMessage = null
                        viewModel.mergeDuplicateEntries(
                            selectedGroupIds = selectedGroupIds,
                            onDone = { res ->
                                lastResultMessage = String.format(
                                    doneFmt,
                                    res.groupsMergedCount,
                                    res.entriesRemovedCount,
                                    MoneyUtils.formatPaise(res.commissionCorrectedPaise)
                                )
                            },
                            onError = { err -> errorMessage = err }
                        )
                    },
                    modifier = Modifier.testTag("merge_dup_entries_confirm_btn")
                ) {
                    Text(str(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) {
                    Text(str(R.string.cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DuplicateEntryGroupCard(
    group: DuplicateEntryGroupPlan,
    checked: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val borderColor = when {
        group.isMonthLocked -> MaterialTheme.colorScheme.outlineVariant
        group.isUnsure -> MaterialTheme.colorScheme.error
        else -> MedicoEmerald.copy(alpha = 0.65f)
    }
    val removedSerialsText = group.removedEntries.joinToString(", ") { "#${it.entry.serialNo}" }
    val addNames = group.testsToMove.joinToString(", ") { it.entryTest.testNameSnapshot }.ifBlank { "-" }
    val dropNames = group.testsToDrop.joinToString(", ") { it.entryTest.testNameSnapshot }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (group.isMonthLocked) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled) { onToggle(!checked) }
            .testTag("merge_dup_group_${group.groupId}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Checkbox(
                checked = checked,
                enabled = enabled,
                onCheckedChange = { onToggle(it) },
                modifier = Modifier.testTag("merge_dup_checkbox_${group.groupId}")
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${DateUtils.formatDisplayDate(group.entryDate)} • ${group.keptEntry.entry.patientName} • ${group.doctorNameSnapshot}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (group.isUnsure) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("merge_dup_check_badge_${group.groupId}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.ErrorOutline,
                                    contentDescription = str(R.string.scan_check_badge),
                                    tint = MaterialTheme.colorScheme.onError,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = str(R.string.scan_check_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onError
                                )
                            }
                        }
                    }
                    if (group.isMonthLocked) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Lock,
                                    contentDescription = str(R.string.merge_dup_entries_locked_badge),
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = str(R.string.merge_dup_entries_locked_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }

                Text(
                    text = str(R.string.merge_dup_entries_keep_fmt, group.keptEntry.entry.serialNo, removedSerialsText),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                if (!group.unsureReason.isNullOrBlank()) {
                    Text(
                        text = group.unsureReason,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Text(
                    text = str(R.string.merge_dup_entries_add_fmt, addNames),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (dropNames.isNotBlank()) {
                    Text(
                        text = str(R.string.merge_dup_entries_drop_fmt, dropNames),
                        style = MaterialTheme.typography.bodySmall,
                        color = MedicoAmberTertiary,
                        fontWeight = FontWeight.Medium
                    )
                }

                val reductionSuffix = if (group.commissionReductionPaise > 0L) {
                    " (-${MoneyUtils.formatPaise(group.commissionReductionPaise)})"
                } else {
                    ""
                }
                Text(
                    text = str(
                        R.string.merge_dup_entries_comm_fmt,
                        MoneyUtils.formatPaise(group.oldGroupCommissionPaise),
                        MoneyUtils.formatPaise(group.newKeptCommissionPaise),
                        reductionSuffix
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
