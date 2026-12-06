@file:OptIn(ExperimentalLayoutApi::class)

package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.catalog.StandardDoctors
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.PaymentEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.PaymentSource
import com.example.domain.DateUtils
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.DoctorPatientLedgerResult
import com.example.domain.MoneyUtils
import com.example.domain.PatientLedgerPlanner
import com.example.ui.LabViewModel
import com.example.ui.components.AddTestsToEntryDialog
import com.example.ui.components.CommissionUnitToggle
import com.example.ui.components.DateInputField
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.EntryActionRowCard
import com.example.ui.components.EntrySelectionBar
import com.example.ui.components.LoadingStateBox
import com.example.ui.components.MultiDeleteEntriesDialog
import com.example.ui.components.PdfPreviewDialog
import com.example.ui.components.ReceiptDetailSheet
import com.example.ui.components.SingleDeleteEntryDialog
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@Composable
fun DoctorsScreen(
    viewModel: LabViewModel,
    onOpenDoctorDetail: (String) -> Unit,
    onOpenDoctorCommission: () -> Unit = {},
    onOpenAllDoctorsCommission: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val balances by viewModel.doctorBalances.collectAsStateWithLifecycle()
    val isDoctorsLoaded by viewModel.isDoctorsLoaded.collectAsStateWithLifecycle()
    val isLoadingStandardDoctors by viewModel.isLoadingStandardDoctors.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var showInactive by remember { mutableStateOf(true) }
    var editingDoctor by remember { mutableStateOf<DoctorEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showLoadDoctorsConfirm by remember { mutableStateOf(false) }

    val filtered = remember(balances, query, showInactive) {
        balances
            .filter { item ->
                val matchActive = showInactive || item.doctor.isActive
                matchActive && DoctorCommissionCalculator.matchesDoctorQuery(item.doctor, query)
            }
            .sortedWith(
                compareBy<com.example.data.repository.DoctorBalanceSummary> {
                    it.doctor.name.trim().lowercase()
                }.thenBy {
                    it.doctor.clinic.trim().lowercase()
                }
            )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("add_doctor_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = str(R.string.add_doctor))
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenDoctorCommission,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("doctors_open_commission_btn")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ReceiptLong,
                            contentDescription = str(R.string.doctor_commission_title),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = str(R.string.doctor_commission_title),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onOpenAllDoctorsCommission,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("doctors_open_all_commission_btn")
                    ) {
                        Icon(
                            Icons.Outlined.Groups,
                            contentDescription = str(R.string.all_doctors_commission_title),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = str(R.string.all_doctors_commission_title),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showLoadDoctorsConfirm = true },
                    enabled = !isLoadingStandardDoctors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("load_doctors_list_btn")
                ) {
                    if (isLoadingStandardDoctors) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(str(R.string.loading_doctors), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Icon(
                            Icons.Outlined.DownloadForOffline,
                            contentDescription = str(R.string.load_doctors_list),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${str(R.string.load_doctors_list)} (${StandardDoctors.doctors.size})",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(str(R.string.search_doctors_hint)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !showInactive,
                        onClick = { showInactive = false },
                        label = { Text(str(R.string.active_status)) }
                    )
                    FilterChip(
                        selected = showInactive,
                        onClick = { showInactive = true },
                        label = { Text("All (${balances.size})") }
                    )
                }
            }

            if (!isDoctorsLoaded && balances.isEmpty()) {
                LoadingStateBox(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyStateCard(
                        icon = Icons.Outlined.People,
                        title = str(R.string.no_doctors_yet),
                        actionLabel = str(R.string.add_doctor),
                        onAction = { showAddDialog = true }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filtered, key = { it.doctor.id }) { bal ->
                        val doc = bal.doctor
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenDoctorDetail(doc.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = doc.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (doc.isActive) {
                                                MedicoEmerald.copy(alpha = 0.14f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            }
                                        ) {
                                            Text(
                                                text = if (doc.isActive) str(R.string.active_status) else str(R.string.inactive_status),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (doc.isActive) MedicoEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (doc.clinic.isNotBlank() || doc.phone.isNotBlank()) {
                                        Text(
                                            text = listOf(doc.clinic, doc.phone).filter { it.isNotBlank() }.joinToString(" • "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "${bal.entryCount} entries • Comm ${MoneyUtils.formatPaise(bal.totalCommissionPaise)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = MoneyUtils.formatBalanceCell(bal.pendingPaise, compact = true),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        color = if (bal.pendingPaise > 0) MedicoAmberTertiary else MedicoEmerald
                                    )
                                    IconButton(onClick = { editingDoctor = doc }) {
                                        Icon(Icons.Outlined.Edit, contentDescription = str(R.string.edit_doctor), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLoadDoctorsConfirm) {
        AlertDialog(
            onDismissRequest = { showLoadDoctorsConfirm = false },
            title = { Text(str(R.string.load_doctors_confirm_title)) },
            text = { Text(str(R.string.load_doctors_confirm_msg, StandardDoctors.doctors.size)) },
            confirmButton = {
                Button(
                    onClick = {
                        showLoadDoctorsConfirm = false
                        viewModel.loadStandardDoctors()
                    },
                    modifier = Modifier.testTag("confirm_load_doctors_btn")
                ) {
                    Text(str(R.string.load_doctors_action, StandardDoctors.doctors.size))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLoadDoctorsConfirm = false }) {
                    Text(str(R.string.cancel))
                }
            }
        )
    }

    if (showAddDialog || editingDoctor != null) {
        DoctorEditorDialog(
            initial = editingDoctor,
            onSave = { doc ->
                viewModel.saveDoctor(doc)
                showAddDialog = false
                editingDoctor = null
            },
            onDismiss = {
                showAddDialog = false
                editingDoctor = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DoctorDetailScreen(
    doctorId: String,
    viewModel: LabViewModel,
    initialTab: Int = 0,
    onOpenCheckLedger: (String) -> Unit = {},
    onEditEntry: (String) -> Unit = {},
    onBack: () -> Unit
) {
    val balances by viewModel.doctorBalances.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val payments by viewModel.payments.collectAsStateWithLifecycle()
    val rates by viewModel.doctorTestRates.collectAsStateWithLifecycle()
    val tests by viewModel.tests.collectAsStateWithLifecycle()
    val activeTests by viewModel.activeTests.collectAsStateWithLifecycle()
    val commSettings by viewModel.commissionSettings.collectAsStateWithLifecycle()
    val lockedMonths by viewModel.lockedMonths.collectAsStateWithLifecycle()
    val isGeneratingPdf by viewModel.isGeneratingPdf.collectAsStateWithLifecycle()
    val isDeletingEntries by viewModel.isDeletingEntries.collectAsStateWithLifecycle()

    var selectedTab by remember(doctorId, initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val today = remember { LocalDate.now() }
    var filterFromDate by remember { mutableStateOf(today.withDayOfMonth(1).toString()) }
    var filterToDate by remember { mutableStateOf(today.toString()) }
    var showAllDates by remember { mutableStateOf(true) }

    val summary = balances.firstOrNull { it.doctor.id == doctorId }
    val allDoctorEntries = remember(entries, doctorId) { entries.filter { it.entry.doctorId == doctorId } }
    val doctorEntries = remember(allDoctorEntries, showAllDates, filterFromDate, filterToDate) {
        if (showAllDates) allDoctorEntries
        else allDoctorEntries.filter { it.entry.entryDate in filterFromDate..filterToDate }
    }
    val doctorPayments = remember(payments, doctorId) { payments.filter { it.doctorId == doctorId } }
    val entriesById = remember(allDoctorEntries) { allDoctorEntries.associateBy { it.entry.id } }
    val autoCls = remember(doctorPayments) { PatientLedgerPlanner.classifyAutoPayments(doctorPayments) }
    val reversedPaymentIds = remember(doctorPayments) { doctorPayments.mapNotNullTo(HashSet()) { it.reversedPaymentId } }
    val undoneReversalIds = remember(doctorPayments) {
        doctorPayments.filter { it.source == PaymentSource.REVERSAL_UNDO && !it.linkedPaymentId.isNullOrBlank() }
            .mapNotNullTo(HashSet()) { it.linkedPaymentId }
    }
    val netByMissingEntryId = remember(doctorPayments, entriesById) {
        PatientLedgerPlanner.computeNetByMissingEntryId(doctorPayments, entriesById.keys)
    }
    val lockedMonthSet = remember(lockedMonths) { lockedMonths.mapTo(HashSet()) { it.monthKey } }

    // 0 = All, 1 = Manual, 2 = Auto, 3 = Reversal
    var paymentFilterIdx by remember { mutableIntStateOf(0) }
    val filteredDoctorPayments = remember(doctorPayments, autoCls, paymentFilterIdx) {
        when (paymentFilterIdx) {
            1 -> doctorPayments.filter { !autoCls.isAutoRelated(it) }
            2 -> doctorPayments.filter { autoCls.isAutoRelated(it) }
            3 -> doctorPayments.filter { it.isReversal || it.source == PaymentSource.REVERSAL_UNDO }
            else -> doctorPayments
        }
    }
    val doctorRates = remember(rates, doctorId) { rates.filter { it.doctorId == doctorId } }
    val testById = remember(tests) { tests.associateBy { it.id } }

    val patientLedgerState by produceState<DoctorPatientLedgerResult?>(
        initialValue = null,
        summary,
        allDoctorEntries,
        doctorPayments,
        showAllDates,
        filterFromDate,
        filterToDate,
        lockedMonthSet
    ) {
        val doc = summary?.doctor
        if (doc == null) {
            value = null
        } else {
            value = withContext(Dispatchers.Default) {
                PatientLedgerPlanner.buildDoctorLedger(
                    doctor = doc,
                    allEntries = allDoctorEntries,
                    allPayments = doctorPayments,
                    fromDate = if (showAllDates) null else filterFromDate,
                    toDate = if (showAllDates) null else filterToDate,
                    lockedMonthKeys = lockedMonthSet
                )
            }
        }
    }

    var showEditDialog by remember { mutableStateOf(false) }
    var showPdfPeriodDialog by remember { mutableStateOf(false) }
    var generatedPdfFile by remember { mutableStateOf<File?>(null) }
    var confirmReversalPayment by remember { mutableStateOf<PaymentEntity?>(null) }
    var confirmUndoReversalPayment by remember { mutableStateOf<PaymentEntity?>(null) }
    var confirmDeleteManualPayment by remember { mutableStateOf<PaymentEntity?>(null) }

    var selectedEntry by remember { mutableStateOf<PatientEntryWithDetails?>(null) }
    var confirmDeleteEntry by remember { mutableStateOf<PatientEntryWithDetails?>(null) }
    var addTestsTargetEntryId by remember { mutableStateOf<String?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedEntryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showMultiDeleteConfirm by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val selectableEntryIds = remember(doctorEntries, lockedMonthSet) {
        doctorEntries
            .filter { !lockedMonthSet.contains(DateUtils.monthKeyOf(it.entry.entryDate)) }
            .mapTo(HashSet()) { it.entry.id }
    }
    val effectiveSelectedIds = remember(selectedEntryIds, selectableEntryIds) {
        selectedEntryIds.intersect(selectableEntryIds)
    }

    BackHandler {
        if (isSelectionMode) {
            isSelectionMode = false
            selectedEntryIds = emptySet()
        } else {
            onBack()
        }
    }

    Scaffold(
        topBar = {
            if (isSelectionMode) {
                EntrySelectionBar(
                    selectedCount = effectiveSelectedIds.size,
                    isDeleting = isDeletingEntries,
                    onClose = {
                        isSelectionMode = false
                        selectedEntryIds = emptySet()
                    },
                    onSelectAll = {
                        selectedEntryIds = selectableEntryIds
                    },
                    onDeleteSelected = {
                        if (effectiveSelectedIds.isNotEmpty()) {
                            showMultiDeleteConfirm = true
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text(summary?.doctor?.name ?: str(R.string.doctor_detail_title), fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (summary != null) {
                            IconButton(onClick = { showEditDialog = true }) {
                                Icon(Icons.Outlined.Edit, contentDescription = str(R.string.edit_doctor))
                            }
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        if (summary == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(20.dp),
                verticalArrangement = Arrangement.Center
            ) {
                EmptyStateCard(icon = Icons.Outlined.People, title = "Doctor not found")
            }
            return@Scaffold
        }

        val doc = summary.doctor
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isDeletingEntries) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("doctor_entries_deleting_indicator")
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("doctor_detail_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
            item(key = "doctor_header_card") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(doc.clinic.ifBlank { "Independent Practice" }, style = MaterialTheme.typography.titleSmall)
                                if (doc.phone.isNotBlank()) {
                                    Text(doc.phone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (doc.isActive) str(R.string.active_status) else str(R.string.inactive_status),
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Switch(
                                    checked = doc.isActive,
                                    onCheckedChange = { viewModel.toggleDoctorActive(doc.id) }
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatPill(str(R.string.total_commission), MoneyUtils.formatPaise(summary.totalCommissionPaise), Modifier.weight(1f))
                            StatPill(str(R.string.net_paid), MoneyUtils.formatPaise(summary.netPaidPaise), Modifier.weight(1f))
                            StatPill(
                                label = if (summary.pendingPaise < 0L) str(R.string.overpaid_advance_label) else str(R.string.pending_label),
                                value = MoneyUtils.formatBalanceCell(summary.pendingPaise, compact = false),
                                modifier = Modifier.weight(1f),
                                valueColor = if (summary.pendingPaise > 0L) MedicoAmberTertiary else MedicoEmerald
                            )
                        }

                        val defaultCommLabel = when (doc.defaultCommissionType) {
                            CommissionRateType.PERCENT -> MoneyUtils.bpsToPercentString(doc.defaultCommissionValue)
                            CommissionRateType.FIXED -> MoneyUtils.formatPaise(doc.defaultCommissionValue)
                            CommissionRateType.NONE -> str(R.string.commission_none)
                        }
                        Text(
                            text = "${str(R.string.default_commission)}: $defaultCommLabel • ${str(R.string.opening_balance_rs)}: ${MoneyUtils.formatPaise(doc.openingBalancePaise)} • ${str(R.string.total_billed)}: ${MoneyUtils.formatPaise(summary.totalBilledPaise)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { showPdfPeriodDialog = true },
                                enabled = !isGeneratingPdf,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("doctor_pdf_statement_btn")
                            ) {
                                if (isGeneratingPdf) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("PDF…", maxLines = 1)
                                } else {
                                    Icon(Icons.Outlined.PictureAsPdf, contentDescription = str(R.string.generate_statement_pdf), modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(str(R.string.generate_statement_pdf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            OutlinedButton(
                                onClick = { onOpenCheckLedger(doc.id) },
                                modifier = Modifier
                                    .weight(0.8f)
                                    .testTag("doctor_detail_check_ledger_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.FactCheck, contentDescription = str(R.string.check_ledger_title), modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(str(R.string.check_ledger_title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // Tab Switcher: Overview / Patient-wise ledger
            item(key = "doctor_detail_tabs") {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text(str(R.string.overview_tab), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("doctor_tab_overview")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = {
                            selectedTab = 1
                            isSelectionMode = false
                            selectedEntryIds = emptySet()
                        },
                        text = { Text(str(R.string.patient_wise_ledger_tab), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("doctor_tab_patient_ledger")
                    )
                }
            }

            if (selectedTab == 1) {
                // Date range selector for Patient-wise ledger
                item(key = "ledger_date_filter") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = showAllDates,
                                onClick = { showAllDates = true },
                                label = { Text("All Time") },
                                modifier = Modifier.testTag("ledger_range_all")
                            )
                            FilterChip(
                                selected = !showAllDates && filterFromDate == today.withDayOfMonth(1).toString() && filterToDate == today.toString(),
                                onClick = {
                                    filterFromDate = today.withDayOfMonth(1).toString()
                                    filterToDate = today.toString()
                                    showAllDates = false
                                },
                                label = { Text("This Month") },
                                modifier = Modifier.testTag("ledger_range_month")
                            )
                            FilterChip(
                                selected = !showAllDates && !(filterFromDate == today.withDayOfMonth(1).toString() && filterToDate == today.toString()),
                                onClick = { showAllDates = false },
                                label = { Text("Custom Range") },
                                modifier = Modifier.testTag("ledger_range_custom")
                            )
                        }
                        if (!showAllDates) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DateInputField(
                                    label = "From",
                                    dateIso = filterFromDate,
                                    onDateSelected = { filterFromDate = it },
                                    allowFutureDates = true,
                                    modifier = Modifier.weight(1f),
                                    testTagPrefix = "ledger_from_date"
                                )
                                DateInputField(
                                    label = "To",
                                    dateIso = filterToDate,
                                    onDateSelected = { filterToDate = it },
                                    allowFutureDates = true,
                                    modifier = Modifier.weight(1f),
                                    testTagPrefix = "ledger_to_date"
                                )
                            }
                        }
                    }
                }

                val ledger = patientLedgerState
                if (ledger == null) {
                    item(key = "ledger_loading") {
                        LoadingStateBox()
                    }
                } else {
                    // Opening Balance Line
                    item(key = "ledger_opening_balance") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = str(R.string.opening_balance_line),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = MoneyUtils.formatPaise(ledger.openingBalancePaise),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // Entry Rows: Serial, Date, Patient, Commission, Paid (AUTO), Balance
                    item(key = "ledger_entries_header") {
                        val mismatchCount = ledger.rows.count { it.isMismatch }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Entries (${ledger.rows.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            if (mismatchCount > 0) {
                                Text(
                                    text = "$mismatchCount mismatch",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    if (ledger.rows.isEmpty()) {
                        item(key = "ledger_entries_empty") {
                            EmptyStateCard(
                                icon = Icons.Outlined.People,
                                title = str(R.string.no_entries_found)
                            )
                        }
                    } else {
                        items(ledger.rows, key = { "ledger_${it.entryId}" }) { row ->
                            val rowBg = if (row.isMismatch) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                            val rowBorder = if (row.isMismatch) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                            } else {
                                null
                            }
                            val balanceText = when {
                                row.balancePaise > 0L -> "Pending ${MoneyUtils.formatPaise(row.balancePaise)}"
                                row.balancePaise < 0L -> "Overpaid ${MoneyUtils.formatPaise(-row.balancePaise)}"
                                else -> MoneyUtils.formatPaise(0L)
                            }
                            val balanceColor = when {
                                row.balancePaise > 0L -> MaterialTheme.colorScheme.error
                                row.balancePaise < 0L -> MedicoEmerald
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = rowBg,
                                border = rowBorder,
                                tonalElevation = if (row.isMismatch) 0.dp else 1.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ledger_row_${row.entryId}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "#${row.serialNo} • ${row.patientName}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = row.entryDate,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontFamily = JetBrainsMono,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = row.testsSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text("Commission", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(
                                                MoneyUtils.formatPaise(row.commissionPaise),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontFamily = JetBrainsMono,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Paid (AUTO)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(
                                                MoneyUtils.formatPaise(row.paidAutoPaise),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontFamily = JetBrainsMono,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MedicoEmerald
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text("Balance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(
                                                text = balanceText,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontFamily = JetBrainsMono,
                                                fontWeight = FontWeight.Bold,
                                                color = balanceColor
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Separate Line: General Payments (manual, not linked to an entry)
                    item(key = "ledger_general_manual") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${str(R.string.general_manual_payments_title)} (${ledger.generalManualPayments.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = MoneyUtils.formatPaise(ledger.generalManualPaidPaise),
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        color = MedicoEmerald
                                    )
                                }
                                if (ledger.generalManualPayments.isEmpty()) {
                                    Text(
                                        text = "None",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    ledger.generalManualPayments.forEach { p ->
                                         val isMonthLocked = lockedMonthSet.contains(DateUtils.monthKeyOf(p.paymentDate))
                                         val isAlreadyReversed = reversedPaymentIds.contains(p.id)
                                         val isUndone = p.isReversal && undoneReversalIds.contains(p.id)
                                         HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                         Row(
                                             modifier = Modifier.fillMaxWidth(),
                                             horizontalArrangement = Arrangement.SpaceBetween,
                                             verticalAlignment = Alignment.CenterVertically
                                         ) {
                                             Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                 FlowRow(
                                                     horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                     verticalArrangement = Arrangement.spacedBy(4.dp)
                                                 ) {
                                                     Text("${p.paymentDate} • ${p.method.name}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                                     if (p.source == PaymentSource.REVERSAL_UNDO) {
                                                         Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                                             Text(
                                                                 text = str(R.string.badge_reversal_undo),
                                                                 style = MaterialTheme.typography.labelSmall,
                                                                 fontWeight = FontWeight.Bold,
                                                                 color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                                 modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                             )
                                                         }
                                                     }
                                                     if (isUndone) {
                                                         Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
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
                                                 if (p.reference.isNotBlank() || p.notes.isNotBlank()) {
                                                     Text(
                                                         text = listOf(p.reference, p.notes).filter { it.isNotBlank() }.joinToString(" • "),
                                                         style = MaterialTheme.typography.labelSmall,
                                                         color = MaterialTheme.colorScheme.onSurfaceVariant
                                                     )
                                                 }
                                                 if (!isMonthLocked) {
                                                     FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                         if (!p.isReversal && p.source == PaymentSource.MANUAL && !isAlreadyReversed) {
                                                             TextButton(onClick = { confirmReversalPayment = p }) {
                                                                 Text(str(R.string.reversal_action))
                                                             }
                                                         }
                                                         if (p.isReversal && !isUndone) {
                                                             TextButton(onClick = { confirmUndoReversalPayment = p }) {
                                                                 Text(str(R.string.undo_reversal_action))
                                                             }
                                                         }
                                                         TextButton(onClick = { confirmDeleteManualPayment = p }) {
                                                             Text(str(R.string.delete_payment_action), color = MaterialTheme.colorScheme.error)
                                                         }
                                                     }
                                                 }
                                             }
                                             Text(
                                                 text = MoneyUtils.formatPaise(p.amountPaise),
                                                 fontFamily = JetBrainsMono,
                                                 fontWeight = FontWeight.SemiBold,
                                                 color = if (p.isReversal) MaterialTheme.colorScheme.error else MedicoEmerald
                                             )
                                         }
                                     }
                                }
                            }
                        }
                    }

                    // Separate Line: Payments for deleted entries
                    item(key = "ledger_deleted_entry_payments") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${str(R.string.deleted_entry_payments_title)} (${ledger.deletedEntryPayments.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = MoneyUtils.formatPaise(ledger.deletedEntryPaidPaise),
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        color = if (ledger.deletedEntryPaidPaise > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (ledger.deletedEntryPayments.isEmpty()) {
                                    Text(
                                        text = "None",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    ledger.deletedEntryPayments.forEach { p ->
                                        val isMonthLocked = lockedMonthSet.contains(DateUtils.monthKeyOf(p.paymentDate))
                                        val isAlreadyReversed = reversedPaymentIds.contains(p.id)
                                        val isUndone = p.isReversal && undoneReversalIds.contains(p.id)
                                        val target = PatientLedgerPlanner.resolvePaymentTargetInfo(p, entriesById)
                                        val isOrphan = PatientLedgerPlanner.isOrphanUnreversed(p, entriesById, reversedPaymentIds, netByMissingEntryId)
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = "${target.displayLabel} • ${p.paymentDate}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                if (isOrphan) {
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = MaterialTheme.colorScheme.errorContainer
                                                    ) {
                                                        Text(
                                                            text = str(R.string.entry_deleted_not_reversed),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                if (isUndone) {
                                                    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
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
                                                if (!isMonthLocked) {
                                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        if (!p.isReversal && p.source == PaymentSource.MANUAL && !isAlreadyReversed) {
                                                            TextButton(onClick = { confirmReversalPayment = p }) {
                                                                Text(str(R.string.reversal_action))
                                                            }
                                                        }
                                                        if (p.isReversal && !isUndone) {
                                                            TextButton(onClick = { confirmUndoReversalPayment = p }) {
                                                                Text(str(R.string.undo_reversal_action))
                                                            }
                                                        }
                                                        TextButton(onClick = { confirmDeleteManualPayment = p }) {
                                                            Text(str(R.string.delete_payment_action), color = MaterialTheme.colorScheme.error)
                                                        }
                                                    }
                                                }
                                            }
                                            Text(
                                                text = MoneyUtils.formatPaise(p.amountPaise),
                                                fontFamily = JetBrainsMono,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (p.isReversal) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Reconciliation Summary Card (matches Payments tab numbers)
                    item(key = "ledger_reconciliation_summary") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            tonalElevation = 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ledger_reconciliation_card")
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = str(R.string.reconciliation_summary_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                LedgerSumRow(str(R.string.opening_balance_line), MoneyUtils.formatPaise(ledger.openingBalancePaise))
                                LedgerSumRow("+ All-time Commission", MoneyUtils.formatPaise(ledger.allTimeCommissionPaise))
                                LedgerSumRow("- Net Paid (Entries ${MoneyUtils.formatPaise(ledger.allTimeEntryPaidPaise)} + General ${MoneyUtils.formatPaise(ledger.generalManualPaidPaise)} + Deleted ${MoneyUtils.formatPaise(ledger.deletedEntryPaidPaise)})", MoneyUtils.formatPaise(ledger.allTimeNetPaidPaise))
                                HorizontalDivider()
                                LedgerSumRow(
                                    label = if (ledger.overallPendingPaise < 0L) "= ${str(R.string.overpaid_advance_label)}" else "= ${str(R.string.pending_label)}",
                                    value = MoneyUtils.formatBalanceCell(ledger.overallPendingPaise, compact = false),
                                    bold = true,
                                    valueColor = if (ledger.overallPendingPaise > 0L) MedicoAmberTertiary else MedicoEmerald
                                )
                            }
                        }
                    }
                }
            } else {
                // Overview Tab (Special Rates, Payments, Entry History)
                item {
                    Text(str(R.string.special_rates), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                if (doctorRates.isEmpty()) {
                    item {
                        Text(
                            text = "No test-specific overrides (using Doctor Default / Test Level).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    items(doctorRates, key = { it.id }) { rate ->
                        val tName = testById[rate.testId]?.name ?: "Unknown Test"
                        val valTxt = if (rate.commissionType == CommissionRateType.PERCENT) {
                            MoneyUtils.bpsToPercentString(rate.commissionValue)
                        } else {
                            MoneyUtils.formatPaise(rate.commissionValue)
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(tName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(valTxt, fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Recent Payments for Doctor
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${str(R.string.payments_title)} (${filteredDoctorPayments.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                0 to str(R.string.payment_source_all),
                                1 to str(R.string.payment_source_manual),
                                2 to str(R.string.payment_source_auto),
                                3 to str(R.string.payment_source_reversal)
                            ).forEach { (idx, label) ->
                                FilterChip(
                                    selected = paymentFilterIdx == idx,
                                    onClick = { paymentFilterIdx = idx },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
                if (filteredDoctorPayments.isEmpty()) {
                    item {
                        Text(str(R.string.no_payments_yet), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    items(filteredDoctorPayments, key = { it.id }) { pay ->
                        val isAutoRow = autoCls.isAutoRelated(pay)
                        val isMonthLocked = lockedMonthSet.contains(DateUtils.monthKeyOf(pay.paymentDate))
                        val isAlreadyReversed = reversedPaymentIds.contains(pay.id)
                        val isUndone = pay.isReversal && undoneReversalIds.contains(pay.id)
                        val targetInfo = PatientLedgerPlanner.resolvePaymentTargetInfo(pay, entriesById)
                        val isOrphan = !isAutoRow && PatientLedgerPlanner.isOrphanUnreversed(pay, entriesById, reversedPaymentIds, netByMissingEntryId)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text("${pay.paymentDate} • ${pay.method.name}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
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
                                            text = targetInfo.displayLabel,
                                            style = MaterialTheme.typography.labelSmall,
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
                                    if (pay.reference.isNotBlank()) {
                                        Text(pay.reference, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (!isAutoRow && !isMonthLocked) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            if (!pay.isReversal && pay.source == PaymentSource.MANUAL && !isAlreadyReversed) {
                                                TextButton(
                                                    onClick = { confirmReversalPayment = pay },
                                                    modifier = Modifier.testTag("doc_payment_reverse_${pay.id}")
                                                ) {
                                                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = str(R.string.reversal_action), modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(str(R.string.reversal_action))
                                                }
                                            }
                                            if (pay.isReversal && !isUndone) {
                                                TextButton(
                                                    onClick = { confirmUndoReversalPayment = pay },
                                                    modifier = Modifier.testTag("doc_payment_undo_reversal_${pay.id}")
                                                ) {
                                                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = str(R.string.undo_reversal_action), modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(str(R.string.undo_reversal_action))
                                                }
                                            }
                                            TextButton(
                                                onClick = { confirmDeleteManualPayment = pay },
                                                modifier = Modifier.testTag("doc_payment_delete_${pay.id}")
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
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    color = if (pay.isReversal) MaterialTheme.colorScheme.error else MedicoEmerald
                                )
                            }
                        }
                    }
                }

                // Doctor-Wise Entry History with Custom Date Range Filter
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Entry History (${doctorEntries.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = showAllDates,
                                onClick = { showAllDates = true },
                                label = { Text("All Time") }
                            )
                            FilterChip(
                                selected = !showAllDates && filterFromDate == today.withDayOfMonth(1).toString() && filterToDate == today.toString(),
                                onClick = {
                                    filterFromDate = today.withDayOfMonth(1).toString()
                                    filterToDate = today.toString()
                                    showAllDates = false
                                },
                                label = { Text("This Month") }
                            )
                            FilterChip(
                                selected = !showAllDates && !(filterFromDate == today.withDayOfMonth(1).toString() && filterToDate == today.toString()),
                                onClick = { showAllDates = false },
                                label = { Text("Custom Range") }
                            )
                        }
                        if (!showAllDates) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DateInputField(
                                    label = "From",
                                    dateIso = filterFromDate,
                                    onDateSelected = { filterFromDate = it },
                                    allowFutureDates = true,
                                    modifier = Modifier.weight(1f),
                                    testTagPrefix = "doctor_detail_from_date"
                                )
                                DateInputField(
                                    label = "To",
                                    dateIso = filterToDate,
                                    onDateSelected = { filterToDate = it },
                                    allowFutureDates = true,
                                    modifier = Modifier.weight(1f),
                                    testTagPrefix = "doctor_detail_to_date"
                                )
                            }
                        }
                    }
                }
                if (doctorEntries.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Outlined.People,
                            title = str(R.string.no_entries_found)
                        )
                    }
                } else {
                    items(doctorEntries, key = { it.entry.id }) { item ->
                        val isLocked = lockedMonthSet.contains(DateUtils.monthKeyOf(item.entry.entryDate))
                        val isRowSelected = effectiveSelectedIds.contains(item.entry.id)
                        EntryActionRowCard(
                            item = item,
                            subtitleLine1 = item.entry.entryDate,
                            subtitleLine2 = item.tests.joinToString(", ") { it.testNameSnapshot },
                            isLocked = isLocked,
                            isSelectionMode = isSelectionMode,
                            isSelected = isRowSelected,
                            onClick = {
                                if (isSelectionMode) {
                                    if (!isLocked) {
                                        selectedEntryIds = if (isRowSelected) {
                                            effectiveSelectedIds - item.entry.id
                                        } else {
                                            effectiveSelectedIds + item.entry.id
                                        }
                                    }
                                } else {
                                    selectedEntry = item
                                }
                            },
                            onLongClick = {
                                if (!isLocked) {
                                    isSelectionMode = true
                                    selectedEntryIds = setOf(item.entry.id)
                                }
                            },
                            onDeleteClick = {
                                confirmDeleteEntry = item
                            },
                            cardTestTag = "doctor_entry_card_${item.entry.serialNo}",
                            trashTestTag = "doctor_entry_delete_btn_${item.entry.serialNo}",
                            lockTestTag = "doctor_entry_locked_icon_${item.entry.serialNo}",
                            checkboxTestTag = "doctor_entry_select_checkbox_${item.entry.serialNo}"
                        )
                    }
                }
            }
        }
        }
    }

    if (showEditDialog && summary != null) {
        DoctorEditorDialog(
            initial = summary.doctor,
            onSave = {
                viewModel.saveDoctor(it)
                showEditDialog = false
            },
            onDismiss = { showEditDialog = false }
        )
    }

    if (showPdfPeriodDialog) {
        var fromDate by remember { mutableStateOf(if (showAllDates) today.withDayOfMonth(1).toString() else filterFromDate) }
        var toDate by remember { mutableStateOf(if (showAllDates) today.toString() else filterToDate) }
        AlertDialog(
            onDismissRequest = { showPdfPeriodDialog = false },
            title = { Text(str(R.string.generate_statement_pdf)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DateInputField(
                        label = "From Date",
                        dateIso = fromDate,
                        onDateSelected = { fromDate = it },
                        allowFutureDates = true,
                        testTagPrefix = "doctor_pdf_from_date"
                    )
                    DateInputField(
                        label = "To Date",
                        dateIso = toDate,
                        onDateSelected = { toDate = it },
                        allowFutureDates = true,
                        testTagPrefix = "doctor_pdf_to_date"
                    )
                    OutlinedButton(
                        onClick = {
                            fromDate = "2000-01-01"
                            toDate = today.toString()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("All Time") }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showPdfPeriodDialog = false
                    viewModel.generateDoctorStatementPdf(doctorId, fromDate, toDate) { file ->
                        generatedPdfFile = file
                    }
                }) { Text(str(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showPdfPeriodDialog = false }) { Text(str(R.string.cancel)) }
            }
        )
    }

    generatedPdfFile?.let { file ->
        PdfPreviewDialog(
            pdfFile = file,
            onBeforeShare = { viewModel.markIgnoreNextLock() },
            onDismiss = { generatedPdfFile = null }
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
        val docEntries = allDoctorEntries.map { it.entry }
        val opening = summary?.doctor?.openingBalancePaise ?: 0L
        val pendingBefore = PatientLedgerPlanner.computeDoctorPendingPaise(opening, docEntries, doctorPayments)
        val simulatedUndo = rev.copy(
            id = "preview_undo",
            source = PaymentSource.REVERSAL_UNDO,
            amountPaise = -rev.amountPaise,
            isReversal = false,
            linkedPaymentId = rev.id
        )
        val pendingAfter = PatientLedgerPlanner.computeDoctorPendingPaise(opening, docEntries, doctorPayments + simulatedUndo)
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
                Button(onClick = {
                    viewModel.undoReversal(rev.id)
                    confirmUndoReversalPayment = null
                }) { Text(str(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUndoReversalPayment = null }) { Text(str(R.string.cancel)) }
            }
        )
    }

    confirmDeleteManualPayment?.let { pay ->
        val docEntries = allDoctorEntries.map { it.entry }
        val opening = summary?.doctor?.openingBalancePaise ?: 0L
        val linkedAll = PatientLedgerPlanner.findLinkedPaymentsForManualDelete(pay, doctorPayments)
        val alsoDeleted = linkedAll.filter { it.id != pay.id }
        val (pendingBefore, pendingAfter) = PatientLedgerPlanner.previewPendingAfterManualDelete(
            target = pay,
            openingBalancePaise = opening,
            docEntries = docEntries,
            docPayments = doctorPayments
        )
        AlertDialog(
            onDismissRequest = { confirmDeleteManualPayment = null },
            title = { Text(str(R.string.delete_payment_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        str(
                            R.string.delete_payment_confirm_summary_fmt,
                            summary?.doctor?.name ?: "Doctor",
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
                Button(onClick = {
                    viewModel.deleteManualPayment(pay.id)
                    confirmDeleteManualPayment = null
                }) { Text(str(R.string.delete_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteManualPayment = null }) { Text(str(R.string.cancel)) }
            }
        )
    }

    val activeSheetEntry = remember(selectedEntry, allDoctorEntries) {
        selectedEntry?.let { sel -> allDoctorEntries.firstOrNull { it.entry.id == sel.entry.id } ?: sel }
    }
    activeSheetEntry?.let { item ->
        val isMonthLocked = lockedMonthSet.contains(DateUtils.monthKeyOf(item.entry.entryDate))
        ModalBottomSheet(onDismissRequest = { selectedEntry = null }) {
            ReceiptDetailSheet(
                item = item,
                resolvedDoctorName = summary?.doctor?.name ?: item.entry.doctorNameSnapshot,
                isMonthLocked = isMonthLocked,
                onAddTests = {
                    addTestsTargetEntryId = item.entry.id
                },
                onEdit = {
                    selectedEntry = null
                    onEditEntry(item.entry.id)
                },
                onDelete = {
                    confirmDeleteEntry = item
                }
            )
        }
    }

    val addTestsTarget = remember(addTestsTargetEntryId, allDoctorEntries) {
        addTestsTargetEntryId?.let { id -> allDoctorEntries.firstOrNull { it.entry.id == id } }
    }
    if (addTestsTarget != null) {
        val targetDoc = summary?.doctor
        val targetDocRates = remember(doctorRates) { doctorRates.associateBy { it.testId } }
        AddTestsToEntryDialog(
            targetEntry = addTestsTarget,
            doctor = targetDoc,
            activeTests = activeTests,
            doctorRates = targetDocRates,
            settings = commSettings,
            onReplaceStandardTests = { viewModel.replaceCatalogWithStandardTests() },
            onConfirmMerge = { req ->
                viewModel.mergeTestsIntoExistingEntry(
                    request = req,
                    onSuccess = {
                        addTestsTargetEntryId = null
                    }
                )
            },
            onDismiss = { addTestsTargetEntryId = null }
        )
    }

    confirmDeleteEntry?.let { item ->
        SingleDeleteEntryDialog(
            item = item,
            hasActiveAutoPayment = autoCls.activeAutoEntryIds.contains(item.entry.id),
            onConfirm = {
                viewModel.deletePatientEntry(item.entry.id)
                confirmDeleteEntry = null
                selectedEntry = null
            },
            onDismiss = { confirmDeleteEntry = null }
        )
    }

    if (showMultiDeleteConfirm) {
        val targetItems = doctorEntries.filter { effectiveSelectedIds.contains(it.entry.id) }
        if (targetItems.isEmpty()) {
            showMultiDeleteConfirm = false
        } else {
            MultiDeleteEntriesDialog(
                items = targetItems,
                hasAnyAutoPayment = targetItems.any { autoCls.activeAutoEntryIds.contains(it.entry.id) },
                onConfirm = {
                    showMultiDeleteConfirm = false
                    viewModel.deletePatientEntries(targetItems.map { it.entry.id }) {
                        isSelectionMode = false
                        selectedEntryIds = emptySet()
                    }
                },
                onDismiss = { showMultiDeleteConfirm = false }
            )
        }
    }
}

@Composable
private fun StatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = Color.Unspecified
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LedgerSumRow(
    label: String,
    value: String,
    bold: Boolean = false,
    valueColor: Color = Color.Unspecified
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            fontFamily = JetBrainsMono,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DoctorEditorDialog(
    initial: DoctorEntity?,
    onSave: (DoctorEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var phone by remember { mutableStateOf(initial?.phone ?: "") }
    var clinic by remember { mutableStateOf(initial?.clinic ?: "") }
    var openingText by remember { mutableStateOf(MoneyUtils.paiseToEditableRupees(initial?.openingBalancePaise ?: 0L)) }
    var commType by remember { mutableStateOf(initial?.defaultCommissionType ?: CommissionRateType.NONE) }
    var commValueText by remember {
        mutableStateOf(
            when (initial?.defaultCommissionType) {
                CommissionRateType.PERCENT -> MoneyUtils.bpsToEditablePercent(initial.defaultCommissionValue.toInt())
                CommissionRateType.FIXED -> MoneyUtils.paiseToEditableRupees(initial.defaultCommissionValue)
                else -> ""
            }
        )
    }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) str(R.string.add_doctor) else str(R.string.edit_doctor)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!error.isNullOrBlank()) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(str(R.string.doctor_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text(str(R.string.doctor_phone)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = clinic,
                    onValueChange = { clinic = it },
                    label = { Text(str(R.string.doctor_clinic)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = openingText,
                    onValueChange = { openingText = it },
                    label = { Text(str(R.string.opening_balance_rs)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(str(R.string.default_commission), style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = commType == CommissionRateType.NONE,
                        onClick = { commType = CommissionRateType.NONE },
                        label = { Text(str(R.string.commission_none)) }
                    )
                    FilterChip(
                        selected = commType != CommissionRateType.NONE,
                        onClick = {
                            if (commType == CommissionRateType.NONE) {
                                commType = CommissionRateType.PERCENT
                            }
                        },
                        label = { Text(str(R.string.commission_label)) }
                    )
                }
                if (commType != CommissionRateType.NONE) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = commValueText,
                            onValueChange = { commValueText = it },
                            label = {
                                Text(if (commType == CommissionRateType.PERCENT) "Default %" else "Fixed (₹)")
                            },
                            suffix = if (commType == CommissionRateType.PERCENT) {
                                { Text("%") }
                            } else null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("doctor_default_comm_input")
                        )
                        CommissionUnitToggle(
                            selectedType = commType,
                            onSelectType = { newUnit ->
                                if (newUnit != commType) {
                                    commType = newUnit
                                }
                            },
                            testTagPrefix = "doctor_comm_unit"
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) {
                    error = "Doctor name is required"
                    return@Button
                }
                val openingPaise = MoneyUtils.parseRupeesToPaise(openingText) ?: 0L
                val commValue = when (commType) {
                    CommissionRateType.NONE -> 0L
                    CommissionRateType.PERCENT -> (MoneyUtils.parsePercentToBps(commValueText) ?: 0).toLong()
                    CommissionRateType.FIXED -> MoneyUtils.parseRupeesToPaise(commValueText) ?: 0L
                }
                val doc = (initial ?: DoctorEntity(name = name)).copy(
                    name = name.trim(),
                    phone = phone.trim(),
                    clinic = clinic.trim(),
                    openingBalancePaise = openingPaise,
                    defaultCommissionType = commType,
                    defaultCommissionValue = commValue
                )
                onSave(doc)
            }) { Text(str(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) }
        }
    )
}
