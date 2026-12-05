package com.example

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.backup.CsvBackupManager
import com.example.data.local.AppDatabase
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.AuditAction
import com.example.data.model.CommissionRateType
import com.example.data.model.DepartmentFilter
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.data.repository.EntrySaveRequest
import com.example.data.repository.EntryTestDraft
import com.example.data.repository.LabRepository
import com.example.domain.AllDoctorsSortOption
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.LedgerFixRequest
import com.example.domain.MoneyUtils
import com.example.domain.PatientLedgerPlanner
import com.example.pdf.AllDoctorsPdfGenerator
import com.example.pdf.DoctorStatementPdfGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PatientLedgerAndCheckTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: LabRepository
    private lateinit var docA: DoctorEntity
    private lateinit var docB: DoctorEntity
    private lateinit var usgTest: TestCatalogEntity

    @Before
    fun setup() = runTest {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = LabRepository(db)

        docA = DoctorEntity(
            id = "doc-a",
            name = "Dr. Ananya Rao",
            clinic = "City Clinic",
            openingBalancePaise = 200_00L,
            defaultCommissionType = CommissionRateType.PERCENT,
            defaultCommissionValue = 50L
        )
        docB = DoctorEntity(
            id = "doc-b",
            name = "Dr. Vikram Joshi",
            clinic = "North Care",
            openingBalancePaise = 0L,
            defaultCommissionType = CommissionRateType.PERCENT,
            defaultCommissionValue = 50L
        )
        repo.saveDoctor(docA)
        repo.saveDoctor(docB)

        usgTest = TestCatalogEntity(
            id = "t-usg",
            name = "USG Whole Abdomen",
            category = "Ultrasound",
            department = TestDepartment.USG,
            level = TestLevel.NORMAL,
            defaultPricePaise = 1000_00L
        )
        repo.saveTest(usgTest)
        repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.CASH)
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun testDraft(pricePaise: Long = 1000_00L) = EntryTestDraft(
        testId = usgTest.id,
        testName = usgTest.name,
        category = usgTest.category,
        level = usgTest.level,
        department = usgTest.department,
        catalogPricePaise = usgTest.defaultPricePaise,
        entryPricePaise = pricePaise
    )

    private fun entryReq(
        entryDate: String,
        patientName: String,
        doctorId: String,
        payNow: Boolean,
        pricePaise: Long = 1000_00L
    ) = EntrySaveRequest(
        entryDate = entryDate,
        patientName = patientName,
        patientAge = 35,
        patientGender = Gender.MALE,
        patientMobile = "",
        doctorId = doctorId,
        tests = listOf(testDraft(pricePaise)),
        discountPaise = 0L,
        manualOverrideType = CommissionRateType.NONE,
        manualOverrideValue = 0L,
        payCommissionNow = payNow,
        autoPayMethod = PaymentMethod.CASH
    )

    @Test
    fun `money utils formats pending and overpaid labels without negative prefix`() {
        assertEquals("Pending ₹250", MoneyUtils.formatPendingOrOverpaid(250_00L, compact = true))
        assertEquals("Pending ₹250", MoneyUtils.formatPendingOrOverpaid(250_00L, compact = false))
        assertEquals("Overpaid ₹150", MoneyUtils.formatPendingOrOverpaid(-150_00L, compact = true))
        assertEquals("Overpaid / Advance ₹150", MoneyUtils.formatPendingOrOverpaid(-150_00L, compact = false))
        assertEquals("₹0", MoneyUtils.formatBalanceCell(0L, compact = true))
        assertEquals("Overpaid ₹75", MoneyUtils.formatBalanceCell(-75_00L, compact = true))
        assertFalse(MoneyUtils.formatPendingOrOverpaid(-150_00L, compact = false).contains("-₹"))
    }

    @Test
    fun `reversePayment preserves AUTO source and patient ledger excludes manual payments from entry row paid`() = runTest {
        val saved = repo.savePatientEntry(
            entryReq(
                entryDate = "2026-11-10",
                patientName = "Rohan Das",
                doctorId = docA.id,
                payNow = true,
                pricePaise = 1000_00L
            )
        )

        val entryId = saved.entry.id
        val autoPayment = repo.paymentsFlow.first().single { it.entryId == entryId && it.source == PaymentSource.AUTO }

        // Reverse the AUTO payment -> reversal must keep source = AUTO
        val reversal = repo.reversePayment(autoPayment.id, "2026-11-11", "Entered wrong method")
        assertEquals(PaymentSource.AUTO, reversal.source)
        assertTrue(reversal.isReversal)

        // Add a general manual payment not linked to entry (opening 200 + comm 500 = 700 pending, paying 600)
        repo.recordPayment(
            doctorId = docA.id,
            paymentDate = "2026-11-12",
            amountPaise = 600_00L,
            method = PaymentMethod.UPI,
            reference = "UTR-MANUAL-1",
            notes = "Manual settlement"
        )

        val entries = repo.entriesFlow.first()
        val payments = repo.paymentsFlow.first()
        val ledger = PatientLedgerPlanner.buildDoctorLedger(
            doctor = docA,
            allEntries = entries,
            allPayments = payments
        )

        assertEquals(1, ledger.rows.size)
        val row = ledger.rows.single()
        assertEquals(500_00L, row.commissionPaise)
        // Net AUTO payment for entry after reversal = 0
        assertEquals(0L, row.paidAutoPaise)
        assertEquals(500_00L, row.balancePaise)
        assertTrue(row.isMismatch)

        // General manual payment appears separately
        assertEquals(1, ledger.generalManualPayments.size)
        assertEquals(600_00L, ledger.generalManualPaidPaise)
        assertTrue(ledger.deletedEntryPayments.isEmpty())

        // Opening(200) + Commission(500) - NetPaid(0 + 600) = 100
        assertEquals(100_00L, ledger.overallPendingPaise)
        val balanceSummary = repo.doctorBalancesFlow.first().single { it.doctor.id == docA.id }
        assertEquals(balanceSummary.pendingPaise, ledger.overallPendingPaise)
    }

    @Test
    fun `deleted entry payment is flagged orphan and resolved atomically by Check Ledger while preserving entries`() = runTest {
        val e1 = repo.savePatientEntry(
            entryReq(
                entryDate = "2026-11-05",
                patientName = "Sita Verma",
                doctorId = docA.id,
                payNow = true,
                pricePaise = 1000_00L
            )
        ).entry.id

        // Entry 2 saved WITHOUT auto-pay -> underpaid mismatch (paid=0, comm=400)
        val e2 = repo.savePatientEntry(
            entryReq(
                entryDate = "2026-11-06",
                patientName = "Mohan Lal",
                doctorId = docA.id,
                payNow = false,
                pricePaise = 800_00L
            )
        ).entry.id

        // Simulate an orphan payment whose entry was deleted before orphan reversal rule
        val orphanPayment = PaymentEntity(
            id = "orphan-pay-1",
            doctorId = docB.id,
            paymentDate = "2026-11-07",
            amountPaise = 350_00L,
            method = PaymentMethod.CASH,
            reference = "AUTO #99 Deleted Patient",
            notes = "Auto-paid on entry save (#99 Deleted Patient)",
            entryId = "missing-entry-99",
            source = PaymentSource.AUTO
        )
        db.paymentDao().insert(orphanPayment)

        // Create same-day duplicate entries for docB
        repo.savePatientEntry(
            entryReq(
                entryDate = "2026-11-08",
                patientName = "Geeta Rani",
                doctorId = docB.id,
                payNow = false,
                pricePaise = 1000_00L
            )
        )
        repo.savePatientEntry(
            entryReq(
                entryDate = "2026-11-08",
                patientName = "Geeta Rani",
                doctorId = docB.id,
                payNow = false,
                pricePaise = 1000_00L
            )
        )

        // Create an overpaid doctor docC (opening 0, 0 entries, paid 250 via direct ledger row)
        val docC = DoctorEntity(
            id = "doc-c",
            name = "Dr. Meera Kapoor",
            clinic = "Care Hub",
            openingBalancePaise = 0L
        )
        repo.saveDoctor(docC)
        db.paymentDao().insert(
            PaymentEntity(
                id = "adv-doc-c",
                doctorId = docC.id,
                paymentDate = "2026-11-09",
                amountPaise = 250_00L,
                method = PaymentMethod.UPI,
                reference = "ADV-MEERA",
                notes = "Advance"
            )
        )

        // Lock month 2026-10 with a mismatched entry to verify locked months are skipped
        val lockedEntry = repo.savePatientEntry(
            entryReq(
                entryDate = "2026-10-15",
                patientName = "Locked Patient",
                doctorId = docA.id,
                payNow = false,
                pricePaise = 600_00L
            )
        ).entry.id
        repo.lockMonth("2026-10")

        val reportBefore = PatientLedgerPlanner.scanLedgerHealth(
            doctors = repo.doctorsFlow.first(),
            allEntries = repo.entriesFlow.first(),
            allPayments = repo.paymentsFlow.first(),
            balances = repo.doctorBalancesFlow.first(),
            lockedMonthKeys = repo.lockedMonthsFlow.first().mapTo(HashSet()) { it.monthKey },
            preferredAutoPayMethod = PaymentMethod.CASH
        )

        // Verify detections: e2 mismatch, lockedEntry mismatch (locked), orphanPayment, docC overpaid (-250), and duplicate group
        assertTrue(reportBefore.mismatchedEntries.any { it.entryId == e2 && it.isFixable })
        assertTrue(reportBefore.mismatchedEntries.any { it.entryId == lockedEntry && it.isMonthLocked && !it.isFixable })
        assertEquals(1, reportBefore.orphanPayments.size)
        val detectedOrphan = reportBefore.orphanPayments.single()
        assertEquals(99, detectedOrphan.parsedSerialNo)
        assertEquals("Deleted Patient", detectedOrphan.parsedPatientName)
        assertTrue(reportBefore.overpaidDoctors.any { it.doctor.id == docC.id && it.pendingPaise == -250_00L })
        assertTrue(reportBefore.duplicateEntryGroups.isNotEmpty())

        // Execute atomic fix for e2, lockedEntry (must skip), and orphanPayment
        val originalEntryCount = repo.entriesFlow.first().size
        val result = repo.fixLedgerItemsAtomic(
            listOf(
                LedgerFixRequest.FixEntryMismatch(e2, 400_00L, 0L),
                LedgerFixRequest.FixEntryMismatch(lockedEntry, 300_00L, 0L),
                LedgerFixRequest.ReverseOrphanPayment(orphanPayment.id)
            )
        )

        assertEquals(2, result.fixedCount)
        assertEquals(1, result.skippedLockedCount)
        assertEquals(originalEntryCount, repo.entriesFlow.first().size)

        // AuditAction.LEDGER_FIX should be recorded
        val auditLogs = repo.auditLogsFlow.first()
        assertTrue(auditLogs.any { it.action == AuditAction.LEDGER_FIX })

        // Re-scan: e2 mismatch and orphanPayment are gone; lockedEntry remains locked
        val reportAfter = PatientLedgerPlanner.scanLedgerHealth(
            doctors = repo.doctorsFlow.first(),
            allEntries = repo.entriesFlow.first(),
            allPayments = repo.paymentsFlow.first(),
            balances = repo.doctorBalancesFlow.first(),
            lockedMonthKeys = repo.lockedMonthsFlow.first().mapTo(HashSet()) { it.monthKey },
            preferredAutoPayMethod = PaymentMethod.CASH
        )
        assertFalse(reportAfter.mismatchedEntries.any { it.entryId == e2 })
        assertTrue(reportAfter.mismatchedEntries.any { it.entryId == lockedEntry })
        assertTrue(reportAfter.orphanPayments.isEmpty())

        // e1 remained untouched
        val e1Ledger = PatientLedgerPlanner.buildDoctorLedger(
            doctor = docA,
            allEntries = repo.entriesFlow.first(),
            allPayments = repo.paymentsFlow.first()
        ).rows.single { it.entryId == e1 }
        assertEquals(0L, e1Ledger.balancePaise)
    }

    @Test
    fun `doctor and all-doctors commission csv and pdf support 0 1 and 200 rows with account summary and payments in range`() = runTest {
        val docZero = DoctorEntity(
            id = "doc-zero",
            name = "Dr. Overpaid Zero",
            clinic = "Zero Clinic",
            openingBalancePaise = 0L
        )
        repo.saveDoctor(docZero)
        // Give docZero a manual payment so overallPending is negative (-250) even with 0 entries
        db.paymentDao().insert(
            PaymentEntity(
                id = "pay-zero-adv",
                doctorId = docZero.id,
                paymentDate = "2026-11-15",
                amountPaise = 250_00L,
                method = PaymentMethod.UPI,
                reference = "ADV-ZERO",
                notes = "Advance"
            )
        )

        // 0 entries case for docZero
        val entries0 = repo.entriesFlow.first()
        val payments0 = repo.paymentsFlow.first()
        val report0 = DoctorCommissionCalculator.buildDoctorCommissionReport(
            doctor = docZero,
            allEntries = entries0,
            allPayments = payments0,
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.ALL
        )
        assertEquals(-250_00L, report0.overallPendingPaise)
        val csv0 = CsvBackupManager.exportDoctorCommissionCsv(report0)
        assertTrue(csv0.contains("Account summary"))
        assertTrue(csv0.contains("Payments in range"))
        assertTrue(csv0.contains("ADV-ZERO"))
        assertTrue(csv0.contains("Overpaid"))
        assertFalse(csv0.contains("-₹"))

        val pdf0 = DoctorStatementPdfGenerator.generateDoctorCommissionPdf(context, report0)
        assertPdfValid(pdf0, expectedMinPages = 1)
        pdf0.delete()

        // Add 200 entries across docA and docB to test multi-page pagination with trailing Account Summary + Payments in range
        for (i in 1..200) {
            val targetDoc = if (i % 2 == 0) docA else docB
            val day = ((i - 1) % 28) + 1
            val dateIso = String.format("2026-11-%02d", day)
            repo.savePatientEntry(
                entryReq(
                    entryDate = dateIso,
                    patientName = "Patient Row $i",
                    doctorId = targetDoc.id,
                    payNow = (i % 5 == 0),
                    pricePaise = 1000_00L
                )
            )
        }
        // Extra manual payment in range
        repo.recordPayment(
            doctorId = docA.id,
            paymentDate = "2026-11-20",
            amountPaise = 1200_00L,
            method = PaymentMethod.BANK,
            reference = "NEFT-200",
            notes = "Bulk settlement"
        )

        val allDocs = repo.doctorsFlow.first()
        val allEntries = repo.entriesFlow.first()
        val allPayments = repo.paymentsFlow.first()

        // 1-row doctor commission report check
        val reportOneDay = DoctorCommissionCalculator.buildDoctorCommissionReport(
            doctor = docA,
            allEntries = allEntries.filter { it.entry.patientName == "Patient Row 2" },
            allPayments = allPayments,
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.ALL
        )
        assertEquals(1, reportOneDay.totalPatients)
        val pdfOne = DoctorStatementPdfGenerator.generateDoctorCommissionPdf(context, reportOneDay)
        assertPdfValid(pdfOne, expectedMinPages = 1)
        pdfOne.delete()

        // 100+ rows single-doctor report
        val reportMany = DoctorCommissionCalculator.buildDoctorCommissionReport(
            doctor = docA,
            allEntries = allEntries,
            allPayments = allPayments,
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.ALL
        )
        assertTrue(reportMany.totalPatients >= 100)
        assertTrue(reportMany.paymentsInRange.any { it.reference == "NEFT-200" })
        val pdfMany = DoctorStatementPdfGenerator.generateDoctorCommissionPdf(context, reportMany)
        assertPdfValid(pdfMany, expectedMinPages = 3)
        pdfMany.delete()

        // All Doctors statement (from DoctorCommissionScreen "All Doctors" mode)
        val allDocStatement = DoctorCommissionCalculator.buildAllDoctorsStatementReport(
            doctors = allDocs,
            allEntries = allEntries,
            allPayments = allPayments,
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.ALL
        )
        val allDocStatementPdf = DoctorStatementPdfGenerator.generateDoctorCommissionPdf(context, allDocStatement, groupByDoctor = true)
        assertPdfValid(allDocStatementPdf, expectedMinPages = 4)
        allDocStatementPdf.delete()

        // All Doctors Commission report (summary + detailed)
        val allDoctorsReport = DoctorCommissionCalculator.buildAllDoctorsCommissionReport(
            doctors = allDocs,
            allEntries = allEntries,
            allPayments = allPayments,
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.ALL,
            onlyWithEntriesInRange = false,
            sortOption = AllDoctorsSortOption.NAME_ASC,
            searchQuery = ""
        )
        val allDoctorsCsv = CsvBackupManager.exportAllDoctorsCommissionCsv(allDoctorsReport)
        assertTrue(allDoctorsCsv.contains("Sr. No."))
        assertTrue(allDoctorsCsv.contains("GRAND TOTAL"))
        assertTrue(allDoctorsCsv.contains("Account summary"))
        assertTrue(allDoctorsCsv.contains("Payments in range"))
        assertTrue(allDoctorsCsv.contains("Overpaid 250"))

        val allSummaryPdf = AllDoctorsPdfGenerator.generateAllDoctorsSummaryPdf(context, allDoctorsReport)
        assertPdfValid(allSummaryPdf, expectedMinPages = 1)
        allSummaryPdf.delete()

        val allDetailedPdf = AllDoctorsPdfGenerator.generateAllDoctorsDetailedPdf(context, allDoctorsReport)
        assertPdfValid(allDetailedPdf, expectedMinPages = 4)
        allDetailedPdf.delete()
    }

    private fun assertPdfValid(file: File, expectedMinPages: Int) {
        assertTrue("PDF file should exist: ${file.absolutePath}", file.exists())
        assertTrue("PDF file should not be empty", file.length() > 100L)
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        pfd.use {
            val renderer = PdfRenderer(it)
            try {
                assertTrue(
                    "Expected at least $expectedMinPages page(s), got ${renderer.pageCount}",
                    renderer.pageCount >= expectedMinPages
                )
            } finally {
                renderer.close()
            }
        }
    }
}
