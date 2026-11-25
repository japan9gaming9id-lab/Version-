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
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.model.DepartmentFilter
import com.example.data.model.TestDepartment
import com.example.domain.DateUtils
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.MoneyUtils
import com.example.pdf.ReportPdfGenerator
import com.example.ui.LabViewModel
import com.example.ui.components.DateInputField
import com.example.ui.components.DepartmentSplitCard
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

private data class DeptFilteredAmounts(
    val item: PatientEntryWithDetails,
    val billedPaise: Long,
    val commissionPaise: Long
)

private fun applyDeptFilter(
    entries: List<PatientEntryWithDetails>,
    filter: DepartmentFilter
): List<DeptFilteredAmounts> {
    if (filter == DepartmentFilter.ALL) {
        return entries.map { DeptFilteredAmounts(it, it.entry.finalCollectedPaise, it.entry.totalCommissionPaise) }
    }
    val target = when (filter) {
        DepartmentFilter.USG -> TestDepartment.USG
        DepartmentFilter.PATHOLOGY -> TestDepartment.PATHOLOGY
        DepartmentFilter.XRAY -> TestDepartment.XRAY
        DepartmentFilter.ALL -> TestDepartment.USG
    }
    return entries.mapNotNull { item ->
        val matching = item.tests.filter { it.departmentSnapshot == target }
        if (matching.isEmpty()) null
        else {
            val commMap = item.commissions.associateBy { it.entryTestId }
            DeptFilteredAmounts(
                item = item,
                billedPaise = matching.sumOf { it.entryPricePaise },
                commissionPaise = matching.sumOf { commMap[it.id]?.commissionPaise ?: 0L }
            )
        }
    }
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
    var departmentFilter by remember { mutableStateOf(DepartmentFilter.ALL) }
    var selectedDate by remember { mutableStateOf(DateUtils.todayIso()) }
    var selectedMonth by remember { mutableStateOf(DateUtils.currentMonthKey()) }
    var fromDate by remember { mutableStateOf(LocalDate.now().withDayOfMonth(1).toString()) }
    var toDate by remember { mutableStateOf(DateUtils.todayIso()) }
    var previewFile by remember { mutableStateOf<File?>(null) }

    val showDeptControls = reportType in setOf(
        ReportType.DAILY,
        ReportType.MONTHLY,
        ReportType.CUSTOM,
        ReportType.DOCTOR_WISE,
        ReportType.TEST_WISE
    )

    val departmentSplit = remember(reportType, entries, selectedDate, selectedMonth, fromDate, toDate) {
        val baseEntries = when (reportType) {
            ReportType.DAILY -> entries.filter { it.entry.entryDate == selectedDate }
            ReportType.MONTHLY -> entries.filter { DateUtils.monthKeyOf(it.entry.entryDate) == selectedMonth }
            ReportType.CUSTOM, ReportType.DOCTOR_WISE, ReportType.TEST_WISE ->
                entries.filter { it.entry.entryDate in fromDate..toDate }
            ReportType.PAYMENTS, ReportType.PENDING -> emptyList()
        }
        DoctorCommissionCalculator.computeDepartmentSplit(baseEntries)
    }

    val deptSuffix = when (departmentFilter) {
        DepartmentFilter.ALL -> "All Depts"
        DepartmentFilter.USG -> "USG Only"
        DepartmentFilter.PATHOLOGY -> "Pathology Only"
        DepartmentFilter.XRAY -> "X-Ray Only"
    }

    val reportData = remember(
        reportType,
        departmentFilter,
        entries,
        payments,
        balances,
        selectedDate,
        selectedMonth,
        fromDate,
        toDate
    ) {
        when (reportType) {
            ReportType.DAILY -> {
                val filtered = applyDeptFilter(entries.filter { it.entry.entryDate == selectedDate }, departmentFilter)
                ReportPdfGenerator.ReportPdfSpec(
                    title = "DAILY REPORT",
                    subtitle = "Date: $selectedDate • $deptSuffix",
                    summaryPairs = listOf(
                        "Entries" to filtered.size.toString(),
                        "Collected" to MoneyUtils.formatPaise(filtered.sumOf { it.billedPaise }),
                        "Commission" to MoneyUtils.formatPaise(filtered.sumOf { it.commissionPaise })
                    ),
                    columns = listOf("Serial", "Patient", "Doctor", "Collected", "Commission"),
                    rows = filtered.map {
                        val docLabel = if (it.item.entry.doctorId == null) {
                            "Self / No Doctor"
                        } else {
                            doctorById[it.item.entry.doctorId]?.name
                                ?: it.item.entry.doctorNameSnapshot.takeIf { s -> s.isNotBlank() && s != "Self / No Doctor" }
                                ?: "Doctor"
                        }
                        listOf(
                            "#${it.item.entry.serialNo}",
                            it.item.entry.patientName,
                            docLabel,
                            MoneyUtils.formatPaise(it.billedPaise),
                            MoneyUtils.formatPaise(it.commissionPaise)
                        )
                    }
                )
            }
            ReportType.MONTHLY -> {
                val filtered = applyDeptFilter(
                    entries.filter { DateUtils.monthKeyOf(it.entry.entryDate) == selectedMonth },
                    departmentFilter
                )
                ReportPdfGenerator.ReportPdfSpec(
                    title = "MONTHLY REPORT",
                    subtitle = "Month: $selectedMonth • $deptSuffix",
                    summaryPairs = listOf(
                        "Entries" to filtered.size.toString(),
                        "Collected" to MoneyUtils.formatPaise(filtered.sumOf { it.billedPaise }),
                        "Commission" to MoneyUtils.formatPaise(filtered.sumOf { it.commissionPaise })
                    ),
                    columns = listOf("Date", "Serial", "Patient", "Doctor", "Commission"),
                    rows = filtered.map {
                        val docLabel = if (it.item.entry.doctorId == null) {
                            "Self / No Doctor"
                        } else {
                            doctorById[it.item.entry.doctorId]?.name
                                ?: it.item.entry.doctorNameSnapshot.takeIf { s -> s.isNotBlank() && s != "Self / No Doctor" }
                                ?: "Doctor"
                        }
                        listOf(
                            it.item.entry.entryDate,
                            "#${it.item.entry.serialNo}",
                            it.item.entry.patientName,
                            docLabel,
                            MoneyUtils.formatPaise(it.commissionPaise)
                        )
                    }
                )
            }
            ReportType.CUSTOM -> {
                val filtered = applyDeptFilter(entries.filter { it.entry.entryDate in fromDate..toDate }, departmentFilter)
                ReportPdfGenerator.ReportPdfSpec(
                    title = "CUSTOM RANGE REPORT",
                    subtitle = "$fromDate to $toDate • $deptSuffix",
                    summaryPairs = listOf(
                        "Entries" to filtered.size.toString(),
                        "Collected" to MoneyUtils.formatPaise(filtered.sumOf { it.billedPaise }),
                        "Commission" to MoneyUtils.formatPaise(filtered.sumOf { it.commissionPaise })
                    ),
                    columns = listOf("Date", "Serial", "Patient", "Collected", "Commission"),
                    rows = filtered.map {
                        listOf(
                            it.item.entry.entryDate,
                            "#${it.item.entry.serialNo}",
                            it.item.entry.patientName,
                            MoneyUtils.formatPaise(it.billedPaise),
                            MoneyUtils.formatPaise(it.commissionPaise)
                        )
                    }
                )
            }
            ReportType.DOCTOR_WISE -> {
                val filteredEntries = applyDeptFilter(entries.filter { it.entry.entryDate in fromDate..toDate }, departmentFilter)
                val grouped = filteredEntries.groupBy { amt ->
                    if (amt.item.entry.doctorId == null) {
                        "Self / No Doctor"
                    } else {
                        doctorById[amt.item.entry.doctorId]?.name
                            ?: amt.item.entry.doctorNameSnapshot.takeIf { s -> s.isNotBlank() && s != "Self / No Doctor" }
                            ?: "Doctor"
                    }
                }
                ReportPdfGenerator.ReportPdfSpec(
                    title = "DOCTOR-WISE REPORT",
                    subtitle = "$fromDate to $toDate • $deptSuffix",
                    summaryPairs = listOf(
                        "Doctors" to grouped.size.toString(),
                        "Collected" to MoneyUtils.formatPaise(filteredEntries.sumOf { it.billedPaise }),
                        "Commission" to MoneyUtils.formatPaise(filteredEntries.sumOf { it.commissionPaise })
                    ),
                    columns = listOf("Doctor", "Entries", "Billed", "Commission"),
                    rows = grouped.entries.sortedByDescending { it.value.sumOf { e -> e.commissionPaise } }
                        .map { (docName, list) ->
                            listOf(
                                docName,
                                list.size.toString(),
                                MoneyUtils.formatPaise(list.sumOf { it.billedPaise }),
                                MoneyUtils.formatPaise(list.sumOf { it.commissionPaise })
                            )
                        }
                )
            }
            ReportType.TEST_WISE -> {
                val filteredEntries = entries.filter { it.entry.entryDate in fromDate..toDate }
                val allLines = filteredEntries.flatMap { e ->
                    val commMap = e.commissions.associateBy { it.entryTestId }
                    e.tests
                        .filter { t ->
                            when (departmentFilter) {
                                DepartmentFilter.ALL -> true
                                DepartmentFilter.USG -> t.departmentSnapshot == TestDepartment.USG
                                DepartmentFilter.PATHOLOGY -> t.departmentSnapshot == TestDepartment.PATHOLOGY
                                DepartmentFilter.XRAY -> t.departmentSnapshot == TestDepartment.XRAY
                            }
                        }
                        .map { t -> t to (commMap[t.id]?.commissionPaise ?: 0L) }
                }
                val grouped = allLines.groupBy { it.first.testNameSnapshot to it.first.departmentSnapshot }
                ReportPdfGenerator.ReportPdfSpec(
                    title = "TEST-WISE REPORT",
                    subtitle = "$fromDate to $toDate • $deptSuffix",
                    summaryPairs = listOf(
                        "Tests Performed" to allLines.size.toString(),
                        "Original Billed" to MoneyUtils.formatPaise(allLines.sumOf { it.first.entryPricePaise }),
                        "Commission" to MoneyUtils.formatPaise(allLines.sumOf { it.second })
                    ),
                    columns = listOf("Test Name", "Dept", "Count", "Billed", "Commission"),
                    rows = grouped.entries.sortedByDescending { it.value.size }.map { (key, list) ->
                        val deptName = when (key.second) {
                            TestDepartment.USG -> "USG"
                            TestDepartment.PATHOLOGY -> "Pathology"
                            TestDepartment.XRAY -> "X-Ray"
                        }
                        listOf(
                            key.first,
                            deptName,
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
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
            }

            if (showDeptControls) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            DepartmentFilter.ALL to str(R.string.dept_all),
                            DepartmentFilter.USG to str(R.string.dept_usg),
                            DepartmentFilter.PATHOLOGY to str(R.string.dept_pathology),
                            DepartmentFilter.XRAY to str(R.string.dept_xray)
                        ).forEach { (df, label) ->
                            FilterChip(
                                selected = departmentFilter == df,
                                onClick = { departmentFilter = df },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (reportType) {
                        ReportType.DAILY -> {
                            DateInputField(
                                label = "Date",
                                dateIso = selectedDate,
                                onDateSelected = { selectedDate = it },
                                allowFutureDates = false,
                                showTodayButton = true,
                                testTagPrefix = "report_daily_date"
                            )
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
                                DateInputField(
                                    label = "From",
                                    dateIso = fromDate,
                                    onDateSelected = { fromDate = it },
                                    allowFutureDates = true,
                                    modifier = Modifier.weight(1f),
                                    testTagPrefix = "report_from_date"
                                )
                                DateInputField(
                                    label = "To",
                                    dateIso = toDate,
                                    onDateSelected = { toDate = it },
                                    allowFutureDates = true,
                                    modifier = Modifier.weight(1f),
                                    testTagPrefix = "report_to_date"
                                )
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

                    if (showDeptControls) {
                        DepartmentSplitCard(split = departmentSplit)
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
                            Text(str(R.string.generating_pdf))
                        } else {
                            Icon(Icons.Outlined.PictureAsPdf, contentDescription = str(R.string.generate_share_pdf))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(str(R.string.generate_share_pdf))
                        }
                    }
                }
            }

            if (reportData.rows.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        EmptyStateCard(icon = Icons.Outlined.Assessment, title = str(R.string.no_data_yet))
                    }
                }
            } else {
                items(reportData.rows) { row ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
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

    previewFile?.let { f ->
        PdfPreviewDialog(
            pdfFile = f,
            onBeforeShare = { viewModel.markIgnoreNextLock() },
            onDismiss = { previewFile = null }
        )
    }
}
