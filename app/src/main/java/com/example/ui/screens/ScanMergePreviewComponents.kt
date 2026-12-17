package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Merge
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.DepartmentFilter
import com.example.data.model.TestDepartment
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.DoctorMatchResult
import com.example.domain.MergedPatientEntry
import com.example.domain.MoneyUtils
import com.example.domain.RegisterPageType
import com.example.domain.ScanMergePlanner
import com.example.scan.PreviewDroppedCardNotice
import com.example.scan.PreviewTestSide
import com.example.scan.PreviewUndoSnackbar
import com.example.scan.ProposedMergeCard
import com.example.scan.ProposedMergeTestItem
import com.example.scan.ProposedMergeType
import com.example.scan.ScanMatchMode
import com.example.scan.ScanMergeStepState
import com.example.scan.ScanRegisterUiState
import com.example.ui.components.DepartmentBadge
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MergePreviewScreen(
    proposals: List<ProposedMergeCard>,
    droppedCardNotices: List<PreviewDroppedCardNotice> = emptyList(),
    previewSnackbar: PreviewUndoSnackbar? = null,
    onToggleChecked: (String) -> Unit,
    onMarkDifferentPerson: (ProposedMergeCard) -> Unit,
    onRemoveTest: (sourceEntryId: String, lineId: String) -> Unit = { _, _ -> },
    onUndoRemovedTest: (sourceEntryId: String, removedId: String) -> Unit = { _, _ -> },
    onAddTestClick: (proposalId: String, primaryEntryId: String, secondaryEntryId: String?, targetExistingEntryId: String?) -> Unit = { _, _, _, _ -> },
    onAddedTestPriceChange: (sourceEntryId: String, lineId: String, pricePaise: Long) -> Unit = { _, _, _ -> },
    onUndoSnackbar: () -> Unit = {},
    onDismissSnackbar: () -> Unit = {},
    onMergeSelected: () -> Unit,
    onDismiss: () -> Unit
) {
    val checkedCount = proposals.count { it.isChecked }
    val snackbarHostState = remember { SnackbarHostState() }
    val undoLabel = str(R.string.undo_action)
    var pendingRemoveConfirm by remember { mutableStateOf<ProposedMergeTestItem?>(null) }

    LaunchedEffect(previewSnackbar?.id) {
        if (previewSnackbar == null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            return@LaunchedEffect
        }
        snackbarHostState.currentSnackbarData?.dismiss()
        val dismissJob = launch {
            delay(8_000L)
            snackbarHostState.currentSnackbarData?.dismiss()
        }
        val result = snackbarHostState.showSnackbar(
            message = previewSnackbar.message,
            actionLabel = if (previewSnackbar.undoAction != null) undoLabel else null,
            duration = SnackbarDuration.Indefinite
        )
        dismissJob.cancel()
        if (result == SnackbarResult.ActionPerformed) {
            onUndoSnackbar()
        } else {
            onDismissSnackbar()
        }
    }

    BackHandler(onBack = onDismiss)
    Scaffold(
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.testTag("merge_preview_snackbar_host")
            )
        },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "${str(R.string.scan_merge_preview_title)} (${proposals.size})",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
            Surface(
                tonalElevation = 3.dp,
                modifier = Modifier.testTag("merge_preview_bottom_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("merge_preview_cancel_btn")
                    ) {
                        Text(
                            text = str(R.string.cancel),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onMergeSelected,
                        enabled = checkedCount > 0,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("merge_preview_apply_btn")
                    ) {
                        Text(
                            text = "${str(R.string.scan_merge_selected_btn)} ($checkedCount)",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        if (proposals.isEmpty() && droppedCardNotices.isEmpty()) {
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
                contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                    items(droppedCardNotices, key = { "dropped:${it.proposalId}" }) { notice ->
                        MergePreviewDroppedNoticeCard(
                            notice = notice,
                            onUndoRemovedTest = onUndoRemovedTest,
                            onAddTestClick = {
                                onAddTestClick(
                                    notice.proposalId,
                                    notice.primaryEntryId,
                                    notice.secondaryEntryId,
                                    notice.targetExistingEntryId
                                )
                            }
                        )
                    }
                    items(proposals, key = { it.proposalId }) { card ->
                        MergePreviewProposalCard(
                            card = card,
                            onToggleChecked = { onToggleChecked(card.proposalId) },
                            onMarkDifferentPerson = { onMarkDifferentPerson(card) },
                            onRequestRemoveTest = { item, isLastOfSide ->
                                if (isLastOfSide) {
                                    pendingRemoveConfirm = item
                                } else {
                                    onRemoveTest(item.sourceEntryId, item.lineId)
                                }
                            },
                            onUndoRemovedTest = onUndoRemovedTest,
                            onAddTestClick = {
                                onAddTestClick(
                                    card.proposalId,
                                    card.primaryEntryId,
                                    card.secondaryEntryId,
                                    card.targetExistingEntryId
                                )
                            },
                            onAddedTestPriceChange = onAddedTestPriceChange
                        )
                    }
            }
        }
    }

    val confirmItem = pendingRemoveConfirm
    if (confirmItem != null) {
        AlertDialog(
            onDismissRequest = { pendingRemoveConfirm = null },
            title = { Text(str(R.string.scan_preview_remove_last_title)) },
            text = { Text(str(R.string.scan_preview_remove_last_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRemoveConfirm = null
                        onRemoveTest(confirmItem.sourceEntryId, confirmItem.lineId)
                    },
                    modifier = Modifier.testTag("merge_preview_confirm_remove_last_btn")
                ) {
                    Text(str(R.string.scan_remove_row))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRemoveConfirm = null },
                    modifier = Modifier.testTag("merge_preview_cancel_remove_last_btn")
                ) {
                    Text(str(R.string.cancel))
                }
            }
        )
    }
}

@Composable
fun MergePreviewDialog(
    proposals: List<ProposedMergeCard>,
    droppedCardNotices: List<PreviewDroppedCardNotice> = emptyList(),
    previewSnackbar: PreviewUndoSnackbar? = null,
    onToggleChecked: (String) -> Unit,
    onMarkDifferentPerson: (ProposedMergeCard) -> Unit,
    onRemoveTest: (sourceEntryId: String, lineId: String) -> Unit = { _, _ -> },
    onUndoRemovedTest: (sourceEntryId: String, removedId: String) -> Unit = { _, _ -> },
    onAddTestClick: (proposalId: String, primaryEntryId: String, secondaryEntryId: String?, targetExistingEntryId: String?) -> Unit = { _, _, _, _ -> },
    onAddedTestPriceChange: (sourceEntryId: String, lineId: String, pricePaise: Long) -> Unit = { _, _, _ -> },
    onUndoSnackbar: () -> Unit = {},
    onDismissSnackbar: () -> Unit = {},
    onMergeSelected: () -> Unit,
    onDismiss: () -> Unit
) {
    MergePreviewScreen(
        proposals = proposals,
        droppedCardNotices = droppedCardNotices,
        previewSnackbar = previewSnackbar,
        onToggleChecked = onToggleChecked,
        onMarkDifferentPerson = onMarkDifferentPerson,
        onRemoveTest = onRemoveTest,
        onUndoRemovedTest = onUndoRemovedTest,
        onAddTestClick = onAddTestClick,
        onAddedTestPriceChange = onAddedTestPriceChange,
        onUndoSnackbar = onUndoSnackbar,
        onDismissSnackbar = onDismissSnackbar,
        onMergeSelected = onMergeSelected,
        onDismiss = onDismiss
    )
}

@Composable
private fun MergePreviewDroppedNoticeCard(
    notice: PreviewDroppedCardNotice,
    onUndoRemovedTest: (sourceEntryId: String, removedId: String) -> Unit,
    onAddTestClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("merge_preview_dropped_${notice.proposalId}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = notice.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = str(R.string.scan_preview_no_merge_needed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("merge_preview_no_merge_text_${notice.proposalId}")
                    )
                }
                TextButton(
                    onClick = onAddTestClick,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("merge_preview_notice_add_test_${notice.proposalId}")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(str(R.string.scan_preview_add_test_btn).removePrefix("+ "))
                }
            }
            notice.removedItems.forEach { item ->
                PreviewTestLineRow(
                    item = item,
                    onRemove = {},
                    onUndo = {
                        item.removedId?.let { rid -> onUndoRemovedTest(item.sourceEntryId, rid) }
                    },
                    onPriceChange = {}
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MergePreviewProposalCard(
    card: ProposedMergeCard,
    onToggleChecked: () -> Unit,
    onMarkDifferentPerson: () -> Unit,
    onRequestRemoveTest: (ProposedMergeTestItem, Boolean) -> Unit,
    onUndoRemovedTest: (sourceEntryId: String, removedId: String) -> Unit,
    onAddTestClick: () -> Unit,
    onAddedTestPriceChange: (sourceEntryId: String, lineId: String, pricePaise: Long) -> Unit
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

            // Tests list header + "+ Add test" button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = str(R.string.scan_preview_tests_label),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onAddTestClick,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("merge_preview_add_test_${card.proposalId}")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(str(R.string.scan_preview_add_test_btn).removePrefix("+ "), fontWeight = FontWeight.SemiBold)
                }
            }

            if (card.testItems.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    card.testItems.forEach { item ->
                        val isLastOfSide = when {
                            item.isExistingFrozen || item.isRemoved -> false
                            card.type == ProposedMergeType.ACROSS_PAGES ->
                                (item.side == PreviewTestSide.LEFT && card.leftActiveTestCount <= 1) ||
                                    (item.side == PreviewTestSide.RIGHT && card.rightActiveTestCount <= 1)
                            else -> !item.isDuplicateAlreadyInExisting && card.leftActiveTestCount <= 1
                        }
                        PreviewTestLineRow(
                            item = item,
                            onRemove = { onRequestRemoveTest(item, isLastOfSide) },
                            onUndo = {
                                item.removedId?.let { rid -> onUndoRemovedTest(item.sourceEntryId, rid) }
                            },
                            onPriceChange = { newPaise ->
                                onAddedTestPriceChange(item.sourceEntryId, item.lineId, newPaise)
                            }
                        )
                    }
                }
            }

            // After-merge summary line + live commission preview
            val baseSummary = str(
                R.string.scan_preview_after_merge_fmt,
                card.afterMergeTestCount,
                card.afterMergeUsgCount,
                card.afterMergePathCount,
                MoneyUtils.formatPaise(card.afterMergeTotalPaise)
            )
            val fullSummary = if (card.hasMatchedDoctor || card.afterMergeCommissionPaise > 0L) {
                baseSummary + str(
                    R.string.scan_preview_comm_suffix_fmt,
                    MoneyUtils.formatPaise(card.afterMergeCommissionPaise)
                )
            } else {
                baseSummary
            }
            Text(
                text = fullSummary,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("merge_preview_after_merge_${card.proposalId}")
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
private fun PreviewTestLineRow(
    item: ProposedMergeTestItem,
    onRemove: () -> Unit,
    onUndo: () -> Unit,
    onPriceChange: (Long) -> Unit
) {
    val bgColor = when {
        item.isRemoved -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
        item.isExistingFrozen -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
        item.isAdded -> MedicoEmerald.copy(alpha = 0.08f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    }
    val rowAlpha = when {
        item.isRemoved -> 0.65f
        item.isExistingFrozen -> 0.7f
        else -> 1f
    }
    val tagTint = if (item.pageType == RegisterPageType.USG) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    val tagLabel = if (item.pageType == RegisterPageType.USG) {
        str(R.string.scan_source_page_usg)
    } else {
        str(R.string.scan_source_page_path)
    }
    val decoration = if (item.isRemoved) TextDecoration.LineThrough else TextDecoration.None
    val rowTestTag = when {
        item.isRemoved -> "merge_preview_removed_row_${item.removedId ?: item.lineId}"
        item.isExistingFrozen -> "merge_preview_existing_test_${item.lineId}"
        else -> "merge_preview_test_row_${item.lineId}"
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(rowTestTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = tagTint.copy(alpha = 0.14f),
                modifier = Modifier.alpha(rowAlpha)
            ) {
                Text(
                    text = tagLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = tagTint,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }

            FlowRow(
                modifier = Modifier
                    .weight(1f)
                    .alpha(rowAlpha),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.testName,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = decoration,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                if (item.isExistingFrozen) {
                    SmallPreviewChip(
                        text = str(R.string.scan_preview_existing_tag),
                        bg = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        fg = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (item.isAdded && !item.isRemoved) {
                    SmallPreviewChip(
                        text = str(R.string.scan_preview_added_tag),
                        bg = MedicoEmerald.copy(alpha = 0.18f),
                        fg = MedicoEmerald,
                        tag = "merge_preview_added_tag_${item.lineId}"
                    )
                }
                if (item.isDuplicateAlreadyInExisting && !item.isRemoved) {
                    SmallPreviewChip(
                        text = str(R.string.scan_preview_already_entered_tag),
                        bg = MedicoAmberTertiary.copy(alpha = 0.2f),
                        fg = MedicoAmberTertiary
                    )
                } else if (item.isDuplicateAcrossSides && !item.isRemoved) {
                    SmallPreviewChip(
                        text = str(R.string.scan_preview_duplicate_tag),
                        bg = MedicoAmberTertiary.copy(alpha = 0.2f),
                        fg = MedicoAmberTertiary
                    )
                }
            }

            if (item.isRemoved) {
                Text(
                    text = MoneyUtils.formatPaise(item.pricePaise),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMono,
                    textDecoration = TextDecoration.LineThrough,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.alpha(rowAlpha)
                )
                TextButton(
                    onClick = onUndo,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("merge_preview_undo_test_${item.removedId ?: item.lineId}")
                ) {
                    Text(str(R.string.undo_action), fontWeight = FontWeight.Bold)
                }
            } else if (item.isExistingFrozen) {
                Text(
                    text = MoneyUtils.formatPaise(item.pricePaise),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .alpha(rowAlpha)
                )
            } else {
                if (item.isAdded) {
                    var priceText by remember(item.lineId) {
                        mutableStateOf(MoneyUtils.paiseToEditableRupees(item.pricePaise))
                    }
                    LaunchedEffect(item.pricePaise) {
                        val parsed = MoneyUtils.parseRupeesToPaise(priceText)
                        if (parsed != item.pricePaise) {
                            priceText = MoneyUtils.paiseToEditableRupees(item.pricePaise)
                        }
                    }
                    val priceCd = str(R.string.scan_preview_price_cd)
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == '.' }
                            if (filtered.count { it == '.' } <= 1) {
                                priceText = filtered
                                val parsed = if (filtered.isBlank()) 0L else MoneyUtils.parseRupeesToPaise(filtered)
                                if (parsed != null && parsed >= 0L) {
                                    onPriceChange(parsed)
                                }
                            }
                        },
                        singleLine = true,
                        prefix = { Text("₹", style = MaterialTheme.typography.labelSmall) },
                        textStyle = TextStyle(
                            fontFamily = JetBrainsMono,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End
                        ),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .widthIn(min = 78.dp, max = 92.dp)
                            .semantics { contentDescription = priceCd }
                            .testTag("merge_preview_price_input_${item.lineId}")
                    )
                } else {
                    Text(
                        text = MoneyUtils.formatPaise(item.pricePaise),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("merge_preview_remove_test_${item.lineId}")
                ) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = str(R.string.scan_preview_remove_test_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallPreviewChip(
    text: String,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
    tag: String? = null
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = bg,
        modifier = if (tag != null) Modifier.testTag(tag) else Modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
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

@Composable
fun MultiSelectTestPickerDialog(
    tests: List<TestCatalogEntity>,
    onConfirm: (List<TestCatalogEntity>) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var deptFilter by remember { mutableStateOf(DepartmentFilter.ALL) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }

    val filtered = remember(tests, query, deptFilter) {
        tests.filter { t ->
            val matchDept = when (deptFilter) {
                DepartmentFilter.ALL -> true
                DepartmentFilter.USG -> t.department == TestDepartment.USG
                DepartmentFilter.PATHOLOGY -> t.department == TestDepartment.PATHOLOGY
                DepartmentFilter.XRAY -> t.department == TestDepartment.XRAY
            }
            matchDept && DoctorCommissionCalculator.matchesTestQuery(t, query)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .navigationBarsPadding()
                .imePadding()
                .testTag("multi_test_picker_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 340.dp, max = 600.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = str(R.string.pick_test),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = str(R.string.close))
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(str(R.string.search_test_hint)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = str(R.string.close))
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("multi_test_picker_search")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        DepartmentFilter.ALL to str(R.string.dept_all),
                        DepartmentFilter.USG to str(R.string.dept_usg),
                        DepartmentFilter.PATHOLOGY to str(R.string.dept_pathology),
                        DepartmentFilter.XRAY to str(R.string.dept_xray)
                    ).forEach { (df, label) ->
                        FilterChip(
                            selected = deptFilter == df,
                            onClick = { deptFilter = df },
                            label = { Text(label) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("multi_test_picker_dept_${df.name}")
                        )
                    }
                }

                if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyStateCard(
                            icon = Icons.Outlined.SearchOff,
                            title = str(R.string.no_result)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.id }) { test ->
                            val isChecked = test.id in selectedIds
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isChecked) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                },
                                onClick = {
                                    selectedIds = if (isChecked) selectedIds - test.id else selectedIds + test.id
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("multi_test_picker_item_${test.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            selectedIds = if (checked) selectedIds + test.id else selectedIds - test.id
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = test.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            DepartmentBadge(department = test.department)
                                        }
                                    }
                                    Text(
                                        text = MoneyUtils.formatPaise(test.defaultPricePaise),
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("multi_test_picker_cancel_btn")
                    ) {
                        Text(str(R.string.cancel))
                    }
                    Button(
                        onClick = {
                            val picked = tests.filter { it.id in selectedIds }
                            onConfirm(picked)
                        },
                        enabled = selectedIds.isNotEmpty(),
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                            .testTag("multi_test_picker_confirm_btn")
                    ) {
                        Text(
                            text = str(R.string.scan_preview_add_selected_n_fmt, selectedIds.size),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
