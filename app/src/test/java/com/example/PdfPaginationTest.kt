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
        assertEquals("#2", rows[0].serialCol)
        assertEquals("Ramesh Kumar", rows[0].patientCol)
        assertEquals("USG Whole Abdomen, USG KUB", rows[0].testsCol)
        assertEquals("₹2,200", rows[0].priceCol)
        assertEquals("₹900", rows[0].commissionCol)
    }
}
