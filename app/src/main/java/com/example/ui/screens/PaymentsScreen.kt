@file:OptIn(ExperimentalLayoutApi::class)

package com.example.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.entity.PaymentEntity
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.repository.DoctorBalanceSummary
import com.example.domain.DateUtils
import com.example.domain.MoneyUtils
import com.example.domain.PatientLedgerPlanner
import com.example.ui.LabViewModel
import com.example.ui.components.DateInputField
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SearchableDoctorPickerDialog
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str

private enum class PaymentFilterType {
    ALL,
    MANUAL,
    AUTO,
    REVERSAL
}

@Composable
fun PaymentsScreen(
    viewModel: LabViewModel,
    onOpenDoctorLedger: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val balances by viewModel.doctorBalances.collectAsStateWithLifecycle()
    val payments by viewModel.payments.collectAsStateWithLifecycle()
    val doctors by viewModel.doctors.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val lockedMonths by viewModel.lockedMonths.collectAsStateWithLifecycle()

    val doctorById = remember(doctors) { doctors.associateBy { it.id } }
    val entriesById = remember(entries) { entries.associateBy { it.entry.id } }
    val lockedMonthSet = remember(lockedMonths) { lockedMonths.map { it.monthKey }.toSet() }
    val autoCls = remember(payments) { PatientLedgerPlanner.classifyAutoPayments(payments) }
    val reversedIds = remember(payments) { payments.mapNotNull { it.reversedPaymentId }.toHashSet() }
    val undoneReversalIds = remember(payments) {
        payments.filter { it.source == PaymentSource.REVERSAL_UNDO && !it.linkedPaymentId.isNullOrBlank() }
            .mapNotNull { it.linkedPaymentId }
            .toHashSet()
    }
    val netByMissingEntryId = remember(payments, entriesById) {
        PatientLedgerPlanner.computeNetByMissingEntryId(payments, entriesById.keys)
    }
    val pendingByDoctorId = remember(balances) { balances.associate { it.doctor.id to it.pendingPaise } }
    val pendingDoctors = remember(balances) {
        balances.filter { it.pendingPaise > 0L }.sortedByDescending { it.pendingPaise }
    }
    val overpaidDoctors = remember(balances) {
        balances.filter { it.pendingPaise < 0L }.sortedBy { it.pendingPaise }
    }

    var preselectedDoctorId by remember { mutableStateOf<String?>(null) }
    var showPayDialog by remember { mutableStateOf(false) }
    var confirmReversalPayment by remember { mutableStateOf<PaymentEntity?>(null) }
    var confirmUndoReversalPayment by remember { mutableStateOf<PaymentEntity?>(null) }
    var confirmDeleteManualPayment by remember { mutableStateOf<PaymentEntity?>(null) }
    var filterType by remember { mutableStateOf(PaymentFilterType.ALL) }
    var selectedDoctorFilterId by remember { mutableStateOf<String?>(null) }
    var showFilterDoctorPicker by remember { mutableStateOf(false) }

    val filteredPayments = remember(payments, autoCls, filterType, selectedDoctorFilterId) {
        payments.filter { p ->
            val matchType = when (filterType) {
                PaymentFilterType.ALL -> true
                PaymentFilterType.MANUAL -> !autoCls.isAutoRelated(p)
                PaymentFilterType.AUTO -> autoCls.isAutoRelated(p)
                PaymentFilterType.REVERSAL -> p.isReversal || p.source == PaymentSource.REVERSAL_UNDO
            }
            val matchDoc = selectedDoctorFilterId == null || p.doctorId == selectedDoctorFilterId
            matchType && matchDoc
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    preselectedDoctorId = pendingDoctors.firstOrNull()?.doctor?.id ?: doctors.firstOrNull()?.id
                    showPayDialog = true
                },
                modifier = Modifier.testTag("record_payment_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = str(R.string.record_payment))
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = str(R.string.doctors_pending_balances),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (pendingDoctors.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Outlined.AccountBalanceWallet,
                        title = "All doctor accounts settled",
                        subtitle = "No pending commission balances."
                    )
                }
            } else {
                items(pendingDoctors, key = { "pending_${it.doctor.id}" }) { bal ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenDoctorLedger(bal.doctor.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(bal.doctor.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                if (bal.doctor.clinic.isNotBlank()) {
                                    Text(
                                        text = bal.doctor.clinic,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "Pending: ${MoneyUtils.formatPaise(bal.pendingPaise)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMono,
                                    color = MedicoAmberTertiary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Button(
                                onClick = {
                                    preselectedDoctorId = bal.doctor.id
                                    showPayDialog = true
                                }
                            ) {
                                Text(str(R.string.pay_full))
                            }
                        }
                    }
                }
            }

            if (overpaidDoctors.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = str(R.string.overpaid_doctors_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(overpaidDoctors, key = { "overpaid_${it.doctor.id}" }) { bal ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenDoctorLedger(bal.doctor.id) }
                            .testTag("payments_overpaid_${bal.doctor.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(bal.doctor.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                if (bal.doctor.clinic.isNotBlank()) {
                                    Text(
                                        text = bal.doctor.clinic,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = MoneyUtils.formatPendingOrOverpaid(bal.pendingPaise, compact = false),
                                style = MaterialTheme.typography.labelLarge,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = MedicoEmerald
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Add-Only Payment Ledger (${filteredPayments.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = filterType == PaymentFilterType.ALL,
                            onClick = { filterType = PaymentFilterType.ALL },
                            label = { Text(str(R.string.payment_source_all)) },
                            modifier = Modifier.testTag("ledger_filter_all")
                        )
                        FilterChip(
                            selected = filterType == PaymentFilterType.MANUAL,
                            onClick = { filterType = PaymentFilterType.MANUAL },
                            label = { Text(str(R.string.payment_source_manual)) },
                            modifier = Modifier.testTag("ledger_filter_manual")
                        )
                        FilterChip(
                            selected = filterType == PaymentFilterType.AUTO,
                            onClick = { filterType = PaymentFilterType.AUTO },
                            label = { Text(str(R.string.payment_source_auto)) },
                            modifier = Modifier.testTag("ledger_filter_auto")
                        )
                        FilterChip(
                            selected = filterType == PaymentFilterType.REVERSAL,
                            onClick = { filterType = PaymentFilterType.REVERSAL },
                            label = { Text(str(R.string.payment_source_reversal)) },
                            modifier = Modifier.testTag("ledger_filter_reversal")
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val selectedFilterDoc = selectedDoctorFilterId?.let { doctorById[it] }
                        FilterChip(
                            selected = selectedFilterDoc != null,
                            onClick = { showFilterDoctorPicker = true },
                            leadingIcon = { Icon(Icons.Outlined.PersonSearch, contentDescription = str(R.string.filter_by_doctor)) },
                            label = { Text(selectedFilterDoc?.name ?: str(R.string.all_doctors_filter)) },
                            modifier = Modifier.testTag("ledger_filter_doctor")
                        )
                        if (selectedFilterDoc != null) {
                            FilterChip(
                                selected = false,
                                onClick = { selectedDoctorFilterId = null },
                                leadingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Clear") },
                                label = { Text("Clear") },
                                modifier = Modifier.testTag("ledger_filter_doctor_clear")
                            )
                        }
                    }
                }
            }

            if (filteredPayments.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Outlined.AccountBalanceWallet,
                        title = str(R.string.no_payments_yet),
                        actionLabel = str(R.string.record_payment),
                        onAction = {
                            preselectedDoctorId = pendingDoctors.firstOrNull()?.doctor?.id ?: doctors.firstOrNull()?.id
                            showPayDialog = true
                        }
                    )
                }
            } else {
                items(filteredPayments, key = { it.id }) { pay ->
                    val docName = doctorById[pay.doctorId]?.name ?: "Doctor"
                    val isAutoRow = autoCls.isAutoRelated(pay)
                    val isMonthLocked = lockedMonthSet.contains(DateUtils.monthKeyOf(pay.paymentDate))
                    val isAlreadyReversed = reversedIds.contains(pay.id)
                    val isUndone = pay.isReversal && undoneReversalIds.contains(pay.id)
                    val targetInfo = PatientLedgerPlanner.resolvePaymentTargetInfo(pay, entriesById)
                    val isOrphan = !isAutoRow && PatientLedgerPlanner.isOrphanUnreversed(pay, entriesById, reversedIds, netByMissingEntryId)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = docName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (isAutoRow) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = when {
                                                pay.source == PaymentSource.REVERSAL_UNDO -> str(R.string.badge_reversal_undo)
                                                isAutoRow -> str(R.string.badge_auto)
                                                else -> str(R.string.payment_source_manual).uppercase()
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isAutoRow) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (pay.isReversal) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.errorContainer
                                        ) {
                                            Text(
                                                text = str(R.string.badge_reversal),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (isUndone) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant
                                        ) {
                                            Text(
                                                text = str(R.string.badge_undone),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                textDecoration = TextDecoration.LineThrough,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                if (!pay.entryId.isNullOrBlank()) {
                                    Text(
                                        text = "Patient: ${targetInfo.displayLabel}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (targetInfo.isEntryDeleted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (isOrphan) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.errorContainer
                                    ) {
                                        Text(
                                            text = str(R.string.entry_deleted_not_reversed),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "${pay.paymentDate} • ${pay.method.name}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (pay.reference.isNotBlank() || pay.notes.isNotBlank()) {
                                    Text(
                                        text = listOf(pay.reference, pay.notes).filter { it.isNotBlank() }.joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!isAutoRow && !isMonthLocked) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        if (!pay.isReversal && pay.source == PaymentSource.MANUAL && !isAlreadyReversed) {
                                            TextButton(
                                                onClick = { confirmReversalPayment = pay },
                                                modifier = Modifier.testTag("payment_reverse_${pay.id}")
                                            ) {
                                                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = str(R.string.reversal_action), modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(str(R.string.reversal_action))
                                            }
                                        }
                                        if (pay.isReversal && !isUndone) {
                                            TextButton(
                                                onClick = { confirmUndoReversalPayment = pay },
                                                modifier = Modifier.testTag("payment_undo_reversal_${pay.id}")
                                            ) {
                                                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = str(R.string.undo_reversal_action), modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(str(R.string.undo_reversal_action))
                                            }
                                        }
                                        TextButton(
                                            onClick = { confirmDeleteManualPayment = pay },
                                            modifier = Modifier.testTag("payment_delete_${pay.id}")
                                        ) {
                                            Icon(
                                                Icons.Outlined.DeleteOutline,
                                                contentDescription = str(R.string.delete_payment_action),
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(str(R.string.delete_payment_action), color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                            Text(
                                text = MoneyUtils.formatPaise(pay.amountPaise),
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = if (pay.isReversal) MaterialTheme.colorScheme.error else MedicoEmerald
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPayDialog) {
        RecordPaymentDialog(
            balances = balances,
            initialDoctorId = preselectedDoctorId,
            lockedMonthKeys = lockedMonthSet,
            onSave = { docId, date, amountPaise, method, ref, notes, onError ->
                viewModel.recordPayment(
                    doctorId = docId,
                    date = date,
                    amountPaise = amountPaise,
                    method = method,
                    reference = ref,
                    notes = notes,
                    onSuccess = {
                        showPayDialog = false
                        viewModel.emitMessage("Payment recorded")
                    },
                    onError = onError
                )
            },
            onDismiss = { showPayDialog = false }
        )
    }

    if (showFilterDoctorPicker) {
        SearchableDoctorPickerDialog(
            doctors = doctors,
            allowSelf = false,
            pendingByDoctorId = pendingByDoctorId,
            neutralOptionLabel = str(R.string.all_doctors_filter),
            onSelectDoctor = { doc ->
                selectedDoctorFilterId = doc?.id
                showFilterDoctorPicker = false
            },
            onDismiss = { showFilterDoctorPicker = false }
        )
    }

    confirmReversalPayment?.let { pay ->
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { confirmReversalPayment = null },
            title = { Text(str(R.string.reversal_action)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(str(R.string.reversal_confirm))
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Reason (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.reversePayment(pay.id, reason)
                    confirmReversalPayment = null
                }) { Text(str(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReversalPayment = null }) { Text(str(R.string.cancel)) }
            }
        )
    }

    confirmUndoReversalPayment?.let { rev ->
        val doc = doctorById[rev.doctorId]
        val docEntries = entries.filter { it.entry.doctorId == rev.doctorId }.map { it.entry }
        val docPayments = payments.filter { it.doctorId == rev.doctorId }
        val pendingBefore = PatientLedgerPlanner.computeDoctorPendingPaise(
            openingBalancePaise = doc?.openingBalancePaise ?: 0L,
            docEntries = docEntries,
            docPayments = docPayments
        )
        val simulatedUndo = rev.copy(
            id = "preview_undo",
            source = PaymentSource.REVERSAL_UNDO,
            amountPaise = -rev.amountPaise,
            isReversal = false,
            linkedPaymentId = rev.id
        )
        val pendingAfter = PatientLedgerPlanner.computeDoctorPendingPaise(
            openingBalancePaise = doc?.openingBalancePaise ?: 0L,
            docEntries = docEntries,
            docPayments = docPayments + simulatedUndo
        )
        AlertDialog(
            onDismissRequest = { confirmUndoReversalPayment = null },
            title = { Text(str(R.string.undo_reversal_confirm_title)) },
            text = {
                Text(
                    str(
                        R.string.undo_reversal_pending_effect_fmt,
                        MoneyUtils.formatPendingOrOverpaid(pendingBefore, compact = false),
                        MoneyUtils.formatPendingOrOverpaid(pendingAfter, compact = false)
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.undoReversal(rev.id)
                        confirmUndoReversalPayment = null
                    },
                    modifier = Modifier.testTag("confirm_undo_reversal_btn")
                ) { Text(str(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUndoReversalPayment = null }) { Text(str(R.string.cancel)) }
            }
        )
    }

    confirmDeleteManualPayment?.let { pay ->
        val doc = doctorById[pay.doctorId]
        val docEntries = entries.filter { it.entry.doctorId == pay.doctorId }.map { it.entry }
        val docPayments = payments.filter { it.doctorId == pay.doctorId }
        val linkedAll = PatientLedgerPlanner.findLinkedPaymentsForManualDelete(pay, docPayments)
        val alsoDeleted = linkedAll.filter { it.id != pay.id }
        val (pendingBefore, pendingAfter) = PatientLedgerPlanner.previewPendingAfterManualDelete(
            target = pay,
            openingBalancePaise = doc?.openingBalancePaise ?: 0L,
            docEntries = docEntries,
            docPayments = docPayments
        )
        AlertDialog(
            onDismissRequest = { confirmDeleteManualPayment = null },
            title = { Text(str(R.string.delete_payment_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        str(
                            R.string.delete_payment_confirm_summary_fmt,
                            doc?.name ?: "Doctor",
                            DateUtils.formatDisplayDate(pay.paymentDate),
                            MoneyUtils.formatPaise(pay.amountPaise)
                        )
                    )
                    Text(
                        text = str(
                            R.string.undo_reversal_pending_effect_fmt,
                            MoneyUtils.formatPendingOrOverpaid(pendingBefore, compact = false),
                            MoneyUtils.formatPendingOrOverpaid(pendingAfter, compact = false)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (alsoDeleted.isNotEmpty()) {
                        Text(
                            text = str(R.string.delete_payment_linked_rows_fmt, alsoDeleted.size),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                        alsoDeleted.forEach { child ->
                            val tag = when {
                                child.source == PaymentSource.REVERSAL_UNDO -> str(R.string.badge_reversal_undo)
                                child.isReversal -> str(R.string.badge_reversal)
                                else -> str(R.string.payment_source_manual)
                            }
                            Text(
                                text = "• ${DateUtils.formatDisplayDate(child.paymentDate)} • $tag • ${MoneyUtils.formatPaise(child.amountPaise)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = JetBrainsMono
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteManualPayment(pay.id)
                        confirmDeleteManualPayment = null
                    },
                    modifier = Modifier.testTag("confirm_delete_manual_payment_btn")
                ) { Text(str(R.string.delete_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteManualPayment = null }) { Text(str(R.string.cancel)) }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RecordPaymentDialog(
    balances: List<DoctorBalanceSummary>,
    initialDoctorId: String?,
    lockedMonthKeys: Set<String>,
    onSave: (
        doctorId: String,
        date: String,
        amountPaise: Long,
        method: PaymentMethod,
        reference: String,
        notes: String,
        onError: (String) -> Unit
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedDoctorId by remember { mutableStateOf(initialDoctorId ?: balances.firstOrNull()?.doctor?.id ?: "") }
    var showDoctorPicker by remember { mutableStateOf(false) }
    val selectedBalance = balances.firstOrNull { it.doctor.id == selectedDoctorId }
    val pendingPaise = selectedBalance?.pendingPaise ?: 0L
    val pendingByDoctorId = remember(balances) {
        balances.associate { it.doctor.id to it.pendingPaise }
    }

    var paymentDate by remember { mutableStateOf(DateUtils.todayIso()) }
    var isDateValid by remember { mutableStateOf(true) }
    var amountText by remember(selectedDoctorId) {
        mutableStateOf(if (pendingPaise > 0L) MoneyUtils.paiseToEditableRupees(pendingPaise) else "")
    }
    var method by remember { mutableStateOf(PaymentMethod.CASH) }
    var reference by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showAdvanceConfirmDialog by remember { mutableStateOf(false) }
    val parsedPaise = MoneyUtils.parseRupeesToPaise(amountText) ?: 0L
    val isOverpay = parsedPaise > 0L && parsedPaise > pendingPaise
    val advanceAfterPaise = (parsedPaise - pendingPaise).coerceAtLeast(0L)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.record_payment)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                val selectedDocDisplay = selectedBalance?.doctor?.let { doc ->
                    if (doc.clinic.isNotBlank()) "${doc.name} • ${doc.clinic}" else doc.name
                } ?: str(R.string.select_doctor)
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = selectedDocDisplay,
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text(str(R.string.select_doctor)) },
                        trailingIcon = {
                            Icon(Icons.Outlined.Search, contentDescription = str(R.string.select_doctor))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("payment_doctor_picker_field")
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable { showDoctorPicker = true }
                    )
                }

                Text(
                    text = if (pendingPaise < 0L) {
                        MoneyUtils.formatPendingOrOverpaid(pendingPaise, compact = false)
                    } else {
                        "Pending Balance: ${MoneyUtils.formatPaise(pendingPaise)}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMono,
                    color = if (pendingPaise > 0L) MedicoAmberTertiary else MedicoEmerald
                )

                DateInputField(
                    label = "Payment Date",
                    dateIso = paymentDate,
                    onDateSelected = { paymentDate = it },
                    allowFutureDates = false,
                    lockedMonthKeys = lockedMonthKeys,
                    showTodayButton = true,
                    onValidityChange = { isDateValid = it },
                    testTagPrefix = "payment_date"
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it; errorMsg = null },
                        label = { Text(str(R.string.amount_rs)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            if (pendingPaise > 0L) {
                                amountText = MoneyUtils.paiseToEditableRupees(pendingPaise)
                                errorMsg = null
                            }
                        }
                    ) { Text(str(R.string.pay_full)) }
                }

                if (isOverpay) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MedicoAmberTertiary.copy(alpha = 0.16f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("payment_advance_warning")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MedicoAmberTertiary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = str(R.string.this_becomes_advance_fmt, MoneyUtils.formatPaise(advanceAfterPaise)),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Text(str(R.string.payment_method), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        PaymentMethod.CASH to str(R.string.method_cash),
                        PaymentMethod.UPI to str(R.string.method_upi),
                        PaymentMethod.BANK to str(R.string.method_bank),
                        PaymentMethod.CHEQUE to str(R.string.method_cheque)
                    ).forEach { (m, label) ->
                        FilterChip(
                            selected = method == m,
                            onClick = { method = m },
                            label = { Text(label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = reference,
                    onValueChange = { reference = it },
                    label = { Text(str(R.string.reference_no)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(str(R.string.notes_optional)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = isDateValid,
                onClick = {
                    if (!isDateValid) {
                        errorMsg = "Enter a valid date"
                        return@Button
                    }
                    if (selectedDoctorId.isBlank()) {
                        errorMsg = "Select a doctor"
                        return@Button
                    }
                    val paise = MoneyUtils.parseRupeesToPaise(amountText) ?: 0L
                    if (paise <= 0L) {
                        errorMsg = "Enter a valid amount > 0"
                        return@Button
                    }
                    if (paise > pendingPaise) {
                        showAdvanceConfirmDialog = true
                        return@Button
                    }
                    onSave(selectedDoctorId, paymentDate, paise, method, reference, notes) { err ->
                        errorMsg = err
                    }
                },
                modifier = Modifier.testTag("record_payment_save_btn")
            ) { Text(str(R.string.save_payment)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) }
        }
    )

    if (showAdvanceConfirmDialog) {
        val docName = selectedBalance?.doctor?.name ?: "Doctor"
        AlertDialog(
            onDismissRequest = { showAdvanceConfirmDialog = false },
            title = { Text(str(R.string.record_advance_title)) },
            text = {
                Text(
                    str(
                        R.string.record_advance_msg_fmt,
                        MoneyUtils.formatPaise(parsedPaise),
                        docName,
                        MoneyUtils.formatPaise(advanceAfterPaise)
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAdvanceConfirmDialog = false
                        onSave(selectedDoctorId, paymentDate, parsedPaise, method, reference, notes) { err ->
                            errorMsg = err
                        }
                    },
                    modifier = Modifier.testTag("record_payment_advance_confirm_btn")
                ) { Text(str(R.string.save_anyway)) }
            },
            dismissButton = {
                TextButton(onClick = { showAdvanceConfirmDialog = false }) { Text(str(R.string.cancel)) }
            }
        )
    }

    if (showDoctorPicker) {
        SearchableDoctorPickerDialog(
            doctors = balances.map { it.doctor },
            allowSelf = false,
            pendingByDoctorId = pendingByDoctorId,
            onSelectDoctor = { doc ->
                if (doc != null) {
                    selectedDoctorId = doc.id
                }
                showDoctorPicker = false
            },
            onDismiss = { showDoctorPicker = false }
        )
    }
}
