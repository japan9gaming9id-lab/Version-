package com.example.domain

import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionSource
import com.example.data.model.DepartmentFilter
import com.example.data.model.Gender
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

enum class DateRangePreset {
    TODAY,
    YESTERDAY,
    THIS_WEEK,
    THIS_MONTH,
    LAST_MONTH,
    CUSTOM
}

data class DoctorCommissionPatientRow(
    val entryId: String,
    val entryDate: String,
    val serialNo: Int,
    val patientName: String,
    val testsSummary: String,
    val testCount: Int,
    val departments: Set<TestDepartment>,
    val billedPaise: Long,
    val commissionPaise: Long,
    val runningSerialNo: Int = 0,
    val doctorId: String? = null,
    val doctorName: String = "",
    val doctorAddress: String = "",
    val hasManualCommission: Boolean = false
)

data class DoctorCommissionDateGroup(
    val dateIso: String,
    val patientCount: Int,
    val testCount: Int,
    val totalBilledPaise: Long,
    val totalCommissionPaise: Long,
    val rows: List<DoctorCommissionPatientRow>
)

data class DoctorCommissionDoctorGroup(
    val doctor: DoctorEntity,
    val patientCount: Int,
    val testCount: Int,
    val totalBilledPaise: Long,
    val totalCommissionPaise: Long,
    val rows: List<DoctorCommissionPatientRow>
)

data class DepartmentSplitSummary(
    val usgTestCount: Int,
    val usgBilledPaise: Long,
    val usgCommissionPaise: Long,
    val pathologyTestCount: Int,
    val pathologyBilledPaise: Long,
    val pathologyCommissionPaise: Long,
    val xrayTestCount: Int = 0,
    val xrayBilledPaise: Long = 0L,
    val xrayCommissionPaise: Long = 0L
)

data class AccountSummaryData(
    val openingBalancePaise: Long = 0L,
    val allTimeCommissionPaise: Long = 0L,
    val allTimePaidNetPaise: Long = 0L,
    val allTimeReversalsPaise: Long = 0L,
    val overallPendingPaise: Long = 0L
)

data class PaymentReportRow(
    val paymentId: String,
    val paymentDate: String,
    val doctorId: String,
    val doctorName: String,
    val method: String,
    val amountPaise: Long,
    val reference: String,
    val typeLabel: String,
    val isReversal: Boolean
)

data class DoctorCommissionReport(
    val doctor: DoctorEntity,
    val fromDate: String,
    val toDate: String,
    val departmentFilter: DepartmentFilter,
    val totalPatients: Int,
    val totalTests: Int,
    val totalBilledPaise: Long,
    val totalCommissionPaise: Long,
    val paidInRangePaise: Long,
    val rangePendingPaise: Long,
    val overallPendingPaise: Long,
    val departmentSplit: DepartmentSplitSummary,
    val dateGroupsNewestFirst: List<DoctorCommissionDateGroup>,
    val dateGroupsChronological: List<DoctorCommissionDateGroup>,
    val isAllDoctors: Boolean = false,
    val totalDoctors: Int = 1,
    val doctorGroups: List<DoctorCommissionDoctorGroup> = emptyList(),
    val accountSummary: AccountSummaryData = AccountSummaryData(),
    val paymentsInRange: List<PaymentReportRow> = emptyList()
)

data class PatientSuggestion(
    val patientName: String,
    val patientAge: Int?,
    val patientGender: Gender,
    val patientMobile: String
)

enum class AllDoctorsSortOption {
    NAME_ASC,
    COMMISSION_DESC,
    PENDING_DESC
}

data class AllDoctorsDoctorSummaryRow(
    val srNo: Int,
    val doctor: DoctorEntity,
    val patientCount: Int,
    val testCount: Int,
    val billedPaise: Long,
    val commissionPaise: Long,
    val paidInRangePaise: Long,
    val pendingOverallPaise: Long,
    val patientRows: List<DoctorCommissionPatientRow>
)

data class AllDoctorsCommissionReport(
    val fromDate: String,
    val toDate: String,
    val departmentFilter: DepartmentFilter,
    val onlyWithEntriesInRange: Boolean,
    val sortOption: AllDoctorsSortOption,
    val searchQuery: String,
    val totalDoctors: Int,
    val totalPatients: Int,
    val totalTests: Int,
    val totalBilledPaise: Long,
    val totalCommissionPaise: Long,
    val totalPaidInRangePaise: Long,
    val totalPendingOverallPaise: Long,
    val rows: List<AllDoctorsDoctorSummaryRow>,
    val accountSummary: AccountSummaryData = AccountSummaryData(),
    val paymentsInRange: List<PaymentReportRow> = emptyList()
)

object DoctorCommissionCalculator {

    const val ALL_DOCTORS_SENTINEL = "__ALL_DOCTORS__"

    fun allDoctorsPlaceholder(): DoctorEntity = DoctorEntity(
        id = ALL_DOCTORS_SENTINEL,
        name = "All Doctors",
        clinic = "",
        phone = ""
    )

    fun resolvePresetDates(
        preset: DateRangePreset,
        today: LocalDate = LocalDate.now()
    ): Pair<String, String> {
        return when (preset) {
            DateRangePreset.TODAY -> today.toString() to today.toString()
            DateRangePreset.YESTERDAY -> {
                val y = today.minusDays(1)
                y.toString() to y.toString()
            }
            DateRangePreset.THIS_WEEK -> {
                val start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                start.toString() to today.toString()
            }
            DateRangePreset.THIS_MONTH -> {
                today.withDayOfMonth(1).toString() to today.toString()
            }
            DateRangePreset.LAST_MONTH -> {
                val prev = today.minusMonths(1)
                prev.withDayOfMonth(1).toString() to prev.withDayOfMonth(prev.lengthOfMonth()).toString()
            }
            DateRangePreset.CUSTOM -> today.withDayOfMonth(1).toString() to today.toString()
        }
    }

    fun computeDepartmentSplit(entries: List<PatientEntryWithDetails>): DepartmentSplitSummary {
        var usgCount = 0
        var usgBilled = 0L
        var usgComm = 0L
        var pathCount = 0
        var pathBilled = 0L
        var pathComm = 0L
        var xrayCount = 0
        var xrayBilled = 0L
        var xrayComm = 0L

        entries.forEach { item ->
            val commByTest = item.commissions.associateBy { it.entryTestId }
            item.tests.forEach { t ->
                val c = commByTest[t.id]?.commissionPaise ?: 0L
                when (t.departmentSnapshot) {
                    TestDepartment.USG -> {
                        usgCount++
                        usgBilled += t.entryPricePaise
                        usgComm += c
                    }
                    TestDepartment.PATHOLOGY -> {
                        pathCount++
                        pathBilled += t.entryPricePaise
                        pathComm += c
                    }
                    TestDepartment.XRAY -> {
                        xrayCount++
                        xrayBilled += t.entryPricePaise
                        xrayComm += c
                    }
                }
            }
        }
        return DepartmentSplitSummary(
            usgTestCount = usgCount,
            usgBilledPaise = usgBilled,
            usgCommissionPaise = usgComm,
            pathologyTestCount = pathCount,
            pathologyBilledPaise = pathBilled,
            pathologyCommissionPaise = pathComm,
            xrayTestCount = xrayCount,
            xrayBilledPaise = xrayBilled,
            xrayCommissionPaise = xrayComm
        )
    }

    fun filterEntriesByDepartment(
        entries: List<PatientEntryWithDetails>,
        filter: DepartmentFilter
    ): List<PatientEntryWithDetails> {
        val target = when (filter) {
            DepartmentFilter.ALL -> return entries
            DepartmentFilter.USG -> TestDepartment.USG
            DepartmentFilter.PATHOLOGY -> TestDepartment.PATHOLOGY
            DepartmentFilter.XRAY -> TestDepartment.XRAY
        }
        return entries.filter { item -> item.tests.any { it.departmentSnapshot == target } }
    }

    /**
     * Pure report-only continuous numbering across the filtered date range.
     * Orders rows by entryDate ASC, then doctorName A-Z (with doctorAddress tie-break),
     * then daily serialNo ASC, and assigns runningSerialNo = 1..N.
     * Daily serialNo on each row remains untouched.
     */
    fun buildRunningSerial(rows: List<DoctorCommissionPatientRow>): List<DoctorCommissionPatientRow> {
        return rows
            .sortedWith(
                compareBy<DoctorCommissionPatientRow> { it.entryDate }
                    .thenBy { it.doctorName.trim().lowercase() }
                    .thenBy { it.doctorAddress.trim().lowercase() }
                    .thenBy { it.serialNo }
            )
            .mapIndexed { idx, row -> row.copy(runningSerialNo = idx + 1) }
    }

    fun buildDoctorCommissionReport(
        doctor: DoctorEntity,
        allEntries: List<PatientEntryWithDetails>,
        allPayments: List<PaymentEntity>,
        fromDate: String,
        toDate: String,
        departmentFilter: DepartmentFilter
    ): DoctorCommissionReport {
        val docEntriesAllTime = allEntries.filter { it.entry.doctorId == doctor.id }
        val docPaymentsAllTime = allPayments.filter { it.doctorId == doctor.id }

        val effectiveFrom = if (fromDate <= toDate) fromDate else toDate
        val effectiveTo = if (fromDate <= toDate) toDate else fromDate

        val rangeEntries = docEntriesAllTime.filter {
            it.entry.entryDate >= effectiveFrom && it.entry.entryDate <= effectiveTo
        }
        val deptSplit = computeDepartmentSplit(rangeEntries)

        val filteredRows = rangeEntries.mapNotNull { item ->
            val commByTest = item.commissions.associateBy { it.entryTestId }
            when (departmentFilter) {
                DepartmentFilter.ALL -> {
                    DoctorCommissionPatientRow(
                        entryId = item.entry.id,
                        entryDate = item.entry.entryDate,
                        serialNo = item.entry.serialNo,
                        patientName = item.entry.patientName,
                        testsSummary = item.tests.joinToString(", ") { it.testNameSnapshot }.ifBlank { "-" },
                        testCount = item.tests.size,
                        departments = item.tests.map { it.departmentSnapshot }.toSet(),
                        billedPaise = item.entry.finalCollectedPaise,
                        commissionPaise = item.entry.totalCommissionPaise,
                        hasManualCommission = item.commissions.any { it.commissionSource == CommissionSource.MANUAL }
                    )
                }
                DepartmentFilter.USG, DepartmentFilter.PATHOLOGY, DepartmentFilter.XRAY -> {
                    val targetDept = when (departmentFilter) {
                        DepartmentFilter.USG -> TestDepartment.USG
                        DepartmentFilter.PATHOLOGY -> TestDepartment.PATHOLOGY
                        DepartmentFilter.XRAY -> TestDepartment.XRAY
                        DepartmentFilter.ALL -> TestDepartment.USG
                    }
                    val matchingTests = item.tests.filter { it.departmentSnapshot == targetDept }
                    if (matchingTests.isEmpty()) {
                        null
                    } else {
                        DoctorCommissionPatientRow(
                            entryId = item.entry.id,
                            entryDate = item.entry.entryDate,
                            serialNo = item.entry.serialNo,
                            patientName = item.entry.patientName,
                            testsSummary = matchingTests.joinToString(", ") { it.testNameSnapshot }.ifBlank { "-" },
                            testCount = matchingTests.size,
                            departments = setOf(targetDept),
                            billedPaise = matchingTests.sumOf { it.entryPricePaise },
                            commissionPaise = matchingTests.sumOf { commByTest[it.id]?.commissionPaise ?: 0L },
                            hasManualCommission = matchingTests.any { commByTest[it.id]?.commissionSource == CommissionSource.MANUAL }
                        )
                    }
                }
            }
        }

        val rows = buildRunningSerial(filteredRows)

        val groups = rows
            .groupBy { it.entryDate }
            .map { (dateIso, dateRows) ->
                val sortedRows = dateRows.sortedBy { it.runningSerialNo }
                DoctorCommissionDateGroup(
                    dateIso = dateIso,
                    patientCount = sortedRows.size,
                    testCount = sortedRows.sumOf { it.testCount },
                    totalBilledPaise = sortedRows.sumOf { it.billedPaise },
                    totalCommissionPaise = sortedRows.sumOf { it.commissionPaise },
                    rows = sortedRows
                )
            }

        val chronoGroups = groups.sortedBy { it.dateIso }
        val newestGroups = groups.sortedByDescending { it.dateIso }

        val totalPatients = rows.size
        val totalTests = rows.sumOf { it.testCount }
        val totalBilled = rows.sumOf { it.billedPaise }
        val totalCommission = rows.sumOf { it.commissionPaise }

        val paidInRange = docPaymentsAllTime
            .filter { it.paymentDate >= effectiveFrom && it.paymentDate <= effectiveTo }
            .sumOf { it.amountPaise }
        val rangePending = totalCommission - paidInRange

        val cls = PatientLedgerPlanner.classifyAutoPayments(docPaymentsAllTime)
        val breakdown = PatientLedgerPlanner.computeDoctorPendingBreakdown(
            openingBalancePaise = doctor.openingBalancePaise,
            docEntries = docEntriesAllTime.map { it.entry },
            docPayments = docPaymentsAllTime
        )
        val allTimeCommission = breakdown.totalEntriesCommissionPaise
        val allTimePaid = breakdown.totalPaidAllModesPaise
        val allTimeReversals = docPaymentsAllTime
            .filter { !cls.isAutoRelated(it) && (it.isReversal || it.source == PaymentSource.REVERSAL_UNDO) }
            .sumOf { it.amountPaise }
        val overallPending = breakdown.pendingPaise

        val entriesById = docEntriesAllTime.associateBy { it.entry.id }
        val autoIds = PatientLedgerPlanner.collectEntryAutoPaymentIds(docPaymentsAllTime)
        val paymentsInRange = docPaymentsAllTime
            .filter { it.paymentDate >= effectiveFrom && it.paymentDate <= effectiveTo }
            .sortedWith(compareBy<PaymentEntity> { it.paymentDate }.thenBy { it.createdAt })
            .map { p -> toPaymentReportRow(p, doctor.name, entriesById, autoIds) }

        return DoctorCommissionReport(
            doctor = doctor,
            fromDate = effectiveFrom,
            toDate = effectiveTo,
            departmentFilter = departmentFilter,
            totalPatients = totalPatients,
            totalTests = totalTests,
            totalBilledPaise = totalBilled,
            totalCommissionPaise = totalCommission,
            paidInRangePaise = paidInRange,
            rangePendingPaise = rangePending,
            overallPendingPaise = overallPending,
            departmentSplit = deptSplit,
            dateGroupsNewestFirst = newestGroups,
            dateGroupsChronological = chronoGroups,
            accountSummary = AccountSummaryData(
                openingBalancePaise = doctor.openingBalancePaise,
                allTimeCommissionPaise = allTimeCommission,
                allTimePaidNetPaise = allTimePaid,
                allTimeReversalsPaise = allTimeReversals,
                overallPendingPaise = overallPending
            ),
            paymentsInRange = paymentsInRange
        )
    }

    fun buildAllDoctorsStatementReport(
        doctors: List<DoctorEntity>,
        allEntries: List<PatientEntryWithDetails>,
        allPayments: List<PaymentEntity>,
        fromDate: String,
        toDate: String,
        departmentFilter: DepartmentFilter = DepartmentFilter.ALL,
        precomputedOverallPendingPaise: Long? = null,
        allTimeSummaryOverride: AccountSummaryData? = null
    ): DoctorCommissionReport {
        val effectiveFrom = if (fromDate <= toDate) fromDate else toDate
        val effectiveTo = if (fromDate <= toDate) toDate else fromDate
        val targetDept = when (departmentFilter) {
            DepartmentFilter.ALL -> null
            DepartmentFilter.USG -> TestDepartment.USG
            DepartmentFilter.PATHOLOGY -> TestDepartment.PATHOLOGY
            DepartmentFilter.XRAY -> TestDepartment.XRAY
        }

        val doctorById = doctors.associateBy { it.id }
        val allTimeCommByDoc = HashMap<String, Long>(doctors.size + 4)
        val rangeEntriesForSplit = ArrayList<PatientEntryWithDetails>(allEntries.size)
        val flatFilteredRows = ArrayList<DoctorCommissionPatientRow>(allEntries.size)
        val rowsByDoc = HashMap<String, MutableList<DoctorCommissionPatientRow>>(doctors.size + 4)

        for (item in allEntries) {
            val docId = item.entry.doctorId ?: continue // Exclude Self / No Doctor
            val doc = doctorById[docId] ?: continue

            if (precomputedOverallPendingPaise == null) {
                allTimeCommByDoc[docId] = (allTimeCommByDoc[docId] ?: 0L) + item.entry.totalCommissionPaise
            }

            val entryDate = item.entry.entryDate
            if (entryDate < effectiveFrom || entryDate > effectiveTo) continue

            rangeEntriesForSplit.add(item)

            val row = if (targetDept == null) {
                DoctorCommissionPatientRow(
                    entryId = item.entry.id,
                    entryDate = entryDate,
                    serialNo = item.entry.serialNo,
                    patientName = item.entry.patientName,
                    testsSummary = item.tests.joinToString(", ") { it.testNameSnapshot }.ifBlank { "-" },
                    testCount = item.tests.size,
                    departments = item.tests.map { it.departmentSnapshot }.toSet(),
                    billedPaise = item.entry.finalCollectedPaise,
                    commissionPaise = item.entry.totalCommissionPaise,
                    doctorId = doc.id,
                    doctorName = doc.name,
                    doctorAddress = doc.clinic,
                    hasManualCommission = item.commissions.any { it.commissionSource == CommissionSource.MANUAL }
                )
            } else {
                val matchingTests = item.tests.filter { it.departmentSnapshot == targetDept }
                if (matchingTests.isEmpty()) {
                    null
                } else {
                    val commByTest = item.commissions.associateBy { it.entryTestId }
                    DoctorCommissionPatientRow(
                        entryId = item.entry.id,
                        entryDate = entryDate,
                        serialNo = item.entry.serialNo,
                        patientName = item.entry.patientName,
                        testsSummary = matchingTests.joinToString(", ") { it.testNameSnapshot }.ifBlank { "-" },
                        testCount = matchingTests.size,
                        departments = setOf(targetDept),
                        billedPaise = matchingTests.sumOf { it.entryPricePaise },
                        commissionPaise = matchingTests.sumOf { commByTest[it.id]?.commissionPaise ?: 0L },
                        doctorId = doc.id,
                        doctorName = doc.name,
                        doctorAddress = doc.clinic,
                        hasManualCommission = matchingTests.any { commByTest[it.id]?.commissionSource == CommissionSource.MANUAL }
                    )
                }
            }

            if (row != null) {
                flatFilteredRows.add(row)
                rowsByDoc.getOrPut(docId) { mutableListOf() }.add(row)
            }
        }

        val deptSplit = computeDepartmentSplit(rangeEntriesForSplit)
        val rows = buildRunningSerial(flatFilteredRows)

        val dateGroups = rows
            .groupBy { it.entryDate }
            .map { (dateIso, dateRows) ->
                val sortedRows = dateRows.sortedBy { it.runningSerialNo }
                DoctorCommissionDateGroup(
                    dateIso = dateIso,
                    patientCount = sortedRows.size,
                    testCount = sortedRows.sumOf { it.testCount },
                    totalBilledPaise = sortedRows.sumOf { it.billedPaise },
                    totalCommissionPaise = sortedRows.sumOf { it.commissionPaise },
                    rows = sortedRows
                )
            }
        val chronoGroups = dateGroups.sortedBy { it.dateIso }
        val newestGroups = dateGroups.sortedByDescending { it.dateIso }

        val doctorGroups = rowsByDoc.entries
            .mapNotNull { (docId, docRows) ->
                val doc = doctorById[docId] ?: return@mapNotNull null
                val numbered = buildRunningSerial(docRows)
                DoctorCommissionDoctorGroup(
                    doctor = doc,
                    patientCount = numbered.size,
                    testCount = numbered.sumOf { it.testCount },
                    totalBilledPaise = numbered.sumOf { it.billedPaise },
                    totalCommissionPaise = numbered.sumOf { it.commissionPaise },
                    rows = numbered
                )
            }
            .sortedWith(
                compareBy<DoctorCommissionDoctorGroup> { it.doctor.name.trim().lowercase() }
                    .thenBy { it.doctor.clinic.trim().lowercase() }
            )

        val totalPatients = rows.size
        val totalTests = rows.sumOf { it.testCount }
        val totalBilled = rows.sumOf { it.billedPaise }
        val totalCommission = rows.sumOf { it.commissionPaise }

        var paidInRange = 0L
        var allTimeReversalsAllDocs = 0L
        val entriesById = allEntries.associateBy { it.entry.id }
        val clsAll = PatientLedgerPlanner.classifyAutoPayments(allPayments)
        val autoIds = clsAll.baseAutoIds + clsAll.autoUndoIds
        val paymentsInRangeList = mutableListOf<PaymentEntity>()
        for (p in allPayments) {
            if (!doctorById.containsKey(p.doctorId)) continue
            if (!clsAll.isAutoRelated(p) && (p.isReversal || p.source == PaymentSource.REVERSAL_UNDO)) {
                allTimeReversalsAllDocs += p.amountPaise
            }
            if (p.paymentDate >= effectiveFrom && p.paymentDate <= effectiveTo) {
                paidInRange += p.amountPaise
                paymentsInRangeList.add(p)
            }
        }

        val docEntriesByDoc = allEntries
            .filter { it.entry.doctorId != null && doctorById.containsKey(it.entry.doctorId) }
            .groupBy { it.entry.doctorId!! }
        val docPaymentsByDoc = allPayments
            .filter { doctorById.containsKey(it.doctorId) }
            .groupBy { it.doctorId }

        var allTimeOpeningSum = 0L
        var allTimeCommSum = 0L
        var allTimePaidSum = 0L
        var computedPendingSum = 0L
        for (doc in doctors) {
            val bd = PatientLedgerPlanner.computeDoctorPendingBreakdown(
                openingBalancePaise = doc.openingBalancePaise,
                docEntries = docEntriesByDoc[doc.id].orEmpty().map { it.entry },
                docPayments = docPaymentsByDoc[doc.id].orEmpty()
            )
            allTimeOpeningSum += doc.openingBalancePaise
            allTimeCommSum += bd.totalEntriesCommissionPaise
            allTimePaidSum += bd.totalPaidAllModesPaise
            computedPendingSum += bd.pendingPaise
        }

        val rangePending = totalCommission - paidInRange
        val overallPending = precomputedOverallPendingPaise ?: computedPendingSum

        val computedAccountSummary = allTimeSummaryOverride ?: AccountSummaryData(
            openingBalancePaise = allTimeOpeningSum,
            allTimeCommissionPaise = allTimeCommSum,
            allTimePaidNetPaise = allTimePaidSum,
            allTimeReversalsPaise = allTimeReversalsAllDocs,
            overallPendingPaise = overallPending
        )
        val paymentReportRows = paymentsInRangeList
            .sortedWith(compareBy<PaymentEntity> { it.paymentDate }.thenBy { it.createdAt })
            .map { p ->
                val docName = doctorById[p.doctorId]?.name ?: "Doctor"
                toPaymentReportRow(p, docName, entriesById, autoIds)
            }

        return DoctorCommissionReport(
            doctor = allDoctorsPlaceholder(),
            fromDate = effectiveFrom,
            toDate = effectiveTo,
            departmentFilter = departmentFilter,
            totalPatients = totalPatients,
            totalTests = totalTests,
            totalBilledPaise = totalBilled,
            totalCommissionPaise = totalCommission,
            paidInRangePaise = paidInRange,
            rangePendingPaise = rangePending,
            overallPendingPaise = overallPending,
            departmentSplit = deptSplit,
            dateGroupsNewestFirst = newestGroups,
            dateGroupsChronological = chronoGroups,
            isAllDoctors = true,
            totalDoctors = doctorGroups.size,
            doctorGroups = doctorGroups,
            accountSummary = computedAccountSummary,
            paymentsInRange = paymentReportRows
        )
    }

    fun buildAllDoctorsCommissionReport(
        doctors: List<DoctorEntity>,
        allEntries: List<PatientEntryWithDetails>,
        allPayments: List<PaymentEntity>,
        fromDate: String,
        toDate: String,
        departmentFilter: DepartmentFilter = DepartmentFilter.ALL,
        onlyWithEntriesInRange: Boolean = true,
        sortOption: AllDoctorsSortOption = AllDoctorsSortOption.NAME_ASC,
        searchQuery: String = "",
        includePatientRows: Boolean = true
    ): AllDoctorsCommissionReport {
        val effectiveFrom = if (fromDate <= toDate) fromDate else toDate
        val effectiveTo = if (fromDate <= toDate) toDate else fromDate
        val targetDept = when (departmentFilter) {
            DepartmentFilter.ALL -> null
            DepartmentFilter.USG -> TestDepartment.USG
            DepartmentFilter.PATHOLOGY -> TestDepartment.PATHOLOGY
            DepartmentFilter.XRAY -> TestDepartment.XRAY
        }

        val docIds = doctors.mapTo(HashSet(doctors.size * 2 + 1)) { it.id }

        val allTimeCommByDoc = HashMap<String, Long>(doctors.size + 4)
        val rangePatientsByDoc = HashMap<String, Int>(doctors.size + 4)
        val rangeTestsByDoc = HashMap<String, Int>(doctors.size + 4)
        val rangeBilledByDoc = HashMap<String, Long>(doctors.size + 4)
        val rangeCommByDoc = HashMap<String, Long>(doctors.size + 4)
        val rangeRowsByDoc = if (includePatientRows) {
            HashMap<String, MutableList<DoctorCommissionPatientRow>>(doctors.size + 4)
        } else {
            null
        }

        for (item in allEntries) {
            val docId = item.entry.doctorId ?: continue // Exclude Self / No Doctor
            if (!docIds.contains(docId)) continue

            allTimeCommByDoc[docId] = (allTimeCommByDoc[docId] ?: 0L) + item.entry.totalCommissionPaise

            val entryDate = item.entry.entryDate
            if (entryDate < effectiveFrom || entryDate > effectiveTo) continue

            if (targetDept == null) {
                rangePatientsByDoc[docId] = (rangePatientsByDoc[docId] ?: 0) + 1
                rangeTestsByDoc[docId] = (rangeTestsByDoc[docId] ?: 0) + item.tests.size
                rangeBilledByDoc[docId] = (rangeBilledByDoc[docId] ?: 0L) + item.entry.finalCollectedPaise
                rangeCommByDoc[docId] = (rangeCommByDoc[docId] ?: 0L) + item.entry.totalCommissionPaise

                if (rangeRowsByDoc != null) {
                    rangeRowsByDoc.getOrPut(docId) { mutableListOf() }.add(
                        DoctorCommissionPatientRow(
                            entryId = item.entry.id,
                            entryDate = entryDate,
                            serialNo = item.entry.serialNo,
                            patientName = item.entry.patientName,
                            testsSummary = item.tests.joinToString(", ") { it.testNameSnapshot }.ifBlank { "-" },
                            testCount = item.tests.size,
                            departments = item.tests.map { it.departmentSnapshot }.toSet(),
                            billedPaise = item.entry.finalCollectedPaise,
                            commissionPaise = item.entry.totalCommissionPaise
                        )
                    )
                }
            } else {
                val matchingTests = item.tests.filter { it.departmentSnapshot == targetDept }
                if (matchingTests.isEmpty()) continue
                val commByTest = item.commissions.associateBy { it.entryTestId }
                val billed = matchingTests.sumOf { it.entryPricePaise }
                val comm = matchingTests.sumOf { commByTest[it.id]?.commissionPaise ?: 0L }

                rangePatientsByDoc[docId] = (rangePatientsByDoc[docId] ?: 0) + 1
                rangeTestsByDoc[docId] = (rangeTestsByDoc[docId] ?: 0) + matchingTests.size
                rangeBilledByDoc[docId] = (rangeBilledByDoc[docId] ?: 0L) + billed
                rangeCommByDoc[docId] = (rangeCommByDoc[docId] ?: 0L) + comm

                if (rangeRowsByDoc != null) {
                    rangeRowsByDoc.getOrPut(docId) { mutableListOf() }.add(
                        DoctorCommissionPatientRow(
                            entryId = item.entry.id,
                            entryDate = entryDate,
                            serialNo = item.entry.serialNo,
                            patientName = item.entry.patientName,
                            testsSummary = matchingTests.joinToString(", ") { it.testNameSnapshot }.ifBlank { "-" },
                            testCount = matchingTests.size,
                            departments = setOf(targetDept),
                            billedPaise = billed,
                            commissionPaise = comm
                        )
                    )
                }
            }
        }

        val clsAll = PatientLedgerPlanner.classifyAutoPayments(allPayments)
        val entriesByDoc = allEntries
            .filter { it.entry.doctorId != null && docIds.contains(it.entry.doctorId) }
            .groupBy { it.entry.doctorId!! }
        val paymentsByDoc = allPayments
            .filter { docIds.contains(it.doctorId) }
            .groupBy { it.doctorId }

        val breakdownByDoc = HashMap<String, PatientLedgerPlanner.PendingCalculationBreakdown>(doctors.size + 4)
        for (doc in doctors) {
            breakdownByDoc[doc.id] = PatientLedgerPlanner.computeDoctorPendingBreakdown(
                openingBalancePaise = doc.openingBalancePaise,
                docEntries = entriesByDoc[doc.id].orEmpty().map { it.entry },
                docPayments = paymentsByDoc[doc.id].orEmpty()
            )
        }

        val rangePaidByDoc = HashMap<String, Long>(doctors.size + 4)
        for (p in allPayments) {
            val docId = p.doctorId
            if (!docIds.contains(docId)) continue
            if (p.paymentDate >= effectiveFrom && p.paymentDate <= effectiveTo) {
                rangePaidByDoc[docId] = (rangePaidByDoc[docId] ?: 0L) + p.amountPaise
            }
        }

        val filtered = ArrayList<AllDoctorsDoctorSummaryRow>(doctors.size)
        for (doc in doctors) {
            val patients = rangePatientsByDoc[doc.id] ?: 0
            if (onlyWithEntriesInRange && patients == 0) continue
            if (!matchesDoctorQuery(doc, searchQuery)) continue

            val tests = rangeTestsByDoc[doc.id] ?: 0
            val billed = rangeBilledByDoc[doc.id] ?: 0L
            val comm = rangeCommByDoc[doc.id] ?: 0L
            val paidInRange = rangePaidByDoc[doc.id] ?: 0L
            val pendingOverall = breakdownByDoc[doc.id]?.pendingPaise ?: doc.openingBalancePaise
            val patientRows = rangeRowsByDoc?.get(doc.id)?.let { buildRunningSerial(it) } ?: emptyList()

            filtered.add(
                AllDoctorsDoctorSummaryRow(
                    srNo = 0,
                    doctor = doc,
                    patientCount = patients,
                    testCount = tests,
                    billedPaise = billed,
                    commissionPaise = comm,
                    paidInRangePaise = paidInRange,
                    pendingOverallPaise = pendingOverall,
                    patientRows = patientRows
                )
            )
        }

        val comparator = when (sortOption) {
            AllDoctorsSortOption.NAME_ASC ->
                compareBy<AllDoctorsDoctorSummaryRow> { it.doctor.name.trim().lowercase() }
                    .thenBy { it.doctor.clinic.trim().lowercase() }
            AllDoctorsSortOption.COMMISSION_DESC ->
                compareByDescending<AllDoctorsDoctorSummaryRow> { it.commissionPaise }
                    .thenBy { it.doctor.name.trim().lowercase() }
                    .thenBy { it.doctor.clinic.trim().lowercase() }
            AllDoctorsSortOption.PENDING_DESC ->
                compareByDescending<AllDoctorsDoctorSummaryRow> { it.pendingOverallPaise }
                    .thenBy { it.doctor.name.trim().lowercase() }
                    .thenBy { it.doctor.clinic.trim().lowercase() }
        }

        val sorted = filtered.sortedWith(comparator)
            .mapIndexed { idx, row -> row.copy(srNo = idx + 1) }

        var totalPatients = 0
        var totalTests = 0
        var totalBilled = 0L
        var totalCommission = 0L
        var totalPaidInRange = 0L
        var totalPendingOverall = 0L
        for (row in sorted) {
            totalPatients += row.patientCount
            totalTests += row.testCount
            totalBilled += row.billedPaise
            totalCommission += row.commissionPaise
            totalPaidInRange += row.paidInRangePaise
            totalPendingOverall += row.pendingOverallPaise
        }

        val includedDocIds = sorted.mapTo(HashSet(sorted.size * 2 + 1)) { it.doctor.id }
        val entriesById = allEntries.associateBy { it.entry.id }
        val autoIds = clsAll.baseAutoIds + clsAll.autoUndoIds
        val docNameById = doctors.associate { it.id to it.name }

        var allTimeOpening = 0L
        var allTimeComm = 0L
        var allTimePaid = 0L
        sorted.forEach { row ->
            val bd = breakdownByDoc[row.doctor.id]
            allTimeOpening += row.doctor.openingBalancePaise
            allTimeComm += bd?.totalEntriesCommissionPaise ?: 0L
            allTimePaid += bd?.totalPaidAllModesPaise ?: 0L
        }
        var allTimeReversals = 0L
        val paymentsInRange = allPayments
            .asSequence()
            .filter { includedDocIds.contains(it.doctorId) }
            .onEach { p ->
                if (!clsAll.isAutoRelated(p) && (p.isReversal || p.source == PaymentSource.REVERSAL_UNDO)) {
                    allTimeReversals += p.amountPaise
                }
            }
            .filter { it.paymentDate >= effectiveFrom && it.paymentDate <= effectiveTo }
            .sortedWith(compareBy<PaymentEntity> { it.paymentDate }.thenBy { it.createdAt })
            .map { p -> toPaymentReportRow(p, docNameById[p.doctorId] ?: "Doctor", entriesById, autoIds) }
            .toList()

        return AllDoctorsCommissionReport(
            fromDate = effectiveFrom,
            toDate = effectiveTo,
            departmentFilter = departmentFilter,
            onlyWithEntriesInRange = onlyWithEntriesInRange,
            sortOption = sortOption,
            searchQuery = searchQuery,
            totalDoctors = sorted.size,
            totalPatients = totalPatients,
            totalTests = totalTests,
            totalBilledPaise = totalBilled,
            totalCommissionPaise = totalCommission,
            totalPaidInRangePaise = totalPaidInRange,
            totalPendingOverallPaise = totalPendingOverall,
            rows = sorted,
            accountSummary = AccountSummaryData(
                openingBalancePaise = allTimeOpening,
                allTimeCommissionPaise = allTimeComm,
                allTimePaidNetPaise = allTimePaid,
                allTimeReversalsPaise = allTimeReversals,
                overallPendingPaise = totalPendingOverall
            ),
            paymentsInRange = paymentsInRange
        )
    }

    fun toPaymentReportRow(
        payment: PaymentEntity,
        doctorName: String,
        entriesById: Map<String, PatientEntryWithDetails>,
        autoPaymentIds: Set<String>
    ): PaymentReportRow {
        val isAuto = PatientLedgerPlanner.isEntryAutoPayment(payment, autoPaymentIds)
        val typeLabel = when {
            payment.source == PaymentSource.REVERSAL_UNDO -> "Reversal Undo"
            payment.isReversal && isAuto -> "AUTO Reversal"
            payment.isReversal -> "MANUAL Reversal"
            isAuto -> "AUTO"
            else -> "MANUAL"
        }
        val targetInfo = PatientLedgerPlanner.resolvePaymentTargetInfo(payment, entriesById)
        val refText = when {
            payment.reference.isNotBlank() && targetInfo.serialNo != null && !payment.reference.contains("#${targetInfo.serialNo}") ->
                "${targetInfo.displayLabel} (${payment.reference})"
            payment.reference.isNotBlank() -> payment.reference
            !payment.entryId.isNullOrBlank() -> targetInfo.displayLabel
            else -> payment.notes.ifBlank { "General payment" }
        }
        return PaymentReportRow(
            paymentId = payment.id,
            paymentDate = payment.paymentDate,
            doctorId = payment.doctorId,
            doctorName = doctorName,
            method = payment.method.name,
            amountPaise = payment.amountPaise,
            reference = refText,
            typeLabel = typeLabel,
            isReversal = payment.isReversal
        )
    }

    fun matchesDoctorQuery(doctor: DoctorEntity, rawQuery: String): Boolean {
        val q = rawQuery.trim()
        if (q.isEmpty()) return true
        return doctor.name.contains(q, ignoreCase = true) ||
            doctor.clinic.contains(q, ignoreCase = true) ||
            doctor.phone.contains(q, ignoreCase = true)
    }

    fun matchesTestQuery(test: TestCatalogEntity, rawQuery: String): Boolean {
        val q = rawQuery.trim()
        if (q.isEmpty()) return true
        return test.name.contains(q, ignoreCase = true) ||
            test.category.contains(q, ignoreCase = true) ||
            test.department.name.contains(q, ignoreCase = true)
    }

    fun suggestPatients(
        entries: List<PatientEntryWithDetails>,
        rawQuery: String,
        limit: Int = 6
    ): List<PatientSuggestion> {
        val q = rawQuery.trim()
        if (q.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        val results = mutableListOf<PatientSuggestion>()
        for (item in entries) {
            val e = item.entry
            val name = e.patientName.trim()
            val mobile = e.patientMobile.trim()
            if (name.contains(q, ignoreCase = true) || (mobile.isNotEmpty() && mobile.contains(q, ignoreCase = true))) {
                val key = "${name.lowercase()}|$mobile"
                if (seen.add(key)) {
                    results.add(
                        PatientSuggestion(
                            patientName = name,
                            patientAge = e.patientAge,
                            patientGender = e.patientGender,
                            patientMobile = mobile
                        )
                    )
                    if (results.size >= limit) break
                }
            }
        }
        return results
    }
}
