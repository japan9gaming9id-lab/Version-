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
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.data.repository.DoctorBalanceSummary
import com.example.domain.AllDoctorsSortOption
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.MoneyUtils
import com.example.domain.PatientLedgerPlanner
import com.example.pdf.DoctorStatementPdfGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PatientLedgerPureUnitTest {

    private val docA = DoctorEntity(
        id = "doc-a",
        name = "Dr. Ananya Rao",
        clinic = "City Clinic",
        openingBalancePaise = 200_00L,
        defaultCommissionType = CommissionRateType.PERCENT,
        defaultCommissionValue = 50L
    )

    private val docB = DoctorEntity(
        id = "doc-b",
        name = "Dr. Vikram Joshi",
        clinic = "North Care",
        openingBalancePaise = 0L,
        defaultCommissionType = CommissionRateType.PERCENT,
        defaultCommissionValue = 50L
    )

    private fun makeEntry(
        id: String,
        date: String,
        serial: Int,
        patientName: String,
        doctor: DoctorEntity,
        pricePaise: Long = 1000_00L,
        commissionPaise: Long = 500_00L
    ): PatientEntryWithDetails {
        val entry = PatientEntryEntity(
            id = id,
            entryDate = date,
            serialNo = serial,
            patientName = patientName,
            doctorId = doctor.id,
            doctorNameSnapshot = doctor.name,
            totalOriginalPricePaise = pricePaise,
            discountPaise = 0L,
            finalCollectedPaise = pricePaise,
            totalCommissionPaise = commissionPaise
        )
        val test = EntryTestEntity(
            id = "${id}_t1",
            entryId = id,
            testId = "usg-1",
            testNameSnapshot = "USG Whole Abdomen",
            categorySnapshot = "Ultrasound",
            levelSnapshot = TestLevel.NORMAL,
            departmentSnapshot = TestDepartment.USG,
            catalogPricePaise = pricePaise,
            entryPricePaise = pricePaise
        )
        val comm = EntryCommissionEntity(
            id = "${id}_c1",
            entryId = id,
            entryTestId = test.id,
            doctorId = doctor.id,
            sourceRule = CommissionRuleSource.DOCTOR_DEFAULT,
            rateType = CommissionRateType.PERCENT,
            rateValue = 5000L,
            basePricePaise = pricePaise,
            commissionPaise = commissionPaise
        )
        return PatientEntryWithDetails(entry = entry, tests = listOf(test), commissions = listOf(comm))
    }

    @Test
    fun `overpaid formatting replaces negative sign with Overpaid or Advance everywhere`() {
        assertEquals("Pending ₹250", MoneyUtils.formatPendingOrOverpaid(250_00L, compact = true))
        assertEquals("Overpaid ₹150", MoneyUtils.formatPendingOrOverpaid(-150_00L, compact = true))
        assertEquals("Overpaid / Advance ₹150", MoneyUtils.formatPendingOrOverpaid(-150_00L, compact = false))
        assertEquals("₹0", MoneyUtils.formatBalanceCell(0L, compact = true))
        assertEquals("Overpaid ₹75", MoneyUtils.formatBalanceCell(-75_00L, compact = true))
        assertFalse(MoneyUtils.formatPendingOrOverpaid(-150_00L, compact = false).contains("-₹"))
    }

    @Test
    fun `patient wise ledger separates auto entry payments general manual payments and deleted entry payments`() {
        val e1 = makeEntry("e1", "2026-11-10", 1, "Rohan Das", docA, 1000_00L, 500_00L)
        val e2 = makeEntry("e2", "2026-11-11", 2, "Sita Verma", docA, 800_00L, 400_00L)
        val e3 = makeEntry("e3", "2026-10-15", 1, "Locked Patient", docA, 600_00L, 300_00L)

        // Cancelled AUTO + AUTO REVERSAL on e1 -> net auto = 0 -> e1 is unpaid (no active AUTO)
        val pAuto1 = PaymentEntity(
            id = "p-auto-1",
            doctorId = docA.id,
            paymentDate = "2026-11-10",
            amountPaise = 500_00L,
            method = PaymentMethod.CASH,
            reference = "AUTO #1 Rohan Das",
            entryId = "e1",
            source = PaymentSource.AUTO
        )
        val pAutoRev1 = PaymentEntity(
            id = "p-rev-1",
            doctorId = docA.id,
            paymentDate = "2026-11-10",
            amountPaise = -500_00L,
            method = PaymentMethod.CASH,
            reference = "REV-AUTO #1 Rohan Das",
            isReversal = true,
            reversedPaymentId = "p-auto-1",
            entryId = "e1",
            source = PaymentSource.AUTO
        )
        // Active AUTO on e2 -> settled (even if historic amount differs, PART 3 treats active AUTO as settled)
        val pAuto2 = PaymentEntity(
            id = "p-auto-2",
            doctorId = docA.id,
            paymentDate = "2026-11-11",
            amountPaise = 400_00L,
            method = PaymentMethod.CASH,
            reference = "AUTO #2 Sita Verma",
            entryId = "e2",
            source = PaymentSource.AUTO
        )
        // Manual payment + reversal + undo (add-only net = 600) + extra 100
        val pManualGeneral = PaymentEntity(
            id = "p-man-1",
            doctorId = docA.id,
            paymentDate = "2026-11-12",
            amountPaise = 600_00L,
            method = PaymentMethod.UPI,
            reference = "UTR-MANUAL-1",
            entryId = null,
            source = PaymentSource.MANUAL
        )
        val pManualRev = PaymentEntity(
            id = "p-man-rev-1",
            doctorId = docA.id,
            paymentDate = "2026-11-12",
            amountPaise = -600_00L,
            method = PaymentMethod.UPI,
            reference = "REV-UTR-MANUAL-1",
            isReversal = true,
            reversedPaymentId = "p-man-1",
            entryId = null,
            source = PaymentSource.MANUAL
        )
        val pManualUndo = PaymentEntity(
            id = "p-man-undo-1",
            doctorId = docA.id,
            paymentDate = "2026-11-13",
            amountPaise = 600_00L,
            method = PaymentMethod.UPI,
            reference = "UNDO-REV-UTR-MANUAL-1",
            isReversal = false,
            linkedPaymentId = "p-man-rev-1",
            entryId = null,
            source = PaymentSource.REVERSAL_UNDO
        )
        val pManualExtra = PaymentEntity(
            id = "p-man-2",
            doctorId = docA.id,
            paymentDate = "2026-11-14",
            amountPaise = 100_00L,
            method = PaymentMethod.CASH,
            reference = "CASH-MANUAL-2",
            entryId = null,
            source = PaymentSource.MANUAL
        )
        // Manual payment linked to a deleted entry appears in deletedEntryPayments
        val pDeletedManualOrphan = PaymentEntity(
            id = "p-orphan-man",
            doctorId = docA.id,
            paymentDate = "2026-11-08",
            amountPaise = 250_00L,
            method = PaymentMethod.CASH,
            reference = "MANUAL #99 Deleted Patient",
            notes = "Manual (#99 Deleted Patient)",
            entryId = "missing-99",
            source = PaymentSource.MANUAL
        )
        // AUTO payment linked to a deleted entry is excluded from manual pending & deletedEntryPayments
        val pDeletedAutoOrphan = PaymentEntity(
            id = "p-orphan-auto",
            doctorId = docA.id,
            paymentDate = "2026-11-08",
            amountPaise = 150_00L,
            method = PaymentMethod.CASH,
            reference = "AUTO #100 Deleted Auto",
            entryId = "missing-100",
            source = PaymentSource.AUTO
        )

        val ledger = PatientLedgerPlanner.buildDoctorLedger(
            doctor = docA,
            allEntries = listOf(e1, e2, e3),
            allPayments = listOf(
                pAuto1, pAutoRev1, pAuto2,
                pManualGeneral, pManualRev, pManualUndo, pManualExtra,
                pDeletedManualOrphan, pDeletedAutoOrphan
            ),
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            lockedMonthKeys = setOf("2026-10")
        )

        // Only Nov entries in filtered rows, ordered chronologically by date + serial
        assertEquals(2, ledger.rows.size)
        assertEquals("Rohan Das", ledger.rows[0].patientName)
        assertEquals(0L, ledger.rows[0].paidAutoPaise)
        assertEquals(500_00L, ledger.rows[0].balancePaise)
        assertFalse(ledger.rows[0].isMismatch)

        assertEquals("Sita Verma", ledger.rows[1].patientName)
        assertEquals(400_00L, ledger.rows[1].paidAutoPaise)
        assertEquals(0L, ledger.rows[1].balancePaise)
        assertFalse(ledger.rows[1].isMismatch)

        assertEquals(4, ledger.generalManualPayments.size)
        assertEquals(700_00L, ledger.generalManualPaidPaise)
        assertEquals(1, ledger.deletedEntryPayments.size)
        assertEquals("p-orphan-man", ledger.deletedEntryPayments.single().id)
        assertEquals(250_00L, ledger.deletedEntryPaidPaise)

        // PART 3 Pending: Opening(200) + UnsettledComm(e1=500 + e3=300 = 800) - NetManualPaid(700 + 250 = 950) = 50
        assertEquals(50_00L, ledger.overallPendingPaise)
    }

    @Test
    fun `scanLedgerHealth ignores AUTO mismatches and AUTO orphans and detects manual orphans overpaid and duplicates`() {
        val e1 = makeEntry("e1", "2026-11-05", 1, "Mohan Lal", docA, 800_00L, 400_00L) // no AUTO -> not a mismatch
        val eLocked = makeEntry("e-lock", "2026-10-15", 1, "Locked Patient", docA, 600_00L, 300_00L)
        val dup1 = makeEntry("d1", "2026-11-08", 1, "Geeta Rani", docB, 1000_00L, 500_00L)
        val dup2 = makeEntry("d2", "2026-11-08", 2, "Geeta Rani", docB, 1000_00L, 500_00L)

        val autoOrphan = PaymentEntity(
            id = "p-orphan-auto",
            doctorId = docB.id,
            paymentDate = "2026-11-07",
            amountPaise = 200_00L,
            method = PaymentMethod.CASH,
            reference = "AUTO #98 Deleted Auto",
            entryId = "missing-98",
            source = PaymentSource.AUTO
        )
        val manualOrphan = PaymentEntity(
            id = "p-orphan-manual",
            doctorId = docB.id,
            paymentDate = "2026-11-07",
            amountPaise = 350_00L,
            method = PaymentMethod.CASH,
            reference = "MANUAL #99 Deleted Patient",
            notes = "Manual on entry (#99 Deleted Patient)",
            entryId = "missing-99",
            source = PaymentSource.MANUAL
        )

        val balances = listOf(
            DoctorBalanceSummary(docA, 1400_00L, 700_00L, 0L, 900_00L, 2),
            DoctorBalanceSummary(docB, 0L, 0L, 250_00L, -250_00L, 0)
        )

        val report = PatientLedgerPlanner.scanLedgerHealth(
            doctors = listOf(docA, docB),
            allEntries = listOf(e1, eLocked, dup1, dup2),
            allPayments = listOf(autoOrphan, manualOrphan),
            balances = balances,
            lockedMonthKeys = setOf("2026-10"),
            preferredAutoPayMethod = PaymentMethod.CASH
        )

        assertTrue(report.mismatchedEntries.isEmpty())

        assertEquals(1, report.orphanPayments.size)
        val detectedOrphan = report.orphanPayments.single()
        assertEquals("p-orphan-manual", detectedOrphan.payment.id)
        assertEquals(99, detectedOrphan.parsedSerialNo)
        assertEquals("Deleted Patient", detectedOrphan.parsedPatientName)
        assertTrue(detectedOrphan.isFixable)

        assertEquals(1, report.overpaidDoctors.size)
        assertEquals(docB.id, report.overpaidDoctors.single().doctor.id)
        assertEquals(1, report.duplicateEntryGroups.size)
    }

    @Test
    fun `csv exports and pagination support 0 1 and 200 rows with account summary and without payments in range`() {
        val docZero = DoctorEntity(id = "doc-z", name = "Dr. Zero", clinic = "Clinic Z")
        val pAdv = PaymentEntity(
            id = "p-adv",
            doctorId = docZero.id,
            paymentDate = "2026-11-15",
            amountPaise = 250_00L,
            method = PaymentMethod.UPI,
            reference = "ADV-ZERO"
        )
        val report0 = DoctorCommissionCalculator.buildDoctorCommissionReport(
            doctor = docZero,
            allEntries = emptyList(),
            allPayments = listOf(pAdv),
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.ALL
        )
        assertEquals(-250_00L, report0.overallPendingPaise)
        val csv0 = CsvBackupManager.exportDoctorCommissionCsv(report0)
        assertTrue(csv0.contains("Account summary"))
        assertFalse(csv0.contains("Payments in range"))
        assertFalse(csv0.contains("ADV-ZERO"))
        assertTrue(csv0.contains("Overpaid"))
        assertFalse(csv0.contains("-₹"))

        val entries200 = (1..200).map { i ->
            val doc = if (i % 2 == 0) docA else docB
            val day = ((i - 1) % 28) + 1
            makeEntry("e-$i", String.format("2026-11-%02d", day), i, "Patient $i", doc)
        }
        val paymentInRange = PaymentEntity(
            id = "p-bulk",
            doctorId = docA.id,
            paymentDate = "2026-11-20",
            amountPaise = 1200_00L,
            method = PaymentMethod.BANK,
            reference = "NEFT-200"
        )

        val report200 = DoctorCommissionCalculator.buildDoctorCommissionReport(
            doctor = docA,
            allEntries = entries200,
            allPayments = listOf(paymentInRange),
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.ALL
        )
        assertEquals(100, report200.totalPatients)
        assertEquals(1, report200.paymentsInRange.size)
        // 100 entries * 500 commission = 50000; opening = 200; paid = 1200 -> 49000
        assertEquals(50200_00L - 1200_00L, report200.accountSummary.overallPendingPaise)

        val csv200 = CsvBackupManager.exportDoctorCommissionCsv(report200)
        assertTrue(csv200.contains("Sr. No."))
        assertTrue(csv200.contains("GRAND TOTAL"))
        assertTrue(csv200.contains("Account summary"))
        assertFalse(csv200.contains("Payments in range"))
        assertFalse(csv200.contains("NEFT-200"))

        val allReport = DoctorCommissionCalculator.buildAllDoctorsCommissionReport(
            doctors = listOf(docA, docB, docZero),
            allEntries = entries200,
            allPayments = listOf(pAdv, paymentInRange),
            fromDate = "2026-11-01",
            toDate = "2026-11-30",
            departmentFilter = DepartmentFilter.ALL,
            onlyWithEntriesInRange = false,
            sortOption = AllDoctorsSortOption.NAME_ASC,
            searchQuery = ""
        )
        val allCsv = CsvBackupManager.exportAllDoctorsCommissionCsv(allReport)
        assertTrue(allCsv.contains("Sr. No."))
        assertTrue(allCsv.contains("GRAND TOTAL"))
        assertTrue(allCsv.contains("Account summary"))
        assertFalse(allCsv.contains("Payments in range"))
        assertTrue(allCsv.contains("Overpaid 250"))

        // Verify sectioned pagination handles 200 items cleanly without orphaned total
        val pages200 = DoctorStatementPdfGenerator.paginateByHeight(
            items = entries200,
            heightOf = { 24f }
        )
        assertTrue(pages200.size >= 8)
        assertEquals("Page ${pages200.size} of ${pages200.size}", pages200.last().pageFooterLabel())
    }
}
