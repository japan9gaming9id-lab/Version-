package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.AuditAction
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionSource
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.data.repository.EntrySaveRequest
import com.example.data.repository.EntryTestDraft
import com.example.data.repository.LabRepository
import com.example.data.repository.MonthLockedException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class Part1To3LedgerWorkflowRobolectricTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: LabRepository
    private lateinit var doc: DoctorEntity
    private lateinit var usgTest: TestCatalogEntity
    private lateinit var cbcTest: TestCatalogEntity
    private lateinit var lftTest: TestCatalogEntity

    @Before
    fun setup() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = LabRepository(db)

        doc = DoctorEntity(
            id = "doc-p13",
            name = "Dr. Sen",
            openingBalancePaise = 100_00L,
            defaultCommissionType = CommissionRateType.PERCENT,
            defaultCommissionValue = 5000L // 50%
        )
        repo.saveDoctor(doc)

        usgTest = TestCatalogEntity(
            id = "t-usg",
            name = "USG Abdomen",
            category = "Ultrasound",
            department = TestDepartment.USG,
            level = TestLevel.NORMAL,
            defaultPricePaise = 1000_00L
        )
        cbcTest = TestCatalogEntity(
            id = "t-cbc",
            name = "CBC",
            category = "Pathology",
            department = TestDepartment.PATHOLOGY,
            level = TestLevel.NORMAL,
            defaultPricePaise = 500_00L
        )
        lftTest = TestCatalogEntity(
            id = "t-lft",
            name = "LFT",
            category = "Pathology",
            department = TestDepartment.PATHOLOGY,
            level = TestLevel.NORMAL,
            defaultPricePaise = 600_00L
        )
        repo.saveTest(usgTest)
        repo.saveTest(cbcTest)
        repo.saveTest(lftTest)
        repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.CASH)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `edit entry recalculates AUTO and MANUAL percent keeps MANUAL rupees validates max and toggles AUTO payment`() = runTest {
        val initial = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-12-01",
                patientName = "Anil Kumar",
                patientAge = 40,
                patientGender = Gender.MALE,
                patientMobile = "9876543210",
                doctorId = doc.id,
                tests = listOf(
                    // AUTO: 50% of 1000 = 500
                    EntryTestDraft(
                        testId = usgTest.id,
                        testName = usgTest.name,
                        category = usgTest.category,
                        level = usgTest.level,
                        department = usgTest.department,
                        catalogPricePaise = 1000_00L,
                        entryPricePaise = 1000_00L
                    ),
                    // MANUAL FIXED: 100 on 500
                    EntryTestDraft(
                        testId = cbcTest.id,
                        testName = cbcTest.name,
                        category = cbcTest.category,
                        level = cbcTest.level,
                        department = cbcTest.department,
                        catalogPricePaise = 500_00L,
                        entryPricePaise = 500_00L,
                        manualCommissionType = CommissionRateType.FIXED,
                        manualCommissionValue = 100_00L
                    ),
                    // MANUAL PERCENT: 25% of 600 = 150
                    EntryTestDraft(
                        testId = lftTest.id,
                        testName = lftTest.name,
                        category = lftTest.category,
                        level = lftTest.level,
                        department = lftTest.department,
                        catalogPricePaise = 600_00L,
                        entryPricePaise = 600_00L,
                        manualCommissionType = CommissionRateType.PERCENT,
                        manualCommissionValue = 2500L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = true
            )
        )
        val entryId = initial.details.entry.id
        assertEquals(1, initial.details.entry.serialNo)
        assertEquals(750_00L, initial.details.entry.totalCommissionPaise) // 500 + 100 + 150
        assertEquals(750_00L, initial.autoPaidPaise)

        // Edit prices: USG 1000 -> 800 (AUTO recalc -> 400), CBC 500 -> 400 (MANUAL FIXED keeps 100), LFT 600 -> 400 (MANUAL % recalc -> 100)
        val edited = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                existingEntryId = entryId,
                entryDate = "2026-12-01",
                patientName = "Anil Kumar",
                patientAge = 41,
                patientGender = Gender.MALE,
                patientMobile = "9876543210",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = usgTest.id,
                        testName = usgTest.name,
                        category = usgTest.category,
                        level = usgTest.level,
                        department = usgTest.department,
                        catalogPricePaise = 1000_00L,
                        entryPricePaise = 800_00L
                    ),
                    EntryTestDraft(
                        testId = cbcTest.id,
                        testName = cbcTest.name,
                        category = cbcTest.category,
                        level = cbcTest.level,
                        department = cbcTest.department,
                        catalogPricePaise = 500_00L,
                        entryPricePaise = 400_00L,
                        manualCommissionType = CommissionRateType.FIXED,
                        manualCommissionValue = 100_00L
                    ),
                    EntryTestDraft(
                        testId = lftTest.id,
                        testName = lftTest.name,
                        category = lftTest.category,
                        level = lftTest.level,
                        department = lftTest.department,
                        catalogPricePaise = 600_00L,
                        entryPricePaise = 400_00L,
                        manualCommissionType = CommissionRateType.PERCENT,
                        manualCommissionValue = 2500L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )
        assertEquals(1, edited.details.entry.serialNo) // serial preserved
        assertEquals(600_00L, edited.details.entry.totalCommissionPaise) // 400 + 100 + 100
        assertEquals(600_00L, edited.autoPaidPaise)
        assertEquals(CommissionSource.AUTO, edited.details.commissions[0].commissionSource)
        assertEquals(CommissionSource.MANUAL, edited.details.commissions[1].commissionSource)
        assertEquals(CommissionSource.MANUAL, edited.details.commissions[2].commissionSource)

        val autoRows = db.paymentDao().getByEntryId(entryId)
        assertEquals(1, autoRows.size)
        assertEquals(600_00L, autoRows.single().amountPaise)

        val editLog = db.auditLogDao().getAll().first { it.action == AuditAction.ENTRY_EDIT && it.entityId == entryId }
        val snap = JSONObject(editLog.snapshotJson)
        assertEquals(750_00L, snap.getLong("oldTotalCommissionPaise"))
        assertEquals(600_00L, snap.getLong("newTotalCommissionPaise"))

        // Manual commission exceeding price must fail validation
        var exceedsBlocked = false
        try {
            repo.savePatientEntryWithResult(
                EntrySaveRequest(
                    existingEntryId = entryId,
                    entryDate = "2026-12-01",
                    patientName = "Anil Kumar",
                    patientAge = 41,
                    patientGender = Gender.MALE,
                    patientMobile = "9876543210",
                    doctorId = doc.id,
                    tests = listOf(
                        EntryTestDraft(
                            testId = cbcTest.id,
                            testName = cbcTest.name,
                            category = cbcTest.category,
                            level = cbcTest.level,
                            department = cbcTest.department,
                            catalogPricePaise = 500_00L,
                            entryPricePaise = 80_00L,
                            manualCommissionType = CommissionRateType.FIXED,
                            manualCommissionValue = 100_00L
                        )
                    ),
                    discountPaise = 0L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L
                )
            )
        } catch (_: IllegalArgumentException) {
            exceedsBlocked = true
        }
        assertTrue(exceedsBlocked)

        // Turning Pay commission now OFF during edit removes the AUTO payment and adds commission to pending
        repo.savePatientEntryWithResult(
            EntrySaveRequest(
                existingEntryId = entryId,
                entryDate = "2026-12-01",
                patientName = "Anil Kumar",
                patientAge = 41,
                patientGender = Gender.MALE,
                patientMobile = "9876543210",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = usgTest.id,
                        testName = usgTest.name,
                        category = usgTest.category,
                        level = usgTest.level,
                        department = usgTest.department,
                        catalogPricePaise = 1000_00L,
                        entryPricePaise = 800_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = false
            )
        )
        assertTrue(db.paymentDao().getByEntryId(entryId).isEmpty())
        assertEquals(500_00L, repo.getDoctorPendingPaise(doc.id)) // 100 opening + 400 unpaid entry
    }

    @Test
    fun `normalize auto payments fixes mismatches deduplicates removes cancelled pairs and orphans and skips locked months`() = runTest {
        // 1. Entry with mismatched AUTO (comm 500, AUTO row 300)
        val eMismatch = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-11-05",
                patientName = "Mismatch Patient",
                patientAge = 30,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = usgTest.id,
                        testName = usgTest.name,
                        category = usgTest.category,
                        level = usgTest.level,
                        department = usgTest.department,
                        catalogPricePaise = 1000_00L,
                        entryPricePaise = 1000_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = false
            )
        ).details.entry
        db.paymentDao().insert(
            PaymentEntity(
                id = "auto-mismatch",
                doctorId = doc.id,
                paymentDate = "2026-11-05",
                amountPaise = 300_00L,
                method = PaymentMethod.CASH,
                reference = "AUTO #1 Mismatch Patient",
                entryId = eMismatch.id,
                source = PaymentSource.AUTO
            )
        )

        // 2. Entry with 2 duplicate AUTO rows -> deduplicates to 1 matching comm (500)
        val eDupAuto = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-11-06",
                patientName = "Dup Auto Patient",
                patientAge = 35,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = usgTest.id,
                        testName = usgTest.name,
                        category = usgTest.category,
                        level = usgTest.level,
                        department = usgTest.department,
                        catalogPricePaise = 1000_00L,
                        entryPricePaise = 1000_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = false
            )
        ).details.entry
        db.paymentDao().upsertAll(
            listOf(
                PaymentEntity(
                    id = "auto-dup-1",
                    doctorId = doc.id,
                    paymentDate = "2026-11-06",
                    amountPaise = 300_00L,
                    method = PaymentMethod.CASH,
                    reference = "AUTO #1 Dup Auto Patient",
                    entryId = eDupAuto.id,
                    source = PaymentSource.AUTO,
                    createdAt = 1000L
                ),
                PaymentEntity(
                    id = "auto-dup-2",
                    doctorId = doc.id,
                    paymentDate = "2026-11-06",
                    amountPaise = 200_00L,
                    method = PaymentMethod.CASH,
                    reference = "AUTO #1 Dup Auto Patient (added)",
                    entryId = eDupAuto.id,
                    source = PaymentSource.AUTO,
                    createdAt = 2000L
                )
            )
        )

        // 3. Entry with cancelled AUTO (+500) + old AUTO REVERSAL (-500) -> cleaned so entry becomes unpaid
        val eCancelled = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-11-07",
                patientName = "Cancelled Auto",
                patientAge = 28,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = usgTest.id,
                        testName = usgTest.name,
                        category = usgTest.category,
                        level = usgTest.level,
                        department = usgTest.department,
                        catalogPricePaise = 1000_00L,
                        entryPricePaise = 1000_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = false
            )
        ).details.entry
        db.paymentDao().upsertAll(
            listOf(
                PaymentEntity(
                    id = "auto-can-1",
                    doctorId = doc.id,
                    paymentDate = "2026-11-07",
                    amountPaise = 500_00L,
                    method = PaymentMethod.CASH,
                    reference = "AUTO #1 Cancelled Auto",
                    entryId = eCancelled.id,
                    source = PaymentSource.AUTO
                ),
                PaymentEntity(
                    id = "auto-can-rev",
                    doctorId = doc.id,
                    paymentDate = "2026-11-07",
                    amountPaise = -500_00L,
                    method = PaymentMethod.CASH,
                    reference = "AUTO REVERSAL #1",
                    isReversal = true,
                    reversedPaymentId = "auto-can-1",
                    entryId = eCancelled.id,
                    source = PaymentSource.AUTO
                )
            )
        )

        // 4. Orphan AUTO + old standalone AUTO REVERSAL (must be removed)
        db.paymentDao().upsertAll(
            listOf(
                PaymentEntity(
                    id = "orphan-auto-row",
                    doctorId = doc.id,
                    paymentDate = "2026-11-08",
                    amountPaise = 400_00L,
                    method = PaymentMethod.CASH,
                    reference = "AUTO #99 Deleted",
                    entryId = "missing-99",
                    source = PaymentSource.AUTO
                ),
                PaymentEntity(
                    id = "orphan-auto-rev",
                    doctorId = doc.id,
                    paymentDate = "2026-11-08",
                    amountPaise = -400_00L,
                    method = PaymentMethod.CASH,
                    reference = "AUTO REVERSAL #99",
                    isReversal = true,
                    reversedPaymentId = "orphan-auto-row",
                    entryId = "missing-99",
                    source = PaymentSource.AUTO
                )
            )
        )

        // 5. General manual payment (50) -> stays untouched!
        repo.recordPayment(doc.id, "2026-11-09", 50_00L, PaymentMethod.CASH, "MAN-KEEP", "")

        // 6. Locked month orphan AUTO -> must be skipped
        db.paymentDao().insert(
            PaymentEntity(
                id = "locked-auto-orphan",
                doctorId = doc.id,
                paymentDate = "2026-10-10",
                amountPaise = 250_00L,
                method = PaymentMethod.CASH,
                reference = "AUTO #5 Locked",
                entryId = "missing-locked",
                source = PaymentSource.AUTO
            )
        )
        repo.lockMonth("2026-10")

        // Pending before normalize:
        // opening(100) + unpaid(eCancelled=500) - manual(50) = 550 (eMismatch and eDupAuto already have active AUTO!)
        val preview = repo.getNormalizeAutoPaymentsPreview()
        assertEquals(2, preview.autoPaymentsToFixCount) // eMismatch + eDupAuto
        assertEquals(2, preview.orphanAutoToRemoveCount) // auto-can-1 + orphan-auto-row
        assertEquals(2, preview.oldAutoReversalsToRemoveCount) // auto-can-rev + orphan-auto-rev
        assertEquals(1, preview.lockedSkipped.size)
        assertEquals(550_00L, preview.totalPendingBeforePaise)
        assertEquals(550_00L, preview.totalPendingAfterPaise)

        val res = repo.normalizeAutoPaymentsAtomic()
        assertEquals(2, res.fixedCount)
        assertEquals(4, res.removedCount)
        assertEquals(1, res.skippedLockedCount)
        assertEquals(550_00L, res.updatedTotalPendingPaise)

        // Verify cleaned DB state
        val eMismatchPayments = db.paymentDao().getByEntryId(eMismatch.id)
        assertEquals(1, eMismatchPayments.size)
        assertEquals(500_00L, eMismatchPayments.single().amountPaise)

        val eDupPayments = db.paymentDao().getByEntryId(eDupAuto.id)
        assertEquals(1, eDupPayments.size)
        assertEquals(500_00L, eDupPayments.single().amountPaise)

        assertTrue(db.paymentDao().getByEntryId(eCancelled.id).isEmpty())
        assertTrue(db.paymentDao().getByEntryId("missing-99").isEmpty())
        // Locked orphan and manual payment remain untouched
        assertEquals(1, db.paymentDao().getByEntryId("missing-locked").size)
        assertTrue(db.paymentDao().getAll().any { it.reference == "MAN-KEEP" && it.amountPaise == 50_00L })

        assertTrue(db.auditLogDao().observeAll().first().any { it.action == AuditAction.AUTO_NORMALIZE })
    }

    @Test
    fun `locked month blocks undoReversal and deleteManualPayment and blocks AUTO delete`() = runTest {
        val autoEntry = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-11-12",
                patientName = "Auto Lock Test",
                patientAge = 25,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = usgTest.id,
                        testName = usgTest.name,
                        category = usgTest.category,
                        level = usgTest.level,
                        department = usgTest.department,
                        catalogPricePaise = 1000_00L,
                        entryPricePaise = 1000_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = true
            )
        )
        val autoId = autoEntry.autoPayment!!.id

        // deleteManualPayment rejects AUTO
        var autoDeleteBlocked = false
        try {
            repo.deleteManualPayment(autoId)
        } catch (_: IllegalArgumentException) {
            autoDeleteBlocked = true
        }
        assertTrue(autoDeleteBlocked)

        // Manual payment in Oct -> lock Oct -> delete & undo blocked
        val octPay = repo.recordPayment(doc.id, "2026-10-15", 80_00L, PaymentMethod.CASH, "OCT-1", "")
        val octRev = repo.reversePayment(octPay.id, "2026-10-16", "Error")
        repo.lockMonth("2026-10")

        var undoLockedBlocked = false
        try {
            repo.undoReversal(octRev.id, "2026-11-15")
        } catch (_: MonthLockedException) {
            undoLockedBlocked = true
        }
        assertTrue(undoLockedBlocked)

        var delLockedBlocked = false
        try {
            repo.deleteManualPayment(octPay.id)
        } catch (_: MonthLockedException) {
            delLockedBlocked = true
        }
        assertTrue(delLockedBlocked)

        // Unlock Oct -> hard-deleting octPay removes both octPay and octRev
        repo.unlockMonth("2026-10")
        val delRes = repo.deleteManualPayment(octPay.id)
        assertEquals(1, delRes.deletedLinkedCount)
        assertEquals(100_00L, delRes.updatedPendingPaise)
        assertFalse(db.paymentDao().getAll().any { it.id == octPay.id || it.id == octRev.id })
    }
}
