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
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Merge
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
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
import com.example.data.repository.DoctorBalanceSummary
import com.example.domain.DateUtils
import com.example.domain.EntryPaymentMismatchIssue
import com.example.domain.LedgerFixRequest
import com.example.domain.MoneyUtils
import com.example.domain.OrphanPaymentIssue
import com.example.ui.LabViewModel
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CheckLedgerScreen(
    viewModel: LabViewModel,
    doctorIdFilter: String? = null,
    onOpenDoctorLedger: (String) -> Unit,
    onOpenMergeDuplicates: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val report by viewModel.ledgerHealthReport.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanningLedger.collectAsStateWithLifecycle()
    val isFixing by viewModel.isFixingLedger.collectAsStateWithLifecycle()
    val doctors by viewModel.doctors.collectAsStateWithLifecycle()

    val scopedDoctor = remember(doctors, doctorIdFilter) {
        if (doctorIdFilter != null) doctors.find { it.id == doctorIdFilter } else null
    }

    var selectedMismatchIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedOrphanIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingConfirmRequests by remember { mutableStateOf<List<LedgerFixRequest>?>(null) }
    var lastResultMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(doctorIdFilter) {
        viewModel.scanLedgerHealth(doctorIdFilter)
    }

    LaunchedEffect(report) {
        val current = report
        if (current != null) {
            selectedMismatchIds = current.mismatchedEntries
                .filter { it.autoFixSelectedByDefault }
                .map { it.entryId }
                .toSet()
            selectedOrphanIds = current.orphanPayments
                .filter { it.isFixable }
                .map { it.payment.id }
                .toSet()
        } else {
            selectedMismatchIds = emptySet()
            selectedOrphanIds = emptySet()
        }
    }

    val selectedBatchRequests = remember(report, selectedMismatchIds, selectedOrphanIds) {
        val current = report ?: return@remember emptyList()
        val mismatchReqs = current.mismatchedEntries
            .filter { it.isFixable && it.entryId in selectedMismatchIds }
            .map {
                LedgerFixRequest.FixEntryMismatch(
                    entryId = it.entryId,
                    expectedCommissionPaise = it.commissionPaise,
                    expectedCurrentPaidPaise = it.paidAutoPaise
                )
            }
        val orphanReqs = current.orphanPayments
            .filter { it.isFixable && it.payment.id in selectedOrphanIds }
            .map { LedgerFixRequest.ReverseOrphanPayment(paymentId = it.payment.id) }
        mismatchReqs + orphanReqs
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(str(R.string.check_ledger_title), fontWeight = FontWeight.Bold)
                        if (scopedDoctor != null) {
                            Text(
                                text = scopedDoctor.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("check_ledger_back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.scanLedgerHealth(doctorIdFilter) },
                        enabled = !isScanning && !isFixing,
                        modifier = Modifier.testTag("check_ledger_refresh")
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
                val current = report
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.FactCheck,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = when {
                                    isScanning && current == null -> str(R.string.loading)
                                    current == null -> str(R.string.check_ledger_title)
                                    current.totalIssuesCount == 0 -> str(R.string.check_ledger_all_clean)
                                    else -> "${current.mismatchedEntries.size} mismatches • ${current.orphanPayments.size} orphan • ${current.overpaidDoctors.size} overpaid • ${current.duplicateEntryGroups.size} duplicates"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("check_ledger_summary_text")
                            )
                        }
                        Text(
                            text = str(R.string.check_ledger_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (!lastResultMessage.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MedicoEmerald.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("check_ledger_done_banner")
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
                                    viewModel.scanLedgerHealth(doctorIdFilter)
                                },
                                enabled = !isScanning && !isFixing,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("check_ledger_scan_again_btn")
                            ) {
                                if (isScanning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(str(R.string.scan_again), maxLines = 1)
                            }
                            Button(
                                onClick = { pendingConfirmRequests = selectedBatchRequests },
                                enabled = !isScanning && !isFixing && selectedBatchRequests.isNotEmpty(),
                                modifier = Modifier
                                    .weight(1.2f)
                                    .heightIn(min = 48.dp)
                                    .testTag("check_ledger_fix_all_btn")
                            ) {
                                if (isFixing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Outlined.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = str(R.string.check_ledger_fix_all, selectedBatchRequests.size),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            val current = report
            if (current != null && current.totalIssuesCount == 0) {
                item {
                    EmptyStateCard(
                        icon = Icons.Outlined.CheckCircle,
                        title = str(R.string.check_ledger_title),
                        subtitle = str(R.string.check_ledger_all_clean)
                    )
                }
            } else if (current != null) {
                // Section 1: Entry Payment Mismatches
                if (current.mismatchedEntries.isNotEmpty()) {
                    item {
                        LedgerSectionHeader("${str(R.string.check_ledger_mismatches_title)} (${current.mismatchedEntries.size})")
                    }
                    items(current.mismatchedEntries, key = { "mismatch_${it.entryId}" }) { issue ->
                        MismatchIssueCard(
                            issue = issue,
                            showDoctorName = doctorIdFilter == null,
                            checked = issue.entryId in selectedMismatchIds,
                            enabled = !isFixing && issue.isFixable,
                            onToggle = { nextChecked ->
                                if (issue.isFixable) {
                                    selectedMismatchIds = if (nextChecked) {
                                        selectedMismatchIds + issue.entryId
                                    } else {
                                        selectedMismatchIds - issue.entryId
                                    }
                                }
                            },
                            onFixSingle = {
                                pendingConfirmRequests = listOf(
                                    LedgerFixRequest.FixEntryMismatch(
                                        entryId = issue.entryId,
                                        expectedCommissionPaise = issue.commissionPaise,
                                        expectedCurrentPaidPaise = issue.paidAutoPaise
                                    )
                                )
                            }
                        )
                    }
                }

                // Section 2: Payments for Deleted Entries
                if (current.orphanPayments.isNotEmpty()) {
                    item {
                        LedgerSectionHeader("${str(R.string.check_ledger_orphans_title)} (${current.orphanPayments.size})")
                    }
                    items(current.orphanPayments, key = { "orphan_${it.payment.id}" }) { orphan ->
                        OrphanPaymentIssueCard(
                            issue = orphan,
                            showDoctorName = doctorIdFilter == null,
                            checked = orphan.payment.id in selectedOrphanIds,
                            enabled = !isFixing && orphan.isFixable,
                            onToggle = { nextChecked ->
                                if (orphan.isFixable) {
                                    selectedOrphanIds = if (nextChecked) {
                                        selectedOrphanIds + orphan.payment.id
                                    } else {
                                        selectedOrphanIds - orphan.payment.id
                                    }
                                }
                            },
                            onFixSingle = {
                                pendingConfirmRequests = listOf(
                                    LedgerFixRequest.ReverseOrphanPayment(paymentId = orphan.payment.id)
                                )
                            }
                        )
                    }
                }

                // Section 3: Overpaid Doctors
                if (current.overpaidDoctors.isNotEmpty()) {
                    item {
                        LedgerSectionHeader("${str(R.string.check_ledger_overpaid_title)} (${current.overpaidDoctors.size})")
                    }
                    items(current.overpaidDoctors, key = { "overpaid_${it.doctor.id}" }) { bal ->
                        OverpaidDoctorHealthCard(
                            summary = bal,
                            onOpenLedger = { onOpenDoctorLedger(bal.doctor.id) }
                        )
                    }
                }

                // Section 4: Duplicate Same-Day Entries
                if (current.duplicateEntryGroups.isNotEmpty()) {
                    item {
                        LedgerSectionHeader("${str(R.string.check_ledger_duplicates_title)} (${current.duplicateEntryGroups.size})")
                    }
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MedicoAmberTertiary.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                                .testTag("check_ledger_duplicates_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val exactCount = current.duplicateEntryGroups.count { !it.isUnsure }
                                val unsureCount = current.duplicateEntryGroups.count { it.isUnsure }
                                Text(
                                    text = str(R.string.merge_dup_entries_summary_fmt, exactCount, unsureCount),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = str(R.string.merge_duplicate_entries_sub),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = onOpenMergeDuplicates,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("check_ledger_open_merge_btn")
                                ) {
                                    Icon(Icons.Outlined.Merge, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(str(R.string.open_merge_duplicates))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val confirmList = pendingConfirmRequests
    if (confirmList != null) {
        AlertDialog(
            onDismissRequest = { pendingConfirmRequests = null },
            title = { Text(str(R.string.check_ledger_confirm_title)) },
            text = { Text(str(R.string.check_ledger_confirm_msg_fmt, confirmList.size)) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConfirmRequests = null
                        errorMessage = null
                        viewModel.fixLedgerItems(
                            requests = confirmList,
                            doctorIdFilter = doctorIdFilter,
                            onDone = { res ->
                                val balText = MoneyUtils.formatPendingOrOverpaid(res.updatedPendingPaise, compact = true)
                                lastResultMessage = "${res.fixedCount} item(s) fixed • $balText"
                            },
                            onError = { err -> errorMessage = err }
                        )
                    },
                    modifier = Modifier.testTag("check_ledger_confirm_btn")
                ) {
                    Text(str(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmRequests = null }) {
                    Text(str(R.string.cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MismatchIssueCard(
    issue: EntryPaymentMismatchIssue,
    showDoctorName: Boolean,
    checked: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onFixSingle: () -> Unit
) {
    val borderColor = if (issue.isMonthLocked) {
        MaterialTheme.colorScheme.outlineVariant
    } else {
        MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (issue.isMonthLocked) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled) { onToggle(!checked) }
            .testTag("check_ledger_mismatch_${issue.entryId}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Checkbox(
                checked = checked,
                enabled = enabled,
                onCheckedChange = { onToggle(it) },
                modifier = Modifier.testTag("check_ledger_mismatch_cb_${issue.entryId}")
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "#${issue.serialNo} • ${DateUtils.formatDisplayDate(issue.entryDate)} • ${issue.patientName}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (issue.isMonthLocked) {
                        LockedMonthPill()
                    }
                }
                if (showDoctorName) {
                    Text(
                        text = issue.doctorName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = "Commission ${MoneyUtils.formatPaise(issue.commissionPaise)} • Paid (AUTO) ${MoneyUtils.formatPaise(issue.paidAutoPaise)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMono
                )
                val deltaText = if (issue.deltaPaise > 0L) {
                    "Fix adds AUTO payment ${MoneyUtils.formatPaise(issue.deltaPaise)}"
                } else {
                    "Fix adds AUTO reversal ${MoneyUtils.formatPaise(-issue.deltaPaise)}"
                }
                Text(
                    text = deltaText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold
                )
                if (issue.coveredByManualPayments) {
                    Text(
                        text = "Doctor balance is already settled/overpaid by manual payments",
                        style = MaterialTheme.typography.labelSmall,
                        color = MedicoAmberTertiary
                    )
                }
            }
            if (issue.isFixable) {
                OutlinedButton(
                    onClick = onFixSingle,
                    enabled = enabled,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("check_ledger_fix_mismatch_${issue.entryId}")
                ) {
                    Text(str(R.string.check_ledger_fix_action))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrphanPaymentIssueCard(
    issue: OrphanPaymentIssue,
    showDoctorName: Boolean,
    checked: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onFixSingle: () -> Unit
) {
    val borderColor = if (issue.isMonthLocked) {
        MaterialTheme.colorScheme.outlineVariant
    } else {
        MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (issue.isMonthLocked) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled) { onToggle(!checked) }
            .testTag("check_ledger_orphan_${issue.payment.id}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Checkbox(
                checked = checked,
                enabled = enabled,
                onCheckedChange = { onToggle(it) },
                modifier = Modifier.testTag("check_ledger_orphan_cb_${issue.payment.id}")
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${DateUtils.formatDisplayDate(issue.payment.paymentDate)} • ${MoneyUtils.formatPaise(issue.payment.amountPaise)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold
                    )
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
                                Icons.Outlined.ErrorOutline,
                                contentDescription = str(R.string.entry_deleted_not_reversed),
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = str(R.string.entry_deleted_not_reversed),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                    if (issue.isMonthLocked) {
                        LockedMonthPill()
                    }
                }
                if (showDoctorName) {
                    Text(
                        text = issue.doctorName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = issue.targetLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (issue.isFixable) {
                OutlinedButton(
                    onClick = onFixSingle,
                    enabled = enabled,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("check_ledger_fix_orphan_${issue.payment.id}")
                ) {
                    Text(str(R.string.check_ledger_fix_action))
                }
            }
        }
    }
}

@Composable
private fun OverpaidDoctorHealthCard(
    summary: DoctorBalanceSummary,
    onOpenLedger: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MedicoEmerald.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            .clickable(onClick = onOpenLedger)
            .testTag("check_ledger_overpaid_${summary.doctor.id}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = summary.doctor.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                if (summary.doctor.clinic.isNotBlank()) {
                    Text(
                        text = summary.doctor.clinic,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.Outlined.WarningAmber,
                    contentDescription = str(R.string.overpaid_advance_label),
                    tint = MedicoEmerald,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = MoneyUtils.formatPendingOrOverpaid(summary.pendingPaise, compact = false),
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    color = MedicoEmerald
                )
            }
        }
    }
}

@Composable
private fun LedgerSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
    )
}

@Composable
private fun LockedMonthPill() {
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
                contentDescription = str(R.string.locked_month_cannot_fix),
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = str(R.string.locked_month_cannot_fix),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}
