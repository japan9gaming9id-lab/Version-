package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.backup.CsvBackupManager
import com.example.backup.RestoreMode
import com.example.data.local.AppDatabase
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.model.TestLevel
import com.example.data.repository.EntrySaveRequest
import com.example.data.repository.EntryTestDraft
import com.example.data.repository.LabRepository
import com.example.data.repository.MonthLockedException
import com.example.data.repository.OverpaymentException
import com.example.security.PinHasher
import org.json.JSONObject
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LabDatabaseRobolectricTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: LabRepository
    private lateinit var backupManager: CsvBackupManager

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = LabRepository(db)
        backupManager = CsvBackupManager(db, repo)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `serial restarts daily and fills gaps in room transaction`() = runTest {
        val doc = DoctorEntity(id = "d1", name = "Dr. Verma")
        repo.saveDoctor(doc)
        val test = TestCatalogEntity(id = "t1", name = "USG Abdomen", defaultPricePaise = 1000_00L, level = TestLevel.NORMAL)
        repo.saveTest(test)

        fun req(date: String, name: String) = EntrySaveRequest(
            entryDate = date,
            patientName = name,
            patientAge = 30,
            patientGender = Gender.MALE,
            patientMobile = "",
            doctorId = doc.id,
            tests = listOf(EntryTestDraft(testId = test.id, testName = test.name, category = test.category, level = test.level, catalogPricePaise = test.defaultPricePaise, entryPricePaise = 1000_00L)),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L
        )

        val e1 = repo.savePatientEntry(req("2026-11-24", "Patient 1"))
        val e2 = repo.savePatientEntry(req("2026-11-24", "Patient 2"))
        val e3 = repo.savePatientEntry(req("2026-11-24", "Patient 3"))
        assertEquals(1, e1.entry.serialNo)
        assertEquals(2, e2.entry.serialNo)
        assertEquals(3, e3.entry.serialNo)

        // Delete serial 2 -> next on same day gets 2, then 4
        repo.deletePatientEntry(e2.entry.id)
        val eGap = repo.savePatientEntry(req("2026-11-24", "Patient Gap"))
        val eNext = repo.savePatientEntry(req("2026-11-24", "Patient Next"))
        assertEquals(2, eGap.entry.serialNo)
        assertEquals(4, eNext.entry.serialNo)

        // Different day restarts at 1
        val nextDay = repo.savePatientEntry(req("2026-11-25", "Patient Day 2"))
        assertEquals(1, nextDay.entry.serialNo)
    }

    @Test
    fun `month lock blocks entry add delete and payment`() = runTest {
        val doc = DoctorEntity(id = "d1", name = "Dr. Khan")
        repo.saveDoctor(doc)
        val entry = repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-10-15",
                patientName = "Asha",
                patientAge = 28,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(EntryTestDraft(testId = null, testName = "USG KUB", category = "Urology", level = TestLevel.NORMAL, catalogPricePaise = 800_00L, entryPricePaise = 800_00L)),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )

        repo.lockMonth("2026-10")

        var deleteBlocked = false
        try {
            repo.deletePatientEntry(entry.entry.id)
        } catch (_: MonthLockedException) {
            deleteBlocked = true
        }
        assertTrue(deleteBlocked)

        var paymentBlocked = false
        try {
            repo.recordPayment(doc.id, "2026-10-20", 100_00L, PaymentMethod.CASH, "", "")
        } catch (_: MonthLockedException) {
            paymentBlocked = true
        }
        assertTrue(paymentBlocked)

        repo.unlockMonth("2026-10")
        repo.deletePatientEntry(entry.entry.id)
        assertEquals(0, db.patientEntryDao().getAllEntries().size)
    }

    @Test
    fun `payment blocks overpayment and supports add-only reversal`() = runTest {
        val doc = DoctorEntity(id = "d1", name = "Dr. Mehta", openingBalancePaise = 100_00L)
        repo.saveDoctor(doc)
        repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-11-20",
                patientName = "Ravi",
                patientAge = 40,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(EntryTestDraft(testId = null, testName = "USG Pelvis", category = "Pelvis", level = TestLevel.NORMAL, catalogPricePaise = 800_00L, entryPricePaise = 800_00L)),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = false
            )
        )
        // Pending = 100 opening + 400 (50% of 800) = 500.00
        assertEquals(500_00L, repo.getDoctorPendingPaise(doc.id))

        var overBlocked = false
        try {
            repo.recordPayment(doc.id, "2026-11-21", 600_00L, PaymentMethod.UPI, "UTR1", "")
        } catch (_: OverpaymentException) {
            overBlocked = true
        }
        assertTrue(overBlocked)

        val pay = repo.recordPayment(doc.id, "2026-11-21", 300_00L, PaymentMethod.UPI, "UTR1", "")
        assertEquals(200_00L, repo.getDoctorPendingPaise(doc.id))

        repo.reversePayment(pay.id, "2026-11-22", "Wrong doctor")
        assertEquals(500_00L, repo.getDoctorPendingPaise(doc.id))
    }

    @Test
    fun `csv backup export validate safety backup and replace restore`() = runTest {
        val doc = DoctorEntity(id = "d1", name = "Dr. Rao")
        repo.saveDoctor(doc)
        val loadedCount = repo.replaceCatalogWithStandardTests()
        assertEquals(78, loadedCount)
        repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-11-24",
                patientName = "Sita",
                patientAge = 26,
                patientGender = Gender.FEMALE,
                patientMobile = "9999999999",
                doctorId = doc.id,
                tests = listOf(EntryTestDraft(testId = null, testName = "USG - W/A", category = "Ultrasound", level = TestLevel.NORMAL, catalogPricePaise = 800_00L, entryPricePaise = 800_00L)),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )

        val csv = backupManager.exportToCsv()
        val (counts, payload) = backupManager.parseAndValidate(csv)
        assertEquals(1, counts.doctorsCount)
        assertEquals(78, counts.testsCount)
        assertEquals(1, counts.entriesCount)

        // Wipe and restore
        var safetyWritten = false
        db.patientEntryDao().deleteAllEntries()
        assertEquals(0, db.patientEntryDao().getAllEntries().size)

        backupManager.restoreBackup(payload, RestoreMode.REPLACE_ALL) { safetyCsv ->
            assertTrue(safetyCsv.contains(CsvBackupManager.HEADER_VERSION))
            safetyWritten = true
        }
        assertTrue(safetyWritten)
        assertEquals(1, db.patientEntryDao().getAllEntries().size)
        assertEquals(78, db.testCatalogDao().getAll().size)

        // Replacing catalog again keeps historical patient entries and special rate cleanup intact
        val replacedAgain = repo.replaceCatalogWithStandardTests()
        assertEquals(78, replacedAgain)
        assertEquals(1, db.patientEntryDao().getAllEntries().size)
    }

    @Test
    fun `pbkdf2 pin and security answer verification`() {
        val hash = PinHasher.hashSecret("123456")
        assertTrue(PinHasher.verifySecret("123456", hash.saltBase64, hash.hashBase64))
        assertFalse(PinHasher.verifySecret("654321", hash.saltBase64, hash.hashBase64))
    }

    @Test
    fun `loadStandardDoctors merges 128 doctors idempotently with 50 percent default commission`() = runTest {
        val existingDoc = DoctorEntity(
            id = "existing-pk-bawna",
            name = "P.K Sarkar",
            phone = "9876543210",
            clinic = "Bawna",
            defaultCommissionType = CommissionRateType.NONE,
            defaultCommissionValue = 0L,
            openingBalancePaise = 150_00L,
            isActive = true
        )
        repo.saveDoctor(existingDoc)

        val first = repo.loadStandardDoctors()
        assertEquals(127, first.addedCount)
        assertEquals(1, first.skippedCount)

        val allDocs = db.doctorDao().getAll()
        assertEquals(128, allDocs.size)
        // Existing doctor kept intact without overwriting
        val kept = allDocs.first { it.id == "existing-pk-bawna" }
        assertEquals(CommissionRateType.NONE, kept.defaultCommissionType)
        assertEquals(150_00L, kept.openingBalancePaise)

        // Same name with different address inserted with 50% default
        val batrauliDoc = allDocs.first { it.name == "P.K Sarkar" && it.clinic == "Batrauli" }
        assertEquals(CommissionRateType.PERCENT, batrauliDoc.defaultCommissionType)
        assertEquals(5000L, batrauliDoc.defaultCommissionValue)

        // Second run inserts 0 and skips 128
        val second = repo.loadStandardDoctors()
        assertEquals(0, second.addedCount)
        assertEquals(128, second.skippedCount)

        // USG Level 2 entry for bulk-loaded doctor gives 50% commission (1100 on 2200)
        val entry = repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-11-24",
                patientName = "Meena",
                patientAge = 29,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = batrauliDoc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = null,
                        testName = "USG - LEVEL 2",
                        category = "Pregnancy",
                        level = TestLevel.LEVEL_2,
                        catalogPricePaise = 2200_00L,
                        entryPricePaise = 2200_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )
        assertEquals(1100_00L, entry.entry.totalCommissionPaise)
    }

    @Test
    fun `loader on empty db inserts 128 rows with non-empty name != clinic and observeAll returns 128 rows`() = runTest {
        assertEquals(0, db.doctorDao().getRawCount())

        val result = repo.loadStandardDoctors()
        assertEquals(128, result.addedCount)
        assertEquals(0, result.skippedCount)
        assertEquals(128, db.doctorDao().getRawCount())
        assertEquals(128, db.doctorDao().getActiveCount())

        val listRows = db.doctorDao().observeAll().first()
        assertEquals(128, listRows.size)
        listRows.forEach { doc ->
            assertTrue(doc.name.isNotBlank())
            assertTrue(doc.name != doc.clinic)
            assertTrue(doc.isActive)
        }
    }

    @Test
    fun `auto pay records payment on save leaves old pending untouched and rolls back on failure`() = runTest {
        // Doctor has existing opening balance of 250.00 that must stay pending
        val doc = DoctorEntity(id = "d_auto", name = "Dr. Sharma", openingBalancePaise = 250_00L)
        repo.saveDoctor(doc)
        repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.UPI)

        val saved = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-11-25",
                patientName = "Ramesh",
                patientAge = 35,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = null,
                        testName = "USG Abdomen",
                        category = "Ultrasound",
                        level = TestLevel.NORMAL,
                        catalogPricePaise = 1000_00L,
                        entryPricePaise = 1000_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )

        assertEquals(500_00L, saved.details.entry.totalCommissionPaise)
        assertEquals(500_00L, saved.autoPaidPaise)
        val payments = db.paymentDao().getByEntryId(saved.details.entry.id)
        assertEquals(1, payments.size)
        val p = payments[0]
        assertEquals(500_00L, p.amountPaise)
        assertEquals(PaymentMethod.UPI, p.method)
        assertEquals(PaymentSource.AUTO, p.source)
        assertEquals(saved.details.entry.id, p.entryId)
        assertEquals("AUTO #1 Ramesh", p.reference)
        assertFalse(p.isReversal)
        // Old pending (250) stays untouched
        assertEquals(250_00L, repo.getDoctorPendingPaise(doc.id))

        // Self / No Doctor creates no payment
        repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-11-25",
                patientName = "Self Patient",
                patientAge = 20,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = null,
                tests = listOf(
                    EntryTestDraft(
                        testId = null,
                        testName = "USG Pelvis",
                        category = "Ultrasound",
                        level = TestLevel.NORMAL,
                        catalogPricePaise = 800_00L,
                        entryPricePaise = 800_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )
        assertEquals(1, db.paymentDao().getAll().size)

        // Zero commission creates no payment
        repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-11-25",
                patientName = "Zero Comm",
                patientAge = 25,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = null,
                        testName = "Free Review",
                        category = "Ultrasound",
                        level = TestLevel.NORMAL,
                        catalogPricePaise = 0L,
                        entryPricePaise = 0L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )
        assertEquals(1, db.paymentDao().getAll().size)

        // Checkbox off creates no payment and adds to pending
        val uncheckedResult = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-11-25",
                patientName = "Unchecked Patient",
                patientAge = 40,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = null,
                        testName = "USG KUB",
                        category = "Ultrasound",
                        level = TestLevel.NORMAL,
                        catalogPricePaise = 600_00L,
                        entryPricePaise = 600_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = false
            )
        )
        assertEquals(0L, uncheckedResult.autoPaidPaise)
        assertEquals(1, db.paymentDao().getAll().size)
        assertEquals(550_00L, repo.getDoctorPendingPaise(doc.id))

        // Settings auto-pay off creates no payment
        repo.updateAutoPaySettings(enabled = false, method = PaymentMethod.CASH)
        val settingsOffResult = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-11-25",
                patientName = "Settings Off",
                patientAge = 32,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = null,
                        testName = "USG Neck",
                        category = "Ultrasound",
                        level = TestLevel.NORMAL,
                        catalogPricePaise = 400_00L,
                        entryPricePaise = 400_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = true
            )
        )
        assertEquals(0L, settingsOffResult.autoPaidPaise)
        assertEquals(1, db.paymentDao().getAll().size)

        // Locked month rolls back both entry and auto-payment
        repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.CASH)
        repo.lockMonth("2026-09")
        val entriesBeforeRollback = db.patientEntryDao().getAllEntries().size
        val paymentsBeforeRollback = db.paymentDao().getAll().size
        var lockedFailed = false
        try {
            repo.savePatientEntryWithResult(
                EntrySaveRequest(
                    entryDate = "2026-09-10",
                    patientName = "Locked Rollback",
                    patientAge = 28,
                    patientGender = Gender.MALE,
                    patientMobile = "",
                    doctorId = doc.id,
                    tests = listOf(
                        EntryTestDraft(
                            testId = null,
                            testName = "USG Pelvis",
                            category = "Ultrasound",
                            level = TestLevel.NORMAL,
                            catalogPricePaise = 800_00L,
                            entryPricePaise = 800_00L
                        )
                    ),
                    discountPaise = 0L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L
                )
            )
        } catch (_: MonthLockedException) {
            lockedFailed = true
        }
        assertTrue(lockedFailed)
        assertEquals(entriesBeforeRollback, db.patientEntryDao().getAllEntries().size)
        assertEquals(paymentsBeforeRollback, db.paymentDao().getAll().size)
    }

    @Test
    fun `edit commission change and delete entry create add-only auto reversals and audit snapshot`() = runTest {
        val doc = DoctorEntity(id = "d_rev", name = "Dr. Patel", openingBalancePaise = 100_00L)
        repo.saveDoctor(doc)
        repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.CASH)

        val created = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-11-25",
                patientName = "Mohan",
                patientAge = 44,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = null,
                        testName = "USG W/A",
                        category = "Ultrasound",
                        level = TestLevel.NORMAL,
                        catalogPricePaise = 1000_00L,
                        entryPricePaise = 1000_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )
        val entryId = created.details.entry.id
        assertEquals(500_00L, db.paymentDao().getNetPaidForDoctor(doc.id))
        assertEquals(100_00L, repo.getDoctorPendingPaise(doc.id))

        // Edit commission from 500 to 700 -> reverses 500 and adds new AUTO 700
        repo.savePatientEntryWithResult(
            EntrySaveRequest(
                existingEntryId = entryId,
                entryDate = "2026-11-25",
                patientName = "Mohan",
                patientAge = 44,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = null,
                        testName = "USG W/A",
                        category = "Ultrasound",
                        level = TestLevel.NORMAL,
                        catalogPricePaise = 1400_00L,
                        entryPricePaise = 1400_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )
        val afterEditPayments = db.paymentDao().getByEntryId(entryId)
        assertEquals(3, afterEditPayments.size) // +500, -500, +700
        assertEquals(700_00L, db.paymentDao().getNetPaidForDoctor(doc.id))
        assertEquals(100_00L, repo.getDoctorPendingPaise(doc.id))

        // Delete entry -> payments stay add-only and reversal for 700 is inserted, net paid returns to 0
        repo.deletePatientEntry(entryId)
        val afterDeletePayments = db.paymentDao().getByEntryId(entryId)
        assertEquals(4, afterDeletePayments.size)
        val deleteReversal = afterDeletePayments.last()
        assertTrue(deleteReversal.isReversal)
        assertEquals(-700_00L, deleteReversal.amountPaise)
        assertEquals(PaymentSource.AUTO, deleteReversal.source)
        assertEquals("AUTO REVERSAL #1", deleteReversal.reference)
        assertEquals(entryId, deleteReversal.entryId)
        assertEquals(0L, db.paymentDao().getNetPaidForDoctor(doc.id))
        assertEquals(100_00L, repo.getDoctorPendingPaise(doc.id))

        // Audit log contains entry snapshot and autoPaymentReversals info
        val deleteLog = db.auditLogDao().getAll().first { it.entityId == entryId && it.action.name == "ENTRY_DELETE" }
        val json = JSONObject(deleteLog.snapshotJson)
        assertEquals("Mohan", json.getString("patientName"))
        assertTrue(json.has("autoPaymentReversals"))
        assertEquals(-700_00L, json.getJSONArray("autoPaymentReversals").getJSONObject(0).getLong("amountPaise"))
    }
}
