package com.example

import com.example.backup.CsvBackupManager
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.EntryCommissionEntity
import com.example.data.local.entity.EntryTestEntity
import com.example.data.local.entity.PatientEntryEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.PaymentEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.DepartmentFilter
import com.example.data.model.PaymentMethod
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.domain.DoctorCommissionCalculator
import com.example.pdf.AllDoctorsStatementPdfHelper
import com.example.pdf.DoctorStatementPdfGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoctorCommissionAllDoctorsTest {

    private fun makeEntry(
        id: String,
        date: String,
        serial: Int,
        patient: String,
        doctorId: String?,
        doctorSnapshot: String = "",
        usgPrice: Long = 0L,
        usgComm: Long = 0L,
        pathPrice: Long = 0L,
        pathComm: Long = 0L,
        xrayPrice: Long = 0L,
        xrayComm: Long = 0L
    ): PatientEntryWithDetails {
        val tests = mutableListOf<EntryTestEntity>()
        val comms = mutableListOf<EntryCommissionEntity>()
        if (usgPrice > 0L) {
            val etId = "${id}_u"
            tests.add(
                EntryTestEntity(
                    id = etId,
                    entryId = id,
                    testId = "tu",
                    testNameSnapshot = "USG W/A",
                    categorySnapshot = "Ultrasound",
                    levelSnapshot = TestLevel.NORMAL,
                    departmentSnapshot = TestDepartment.USG,
                    catalogPricePaise = usgPrice,
                    entryPricePaise = usgPrice
                )
            )
            comms.add(
                EntryCommissionEntity(
                    id = "${id}_cu",
                    entryId = id,
                    entryTestId = etId,
                    doctorId = doctorId,
                    sourceRule = CommissionRuleSource.DOCTOR_DEFAULT,
                    rateType = CommissionRateType.PERCENT,
                    rateValue = 5000L,
                    basePricePaise = usgPrice,
                    commissionPaise = usgComm
                )
            )
        }
        if (pathPrice > 0L) {
            val etId = "${id}_p"
            tests.add(
                EntryTestEntity(
                    id = etId,
                    entryId = id,
                    testId = "tp",
                    testNameSnapshot = "CBC",
                    categorySnapshot = "Pathology",
                    levelSnapshot = TestLevel.NORMAL,
                    departmentSnapshot = TestDepartment.PATHOLOGY,
                    catalogPricePaise = pathPrice,
                    entryPricePaise = pathPrice
                )
            )
            comms.add(
                EntryCommissionEntity(
                    id = "${id}_cp",
                    entryId = id,
                    entryTestId = etId,
                    doctorId = doctorId,
                    sourceRule = CommissionRuleSource.TEST_LEVEL,
                    rateType = CommissionRateType.PERCENT,
                    rateValue = 5000L,
                    basePricePaise = pathPrice,
                    commissionPaise = pathComm
                )
            )
        }
        if (xrayPrice > 0L) {
            val etId = "${id}_x"
            tests.add(
                EntryTestEntity(
                    id = etId,
                    entryId = id,
                    testId = "tx",
                    testNameSnapshot = "CHEST PA",
                    categorySnapshot = "X-Ray",
                    levelSnapshot = TestLevel.NORMAL,
                    departmentSnapshot = TestDepartment.XRAY,
                    catalogPricePaise = xrayPrice,
                    entryPricePaise = xrayPrice
                )
            )
            comms.add(
                EntryCommissionEntity(
                    id = "${id}_cx",
                    entryId = id,
                    entryTestId = etId,
                    doctorId = doctorId,
                    sourceRule = CommissionRuleSource.TEST_LEVEL,
                    rateType = CommissionRateType.PERCENT,
                    rateValue = 3000L,
                    basePricePaise = xrayPrice,
                    commissionPaise = xrayComm
                )
            )
        }
        val totalPrice = usgPrice + pathPrice + xrayPrice
        val totalComm = usgComm + pathComm + xrayComm
        return PatientEntryWithDetails(
            entry = PatientEntryEntity(
                id = id,
                entryDate = date,
                serialNo = serial,
                patientName = patient,
                doctorId = doctorId,
                doctorNameSnapshot = doctorSnapshot,
                totalOriginalPricePaise = totalPrice,
                discountPaise = 0L,
                finalCollectedPaise = totalPrice,
                totalCommissionPaise = totalComm
            ),
            tests = tests,
            commissions = comms
        )
    }

    @Test
    fun `all doctors totals equal sum of single doctor totals excludes self and uses live names`() {
        val docs = listOf(
            DoctorEntity(id = "d_b", name = "Dr. Sharma", clinic = "Batrauli", openingBalancePaise = 200_00L),
            DoctorEntity(id = "d_a", name = "Dr. Anil", clinic = "City Clinic", openingBalancePaise = 100_00L),
            DoctorEntity(id = "d_c", name = "Dr. ZeroRange", clinic = "Noida", openingBalancePaise = 500_00L)
        )
        val entries = listOf(
            // Self entry (must be excluded)
            makeEntry("e_self", "2026-11-10", 1, "Self Patient", null, "Self / No Doctor", usgPrice = 1000_00L, usgComm = 0L),
            // Old / locked month entry (affects overallPending, not range)
            makeEntry("e_old", "2026-10-05", 1, "Old Patient", "d_a", "Old Name", usgPrice = 1000_00L, usgComm = 500_00L),
            // In range 2026-11-01..2026-11-30 with stale snapshot name
            makeEntry("e1", "2026-11-12", 2, "P2 Sharma", "d_b", "Stale Sharma", usgPrice = 1000_00L, usgComm = 500_00L, pathPrice = 400_00L, pathComm = 200_00L),
            makeEntry("e2", "2026-11-12", 1, "P1 Anil", "d_a", "Stale Anil", pathPrice = 600_00L, pathComm = 300_00L),
            makeEntry("e3", "2026-11-11", 3, "P0 Sharma", "d_b", "Stale Sharma", xrayPrice = 500_00L, xrayComm = 150_00L)
        )
        val payments = listOf(
            PaymentEntity(id = "p1", doctorId = "d_a", paymentDate = "2026-11-15", amountPaise = 250_00L, method = PaymentMethod.CASH),
            PaymentEntity(id = "p2", doctorId = "d_b", paymentDate = "2026-11-18", amountPaise = 400_00L, method = PaymentMethod.UPI),
            PaymentEntity(id = "p_old", doctorId = "d_a", paymentDate = "2026-10-20", amountPaise = 100_00L, method = PaymentMethod.CASH)
        )

        val singleReports = docs.map { doc ->
            DoctorCommissionCalculator.buildDoctorCommissionReport(
                doctor = doc,
                allEntries = entries,
                allPayments = payments,
                fromDate = "2026-11-01",
                toDate = "2026-11-30",
                departmentFilter = DepartmentFilter.ALL
            )
        }
        val allReport = DoctorCommissionCalculator.buildAllDoctorsStatementReport(
            doctors = docs,
            allEntries = entries,
            allPayments = payments,
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.ALL
        )

        assertTrue(allReport.isAllDoctors)
        assertEquals(2, allReport.totalDoctors) // only d_a and d_b have entries in range
        assertEquals(singleReports.sumOf { it.totalPatients }, allReport.totalPatients)
        assertEquals(singleReports.sumOf { it.totalTests }, allReport.totalTests)
        assertEquals(singleReports.sumOf { it.totalBilledPaise }, allReport.totalBilledPaise)
        assertEquals(singleReports.sumOf { it.totalCommissionPaise }, allReport.totalCommissionPaise)
        assertEquals(singleReports.sumOf { it.paidInRangePaise }, allReport.paidInRangePaise)
        assertEquals(singleReports.sumOf { it.overallPendingPaise }, allReport.overallPendingPaise)
        // Overall pending = (100+500+300 - 350) + (200+700+150 - 400) + 500 = 550 + 650 + 500 = 1700
        assertEquals(1700_00L, allReport.overallPendingPaise)

        // Running order: Date ASC -> Doctor Name A-Z -> Daily Serial ASC; live doctor name used
        val flatItems = AllDoctorsStatementPdfHelper.buildAllDoctorsFlatItems(allReport)
        val rowItems = flatItems.filterIsInstance<AllDoctorsStatementPdfHelper.FlatPdfItem.PatientRow>()
        assertEquals(3, rowItems.size)
        assertEquals(listOf("1", "2", "3"), rowItems.map { it.row.srNoCol })
        // 2026-11-11 comes first (Dr. Sharma), then 2026-11-12 Dr. Anil before Dr. Sharma
        assertEquals(listOf("P0 Sharma", "P1 Anil", "P2 Sharma"), rowItems.map { it.row.patientCol })
        assertEquals(listOf("Dr. Sharma", "Dr. Anil", "Dr. Sharma"), rowItems.map { it.row.doctorNameCol })
    }

    @Test
    fun `department filter and tie breaking by clinic and daily serial work cleanly`() {
        val d1 = DoctorEntity(id = "d1", name = "S. Kumar BAMS", clinic = "Batrauli")
        val d2 = DoctorEntity(id = "d2", name = "S. Kumar BAMS", clinic = "Amnour")
        val entries = listOf(
            makeEntry("e1", "2026-11-12", 5, "Pat Batrauli 5", "d1", usgPrice = 800_00L, usgComm = 400_00L, pathPrice = 200_00L, pathComm = 100_00L),
            makeEntry("e2", "2026-11-12", 2, "Pat Amnour 2", "d2", pathPrice = 500_00L, pathComm = 250_00L),
            makeEntry("e3", "2026-11-12", 1, "Pat Amnour 1", "d2", usgPrice = 1000_00L, usgComm = 500_00L)
        )

        val usgReport = DoctorCommissionCalculator.buildAllDoctorsStatementReport(
            doctors = listOf(d1, d2),
            allEntries = entries,
            allPayments = emptyList(),
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.USG
        )
        assertEquals(2, usgReport.totalDoctors)
        assertEquals(2, usgReport.totalPatients)
        assertEquals(2, usgReport.totalTests)
        assertEquals(1800_00L, usgReport.totalBilledPaise)
        assertEquals(900_00L, usgReport.totalCommissionPaise)

        // Flat order: Amnour comes before Batrauli alphabetically when doctor name is identical
        val flatUsg = AllDoctorsStatementPdfHelper.buildAllDoctorsFlatItems(usgReport)
            .filterIsInstance<AllDoctorsStatementPdfHelper.FlatPdfItem.PatientRow>()
        assertEquals(listOf("Pat Amnour 1", "Pat Batrauli 5"), flatUsg.map { it.row.patientCol })
    }

    @Test
    fun `group by doctor restarts numbering per doctor sorts A-Z matches grand total and prevents orphan headings`() {
        val docs = listOf(
            DoctorEntity(id = "d_z", name = "Dr. Zafar", clinic = "Main Rd"),
            DoctorEntity(id = "d_a", name = "Dr. Aarav", clinic = "Station Rd")
        )
        val entries = listOf(
            makeEntry("e1", "2026-11-10", 1, "Zafar P1", "d_z", usgPrice = 1000_00L, usgComm = 500_00L),
            makeEntry("e2", "2026-11-11", 1, "Aarav P1", "d_a", usgPrice = 800_00L, usgComm = 400_00L),
            makeEntry("e3", "2026-11-12", 2, "Aarav P2", "d_a", xrayPrice = 600_00L, xrayComm = 180_00L)
        )
        val report = DoctorCommissionCalculator.buildAllDoctorsStatementReport(
            doctors = docs,
            allEntries = entries,
            allPayments = emptyList(),
            fromDate = "2026-11-01",
            toDate = "2026-11-30"
        )

        val flatItems = AllDoctorsStatementPdfHelper.buildAllDoctorsFlatItems(report)
        val flatGrand = flatItems.filterIsInstance<AllDoctorsStatementPdfHelper.FlatPdfItem.GrandTotal>().single()

        val groupedItems = AllDoctorsStatementPdfHelper.buildAllDoctorsGroupedItems(report)
        val headings = groupedItems.filterIsInstance<AllDoctorsStatementPdfHelper.GroupedPdfItem.DoctorHeading>()
        assertEquals(listOf("Dr. Aarav", "Dr. Zafar"), headings.map { it.doctorName })

        // Numbering restarts 1..k per doctor
        val rows = groupedItems.filterIsInstance<AllDoctorsStatementPdfHelper.GroupedPdfItem.PatientRow>()
        assertEquals(listOf("1", "2", "1"), rows.map { it.row.srNoCol })
        assertEquals(listOf("Aarav P1", "Aarav P2", "Zafar P1"), rows.map { it.row.patientCol })

        val docTotals = groupedItems.filterIsInstance<AllDoctorsStatementPdfHelper.GroupedPdfItem.DoctorTotal>()
        assertEquals(2, docTotals.size)
        assertEquals(1400_00L, docTotals[0].totalBilledPaise)
        assertEquals(580_00L, docTotals[0].totalCommissionPaise)

        val groupedGrand = groupedItems.filterIsInstance<AllDoctorsStatementPdfHelper.GroupedPdfItem.GrandTotal>().single()
        assertEquals(flatGrand.totalPatients, groupedGrand.totalPatients)
        assertEquals(flatGrand.totalTests, groupedGrand.totalTests)
        assertEquals(flatGrand.totalBilledPaise, groupedGrand.totalBilledPaise)
        assertEquals(flatGrand.totalCommissionPaise, groupedGrand.totalCommissionPaise)

        // Columns verification
        assertEquals(7, AllDoctorsStatementPdfHelper.flatColTitles.size)
        assertEquals(6, AllDoctorsStatementPdfHelper.groupedColTitles.size)
        assertFalse(AllDoctorsStatementPdfHelper.groupedColTitles.contains("Doctor"))
        assertEquals(DoctorStatementPdfGenerator.CONTENT_WIDTH, AllDoctorsStatementPdfHelper.flatColWidths.sum(), 0.01f)
        assertEquals(DoctorStatementPdfGenerator.CONTENT_WIDTH, AllDoctorsStatementPdfHelper.groupedColWidths.sum(), 0.01f)

        // Orphan heading prevention on pagination: make page 1 fit 500f cleanly, leaving only 26f before MAX_BODY_Y
        // so next DoctorHeading (24f) + first row (24f) would exceed MAX_BODY_Y -> heading moves cleanly to Page 2!
        val bigDocs = (1..20).map { i -> DoctorEntity(id = "doc_$i", name = "Doctor ${i.toString().padStart(2, '0')}") }
        val bigEntries = bigDocs.mapIndexed { idx, d ->
            makeEntry("be_$idx", "2026-11-10", idx + 1, "Pat $idx", d.id, usgPrice = 500_00L, usgComm = 250_00L)
        }
        val bigReport = DoctorCommissionCalculator.buildAllDoctorsStatementReport(
            doctors = bigDocs,
            allEntries = bigEntries,
            allPayments = emptyList(),
            fromDate = "2026-11-01",
            toDate = "2026-11-30"
        )
        val bigGrouped = AllDoctorsStatementPdfHelper.buildAllDoctorsGroupedItems(bigReport)
        val pages = AllDoctorsStatementPdfHelper.paginateAllDoctorsGroupedItems(
            items = bigGrouped,
            heightOf = {
                when (it) {
                    is AllDoctorsStatementPdfHelper.GroupedPdfItem.DoctorHeading -> 24f
                    is AllDoctorsStatementPdfHelper.GroupedPdfItem.PatientRow -> 24f
                    is AllDoctorsStatementPdfHelper.GroupedPdfItem.DoctorTotal -> 23f
                    is AllDoctorsStatementPdfHelper.GroupedPdfItem.GrandTotal -> 26f
                }
            },
            isHeading = { it is AllDoctorsStatementPdfHelper.GroupedPdfItem.DoctorHeading },
            isTrailingSummary = { it is AllDoctorsStatementPdfHelper.GroupedPdfItem.GrandTotal }
        )
        assertTrue(pages.size >= 2)
        pages.forEach { p ->
            if (p.rows.isNotEmpty()) {
                assertFalse(
                    "DoctorHeading should never be last item on page ${p.pageNumber}",
                    p.rows.last() is AllDoctorsStatementPdfHelper.GroupedPdfItem.DoctorHeading
                )
            }
        }
        assertTrue(pages.last().rows.size >= 2)
        assertTrue(pages.last().rows.last() is AllDoctorsStatementPdfHelper.GroupedPdfItem.GrandTotal)
    }

    @Test
    fun `empty range 1 row 200 rows and 1000 rows work cleanly in flat grouped pagination and csv`() {
        val docs = (1..10).map { i -> DoctorEntity(id = "d_$i", name = "Dr. डॉक्टर $i", clinic = "Addr $i") }

        // 0 rows
        val emptyReport = DoctorCommissionCalculator.buildAllDoctorsStatementReport(
            doctors = docs,
            allEntries = emptyList(),
            allPayments = emptyList(),
            fromDate = "2026-11-01",
            toDate = "2026-11-30"
        )
        assertEquals(0, emptyReport.totalDoctors)
        assertEquals(0, emptyReport.totalPatients)
        assertTrue(AllDoctorsStatementPdfHelper.buildAllDoctorsFlatItems(emptyReport).isEmpty())
        assertTrue(AllDoctorsStatementPdfHelper.buildAllDoctorsGroupedItems(emptyReport).isEmpty())
        val emptyCsvFlat = CsvBackupManager.exportDoctorCommissionCsv(emptyReport, groupByDoctor = false)
        val emptyCsvGrouped = CsvBackupManager.exportDoctorCommissionCsv(emptyReport, groupByDoctor = true)
        assertTrue(emptyCsvFlat.contains("All Doctors"))
        assertTrue(emptyCsvFlat.contains("Sr. No.,Date,Doctor,Patient Name"))
        assertTrue(emptyCsvGrouped.contains("All Doctors"))
        assertFalse(emptyCsvFlat.contains("GRAND TOTAL"))
        assertFalse(emptyCsvGrouped.contains("GRAND TOTAL"))

        // 1, 200, 1000 rows
        listOf(1, 200, 1000).forEach { count ->
            val entries = (1..count).map { idx ->
                val doc = docs[(idx - 1) % docs.size]
                val day = ((idx - 1) % 28) + 1
                makeEntry(
                    id = "r_$idx",
                    date = String.format("2026-11-%02d", day),
                    serial = idx,
                    patient = "मरीज़ $idx",
                    doctorId = doc.id,
                    usgPrice = 1000_00L,
                    usgComm = 500_00L
                )
            }
            val rep = DoctorCommissionCalculator.buildAllDoctorsStatementReport(
                doctors = docs,
                allEntries = entries,
                allPayments = emptyList(),
                fromDate = "2026-11-01",
                toDate = "2026-11-30"
            )
            assertEquals(count, rep.totalPatients)

            val flatItems = AllDoctorsStatementPdfHelper.buildAllDoctorsFlatItems(rep)
            assertEquals(count + 1, flatItems.size)
            val flatPages = DoctorStatementPdfGenerator.paginateByHeight(
                items = flatItems,
                heightOf = { 24f },
                isTrailingSummary = { it is AllDoctorsStatementPdfHelper.FlatPdfItem.GrandTotal }
            )
            assertTrue(flatPages.last().rows.last() is AllDoctorsStatementPdfHelper.FlatPdfItem.GrandTotal)

            val groupedItems = AllDoctorsStatementPdfHelper.buildAllDoctorsGroupedItems(rep)
            val groupedPages = AllDoctorsStatementPdfHelper.paginateAllDoctorsGroupedItems(
                items = groupedItems,
                heightOf = { 24f },
                isHeading = { it is AllDoctorsStatementPdfHelper.GroupedPdfItem.DoctorHeading },
                isTrailingSummary = { it is AllDoctorsStatementPdfHelper.GroupedPdfItem.GrandTotal }
            )
            assertTrue(groupedPages.last().rows.last() is AllDoctorsStatementPdfHelper.GroupedPdfItem.GrandTotal)

            val csvFlat = CsvBackupManager.exportDoctorCommissionCsv(rep, groupByDoctor = false)
            assertTrue(csvFlat.contains("GRAND TOTAL"))
            assertFalse(csvFlat.contains("Day Sr"))

            val csvGrouped = CsvBackupManager.exportDoctorCommissionCsv(rep, groupByDoctor = true)
            assertTrue(csvGrouped.contains("Doctor Total"))
            assertTrue(csvGrouped.contains("GRAND TOTAL"))
        }
    }
}
