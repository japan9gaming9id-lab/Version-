package com.example.ui.screens

import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.material3.OutlinedTextField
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
import com.example.domain.AllDoctorsCommissionReport
import com.example.domain.AllDoctorsDoctorSummaryRow
import com.example.domain.AllDoctorsSortOption
import com.example.domain.DateRangePreset
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.MoneyUtils
import com.example.ui.LabViewModel
import com.example.ui.components.DateInputField
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.LoadingStateBox
import com.example.ui.components.PdfPreviewDialog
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
fun AllDoctorsCommissionScreen(
    viewModel: LabViewModel,
    onOpenDoctorCommission: (
        doctorId: String,
        fromDate: String,
        toDate: String,
        preset: DateRangePreset,
        departmentFilter: DepartmentFilter
    ) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val doctors by viewModel.doctors.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val payments by viewModel.payments.collectAsStateWithLifecycle()
    val isInitialDataLoaded by viewModel.isInitialDataLoaded.collectAsStateWithLifecycle()
    val isDoctorsLoaded by viewModel.isDoctorsLoaded.collectAsStateWithLifecycle()
    val isGeneratingPdf by viewModel.isGeneratingPdf.collectAsStateWithLifecycle()
    val isGeneratingCsv by viewModel.isGeneratingCsv.collectAsStateWithLifecycle()

    var activePreset by remember { mutableStateOf(DateRangePreset.THIS_MONTH) }
    val initialDates = remember { DoctorCommissionCalculator.resolvePresetDates(DateRangePreset.THIS_MONTH) }
    var fromDate by remember { mutableStateOf(initialDates.first) }
    var toDate by remember { mutableStateOf(initialDates.second) }
    var departmentFilter by remember { mutableStateOf(DepartmentFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var onlyWithEntriesInRange by remember { mutableStateOf(true) }
    var sortOption by remember { mutableStateOf(AllDoctorsSortOption.NAME_ASC) }
    var detailedPdfSwitch by remember { mutableStateOf(false) }
    var previewPdfFile by remember { mutableStateOf<File?>(null) }

    val reportState by produceState<AllDoctorsCommissionReport?>(
        initialValue = null,
        doctors,
        entries,
        payments,
        fromDate,
        toDate,
        departmentFilter,
        onlyWithEntriesInRange,
        sortOption,
        searchQuery,
        isInitialDataLoaded,
        isDoctorsLoaded
    ) {
        if (!isInitialDataLoaded || !isDoctorsLoaded) {
            value = null
        } else {
            value = withContext(Dispatchers.Default) {
                DoctorCommissionCalculator.buildAllDoctorsCommissionReport(
                    doctors = doctors,
                    allEntries = entries,
                    allPayments = payments,
                    fromDate = fromDate,
                    toDate = toDate,
                    departmentFilter = departmentFilter,
                    onlyWithEntriesInRange = onlyWithEntriesInRange,
                    sortOption = sortOption,
                    searchQuery = searchQuery,
                    includePatientRows = true
                )
            }
        }
    }

    val latestReport by rememberUpdatedState(reportState)
    val latestDetailed by rememberUpdatedState(detailedPdfSwitch)

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        val pending = viewModel.consumePendingAllDoctorsReport()
        if (uri != null) {
            viewModel.saveAllDoctorsPdfToUri(
                uri = uri,
                report = latestReport ?: pending?.first,
                detailed = pending?.second ?: latestDetailed
            )
        }
    }

    val saveCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        val pending = viewModel.consumePendingAllDoctorsReport()
        if (uri != null) {
            viewModel.saveAllDoctorsCsvToUri(
                uri = uri,
                report = latestReport ?: pending?.first
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.all_doctors_commission_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("all_doctors_commission_back_btn")
                    ) {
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
            // Date Presets + From / To Date Pickers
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
                                modifier = Modifier.testTag("all_doc_preset_${preset.name.lowercase()}")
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
                            testTagPrefix = "all_doc_from_date"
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
                            testTagPrefix = "all_doc_to_date"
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
                                modifier = Modifier.testTag("all_doc_dept_${filter.name.lowercase()}")
                            )
                        }
                    }

                    // Doctor Search Box
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(str(R.string.search_doctors_hint)) },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search") },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("all_doc_search_input")
                    )

                    // Doctor Filter Chips: Only with entries in range (default) / All doctors
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = onlyWithEntriesInRange,
                            onClick = { onlyWithEntriesInRange = true },
                            label = { Text(str(R.string.only_with_entries_chip)) },
                            modifier = Modifier.testTag("all_doc_filter_with_entries")
                        )
                        FilterChip(
                            selected = !onlyWithEntriesInRange,
                            onClick = { onlyWithEntriesInRange = false },
                            label = { Text(str(R.string.all_doctors_chip)) },
                            modifier = Modifier.testTag("all_doc_filter_all")
                        )
                    }

                    // Sort Chips: Name A-Z / Commission high to low / Pending high to low
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            AllDoctorsSortOption.NAME_ASC to str(R.string.sort_name_az),
                            AllDoctorsSortOption.COMMISSION_DESC to str(R.string.sort_commission_desc),
                            AllDoctorsSortOption.PENDING_DESC to str(R.string.sort_pending_desc)
                        ).forEach { (option, label) ->
                            FilterChip(
                                selected = sortOption == option,
                                onClick = { sortOption = option },
                                label = { Text(label) },
                                modifier = Modifier.testTag("all_doc_sort_${option.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            val report = reportState
            if (report == null) {
                item {
                    LoadingStateBox()
                }
            } else {
                // Summary Card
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
                                AllDoctorsMetricBox(str(R.string.total_doctors_label), report.totalDoctors.toString(), Modifier.weight(1f))
                                AllDoctorsMetricBox(str(R.string.total_patients), report.totalPatients.toString(), Modifier.weight(1f))
                                AllDoctorsMetricBox(str(R.string.total_tests), report.totalTests.toString(), Modifier.weight(1f))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AllDoctorsMetricBox(
                                    label = str(R.string.total_billed),
                                    value = MoneyUtils.formatPaise(report.totalBilledPaise),
                                    modifier = Modifier.weight(1f)
                                )
                                AllDoctorsMetricBox(
                                    label = str(R.string.total_commission),
                                    value = MoneyUtils.formatPaise(report.totalCommissionPaise),
                                    modifier = Modifier.weight(1f),
                                    highlightColor = MaterialTheme.colorScheme.primary
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AllDoctorsMetricBox(
                                    label = str(R.string.range_paid),
                                    value = MoneyUtils.formatPaise(report.totalPaidInRangePaise),
                                    modifier = Modifier.weight(1f),
                                    highlightColor = MedicoEmerald
                                )
                                AllDoctorsMetricBox(
                                    label = if (report.totalPendingOverallPaise < 0L) str(R.string.overpaid_advance_label) else str(R.string.overall_pending),
                                    value = MoneyUtils.formatBalanceCell(report.totalPendingOverallPaise, compact = true),
                                    modifier = Modifier.weight(1f),
                                    highlightColor = if (report.totalPendingOverallPaise > 0L) MedicoAmberTertiary else MedicoEmerald
                                )
                            }
                        }
                    }
                }

                // Download / Share Card (PDF Summary/Detailed + CSV)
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
                                        viewModel.generateAllDoctorsPdf(report, detailedPdfSwitch) { file ->
                                            previewPdfFile = file
                                        }
                                    },
                                    modifier = Modifier.testTag("all_doc_preview_pdf_btn")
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
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = str(R.string.detailed_patient_wise_label),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = detailedPdfSwitch,
                                    onCheckedChange = { detailedPdfSwitch = it },
                                    modifier = Modifier.testTag("all_doc_detailed_switch")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val fileName = viewModel.suggestedAllDoctorsCommissionFileName(report, "pdf", detailedPdfSwitch)
                                        viewModel.setPendingAllDoctorsReport(report, detailedPdfSwitch)
                                        viewModel.markIgnoreNextLock()
                                        runCatching { savePdfLauncher.launch(fileName) }.onFailure { err ->
                                            viewModel.consumePendingAllDoctorsReport()
                                            viewModel.emitMessage("Save failed: ${err.message ?: "Unable to open file picker"}")
                                        }
                                    },
                                    enabled = !isGeneratingPdf,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("all_doc_save_pdf_btn")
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
                                        viewModel.generateAllDoctorsPdf(report, detailedPdfSwitch) { file ->
                                            viewModel.markIgnoreNextLock()
                                            shareFileViaProvider(context, file, "application/pdf") { err ->
                                                viewModel.emitMessage(err)
                                            }
                                        }
                                    },
                                    enabled = !isGeneratingPdf,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("all_doc_share_pdf_btn")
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
                                        viewModel.saveAllDoctorsPdfToDownloads(report, detailedPdfSwitch)
                                    } else {
                                        val fileName = viewModel.suggestedAllDoctorsCommissionFileName(report, "pdf", detailedPdfSwitch)
                                        viewModel.setPendingAllDoctorsReport(report, detailedPdfSwitch)
                                        viewModel.markIgnoreNextLock()
                                        runCatching { savePdfLauncher.launch(fileName) }.onFailure { err ->
                                            viewModel.consumePendingAllDoctorsReport()
                                            viewModel.emitMessage("Save failed: ${err.message ?: "Unable to open file picker"}")
                                        }
                                    }
                                },
                                enabled = !isGeneratingPdf,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("all_doc_save_downloads_pdf_btn")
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
                                        val fileName = viewModel.suggestedAllDoctorsCommissionFileName(report, "csv")
                                        viewModel.setPendingAllDoctorsReport(report, detailedPdfSwitch)
                                        viewModel.markIgnoreNextLock()
                                        runCatching { saveCsvLauncher.launch(fileName) }.onFailure { err ->
                                            viewModel.consumePendingAllDoctorsReport()
                                            viewModel.emitMessage("Save failed: ${err.message ?: "Unable to open file picker"}")
                                        }
                                    },
                                    enabled = !isGeneratingCsv,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("all_doc_save_csv_btn")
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
                                        viewModel.prepareAllDoctorsCsvForShare(report) { file ->
                                            viewModel.markIgnoreNextLock()
                                            shareFileViaProvider(context, file, "text/csv") { err ->
                                                viewModel.emitMessage(err)
                                            }
                                        }
                                    },
                                    enabled = !isGeneratingCsv,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("all_doc_share_csv_btn")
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
                                        viewModel.saveAllDoctorsCsvToDownloads(report)
                                    } else {
                                        val fileName = viewModel.suggestedAllDoctorsCommissionFileName(report, "csv")
                                        viewModel.setPendingAllDoctorsReport(report, detailedPdfSwitch)
                                        viewModel.markIgnoreNextLock()
                                        runCatching { saveCsvLauncher.launch(fileName) }.onFailure { err ->
                                            viewModel.consumePendingAllDoctorsReport()
                                            viewModel.emitMessage("Save failed: ${err.message ?: "Unable to open file picker"}")
                                        }
                                    }
                                },
                                enabled = !isGeneratingCsv,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("all_doc_save_downloads_csv_btn")
                            ) {
                                Icon(Icons.Outlined.DownloadDone, contentDescription = str(R.string.save_to_downloads), modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(str(R.string.save_to_downloads), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                // Table Section Header
                item {
                    Text(
                        text = "${str(R.string.all_doctors_commission_title)} (${report.totalDoctors})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (report.rows.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                            title = str(R.string.no_entries_in_range)
                        )
                    }
                } else {
                    items(report.rows, key = { it.doctor.id }) { row ->
                        AllDoctorsSummaryRowCard(
                            row = row,
                            onClick = {
                                onOpenDoctorCommission(
                                    row.doctor.id,
                                    fromDate,
                                    toDate,
                                    activePreset,
                                    departmentFilter
                                )
                            }
                        )
                    }
                }
            }
        }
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
private fun AllDoctorsMetricBox(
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
private fun AllDoctorsSummaryRowCard(
    row: AllDoctorsDoctorSummaryRow,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("all_doc_row_${row.doctor.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "${row.srNo}",
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = row.doctor.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val addressText = row.doctor.clinic.ifBlank { "-" }
                    Text(
                        text = addressText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = str(R.string.doctor_commission_title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RowStatColumn(
                    label = str(R.string.total_patients),
                    value = row.patientCount.toString(),
                    modifier = Modifier.weight(0.75f)
                )
                RowStatColumn(
                    label = str(R.string.total_tests),
                    value = row.testCount.toString(),
                    modifier = Modifier.weight(0.75f)
                )
                RowStatColumn(
                    label = str(R.string.total_billed),
                    value = MoneyUtils.formatPaise(row.billedPaise),
                    modifier = Modifier.weight(1.1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RowStatColumn(
                    label = str(R.string.total_commission),
                    value = MoneyUtils.formatPaise(row.commissionPaise),
                    valueColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                RowStatColumn(
                    label = str(R.string.paid_label),
                    value = MoneyUtils.formatPaise(row.paidInRangePaise),
                    valueColor = MedicoEmerald,
                    modifier = Modifier.weight(1f)
                )
                RowStatColumn(
                    label = if (row.pendingOverallPaise < 0L) str(R.string.overpaid_label) else str(R.string.pending_label),
                    value = MoneyUtils.formatBalanceCell(row.pendingOverallPaise, compact = true),
                    valueColor = if (row.pendingOverallPaise > 0L) MedicoAmberTertiary else MedicoEmerald,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun RowStatColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
