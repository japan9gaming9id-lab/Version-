package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Merge
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.domain.DoctorMatchResult
import com.example.domain.MergedPatientEntry
import com.example.domain.MoneyUtils
import com.example.domain.RegisterPageType
import com.example.domain.ScanMergePlanner
import com.example.scan.ProposedMergeCard
import com.example.scan.ProposedMergeType
import com.example.scan.ScanMatchMode
import com.example.scan.ScanMergeStepState
import com.example.scan.ScanRegisterUiState
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScanMergeHeaderCard(
    scanState: ScanRegisterUiState,
    onOpenMergePreview: () -> Unit,
    onRecheckMerges: () -> Unit,
    onUndoMergeAll: () -> Unit,
    onMatchModeChange: (ScanMatchMode) -> Unit,
    onDismissNewMergeBanner: () -> Unit
) {
    val counts = scanState.mergePreviewCounts
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scan_merge_step_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = str(
                    R.string.scan_pre_merge_summary_fmt,
                    counts.totalReadRows,
                    counts.usgRowsCount,
                    counts.pathologyRowsCount,
                    counts.crossPageMergeCount,
                    counts.existingMergeCount,
                    counts.checkNeededCount
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.testTag("scan_pre_merge_summary_text")
            )

            // Match Mode Selector: Strict / Normal / Loose
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${str(R.string.scan_match_mode_label)}:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                listOf(
                    ScanMatchMode.STRICT to str(R.string.scan_match_mode_strict),
                    ScanMatchMode.NORMAL to str(R.string.scan_match_mode_normal),
                    ScanMatchMode.LOOSE to str(R.string.scan_match_mode_loose)
                ).forEach { (mode, label) ->
                    FilterChip(
                        selected = scanState.matchMode == mode,
                        onClick = { onMatchModeChange(mode) },
                        enabled = !scanState.isReading && !scanState.isSaving,
                        label = { Text(label, maxLines = 1) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("scan_match_mode_${mode.name}")
                    )
                }
            }

            // New merge possible banner (after doctor/test edit)
            val bannerName = scanState.newMergeBannerPatientName
            if (!bannerName.isNullOrBlank() && scanState.proposedMerges.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_new_merge_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = str(
                                R.string.scan_new_merge_banner_fmt,
                                bannerName,
                                scanState.newMergeBannerRowCount.coerceAtLeast(2)
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                onDismissNewMergeBanner()
                                onOpenMergePreview()
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("scan_new_merge_review_btn")
                        ) {
                            Text(str(R.string.scan_review_action), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Last merge summary ("N merged: Ram Kumar, Sita Devi...")
            val resultMessage = scanState.lastMergeResultMessage
            if (!resultMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MedicoEmerald.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_merge_result_banner")
                ) {
                    Text(
                        text = resultMessage,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = MedicoEmerald,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onOpenMergePreview,
                    enabled = !scanState.isReading && !scanState.isSaving && scanState.proposedMerges.isNotEmpty(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("scan_open_merge_preview_btn")
                ) {
                    Icon(Icons.Outlined.Merge, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${str(R.string.scan_merge_preview_btn)} (${scanState.proposedMerges.size})",
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(
                    onClick = onRecheckMerges,
                    enabled = !scanState.isReading && !scanState.isSaving,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("scan_recheck_merges_btn")
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.scan_recheck_merges_btn))
                }
                if (scanState.mergeStepState == ScanMergeStepState.MERGED ||
                    scanState.reviewEntries.any { it.canSplit }
                ) {
                    OutlinedButton(
                        onClick = onUndoMergeAll,
                        enabled = !scanState.isReading && !scanState.isSaving,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("scan_undo_merge_all_btn")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Undo,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(str(R.string.scan_undo_merge_all))
                    }
                }
            }
        }
    }
}

@Composable
fun ManualMergeBar(
    selectedCount: Int,
    onMergeSelected: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scan_manual_merge_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = str(R.string.n_selected_fmt, selectedCount),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("scan_manual_merge_cancel_btn")
                ) {
                    Text(str(R.string.cancel))
                }
                Button(
                    onClick = onMergeSelected,
                    enabled = selectedCount >= 2,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("scan_manual_merge_confirm_btn")
                ) {
                    Text(str(R.string.scan_merge_these_n_fmt, selectedCount))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MergePreviewDialog(
    proposals: List<ProposedMergeCard>,
    onToggleChecked: (String) -> Unit,
    onMarkDifferentPerson: (ProposedMergeCard) -> Unit,
    onMergeSelected: () -> Unit,
    onDismiss: () -> Unit
) {
    val checkedCount = proposals.count { it.isChecked }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler(onBack = onDismiss)
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "${str(R.string.scan_merge_preview_title)} (${proposals.size})",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("merge_preview_close_btn")
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = str(R.string.cancel))
                        }
                    }
                )
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("merge_preview_cancel_btn")
                        ) {
                            Text(str(R.string.cancel))
                        }
                        Button(
                            onClick = onMergeSelected,
                            enabled = checkedCount > 0,
                            modifier = Modifier
                                .weight(1.4f)
                                .heightIn(min = 48.dp)
                                .testTag("merge_preview_apply_btn")
                        ) {
                            Text("${str(R.string.scan_merge_selected_btn)} ($checkedCount)", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        ) { innerPadding ->
            if (proposals.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = str(R.string.scan_no_proposals_msg),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .testTag("merge_preview_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(proposals, key = { it.proposalId }) { card ->
                        MergePreviewProposalCard(
                            card = card,
                            onToggleChecked = { onToggleChecked(card.proposalId) },
                            onMarkDifferentPerson = { onMarkDifferentPerson(card) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MergePreviewProposalCard(
    card: ProposedMergeCard,
    onToggleChecked: () -> Unit,
    onMarkDifferentPerson: () -> Unit
) {
    val borderColor = when {
        card.isUnsure || card.isMonthLocked -> MedicoAmberTertiary
        card.isChecked -> MedicoEmerald
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.2.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("merge_preview_card_${card.proposalId}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Checkbox(
                        checked = card.isChecked,
                        enabled = !card.isMonthLocked,
                        onCheckedChange = { onToggleChecked() },
                        modifier = Modifier.testTag("merge_preview_checkbox_${card.proposalId}")
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (card.type == ProposedMergeType.ACROSS_PAGES) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MedicoEmerald.copy(alpha = 0.16f)
                        }
                    ) {
                        Text(
                            text = if (card.type == ProposedMergeType.ACROSS_PAGES) {
                                str(R.string.scan_merge_type_across_pages)
                            } else {
                                str(R.string.scan_merge_type_into_existing_fmt, card.targetSerialNo ?: 0)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (card.type == ProposedMergeType.ACROSS_PAGES) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MedicoEmerald
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (card.isUnsure) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.error
                        ) {
                            Text(
                                text = str(R.string.scan_check_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            // Side A & Side B comparison
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SideSummaryLine(
                        name = card.leftName,
                        age = card.leftAge,
                        doctor = card.leftDoctor,
                        tags = card.leftTags
                    )
                    HorizontalDivider()
                    SideSummaryLine(
                        name = card.rightName,
                        age = card.rightAge,
                        doctor = card.rightDoctor,
                        tags = card.rightTags
                    )
                }
            }

            // Explicit reason line
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (card.isUnsure) {
                    Icon(
                        Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = MedicoAmberTertiary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = card.reasonLine,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = if (card.isUnsure) MedicoAmberTertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("merge_preview_reason_${card.proposalId}")
                )
            }

            // After-merge summary line
            Text(
                text = str(
                    R.string.scan_preview_after_merge_fmt,
                    card.afterMergeTestCount,
                    card.afterMergeUsgCount,
                    card.afterMergePathCount,
                    MoneyUtils.formatPaise(card.afterMergeTotalPaise)
                ),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (card.duplicateTestsRemovedCount > 0) {
                val droppedLabel = card.duplicateTestsRemovedNames.joinToString(", ")
                Text(
                    text = if (card.duplicateTestsRemovedCount == 1) {
                        str(R.string.scan_repeated_test_removed_one_fmt, droppedLabel)
                    } else {
                        str(R.string.scan_repeated_tests_removed_many_fmt, card.duplicateTestsRemovedCount, droppedLabel)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MedicoAmberTertiary
                )
            }

            if (card.isMonthLocked) {
                Text(
                    text = str(R.string.scan_month_locked_merge_msg),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(
                    onClick = onMarkDifferentPerson,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("merge_preview_diff_person_${card.proposalId}")
                ) {
                    Icon(Icons.Outlined.PersonOff, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.scan_different_person))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SideSummaryLine(
    name: String,
    age: String,
    doctor: String,
    tags: List<RegisterPageType>
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        tags.forEach { tag ->
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = if (tag == RegisterPageType.USG) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                } else {
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
                }
            ) {
                Text(
                    text = if (tag == RegisterPageType.USG) str(R.string.scan_source_page_usg) else str(R.string.scan_source_page_path),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (tag == RegisterPageType.USG) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
        val agePart = if (age.isNotBlank()) ", $age" else ""
        Text(
            text = "${name.ifBlank { "Unnamed" }}$agePart • $doctor",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ManualMergeConfirmDialog(
    selectedRows: List<MergedPatientEntry>,
    onConfirm: (name: String, age: String, doctorMatch: DoctorMatchResult, rawDoctor: String) -> Unit,
    onDismiss: () -> Unit
) {
    if (selectedRows.size < 2) return
    var pickedIdx by remember(selectedRows) { mutableIntStateOf(0) }
    val safeIdx = pickedIdx.coerceIn(0, selectedRows.lastIndex)
    val chosen = selectedRows[safeIdx]

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.scan_manual_merge_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                selectedRows.forEachIndexed { idx, row ->
                    val docLabel = ScanMergePlanner.doctorDisplayLabel(row.doctorMatch, row.rawDoctorName)
                    val agePart = if (row.age.isNotBlank()) " (${row.age})" else ""
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (idx == safeIdx) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        onClick = { pickedIdx = idx },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RadioButton(selected = idx == safeIdx, onClick = { pickedIdx = idx })
                            Column {
                                Text(
                                    text = "${row.patientName.ifBlank { "Unnamed" }}$agePart",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "$docLabel • ${row.tests.size} test(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        chosen.patientName,
                        chosen.age,
                        chosen.doctorMatch,
                        chosen.rawDoctorName
                    )
                },
                modifier = Modifier.testTag("manual_merge_dialog_confirm_btn")
            ) {
                Text(str(R.string.scan_merge_these_n_fmt, selectedRows.size))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) }
        }
    )
}

@Composable
fun MoveTestTargetDialog(
    sourceEntry: MergedPatientEntry,
    candidates: List<MergedPatientEntry>,
    onPickTarget: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.scan_move_test_dialog_title)) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(candidates, key = { it.id }) { target ->
                    val docLabel = ScanMergePlanner.doctorDisplayLabel(target.doctorMatch, target.rawDoctorName)
                    val agePart = if (target.age.isNotBlank()) " (${target.age})" else ""
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        onClick = { onPickTarget(target.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("move_test_target_${target.id}")
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "${target.patientName.ifBlank { "Unnamed" }}$agePart",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "$docLabel • ${target.tests.size} test(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) }
        }
    )
}
