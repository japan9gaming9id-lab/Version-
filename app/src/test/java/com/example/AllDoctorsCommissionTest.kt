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
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.domain.AllDoctorsCommissionReport
import com.example.domain.AllDoctorsSortOption
import com.example.domain.DoctorCommissionCalculator
import com.example.pdf.AllDoctorsPdfGenerator
import com.example.pdf.DoctorStatementPdfGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AllDoctorsCommissionTest {

    private fun makeEntry(
        id: String,
        doctorId: String?,
        doctorNameSnapshot: String,
        date: String,
        serial: Int,
        patientName: String,
        testsSpec: List<Triple<TestDepartment, String, Pair<Long, Long>>>
    ): PatientEntryWithDetails {
        val totalPrice = testsSpec.sumOf { it.third.first }
        val totalComm = testsSpec.sumOf { it.third.second }
        val entry = PatientEntryEntity(
            id = id,
            entryDate = date,
            serialNo = serial,
            patientName = patientName,
            patientAge = 32,
            patientGender = Gender.FEMALE,
            doctorId = doctorId,
            doctorNameSnapshot = doctorNameSnapshot,
            totalOriginalPricePaise = totalPrice,
            discountPaise = 0L,
            finalCollectedPaise = totalPrice,
            totalCommissionPaise = totalComm
        )
        val tests = testsSpec.mapIndexed { idx, (dept, name, money) ->
            EntryTestEntity(
                id = "${id}_t$idx",
                entryId = id,
                testId = "test_${dept.name}_$idx",
                testNameSnapshot = name,
                categorySnapshot = dept.name,
                levelSnapshot = TestLevel.NORMAL,
                departmentSnapshot = dept,
                catalogPricePaise = money.first,
                entryPricePaise = money.first
            )
        }
        val comms = testsSpec.mapIndexed { idx, (_, _, money) ->
            EntryCommissionEntity(
                id = "${id}_c$idx",
                entryId = id,
                entryTestId = "${id}_t$idx",
                doctorId = doctorId,
                sourceRule = CommissionRuleSource.TEST_LEVEL,
                rateType = CommissionRateType.PERCENT,
                rateValue = 5000L,
                basePricePaise = money.first,
                commissionPaise = money.second
            )
        }
        return PatientEntryWithDetails(entry = entry, tests = tests, commissions = comms)
    }

    @Test
    fun `doctor totals grand totals self exclusion live names and overall pending compute accurately`() {
        val d1 = DoctorEntity(id = "d1", name = "Dr. बी. के. Sharma", clinic = "Batrauli", openingBalancePaise = 200_00L)
        val d2 = DoctorEntity(id = "d2", name = "Dr. A. Khan", clinic = "Bawna", openingBalancePaise = 0L)
        val d3 = DoctorEntity(id = "d3", name = "Dr. Z. Verma", clinic = "Main Road", openingBalancePaise = 500_00L)

        val entries = listOf(
            // d1 in range: 2 patients (1 mixed USG+Pathology, 1 X-Ray) + 1 prior-month entry (must still count toward overallPending)
            makeEntry(
                id = "e1",
                doctorId = "d1",
                doctorNameSnapshot = "Old Name Snapshot",
                date = "2026-11-10",
                serial = 2,
                patientName = "Sunita",
                testsSpec = listOf(
                    Triple(TestDepartment.USG, "USG - W/A", 1000_00L to 500_00L),
                    Triple(TestDepartment.PATHOLOGY, "CBC", 400_00L to 200_00L)
                )
            ),
            makeEntry(
                id = "e2",
                doctorId = "d1",
                doctorNameSnapshot = "Dr. बी. के. Sharma",
                date = "2026-11-10",
                serial = 1,
                patientName = "Ramesh",
                testsSpec = listOf(Triple(TestDepartment.XRAY, "CHEST AP", 500_00L to 150_00L))
            ),
            makeEntry(
                id = "e1_old",
                doctorId = "d1",
                doctorNameSnapshot = "Dr. बी. के. Sharma",
                date = "2026-10-15",
                serial = 1,
                patientName = "Old Month",
                testsSpec = listOf(Triple(TestDepartment.USG, "USG KUB", 800_00L to 400_00L))
            ),
            // d2 in range: 1 patient USG only
            makeEntry(
                id = "e3",
                doctorId = "d2",
                doctorNameSnapshot = "Dr. A. Khan",
                date = "2026-11-12",
                serial = 1,
                patientName = "Geeta",
                testsSpec = listOf(Triple(TestDepartment.USG, "USG Pelvis", 1200_00L to 600_00L))
            ),
            // Self / No Doctor entry -> MUST be excluded completely
            makeEntry(
                id = "e_self",
                doctorId = null,
                doctorNameSnapshot = "Self / No Doctor",
                date = "2026-11-11",
                serial = 1,
                patientName = "Walk-in Self",
                testsSpec = listOf(Triple(TestDepartment.USG, "USG W/A", 1500_00L to 0L))
            )
            // d3 has NO entries in range, only opening balance & prior payment
        )

        val payments = listOf(
            PaymentEntity(id = "p1", doctorId = "d1", paymentDate = "2026-11-14", amountPaise = 300_00L, method = PaymentMethod.CASH),
            PaymentEntity(id = "p2", doctorId = "d1", paymentDate = "2026-10-20", amountPaise = 100_00L, method = PaymentMethod.UPI),
            PaymentEntity(id = "p3", doctorId = "d2", paymentDate = "2026-11-13", amountPaise = 250_00L, method = PaymentMethod.CASH),
            PaymentEntity(id = "p4", doctorId = "d3", paymentDate = "2026-11-11", amountPaise = 100_00L, method = PaymentMethod.CASH)
        )

        // Default: onlyWithEntriesInRange = true, NAME_ASC, ALL depts
        val report = DoctorCommissionCalculator.buildAllDoctorsCommissionReport(
            doctors = listOf(d1, d2, d3),
            allEntries = entries,
            allPayments = payments,
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.ALL,
            onlyWithEntriesInRange = true,
            sortOption = AllDoctorsSortOption.NAME_ASC
        )

        // Only d1 and d2 have entries in range; NAME_ASC puts A. Khan (Sr 1) before B.K Sharma (Sr 2)
        assertEquals(2, report.totalDoctors)
        assertEquals(2, report.rows.size)
        assertEquals(listOf(1, 2), report.rows.map { it.srNo })
        assertEquals("d2", report.rows[0].doctor.id)
        assertEquals("Dr. A. Khan", report.rows[0].doctor.name)
        assertEquals("d1", report.rows[1].doctor.id)
        assertEquals("Dr. बी. के. Sharma", report.rows[1].doctor.name) // live name, not snapshot

        // d2 metrics: 1 patient, 1 test, 1200 billed, 600 comm, 250 paid in range, 350 pending
        val khanRow = report.rows[0]
        assertEquals(1, khanRow.patientCount)
        assertEquals(1, khanRow.testCount)
        assertEquals(1200_00L, khanRow.billedPaise)
        assertEquals(600_00L, khanRow.commissionPaise)
        assertEquals(250_00L, khanRow.paidInRangePaise)
        assertEquals(350_00L, khanRow.pendingOverallPaise)

        // d1 metrics: 2 patients, 3 tests, 1900 billed, 850 comm, 300 paid in range
        // overallPending = 200 (opening) + (850 + 400 allTimeComm) - (300 + 100 allTimePaid) = 1050
        val sharmaRow = report.rows[1]
        assertEquals(2, sharmaRow.patientCount)
        assertEquals(3, sharmaRow.testCount)
        assertEquals(1900_00L, sharmaRow.billedPaise)
        assertEquals(850_00L, sharmaRow.commissionPaise)
        assertEquals(300_00L, sharmaRow.paidInRangePaise)
        assertEquals(1050_00L, sharmaRow.pendingOverallPaise)
        // Patient rows sorted chronologically Date ASC, Serial ASC: e2 (#1) then e1 (#2)
        assertEquals(listOf(1, 2), sharmaRow.patientRows.map { it.runningSerialNo })
        assertEquals(listOf("Ramesh", "Sunita"), sharmaRow.patientRows.map { it.patientName })

        // Grand totals ALWAYS equal sum of all rows
        assertEquals(report.rows.sumOf { it.patientCount }, report.totalPatients)
        assertEquals(report.rows.sumOf { it.testCount }, report.totalTests)
        assertEquals(report.rows.sumOf { it.billedPaise }, report.totalBilledPaise)
        assertEquals(report.rows.sumOf { it.commissionPaise }, report.totalCommissionPaise)
        assertEquals(report.rows.sumOf { it.paidInRangePaise }, report.totalPaidInRangePaise)
        assertEquals(report.rows.sumOf { it.pendingOverallPaise }, report.totalPendingOverallPaise)
        assertEquals(3, report.totalPatients)
        assertEquals(4, report.totalTests)
        assertEquals(3100_00L, report.totalBilledPaise)
        assertEquals(1450_00L, report.totalCommissionPaise)

        // Toggle filter to All doctors -> includes d3 (0 patients, 100 paid, 400 pending)
        val allDoctorsReport = DoctorCommissionCalculator.buildAllDoctorsCommissionReport(
            doctors = listOf(d1, d2, d3),
            allEntries = entries,
            allPayments = payments,
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            onlyWithEntriesInRange = false,
            sortOption = AllDoctorsSortOption.PENDING_DESC
        )
        assertEquals(3, allDoctorsReport.totalDoctors)
        assertEquals(listOf(1, 2, 3), allDoctorsReport.rows.map { it.srNo })
        // PENDING_DESC: d1 (1050), d3 (400), d2 (350)
        assertEquals(listOf("d1", "d3", "d2"), allDoctorsReport.rows.map { it.doctor.id })
        assertEquals(0, allDoctorsReport.rows[1].patientCount)
        assertEquals(100_00L, allDoctorsReport.rows[1].paidInRangePaise)
        assertEquals(400_00L, allDoctorsReport.rows[1].pendingOverallPaise)
    }

    @Test
    fun `department filter sort search and empty range behave accurately`() {
        val d1 = DoctorEntity(id = "d1", name = "Dr. Alpha", clinic = "Bawna")
        val d2 = DoctorEntity(id = "d2", name = "Dr. Beta", clinic = "Sector 5")

        val entries = listOf(
            makeEntry(
                id = "e1",
                doctorId = "d1",
                doctorNameSnapshot = "Dr. Alpha",
                date = "2026-11-05",
                serial = 1,
                patientName = "P1",
                testsSpec = listOf(
                    Triple(TestDepartment.USG, "USG W/A", 1000_00L to 500_00L),
                    Triple(TestDepartment.PATHOLOGY, "CBC", 300_00L to 90_00L)
                )
            ),
            makeEntry(
                id = "e2",
                doctorId = "d2",
                doctorNameSnapshot = "Dr. Beta",
                date = "2026-11-06",
                serial = 1,
                patientName = "P2",
                testsSpec = listOf(Triple(TestDepartment.PATHOLOGY, "LFT", 600_00L to 300_00L))
            )
        )

        // PATHOLOGY filter: both d1 and d2 appear, Beta (300) > Alpha (90) under COMMISSION_DESC
        val pathReport = DoctorCommissionCalculator.buildAllDoctorsCommissionReport(
            doctors = listOf(d1, d2),
            allEntries = entries,
            allPayments = emptyList(),
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.PATHOLOGY,
            onlyWithEntriesInRange = true,
            sortOption = AllDoctorsSortOption.COMMISSION_DESC
        )
        assertEquals(2, pathReport.totalDoctors)
        assertEquals(listOf("d2", "d1"), pathReport.rows.map { it.doctor.id })
        assertEquals(listOf(1, 2), pathReport.rows.map { it.srNo })
        assertEquals(900_00L, pathReport.totalBilledPaise)
        assertEquals(390_00L, pathReport.totalCommissionPaise)

        // USG filter: only d1 matches
        val usgReport = DoctorCommissionCalculator.buildAllDoctorsCommissionReport(
            doctors = listOf(d1, d2),
            allEntries = entries,
            allPayments = emptyList(),
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.USG,
            onlyWithEntriesInRange = true
        )
        assertEquals(1, usgReport.totalDoctors)
        assertEquals("d1", usgReport.rows[0].doctor.id)
        assertEquals(1000_00L, usgReport.totalBilledPaise)
        assertEquals(500_00L, usgReport.totalCommissionPaise)

        // Search by address/clinic (case-insensitive)
        val searchReport = DoctorCommissionCalculator.buildAllDoctorsCommissionReport(
            doctors = listOf(d1, d2),
            allEntries = entries,
            allPayments = emptyList(),
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            searchQuery = "sector 5"
        )
        assertEquals(1, searchReport.totalDoctors)
        assertEquals("d2", searchReport.rows[0].doctor.id)
        assertEquals(1, searchReport.rows[0].srNo)

        // Empty range -> 0 rows, no crash
        val emptyRange = DoctorCommissionCalculator.buildAllDoctorsCommissionReport(
            doctors = listOf(d1, d2),
            allEntries = entries,
            allPayments = emptyList(),
            fromDate = "2026-12-01",
            toDate = "2026-12-31",
            onlyWithEntriesInRange = true
        )
        assertEquals(0, emptyRange.totalDoctors)
        assertTrue(emptyRange.rows.isEmpty())
        assertEquals(0L, emptyRange.totalBilledPaise)
        assertEquals(0L, emptyRange.totalCommissionPaise)
    }

    @Test
    fun `csv and pdf item pagination handle 0 1 128 and 500 doctors without orphan headings or orphan grand total`() {
        fun buildLargeReport(doctorCount: Int, entriesPerDoctor: Int = 2): AllDoctorsCommissionReport {
            val doctors = (1..doctorCount).map { i ->
                DoctorEntity(
                    id = "doc_$i",
                    name = "Dr. Test $i",
                    clinic = "Clinic $i, Address Line"
                )
            }
            val entries = if (doctorCount == 0) emptyList() else doctors.flatMap { doc ->
                (1..entriesPerDoctor).map { p ->
                    makeEntry(
                        id = "${doc.id}_e$p",
                        doctorId = doc.id,
                        doctorNameSnapshot = doc.name,
                        date = "2026-11-0$p",
                        serial = p,
                        patientName = "Patient ${doc.id}-$p",
                        testsSpec = listOf(Triple(TestDepartment.USG, "USG Abdomen", 1000_00L to 500_00L))
                    )
                }
            }
            val payments = doctors.mapIndexed { idx, doc ->
                PaymentEntity(
                    id = "pay_$idx",
                    doctorId = doc.id,
                    paymentDate = "2026-11-10",
                    amountPaise = 200_00L,
                    method = PaymentMethod.CASH
                )
            }
            return DoctorCommissionCalculator.buildAllDoctorsCommissionReport(
                doctors = doctors,
                allEntries = entries,
                allPayments = payments,
                fromDate = "2026-11-01",
                toDate = "2026-11-30",
                onlyWithEntriesInRange = true
            )
        }

        // Column widths match CONTENT_WIDTH (539f) so nothing is clipped on the right edge
        assertEquals(
            AllDoctorsPdfGenerator.CONTENT_WIDTH,
            AllDoctorsPdfGenerator.summaryColWidths.sum(),
            0.01f
        )
        assertEquals(
            AllDoctorsPdfGenerator.CONTENT_WIDTH,
            AllDoctorsPdfGenerator.detailedColWidths.sum(),
            0.01f
        )

        listOf(0, 1, 128, 500).forEach { count ->
            val report = buildLargeReport(count)
            assertEquals(count, report.totalDoctors)

            // Verify CSV export
            val csv = CsvBackupManager.exportAllDoctorsCommissionCsv(report)
            assertTrue(csv.startsWith("\uFEFF"))
            val records = CsvBackupManager.parseCsvRecords(csv.removePrefix("\uFEFF"))
            assertTrue(records.any { it == listOf("Sr. No.", "Doctor Name", "Address", "Patients", "Tests", "Total Billed", "Total Commission", "Paid", "Pending") })
            if (count == 0) {
                assertFalse(csv.contains("GRAND TOTAL"))
            } else {
                assertTrue(csv.contains("GRAND TOTAL ($count doctors)"))
            }

            // Verify Summary PDF section items & pagination
            val summaryItems = AllDoctorsPdfGenerator.buildSummaryPdfItems(report)
            val expectedSummaryItems = if (count == 0) 0 else count + 1
            assertEquals(expectedSummaryItems, summaryItems.size)
            val summaryPages = DoctorStatementPdfGenerator.paginateByHeight(
                items = summaryItems,
                heightOf = {
                    when (it) {
                        is AllDoctorsPdfGenerator.SummaryPdfItem.DoctorRow -> 28f
                        is AllDoctorsPdfGenerator.SummaryPdfItem.GrandTotal -> 26f
                    }
                },
                page1StartY = AllDoctorsPdfGenerator.PAGE_1_START_Y,
                nextPageStartY = AllDoctorsPdfGenerator.NEXT_PAGE_START_Y,
                tableHeaderHeight = AllDoctorsPdfGenerator.TABLE_HEADER_HEIGHT,
                maxBodyY = AllDoctorsPdfGenerator.MAX_BODY_Y,
                isTrailingSummary = { it is AllDoctorsPdfGenerator.SummaryPdfItem.GrandTotal }
            )
            assertTrue(summaryPages.isNotEmpty())
            assertEquals("Page 1 of ${summaryPages.size}", summaryPages.first().pageFooterLabel())
            assertEquals("Page ${summaryPages.size} of ${summaryPages.size}", summaryPages.last().pageFooterLabel())
            if (count > 0) {
                // Exactly 1 GrandTotal at the very end, and never alone on the last page when multiple pages
                val gtCount = summaryPages.sumOf { p -> p.rows.count { it is AllDoctorsPdfGenerator.SummaryPdfItem.GrandTotal } }
                assertEquals(1, gtCount)
                assertTrue(summaryPages.last().rows.last() is AllDoctorsPdfGenerator.SummaryPdfItem.GrandTotal)
                assertTrue(summaryPages.last().rows.size >= 2)
            }

            // Verify Detailed PDF section items & pagination (never leave DoctorHeading alone at bottom, never orphan GrandTotal)
            val detailedItems = AllDoctorsPdfGenerator.buildDetailedPdfItems(report)
            val detailedPages = AllDoctorsPdfGenerator.paginateDetailedItems(
                items = detailedItems,
                heightOf = {
                    when (it) {
                        is AllDoctorsPdfGenerator.DetailedPdfItem.DoctorHeading -> 24f
                        is AllDoctorsPdfGenerator.DetailedPdfItem.PatientRow -> 22f
                        is AllDoctorsPdfGenerator.DetailedPdfItem.DoctorTotal -> 22f
                        is AllDoctorsPdfGenerator.DetailedPdfItem.GrandTotal -> 26f
                    }
                },
                isHeading = { it is AllDoctorsPdfGenerator.DetailedPdfItem.DoctorHeading },
                isTrailingSummary = { it is AllDoctorsPdfGenerator.DetailedPdfItem.GrandTotal }
            )
            assertTrue(detailedPages.isNotEmpty())
            if (count > 0) {
                // No page may end with a DoctorHeading alone at the bottom!
                detailedPages.forEach { page ->
                    assertFalse(
                        "Page ${page.pageNumber} ended with orphaned DoctorHeading!",
                        page.rows.lastOrNull() is AllDoctorsPdfGenerator.DetailedPdfItem.DoctorHeading
                    )
                }
                val gtCount = detailedPages.sumOf { p -> p.rows.count { it is AllDoctorsPdfGenerator.DetailedPdfItem.GrandTotal } }
                assertEquals(1, gtCount)
                assertTrue(detailedPages.last().rows.last() is AllDoctorsPdfGenerator.DetailedPdfItem.GrandTotal)
                assertTrue(detailedPages.last().rows.size >= 2)
            }
        }
    }
}
