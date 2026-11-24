package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.DateUtils
import com.example.domain.MoneyUtils
import com.example.pdf.ReportPdfGenerator
import com.example.ui.LabViewModel
import com.example.ui.components.DatePickerField
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.PdfPreviewDialog
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.str
import java.io.File
import java.time.LocalDate

enum class ReportType(val label: String) {
    DAILY("Daily"),
    MONTHLY("Monthly"),
    CUSTOM("Custom Range"),
    DOCTOR_WISE("Doctor-wise"),
    TEST_WISE("Test-wise"),
    PAYMENTS("Payments"),
    PENDING("Pending Due")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val payments by viewModel.payments.collectAsStateWithLifecycle()
    val balances by viewModel.doctorBalances.collectAsStateWithLifecycle()
    val doctors by viewModel.doctors.collectAsStateWithLifecycle()
    val isGeneratingPdf by viewModel.isGeneratingPdf.collectAsStateWithLifecycle()
    val doctorById = remember(doctors) { doctors.associateBy { it.id } }

    var reportType by remember { mutableStateOf(ReportType.DAILY) }
    var selectedDate by remember { mutableStateOf(DateUtils.todayIso()) }
    var selectedMonth by remember { mutableStateOf(DateUtils.currentMonthKey()) }
    var fromDate by remember { mutableStateOf(LocalDate.now().withDayOfMonth(1).toString()) }
    var toDate by remember { mutableStateOf(DateUtils.todayIso()) }
    var previewFile by remember { mutableStateOf<File?>(null) }

    val reportData = remember(reportType, entries, payments, balances, selectedDate, selectedMonth, fromDate, toDate) {
        when (reportType) {
            ReportType.DAILY -> {
                val filtered = entries.filter { it.entry.entryDate == selectedDate }
                ReportPdfGenerator.ReportPdfSpec(
                    title = "DAILY REPORT",
                    subtitle = "Date: $selectedDate",
                    summaryPairs = listOf(
                        "Entries" to filtered.size.toString(),
                        "Collected" to MoneyUtils.formatPaise(filtered.sumOf { it.entry.finalCollectedPaise }),
                        "Commission" to MoneyUtils.formatPaise(filtered.sumOf { it.entry.totalCommissionPaise })
                    ),
                    columns = listOf("Serial", "Patient", "Doctor", "Collected", "Commission"),
                    rows = filtered.map {
                        listOf(
                            "#${it.entry.serialNo}",
                            it.entry.patientName,
                            it.entry.doctorNameSnapshot,
                            MoneyUtils.formatPaise(it.entry.finalCollectedPaise),
                            MoneyUtils.formatPaise(it.entry.totalCommissionPaise)
                        )
                    }
                )
            }
            ReportType.MONTHLY -> {
                val filtered = entries.filter { DateUtils.monthKeyOf(it.entry.entryDate) == selectedMonth }
                ReportPdfGenerator.ReportPdfSpec(
                    title = "MONTHLY REPORT",
                    subtitle = "Month: $selectedMonth",
                    summaryPairs = listOf(
                        "Entries" to filtered.size.toString(),
                        "Collected" to MoneyUtils.formatPaise(filtered.sumOf { it.entry.finalCollectedPaise }),
                        "Commission" to MoneyUtils.formatPaise(filtered.sumOf { it.entry.totalCommissionPaise })
                    ),
                    columns = listOf("Date", "Serial", "Patient", "Doctor", "Commission"),
                    rows = filtered.map {
                        listOf(
                            it.entry.entryDate,
                            "#${it.entry.serialNo}",
                            it.entry.patientName,
                            it.entry.doctorNameSnapshot,
                            MoneyUtils.formatPaise(it.entry.totalCommissionPaise)
                        )
                    }
                )
            }
            ReportType.CUSTOM -> {
                val filtered = entries.filter { it.entry.entryDate in fromDate..toDate }
                ReportPdfGenerator.ReportPdfSpec(
                    title = "CUSTOM RANGE REPORT",
                    subtitle = "$fromDate to $toDate",
                    summaryPairs = listOf(
                        "Entries" to filtered.size.toString(),
                        "Collected" to MoneyUtils.formatPaise(filtered.sumOf { it.entry.finalCollectedPaise }),
                        "Commission" to MoneyUtils.formatPaise(filtered.sumOf { it.entry.totalCommissionPaise })
                    ),
                    columns = listOf("Date", "Serial", "Patient", "Collected", "Commission"),
                    rows = filtered.map {
                        listOf(
                            it.entry.entryDate,
                            "#${it.entry.serialNo}",
                            it.entry.patientName,
                            MoneyUtils.formatPaise(it.entry.finalCollectedPaise),
                            MoneyUtils.formatPaise(it.entry.totalCommissionPaise)
                        )
                    }
                )
            }
            ReportType.DOCTOR_WISE -> {
                val filteredEntries = entries.filter { it.entry.entryDate in fromDate..toDate }
                val grouped = filteredEntries.groupBy { it.entry.doctorNameSnapshot }
                ReportPdfGenerator.ReportPdfSpec(
                    title = "DOCTOR-WISE REPORT",
                    subtitle = "$fromDate to $toDate",
                    summaryPairs = listOf(
                        "Doctors" to grouped.size.toString(),
                        "Collected" to MoneyUtils.formatPaise(filteredEntries.sumOf { it.entry.finalCollectedPaise }),
                        "Commission" to MoneyUtils.formatPaise(filteredEntries.sumOf { it.entry.totalCommissionPaise })
                    ),
                    columns = listOf("Doctor", "Entries", "Billed", "Commission"),
                    rows = grouped.entries.sortedByDescending { it.value.sumOf { e -> e.entry.totalCommissionPaise } }
                        .map { (docName, list) ->
                            listOf(
                                docName,
                                list.size.toString(),
                                MoneyUtils.formatPaise(list.sumOf { it.entry.finalCollectedPaise }),
                                MoneyUtils.formatPaise(list.sumOf { it.entry.totalCommissionPaise })
                            )
                        }
                )
            }
            ReportType.TEST_WISE -> {
                val filteredEntries = entries.filter { it.entry.entryDate in fromDate..toDate }
                val allLines = filteredEntries.flatMap { e ->
                    val commMap = e.commissions.associateBy { it.entryTestId }
                    e.tests.map { t -> t to (commMap[t.id]?.commissionPaise ?: 0L) }
                }
                val grouped = allLines.groupBy { it.first.testNameSnapshot }
                ReportPdfGenerator.ReportPdfSpec(
                    title = "TEST-WISE REPORT",
                    subtitle = "$fromDate to $toDate",
                    summaryPairs = listOf(
                        "Tests Performed" to allLines.size.toString(),
                        "Original Billed" to MoneyUtils.formatPaise(allLines.sumOf { it.first.entryPricePaise }),
                        "Commission" to MoneyUtils.formatPaise(allLines.sumOf { it.second })
                    ),
                    columns = listOf("Test Name", "Count", "Billed", "Commission"),
                    rows = grouped.entries.sortedByDescending { it.value.size }.map { (tName, list) ->
                        listOf(
                            tName,
                            list.size.toString(),
                            MoneyUtils.formatPaise(list.sumOf { it.first.entryPricePaise }),
                            MoneyUtils.formatPaise(list.sumOf { it.second })
                        )
                    }
                )
            }
            ReportType.PAYMENTS -> {
                val filteredPays = payments.filter { it.paymentDate in fromDate..toDate }
                ReportPdfGenerator.ReportPdfSpec(
                    title = "PAYMENTS REPORT",
                    subtitle = "$fromDate to $toDate",
                    summaryPairs = listOf(
                        "Rows" to filteredPays.size.toString(),
                        "Net Paid" to MoneyUtils.formatPaise(filteredPays.sumOf { it.amountPaise })
                    ),
                    columns = listOf("Date", "Doctor", "Method", "Reference", "Amount"),
                    rows = filteredPays.map {
                        listOf(
                            it.paymentDate,
                            doctorById[it.doctorId]?.name ?: "Doctor",
                            if (it.isReversal) "${it.method.name} (REV)" else it.method.name,
                            it.reference.ifBlank { "-" },
                            MoneyUtils.formatPaise(it.amountPaise)
                        )
                    }
                )
            }
            ReportType.PENDING -> {
                val due = balances.filter { it.pendingPaise > 0L }.sortedByDescending { it.pendingPaise }
                ReportPdfGenerator.ReportPdfSpec(
                    title = "PENDING COMMISSION REPORT",
                    subtitle = "As of ${DateUtils.todayIso()}",
                    summaryPairs = listOf(
                        "Doctors Due" to due.size.toString(),
                        "Total Pending" to MoneyUtils.formatPaise(due.sumOf { it.pendingPaise })
                    ),
                    columns = listOf("Doctor", "Commission", "Net Paid", "Pending"),
                    rows = due.map {
                        listOf(
                            it.doctor.name,
                            MoneyUtils.formatPaise(it.totalCommissionPaise),
                            MoneyUtils.formatPaise(it.netPaidPaise),
                            MoneyUtils.formatPaise(it.pendingPaise)
                        )
                    }
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.reports_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReportType.entries.forEach { rt ->
                    FilterChip(
                        selected = reportType == rt,
                        onClick = { reportType = rt },
                        label = { Text(rt.label) }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (reportType) {
                    ReportType.DAILY -> {
                        DatePickerField(label = "Date", dateIso = selectedDate, onDateSelected = { selectedDate = it })
                    }
                    ReportType.MONTHLY -> {
                        val months = viewModel.recentMonthKeys()
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            months.forEach { mk ->
                                FilterChip(
                                    selected = selectedMonth == mk,
                                    onClick = { selectedMonth = mk },
                                    label = { Text(mk) }
                                )
                            }
                        }
                    }
                    ReportType.CUSTOM, ReportType.DOCTOR_WISE, ReportType.TEST_WISE, ReportType.PAYMENTS -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DatePickerField("From", fromDate, { fromDate = it }, Modifier.weight(1f))
                            DatePickerField("To", toDate, { toDate = it }, Modifier.weight(1f))
                        }
                    }
                    ReportType.PENDING -> Unit
                }

                // Live Totals Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    reportData.summaryPairs.forEach { (k, v) ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(k, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(v, style = MaterialTheme.typography.titleSmall, fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        viewModel.generateGenericReportPdf(reportData) { file -> previewFile = file }
                    },
                    enabled = !isGeneratingPdf,
                    modifier = Modifier.fillMaxWidth()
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
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = str(R.string.generate_share_pdf))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(str(R.string.generate_share_pdf))
                    }
                }
            }

            if (reportData.rows.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyStateCard(icon = Icons.Outlined.Assessment, title = str(R.string.no_data_yet))
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(reportData.rows) { row ->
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
                                Text(
                                    text = row.dropLast(1).joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = row.last(),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    previewFile?.let { f ->
        PdfPreviewDialog(pdfFile = f, onDismiss = { previewFile = null })
    }
}
