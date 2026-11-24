package com.example.domain

import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.DepartmentFilter
import com.example.data.model.Gender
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
    val runningSerialNo: Int = 0
)

data class DoctorCommissionDateGroup(
    val dateIso: String,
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
    val dateGroupsChronological: List<DoctorCommissionDateGroup>
)

data class PatientSuggestion(
    val patientName: String,
    val patientAge: Int?,
    val patientGender: Gender,
    val patientMobile: String
)

object DoctorCommissionCalculator {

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
     * Orders rows by entryDate ASC, then daily serialNo ASC, and assigns runningSerialNo = 1..N.
     * Daily serialNo on each row remains untouched.
     */
    fun buildRunningSerial(rows: List<DoctorCommissionPatientRow>): List<DoctorCommissionPatientRow> {
        return rows
            .sortedWith(compareBy<DoctorCommissionPatientRow> { it.entryDate }.thenBy { it.serialNo })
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
                        commissionPaise = item.entry.totalCommissionPaise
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
                            commissionPaise = matchingTests.sumOf { commByTest[it.id]?.commissionPaise ?: 0L }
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

        val allTimeCommission = docEntriesAllTime.sumOf { it.entry.totalCommissionPaise }
        val allTimePaid = docPaymentsAllTime.sumOf { it.amountPaise }
        val overallPending = doctor.openingBalancePaise + allTimeCommission - allTimePaid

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
            dateGroupsChronological = chronoGroups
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
