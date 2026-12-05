package com.example.ui.screens

import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.DepartmentFilter
import com.example.domain.AccountSummaryData
import com.example.domain.DateRangePreset
import com.example.domain.DateUtils
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.DoctorCommissionDateGroup
import com.example.domain.DoctorCommissionReport
import com.example.domain.MoneyUtils
import com.example.ui.LabViewModel
import com.example.ui.components.DateInputField
import com.example.ui.components.DepartmentBadge
import com.example.ui.components.DepartmentSplitCard
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ManualCommissionBadge
import com.example.ui.components.PdfPreviewDialog
import com.example.ui.components.SearchableDoctorPickerDialog
import com.example.ui.components.shareFileViaProvider
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DoctorCommissionScreen(
    viewModel: LabViewModel,
    initialDoctorId: String? = null,
    initialFromDate: String? = null,
    initialToDate: String? = null,
    initialPreset: DateRangePreset? = null,
    initialDepartment: DepartmentFilter? = null,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val doctors by viewModel.doctors.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val payments by viewModel.payments.collectAsStateWithLifecycle()
    val balances by viewModel.doctorBalances.collectAsStateWithLifecycle()
    val isGeneratingPdf by viewModel.isGeneratingPdf.collectAsStateWithLifecycle()
    val isGeneratingCsv by viewModel.isGeneratingCsv.collectAsStateWithLifecycle()

    val pendingByDoctorId = remember(balances) {
        balances.associate { it.doctor.id to it.pendingPaise }
    }

    var selectedDoctorId by remember { mutableStateOf(initialDoctorId) }
    var showDoctorPicker by remember { mutableStateOf(false) }
    var groupByDoctor by remember { mutableStateOf(false) }

    var activePreset by remember { mutableStateOf(initialPreset ?: DateRangePreset.THIS_MONTH) }
    val initialDates = remember(initialFromDate, initialToDate, initialPreset) {
        if (!initialFromDate.isNullOrBlank() && !initialToDate.isNullOrBlank()) {
            initialFromDate to initialToDate
        } else {
            DoctorCommissionCalculator.resolvePresetDates(initialPreset ?: DateRangePreset.THIS_MONTH)
        }
    }
    var fromDate by remember { mutableStateOf(initialDates.first) }
    var toDate by remember { mutableStateOf(initialDates.second) }
    var departmentFilter by remember { mutableStateOf(initialDepartment ?: DepartmentFilter.ALL) }
    var expandedDates by remember { mutableStateOf<Set<String>>(emptySet()) }
    var previewPdfFile by remember { mutableStateOf<File?>(null) }

    val isAllDoctorsSelected = selectedDoctorId == DoctorCommissionCalculator.ALL_DOCTORS_SENTINEL
    val selectedDoctor = remember(selectedDoctorId, doctors) {
        if (isAllDoctorsSelected) {
            null
        } else {
            selectedDoctorId?.let { id -> doctors.firstOrNull { it.id == id } }
        }
    }

    val reportState = produceState<DoctorCommissionReport?>(
        initialValue = null,
        selectedDoctorId,
        selectedDoctor,
        doctors,
        entries,
        payments,
        balances,
        fromDate,
        toDate,
        departmentFilter
    ) {
        value = when {
            isAllDoctorsSelected -> {
                val rangeJoinedEntries = viewModel.loadAllDoctorsEntriesInRange(fromDate, toDate)
                val docIdSet = doctors.mapTo(HashSet()) { it.id }
                val totalOverallPending = balances.sumOf { it.pendingPaise }
                val allTimeComm = balances.sumOf { it.totalCommissionPaise }
                val allTimePaidNet = balances.sumOf { it.netPaidPaise }
                val allTimeOpening = doctors.sumOf { it.openingBalancePaise }
                val allTimeReversals = payments
                    .filter { it.isReversal && docIdSet.contains(it.doctorId) }
                    .sumOf { it.amountPaise }
                withContext(Dispatchers.Default) {
                    DoctorCommissionCalculator.buildAllDoctorsStatementReport(
                        doctors = doctors,
                        allEntries = rangeJoinedEntries,
                        allPayments = payments,
                        fromDate = fromDate,
                        toDate = toDate,
                        departmentFilter = departmentFilter,
                        precomputedOverallPendingPaise = totalOverallPending,
                        allTimeSummaryOverride = AccountSummaryData(
                            openingBalancePaise = allTimeOpening,
                            allTimeCommissionPaise = allTimeComm,
                            allTimePaidNetPaise = allTimePaidNet,
                            allTimeReversalsPaise = allTimeReversals,
                            overallPendingPaise = totalOverallPending
                        )
                    )
                }
            }
            selectedDoctor != null -> {
                withContext(Dispatchers.Default) {
                    DoctorCommissionCalculator.buildDoctorCommissionReport(
                        doctor = selectedDoctor,
                        allEntries = entries,
                        allPayments = payments,
                        fromDate = fromDate,
                        toDate = toDate,
                        departmentFilter = departmentFilter
                    )
                }
            }
            else -> null
        }
    }
    val report = reportState.value

    val latestReport by rememberUpdatedState(report)
    val latestGroupByDoctor by rememberUpdatedState(groupByDoctor)

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        val pendingPair = viewModel.consumePendingCommissionReport()
        if (uri != null) {
            val effectiveReport = latestReport ?: pendingPair?.first
            val effectiveGrouped = if (latestReport != null) {
                (effectiveReport?.isAllDoctors == true) && latestGroupByDoctor
            } else {
                pendingPair?.second ?: false
            }
            viewModel.saveDoctorCommissionPdfToUri(uri, effectiveReport, effectiveGrouped)
        }
    }

    val saveCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        val pendingPair = viewModel.consumePendingCommissionReport()
        if (uri != null) {
            val effectiveReport = latestReport ?: pendingPair?.first
            val effectiveGrouped = if (latestReport != null) {
                (effectiveReport?.isAllDoctors == true) && latestGroupByDoctor
            } else {
                pendingPair?.second ?: false
            }
            viewModel.saveDoctorCommissionCsvToUri(uri, effectiveReport, effectiveGrouped)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.doctor_commission_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("doctor_commission_back_btn")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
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
            // Doctor Picker Card
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    onClick = { showDoctorPicker = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("doctor_commission_pick_doctor_card")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PersonSearch,
                            contentDescription = str(R.string.select_doctor),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = str(R.string.select_doctor),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                            Text(
                                text = when {
                                    isAllDoctorsSelected -> str(R.string.all_doctors_option)
                                    selectedDoctor != null -> selectedDoctor.name
                                    else -> str(R.string.tap_to_pick_doctor)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isAllDoctorsSelected) {
                                Text(
                                    text = if (report != null) {
                                        "${str(R.string.doctors_count_fmt, report.totalDoctors)} • ${str(R.string.patients_count_fmt, report.totalPatients)}"
                                    } else {
                                        str(R.string.doctors_count_fmt, doctors.size)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else if (selectedDoctor != null && (selectedDoctor.clinic.isNotBlank() || selectedDoctor.phone.isNotBlank())) {
                                Text(
                                    text = listOf(selectedDoctor.clinic, selectedDoctor.phone).filter { it.isNotBlank() }.joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            text = if (!isAllDoctorsSelected && selectedDoctor == null) str(R.string.select_doctor) else str(R.string.edit_action),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Quick Date Range Preset Chips + From / To Date Pickers
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            DateRangePreset.TODAY to str(R.string.preset_today),
                            DateRangePreset.YESTERDAY to str(R.string.preset_yesterday),
                            DateRangePreset.THIS_WEEK to str(R.string.preset_this_week),
                            DateRangePreset.THIS_MONTH to str(R.string.preset_this_month),
                            DateRangePreset.LAST_MONTH to str(R.string.preset_last_month),
                            DateRangePreset.CUSTOM to str(R.string.preset_custom)
                        ).forEach { (preset, label) ->
                            FilterChip(
                                selected = activePreset == preset,
                                onClick = {
                                    activePreset = preset
                                    if (preset != DateRangePreset.CUSTOM) {
                                        val pair = DoctorCommissionCalculator.resolvePresetDates(preset, LocalDate.now())
                                        fromDate = pair.first
                                        toDate = pair.second
                                    }
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("preset_${preset.name.lowercase()}")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DateInputField(
                            label = str(R.string.from_date),
                            dateIso = fromDate,
                            onDateSelected = {
                                fromDate = it
                                activePreset = DateRangePreset.CUSTOM
                            },
                            allowFutureDates = true,
                            modifier = Modifier.weight(1f),
                            testTagPrefix = "doctor_comm_from_date"
                        )
                        DateInputField(
                            label = str(R.string.to_date),
                            dateIso = toDate,
                            onDateSelected = {
                                toDate = it
                                activePreset = DateRangePreset.CUSTOM
                            },
                            allowFutureDates = true,
                            modifier = Modifier.weight(1f),
                            testTagPrefix = "doctor_comm_to_date"
                        )
                    }

                    // Department Filter Chips: All / USG / Pathology / X-Ray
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
                        ).forEach { (filter, label) ->
                            FilterChip(
                                selected = departmentFilter == filter,
                                onClick = { departmentFilter = filter },
                                label = { Text(label) },
                                modifier = Modifier.testTag("dept_filter_${filter.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            if (!isAllDoctorsSelected && selectedDoctor == null) {
                item {
                    EmptyStateCard(
                        icon = Icons.Outlined.PersonSearch,
                        title = str(R.string.no_doctor_selected_title),
                        subtitle = str(R.string.no_doctor_selected_sub),
                        actionLabel = str(R.string.select_doctor),
                        onAction = { showDoctorPicker = true }
                    )
                }
            } else if (report == null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(str(R.string.loading), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            } else {
                // Top Summary Card
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CommissionMetricBox(str(R.string.total_patients), report.totalPatients.toString(), Modifier.weight(1f))
                                CommissionMetricBox(str(R.string.total_tests), report.totalTests.toString(), Modifier.weight(1f))
                                CommissionMetricBox(str(R.string.total_billed), MoneyUtils.formatPaise(report.totalBilledPaise), Modifier.weight(1f))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CommissionMetricBox(
                                    label = str(R.string.total_commission),
                                    value = MoneyUtils.formatPaise(report.totalCommissionPaise),
                                    modifier = Modifier.weight(1f),
                                    highlightColor = MaterialTheme.colorScheme.primary
                                )
                                CommissionMetricBox(
                                    label = str(R.string.range_paid),
                                    value = MoneyUtils.formatPaise(report.paidInRangePaise),
                                    modifier = Modifier.weight(1f),
                                    highlightColor = MedicoEmerald
                                )
                                if (report.isAllDoctors) {
                                    CommissionMetricBox(
                                        label = if (report.overallPendingPaise < 0L) str(R.string.overpaid_advance_label) else str(R.string.pending_due_label),
                                        value = MoneyUtils.formatBalanceCell(report.overallPendingPaise, compact = true),
                                        modifier = Modifier.weight(1f),
                                        highlightColor = if (report.overallPendingPaise > 0L) MedicoAmberTertiary else MedicoEmerald
                                    )
                                } else {
                                    CommissionMetricBox(
                                        label = if (report.rangePendingPaise < 0L) str(R.string.overpaid_advance_label) else str(R.string.range_pending),
                                        value = MoneyUtils.formatBalanceCell(report.rangePendingPaise, compact = true),
                                        modifier = Modifier.weight(1f),
                                        highlightColor = if (report.rangePendingPaise > 0L) MedicoAmberTertiary else MedicoEmerald
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (report.isAllDoctors) {
                                    Text(
                                        text = str(
                                            R.string.all_doctors_info_fmt,
                                            report.totalDoctors,
                                            report.totalPatients,
                                            MoneyUtils.formatPendingOrOverpaid(report.overallPendingPaise, compact = true)
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                } else {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (report.overallPendingPaise < 0L) str(R.string.overpaid_advance_label) else str(R.string.overall_pending),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                        Text(
                                            text = MoneyUtils.formatBalanceCell(report.overallPendingPaise, compact = false),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                            color = if (report.overallPendingPaise > 0L) MedicoAmberTertiary else MedicoEmerald
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Department Split Card
                item {
                    DepartmentSplitCard(split = report.departmentSplit)
                }

                // Download & Share Action Buttons: PDF + CSV
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val effectiveGrouped = report.isAllDoctors && groupByDoctor
                            if (report.isAllDoctors) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = str(R.string.group_by_doctor_label),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = groupByDoctor,
                                        onCheckedChange = { groupByDoctor = it },
                                        modifier = Modifier.testTag("doctor_commission_group_by_doctor_switch")
                                    )
                                }
                                HorizontalDivider()
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = str(R.string.a4_pdf_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                IconButton(
                                    enabled = !isGeneratingPdf,
                                    onClick = {
                                        viewModel.generateDoctorCommissionPdf(report, effectiveGrouped) { file ->
                                            previewPdfFile = file
                                        }
                                    },
                                    modifier = Modifier.testTag("doctor_commission_preview_pdf_btn")
                                ) {
                                    Icon(
                                        Icons.Outlined.Visibility,
                                        contentDescription = str(R.string.preview_pdf),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val fileName = viewModel.suggestedDoctorCommissionFileName(report, "pdf", effectiveGrouped)
                                        viewModel.setPendingCommissionReport(report, effectiveGrouped)
                                        viewModel.markIgnoreNextLock()
                                        runCatching { savePdfLauncher.launch(fileName) }.onFailure { err ->
                                            viewModel.consumePendingCommissionReport()
                                            viewModel.emitMessage("Save failed: ${err.message ?: "Unable to open file picker"}")
                                        }
                                    },
                                    enabled = !isGeneratingPdf,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("doctor_commission_save_pdf_btn")
                                ) {
                                    if (isGeneratingPdf) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(str(R.string.generating_pdf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    } else {
                                        Icon(Icons.Outlined.Download, contentDescription = str(R.string.download_pdf), modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(str(R.string.download_pdf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        viewModel.generateDoctorCommissionPdf(report, effectiveGrouped) { file ->
                                            viewModel.markIgnoreNextLock()
                                            shareFileViaProvider(context, file, "application/pdf") { err ->
                                                viewModel.emitMessage(err)
                                            }
                                        }
                                    },
                                    enabled = !isGeneratingPdf,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("doctor_commission_share_pdf_btn")
                                ) {
                                    if (isGeneratingPdf) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(str(R.string.generating_pdf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    } else {
                                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = str(R.string.share_action), modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(str(R.string.share_action), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        viewModel.saveDoctorCommissionPdfToDownloads(report, effectiveGrouped)
                                    } else {
                                        val fileName = viewModel.suggestedDoctorCommissionFileName(report, "pdf", effectiveGrouped)
                                        viewModel.setPendingCommissionReport(report, effectiveGrouped)
                                        viewModel.markIgnoreNextLock()
                                        runCatching { savePdfLauncher.launch(fileName) }.onFailure { err ->
                                            viewModel.consumePendingCommissionReport()
                                            viewModel.emitMessage("Save failed: ${err.message ?: "Unable to open file picker"}")
                                        }
                                    }
                                },
                                enabled = !isGeneratingPdf,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("doctor_commission_save_downloads_pdf_btn")
                            ) {
                                Icon(Icons.Outlined.DownloadDone, contentDescription = str(R.string.save_to_downloads), modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(str(R.string.save_to_downloads), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }

                            HorizontalDivider()

                            Text(
                                text = str(R.string.csv_file_label),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val fileName = viewModel.suggestedDoctorCommissionFileName(report, "csv", effectiveGrouped)
                                        viewModel.setPendingCommissionReport(report, effectiveGrouped)
                                        viewModel.markIgnoreNextLock()
                                        runCatching { saveCsvLauncher.launch(fileName) }.onFailure { err ->
                                            viewModel.consumePendingCommissionReport()
                                            viewModel.emitMessage("Save failed: ${err.message ?: "Unable to open file picker"}")
                                        }
                                    },
                                    enabled = !isGeneratingCsv,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("doctor_commission_save_csv_btn")
                                ) {
                                    if (isGeneratingCsv) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(str(R.string.generating_csv), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    } else {
                                        Icon(Icons.Outlined.Download, contentDescription = str(R.string.download_csv), modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(str(R.string.download_csv), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        viewModel.prepareDoctorCommissionCsvForShare(report, effectiveGrouped) { file ->
                                            viewModel.markIgnoreNextLock()
                                            shareFileViaProvider(context, file, "text/csv") { err ->
                                                viewModel.emitMessage(err)
                                            }
                                        }
                                    },
                                    enabled = !isGeneratingCsv,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("doctor_commission_share_csv_btn")
                                ) {
                                    if (isGeneratingCsv) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(str(R.string.generating_csv), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    } else {
                                        Icon(Icons.Outlined.Share, contentDescription = str(R.string.share_action), modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(str(R.string.share_action), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        viewModel.saveDoctorCommissionCsvToDownloads(report, effectiveGrouped)
                                    } else {
                                        val fileName = viewModel.suggestedDoctorCommissionFileName(report, "csv", effectiveGrouped)
                                        viewModel.setPendingCommissionReport(report, effectiveGrouped)
                                        viewModel.markIgnoreNextLock()
                                        runCatching { saveCsvLauncher.launch(fileName) }.onFailure { err ->
                                            viewModel.consumePendingCommissionReport()
                                            viewModel.emitMessage("Save failed: ${err.message ?: "Unable to open file picker"}")
                                        }
                                    }
                                },
                                enabled = !isGeneratingCsv,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("doctor_commission_save_downloads_csv_btn")
                            ) {
                                Icon(Icons.Outlined.DownloadDone, contentDescription = str(R.string.save_to_downloads), modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(str(R.string.save_to_downloads), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                // Date-Wise Section Header (chronological order matching continuous Sr. No. 1..N)
                item {
                    Text(
                        text = "${str(R.string.date_wise_entries)} (${report.dateGroupsChronological.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (report.dateGroupsChronological.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                            title = str(R.string.no_entries_found)
                        )
                    }
                } else {
                    items(report.dateGroupsChronological, key = { it.dateIso }) { group ->
                        val expanded = expandedDates.contains(group.dateIso)
                        DateCommissionGroupCard(
                            group = group,
                            expanded = expanded,
                            showDoctorName = report.isAllDoctors,
                            onToggle = {
                                expandedDates = if (expanded) {
                                    expandedDates - group.dateIso
                                } else {
                                    expandedDates + group.dateIso
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showDoctorPicker) {
        SearchableDoctorPickerDialog(
            doctors = doctors,
            allowSelf = false,
            pendingByDoctorId = pendingByDoctorId,
            neutralOptionLabel = str(R.string.all_doctors_option),
            onSelectDoctor = { doc ->
                selectedDoctorId = doc?.id ?: DoctorCommissionCalculator.ALL_DOCTORS_SENTINEL
                showDoctorPicker = false
            },
            onDismiss = { showDoctorPicker = false }
        )
    }

    previewPdfFile?.let { file ->
        PdfPreviewDialog(
            pdfFile = file,
            onBeforeShare = { viewModel.markIgnoreNextLock() },
            onDismiss = { previewPdfFile = null }
        )
    }
}

@Composable
private fun CommissionMetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlightColor: androidx.compose.ui.graphics.Color? = null
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                color = highlightColor ?: MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DateCommissionGroupCard(
    group: DoctorCommissionDateGroup,
    expanded: Boolean,
    showDoctorName: Boolean = false,
    onToggle: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .testTag("date_group_${group.dateIso}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = DateUtils.formatDisplayDate(group.dateIso),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${group.dateIso} • ${str(R.string.patients_count_fmt, group.patientCount)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = MoneyUtils.formatPaise(group.totalBilledPaise),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMono
                    )
                    Text(
                        text = "Comm ${MoneyUtils.formatPaise(group.totalCommissionPaise)}",
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider()
                    group.rows.forEachIndexed { idx, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = if (row.runningSerialNo > 0) "Sr. ${row.runningSerialNo}" else "#${row.serialNo}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Text(
                                    text = "Day #${row.serialNo}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMono,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = row.patientName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    row.departments.forEach { dept ->
                                        DepartmentBadge(department = dept)
                                    }
                                }
                                if (showDoctorName && row.doctorName.isNotBlank()) {
                                    Text(
                                        text = if (row.doctorAddress.isNotBlank()) {
                                            "${row.doctorName} (${row.doctorAddress})"
                                        } else {
                                            row.doctorName
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = row.testsSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = MoneyUtils.formatPaise(row.billedPaise),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMono
                                )
                                Text(
                                    text = MoneyUtils.formatPaise(row.commissionPaise),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (row.hasManualCommission) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    ManualCommissionBadge()
                                }
                            }
                        }
                        if (idx < group.rows.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }
    }
}
