package com.example

import com.example.data.local.entity.EntryTestEntity
import com.example.data.local.entity.PatientEntryEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.model.TestLevel
import com.example.pdf.DoctorStatementPdfGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPaginationTest {

    @Test
    fun `empty entries still produce single page 1 of 1`() {
        val pages = DoctorStatementPdfGenerator.paginateByHeight(
            items = emptyList<Int>(),
            heightOf = { 24f }
        )
        assertEquals(1, pages.size)
        assertEquals(1, pages[0].pageNumber)
        assertEquals(1, pages[0].totalPages)
        assertEquals("Page 1 of 1", pages[0].pageFooterLabel())
        assertTrue(pages[0].rows.isEmpty())
    }

    @Test
    fun `pagination splits across pages respecting page1 and subsequent page heights`() {
        // Page 1 available height: MAX_BODY_Y (798) - (PAGE_1_START_Y (212) + HEADER (24)) = 562f
        // With rowHeight = 100f -> 5 rows fit on Page 1 (500f <= 562f, 6th would be 600f > 562f)
        // Page 2+ available height: MAX_BODY_Y (798) - (NEXT_PAGE_START_Y (128) + HEADER (24)) = 646f
        // With rowHeight = 100f -> 6 rows fit on Page 2 (600f <= 646f), remaining 2 rows on Page 3
        val rows = (1..13).toList()
        val pages = DoctorStatementPdfGenerator.paginateByHeight(
            items = rows,
            heightOf = { 100f }
        )
        assertEquals(3, pages.size)
        assertEquals(listOf(1, 2, 3, 4, 5), pages[0].rows)
        assertEquals(listOf(6, 7, 8, 9, 10, 11), pages[1].rows)
        assertEquals(listOf(12, 13), pages[2].rows)

        assertEquals("Page 1 of 3", pages[0].pageFooterLabel())
        assertEquals("Page 2 of 3", pages[1].pageFooterLabel())
        assertEquals("Page 3 of 3", pages[2].pageFooterLabel())
    }

    @Test
    fun `buildPatientRows aggregates multiple tests into one row per patient`() {
        val entry = PatientEntryEntity(
            id = "e1",
            entryDate = "2026-11-24",
            serialNo = 2,
            patientName = "Ramesh Kumar",
            doctorId = "d1",
            doctorNameSnapshot = "Dr. Sharma",
            totalOriginalPricePaise = 2200_00L,
            discountPaise = 200_00L,
            finalCollectedPaise = 2000_00L,
            totalCommissionPaise = 900_00L
        )
        val tests = listOf(
            EntryTestEntity(
                id = "et1",
                entryId = "e1",
                testId = "t1",
                testNameSnapshot = "USG Whole Abdomen",
                categorySnapshot = "Abdomen",
                levelSnapshot = TestLevel.NORMAL,
                catalogPricePaise = 900_00L,
                entryPricePaise = 900_00L
            ),
            EntryTestEntity(
                id = "et2",
                entryId = "e1",
                testId = "t2",
                testNameSnapshot = "USG KUB",
                categorySnapshot = "Urology",
                levelSnapshot = TestLevel.NORMAL,
                catalogPricePaise = 1300_00L,
                entryPricePaise = 1300_00L
            )
        )
        val rows = DoctorStatementPdfGenerator.buildPatientRows(
            listOf(PatientEntryWithDetails(entry = entry, tests = tests, commissions = emptyList()))
        )
        assertEquals(1, rows.size)
        assertEquals("1", rows[0].srNoCol)
        assertEquals("#2", rows[0].daySrCol)
        assertEquals("Ramesh Kumar", rows[0].patientCol)
        assertEquals("USG Whole Abdomen, USG KUB", rows[0].testsCol)
        assertEquals("₹2,200", rows[0].priceCol)
        assertEquals("₹900", rows[0].commissionCol)
    }

    @Test
    fun `buildSectionedItems handles 0 rows 1 row and 200 rows with continuous running serial and pagination`() {
        // 0 rows -> empty section list, 1 page ("Page 1 of 1")
        val zeroItems = DoctorStatementPdfGenerator.buildSectionedItems(emptyList())
        assertTrue(zeroItems.isEmpty())
        val zeroPages = DoctorStatementPdfGenerator.paginateByHeight(zeroItems, heightOf = { 24f })
        assertEquals(1, zeroPages.size)
        assertEquals("Page 1 of 1", zeroPages[0].pageFooterLabel())

        // 1 row -> 1 PatientRow + 1 DateSubtotal + 1 GrandTotal = 3 items (no DateHeader row)
        val oneGroup = listOf(
            com.example.domain.DoctorCommissionDateGroup(
                dateIso = "2026-11-01",
                patientCount = 1,
                testCount = 1,
                totalBilledPaise = 400_00L,
                totalCommissionPaise = 120_00L,
                rows = listOf(
                    com.example.domain.DoctorCommissionPatientRow(
                        entryId = "1",
                        entryDate = "2026-11-01",
                        serialNo = 5,
                        runningSerialNo = 1,
                        patientName = "Single Patient",
                        testsSummary = "CBC",
                        testCount = 1,
                        departments = setOf(com.example.data.model.TestDepartment.PATHOLOGY),
                        billedPaise = 400_00L,
                        commissionPaise = 120_00L
                    )
                )
            )
        )
        val oneItems = DoctorStatementPdfGenerator.buildSectionedItems(oneGroup)
        assertEquals(3, oneItems.size)
        assertTrue(oneItems[0] is DoctorStatementPdfGenerator.PdfSectionItem.PatientRow)
        assertTrue(oneItems[1] is DoctorStatementPdfGenerator.PdfSectionItem.DateSubtotal)
        assertTrue(oneItems[2] is DoctorStatementPdfGenerator.PdfSectionItem.GrandTotal)
        val onePages = DoctorStatementPdfGenerator.paginateByHeight(oneItems, heightOf = { 28f })
        assertEquals(1, onePages.size)
        assertEquals("Page 1 of 1", onePages[0].pageFooterLabel())

        // 200 rows across 10 days (20 patients/day) -> running serial 1..200 continuous across multi-page PDF
        var sr = 0
        val manyGroups = (1..10).map { day ->
            val dateIso = String.format("2026-11-%02d", day)
            com.example.domain.DoctorCommissionDateGroup(
                dateIso = dateIso,
                patientCount = 20,
                testCount = 20,
                totalBilledPaise = 8000_00L,
                totalCommissionPaise = 2400_00L,
                rows = (1..20).map { daySr ->
                    sr++
                    com.example.domain.DoctorCommissionPatientRow(
                        entryId = "${day}_$daySr",
                        entryDate = dateIso,
                        serialNo = daySr,
                        runningSerialNo = sr,
                        patientName = "Patient $sr",
                        testsSummary = "HEAD AP",
                        testCount = 1,
                        departments = setOf(com.example.data.model.TestDepartment.XRAY),
                        billedPaise = 400_00L,
                        commissionPaise = 120_00L
                    )
                }
            )
        }
        val manyItems = DoctorStatementPdfGenerator.buildSectionedItems(manyGroups)
        // 10 * (20 PatientRow + 1 DateSubtotal) + 1 GrandTotal = 211 items
        assertEquals(211, manyItems.size)
        val patientRows = manyItems.filterIsInstance<DoctorStatementPdfGenerator.PdfSectionItem.PatientRow>()
        assertEquals(200, patientRows.size)
        assertEquals((1..200).map { it.toString() }, patientRows.map { it.row.srNoCol })
        assertTrue(manyItems.last() is DoctorStatementPdfGenerator.PdfSectionItem.GrandTotal)

        val manyPages = DoctorStatementPdfGenerator.paginateByHeight(manyItems, heightOf = { 26f })
        assertTrue(manyPages.size > 5)
        assertEquals("Page 1 of ${manyPages.size}", manyPages.first().pageFooterLabel())
        assertEquals("Page ${manyPages.size} of ${manyPages.size}", manyPages.last().pageFooterLabel())
    }

    @Test
    fun `buildSectionedItems emits patient rows directly followed by date subtotals and grand total without date headers`() {
        val groups = (1..3).map { d ->
            val dateIso = "2026-11-0$d"
            com.example.domain.DoctorCommissionDateGroup(
                dateIso = dateIso,
                patientCount = 2,
                testCount = 2,
                totalBilledPaise = 2000_00L,
                totalCommissionPaise = 1000_00L,
                rows = (1..2).map { s ->
                    com.example.domain.DoctorCommissionPatientRow(
                        entryId = "${d}_$s",
                        entryDate = dateIso,
                        serialNo = s,
                        runningSerialNo = (d - 1) * 2 + s,
                        patientName = "Patient $d-$s",
                        testsSummary = "USG Abdomen, CBC",
                        testCount = 2,
                        departments = setOf(com.example.data.model.TestDepartment.USG),
                        billedPaise = 1000_00L,
                        commissionPaise = 500_00L
                    )
                }
            )
        }
        val items = DoctorStatementPdfGenerator.buildSectionedItems(groups)
        // 3 * (2 PatientRow + 1 DateSubtotal) + 1 GrandTotal = 10 items
        assertEquals(10, items.size)
        assertTrue(items.none { it::class.simpleName == "DateHeader" })
        assertTrue(items[0] is DoctorStatementPdfGenerator.PdfSectionItem.PatientRow)
        assertTrue(items[1] is DoctorStatementPdfGenerator.PdfSectionItem.PatientRow)
        assertTrue(items[2] is DoctorStatementPdfGenerator.PdfSectionItem.DateSubtotal)
        assertTrue(items[9] is DoctorStatementPdfGenerator.PdfSectionItem.GrandTotal)

        val pages = DoctorStatementPdfGenerator.paginateByHeight(items, heightOf = { 70f })
        assertEquals(2, pages.size)
        assertEquals("Page 1 of 2", pages[0].pageFooterLabel())
        assertEquals("Page 2 of 2", pages[1].pageFooterLabel())
    }
}
