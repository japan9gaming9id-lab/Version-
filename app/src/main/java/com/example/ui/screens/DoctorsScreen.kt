package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.catalog.StandardDoctors
import com.example.data.local.entity.DoctorEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.PaymentSource
import com.example.domain.DateUtils
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.MoneyUtils
import com.example.ui.LabViewModel
import com.example.ui.components.CommissionUnitToggle
import com.example.ui.components.DateInputField
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.LoadingStateBox
import com.example.ui.components.PdfPreviewDialog
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str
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
                                        text = MoneyUtils.formatPaise(bal.pendingPaise),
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
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val balances by viewModel.doctorBalances.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val payments by viewModel.payments.collectAsStateWithLifecycle()
    val rates by viewModel.doctorTestRates.collectAsStateWithLifecycle()
    val tests by viewModel.tests.collectAsStateWithLifecycle()
    val isGeneratingPdf by viewModel.isGeneratingPdf.collectAsStateWithLifecycle()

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
    var paymentSourceFilter by remember { mutableStateOf<PaymentSource?>(null) }
    val filteredDoctorPayments = remember(doctorPayments, paymentSourceFilter) {
        when (paymentSourceFilter) {
            null -> doctorPayments
            PaymentSource.MANUAL -> doctorPayments.filter { it.source == PaymentSource.MANUAL }
            PaymentSource.AUTO -> doctorPayments.filter { it.source == PaymentSource.AUTO }
        }
    }
    val doctorRates = remember(rates, doctorId) { rates.filter { it.doctorId == doctorId } }
    val testById = remember(tests) { tests.associateBy { it.id } }

    var showEditDialog by remember { mutableStateOf(false) }
    var showPdfPeriodDialog by remember { mutableStateOf(false) }
    var generatedPdfFile by remember { mutableStateOf<File?>(null) }

    Scaffold(
        topBar = {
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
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
                            StatPill(str(R.string.pending_label), MoneyUtils.formatPaise(summary.pendingPaise), Modifier.weight(1f))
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

                        Button(
                            onClick = { showPdfPeriodDialog = true },
                            enabled = !isGeneratingPdf,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("doctor_pdf_statement_btn")
                        ) {
                            if (isGeneratingPdf) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Generating PDF…")
                            } else {
                                Icon(Icons.Outlined.PictureAsPdf, contentDescription = str(R.string.generate_statement_pdf))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(str(R.string.generate_statement_pdf))
                            }
                        }
                    }
                }
            }

            // Special Rates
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = paymentSourceFilter == null,
                            onClick = { paymentSourceFilter = null },
                            label = { Text(str(R.string.payment_source_all)) }
                        )
                        FilterChip(
                            selected = paymentSourceFilter == PaymentSource.MANUAL,
                            onClick = { paymentSourceFilter = PaymentSource.MANUAL },
                            label = { Text(str(R.string.payment_source_manual)) }
                        )
                        FilterChip(
                            selected = paymentSourceFilter == PaymentSource.AUTO,
                            onClick = { paymentSourceFilter = PaymentSource.AUTO },
                            label = { Text(str(R.string.payment_source_auto)) }
                        )
                    }
                }
            }
            if (filteredDoctorPayments.isEmpty()) {
                item {
                    Text(str(R.string.no_payments_yet), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                items(filteredDoctorPayments, key = { it.id }) { pay ->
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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("${pay.paymentDate} • ${pay.method.name}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    if (pay.source == PaymentSource.AUTO) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = str(R.string.badge_auto),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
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
                                }
                                if (pay.reference.isNotBlank()) {
                                    Text(pay.reference, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("#${item.entry.serialNo} • ${item.entry.patientName}", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${item.entry.entryDate} • ${item.tests.joinToString(", ") { it.testNameSnapshot }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(MoneyUtils.formatPaise(item.entry.finalCollectedPaise), fontFamily = JetBrainsMono)
                                Text(
                                    "Comm ${MoneyUtils.formatPaise(item.entry.totalCommissionPaise)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMono,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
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
}

@Composable
private fun StatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, style = MaterialTheme.typography.labelLarge, fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold, maxLines = 1)
        }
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
