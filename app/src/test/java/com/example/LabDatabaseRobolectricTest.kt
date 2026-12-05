package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.backup.CsvBackupManager
import com.example.backup.ParsedBackupPayload
import com.example.backup.RestoreMode
import com.example.data.catalog.StandardDoctors
import com.example.data.catalog.StandardTests
import com.example.data.local.AppDatabase
import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.local.entity.EntryCommissionEntity
import com.example.data.local.entity.EntryTestEntity
import com.example.data.local.entity.PatientEntryEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.AuditAction
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.data.repository.EntryMergeRequest
import com.example.data.repository.EntrySaveRequest
import com.example.data.repository.EntryTestDraft
import com.example.data.repository.LabRepository
import com.example.data.repository.MonthLockedException
import com.example.data.repository.ScanBatchSaveRequest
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
@Config(sdk = [36], application = android.app.Application::class)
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
    fun `serial restarts daily renumbers higher serials by default and supports gap-fill when disabled`() = runTest {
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

        // Default ON: deleting serial 2 renumbers serial 3 -> 2 and next gets 3
        val e1 = repo.savePatientEntry(req("2026-11-24", "Patient 1"))
        val e2 = repo.savePatientEntry(req("2026-11-24", "Patient 2"))
        val e3 = repo.savePatientEntry(req("2026-11-24", "Patient 3"))
        assertEquals(1, e1.entry.serialNo)
        assertEquals(2, e2.entry.serialNo)
        assertEquals(3, e3.entry.serialNo)

        val delRes = repo.deletePatientEntry(e2.entry.id)!!
        assertEquals(1, delRes.renumberedCount)
        assertEquals(2, db.patientEntryDao().getWithDetailsById(e3.entry.id)!!.entry.serialNo)
        val eAfterRenumber = repo.savePatientEntry(req("2026-11-24", "Patient Next"))
        assertEquals(3, eAfterRenumber.entry.serialNo)

        // Disable renumbering -> deleting serial 2 keeps serial 3 at 3 and fills gap 2, then 4
        repo.updateRenumberSerialsAfterDelete(false)
        val f1 = repo.savePatientEntry(req("2026-11-26", "Gap P1"))
        val f2 = repo.savePatientEntry(req("2026-11-26", "Gap P2"))
        val f3 = repo.savePatientEntry(req("2026-11-26", "Gap P3"))
        assertEquals(1, f1.entry.serialNo)
        assertEquals(2, f2.entry.serialNo)
        assertEquals(3, f3.entry.serialNo)
        val delGap = repo.deletePatientEntry(f2.entry.id)!!
        assertEquals(0, delGap.renumberedCount)
        assertEquals(3, db.patientEntryDao().getWithDetailsById(f3.entry.id)!!.entry.serialNo)
        val fGap = repo.savePatientEntry(req("2026-11-26", "Patient Gap"))
        val fNext = repo.savePatientEntry(req("2026-11-26", "Patient Next"))
        assertEquals(2, fGap.entry.serialNo)
        assertEquals(4, fNext.entry.serialNo)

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
    fun `payment allows overpayment creating advance supports add-only reversal undo and hard delete`() = runTest {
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

        // PART 3: Overpayment is allowed and becomes Advance (-100.00)
        val overPay = repo.recordPayment(doc.id, "2026-11-21", 600_00L, PaymentMethod.UPI, "UTR1", "")
        assertEquals(-100_00L, repo.getDoctorPendingPaise(doc.id))

        val rev = repo.reversePayment(overPay.id, "2026-11-22", "Wrong doctor")
        assertEquals(500_00L, repo.getDoctorPendingPaise(doc.id))

        val undo = repo.undoReversal(rev.id, "2026-11-23")
        assertEquals(-100_00L, repo.getDoctorPendingPaise(doc.id))
        assertEquals(PaymentSource.REVERSAL_UNDO, undo.source)

        // Hard delete primary manual payment deletes linked reversal + undo atomically
        val delRes = repo.deleteManualPayment(overPay.id)
        assertEquals(2, delRes.deletedLinkedCount)
        assertEquals(500_00L, delRes.updatedPendingPaise)
        assertEquals(0, db.paymentDao().getAll().size)
        assertTrue(db.auditLogDao().getAll().any { it.action == AuditAction.PAYMENT_DELETE })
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
    fun `edit commission syncs single AUTO row in place and delete hard-removes AUTO payments with audit snapshot`() = runTest {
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
        val firstAutoId = created.autoPayment!!.id
        assertEquals(500_00L, db.paymentDao().getNetPaidForDoctor(doc.id))
        assertEquals(100_00L, repo.getDoctorPendingPaise(doc.id))

        // Edit commission from 500 to 700 -> updates SINGLE AUTO row in place to 700, no reversals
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
        assertEquals(1, afterEditPayments.size)
        assertEquals(firstAutoId, afterEditPayments[0].id)
        assertEquals(700_00L, afterEditPayments[0].amountPaise)
        assertFalse(afterEditPayments[0].isReversal)
        assertEquals(700_00L, db.paymentDao().getNetPaidForDoctor(doc.id))
        assertEquals(100_00L, repo.getDoctorPendingPaise(doc.id))
        assertTrue(db.auditLogDao().getAll().any { it.entityId == entryId && it.action == AuditAction.ENTRY_EDIT })

        // Delete entry -> hard-deletes AUTO payment completely, net paid returns to 0
        repo.deletePatientEntry(entryId)
        val afterDeletePayments = db.paymentDao().getByEntryId(entryId)
        assertEquals(0, afterDeletePayments.size)
        assertEquals(0L, db.paymentDao().getNetPaidForDoctor(doc.id))
        assertEquals(100_00L, repo.getDoctorPendingPaise(doc.id))

        // Audit log contains entry snapshot and deletedAutoPayments info
        val deleteLog = db.auditLogDao().getAll().first { it.entityId == entryId && it.action == AuditAction.ENTRY_DELETE }
        val json = JSONObject(deleteLog.snapshotJson)
        assertEquals("Mohan", json.getString("patientName"))
        assertTrue(json.has("deletedAutoPayments"))
        assertEquals(700_00L, json.getJSONArray("deletedAutoPayments").getJSONObject(0).getLong("amountPaise"))
    }

    @Test
    fun `seeding twice uses deterministic ids and creates no duplicates`() = runTest {
        var docMarkCount = 0
        var testMarkCount = 0
        assertTrue(repo.seedStandardDoctorsOnFreshInstallIfEmpty(alreadySeeded = false) { docMarkCount++ })
        assertTrue(repo.seedStandardTestsOnFreshInstallIfEmpty(alreadySeeded = false) { testMarkCount++ })

        val docIdsAfterFirst = db.doctorDao().getAll().map { it.id }.toSet()
        val testIdsAfterFirst = db.testCatalogDao().getAll().map { it.id }.toSet()
        assertEquals(128, docIdsAfterFirst.size)
        assertEquals(78, testIdsAfterFirst.size)
        assertEquals(1, docMarkCount)
        assertEquals(1, testMarkCount)

        // Calling seed again with alreadySeeded=false still produces 0 new rows and preserves IDs
        assertFalse(repo.seedStandardDoctorsOnFreshInstallIfEmpty(alreadySeeded = false) { docMarkCount++ })
        assertFalse(repo.seedStandardTestsOnFreshInstallIfEmpty(alreadySeeded = false) { testMarkCount++ })
        assertEquals(128, db.doctorDao().getAll().size)
        assertEquals(78, db.testCatalogDao().getAll().size)
        assertEquals(docIdsAfterFirst, db.doctorDao().getAll().map { it.id }.toSet())
        assertEquals(testIdsAfterFirst, db.testCatalogDao().getAll().map { it.id }.toSet())
    }

    @Test
    fun `restore merge on seeded db skips duplicates by name+address and repoints all references`() = runTest {
        repo.seedStandardDoctorsOnFreshInstallIfEmpty(false) {}
        repo.seedStandardTestsOnFreshInstallIfEmpty(false) {}
        val existingDoc = db.doctorDao().getAll().first { it.name == "P.K Sarkar" && it.clinic == "Bawna" }
        val existingTest = db.testCatalogDao().getAll().first { it.name == "CBC" && it.department == TestDepartment.PATHOLOGY }

        // Backup contains same doctors/tests with OLD random UUIDs
        val backupDocId = "old-random-doc-uuid"
        val backupTestId = "old-random-test-uuid"
        val payload = ParsedBackupPayload(
            settings = CommissionSettingsEntity(),
            doctors = listOf(
                DoctorEntity(
                    id = backupDocId,
                    name = "  p.k sarkar ",
                    clinic = " bawna ",
                    defaultCommissionType = CommissionRateType.PERCENT,
                    defaultCommissionValue = 5000L
                )
            ),
            tests = listOf(
                TestCatalogEntity(
                    id = backupTestId,
                    name = " cbc ",
                    category = "Pathology",
                    defaultPricePaise = 400_00L,
                    level = TestLevel.NORMAL,
                    department = TestDepartment.PATHOLOGY
                )
            ),
            doctorTestRates = listOf(
                DoctorTestRateEntity(
                    id = "rate-backup-1",
                    doctorId = backupDocId,
                    testId = backupTestId,
                    commissionType = CommissionRateType.FIXED,
                    commissionValue = 150_00L
                )
            ),
            entries = listOf(
                PatientEntryEntity(
                    id = "entry-backup-1",
                    entryDate = "2026-11-26",
                    serialNo = 1,
                    patientName = "Sunita",
                    patientAge = 32,
                    patientGender = Gender.FEMALE,
                    patientMobile = "",
                    doctorId = backupDocId,
                    doctorNameSnapshot = "P.K Sarkar",
                    totalOriginalPricePaise = 400_00L,
                    discountPaise = 0L,
                    finalCollectedPaise = 400_00L,
                    totalCommissionPaise = 150_00L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L
                )
            ),
            entryTests = listOf(
                EntryTestEntity(
                    id = "et-backup-1",
                    entryId = "entry-backup-1",
                    testId = backupTestId,
                    testNameSnapshot = "CBC",
                    categorySnapshot = "Pathology",
                    levelSnapshot = TestLevel.NORMAL,
                    departmentSnapshot = TestDepartment.PATHOLOGY,
                    catalogPricePaise = 400_00L,
                    entryPricePaise = 400_00L
                )
            ),
            entryCommissions = listOf(
                EntryCommissionEntity(
                    id = "ec-backup-1",
                    entryId = "entry-backup-1",
                    entryTestId = "et-backup-1",
                    doctorId = backupDocId,
                    sourceRule = CommissionRuleSource.DOCTOR_TEST_RATE,
                    rateType = CommissionRateType.FIXED,
                    rateValue = 150_00L,
                    basePricePaise = 400_00L,
                    commissionPaise = 150_00L
                )
            ),
            payments = listOf(
                PaymentEntity(
                    id = "pay-backup-1",
                    doctorId = backupDocId,
                    paymentDate = "2026-11-26",
                    amountPaise = 100_00L,
                    method = PaymentMethod.CASH,
                    reference = "CASH-1"
                )
            ),
            lockedMonths = emptyList(),
            serialCounters = emptyList(),
            auditLogs = emptyList()
        )

        val preview = backupManager.computeRestoreMergePreview(
            counts = com.example.backup.BackupPreviewCounts(1, 1, 1, 1, 1, 0, 0),
            payload = payload
        )
        assertEquals(0, preview.doctorsNew)
        assertEquals(1, preview.doctorsSkipped)
        assertEquals(0, preview.testsNew)
        assertEquals(1, preview.testsSkipped)

        backupManager.restoreBackup(payload, RestoreMode.MERGE_SKIP_DUPLICATES) {}

        // Still 128 doctors and 78 tests (no duplicates)
        assertEquals(128, db.doctorDao().getAll().size)
        assertEquals(78, db.testCatalogDao().getAll().size)

        // All restored rows re-pointed to existing seeded IDs
        val restoredEntry = db.patientEntryDao().getWithDetailsById("entry-backup-1")!!.entry
        assertEquals(existingDoc.id, restoredEntry.doctorId)
        val restoredEt = db.patientEntryDao().getAllEntryTests().first { it.id == "et-backup-1" }
        assertEquals(existingTest.id, restoredEt.testId)
        val restoredEc = db.patientEntryDao().getAllEntryCommissions().first { it.id == "ec-backup-1" }
        assertEquals(existingDoc.id, restoredEc.doctorId)
        val restoredPay = db.paymentDao().getAll().first { it.id == "pay-backup-1" }
        assertEquals(existingDoc.id, restoredPay.doctorId)
        val restoredRate = db.doctorTestRateDao().getAll().first { it.id == "rate-backup-1" }
        assertEquals(existingDoc.id, restoredRate.doctorId)
        assertEquals(existingTest.id, restoredRate.testId)
        assertEquals(50_00L, repo.getDoctorPendingPaise(existingDoc.id))
    }

    @Test
    fun `restore replace all clears seeded rows deduplicates backup and blocks subsequent auto-seeding`() = runTest {
        repo.seedStandardDoctorsOnFreshInstallIfEmpty(false) {}
        repo.seedStandardTestsOnFreshInstallIfEmpty(false) {}
        assertEquals(128, db.doctorDao().getAll().size)

        val payloadWithDupInFile = ParsedBackupPayload(
            settings = CommissionSettingsEntity(),
            doctors = listOf(
                DoctorEntity(id = "d_keep", name = "Dr. Alpha", clinic = "Main Rd", openingBalancePaise = 50_00L),
                DoctorEntity(id = "d_dup", name = "dr. alpha ", clinic = " main rd", openingBalancePaise = 25_00L)
            ),
            tests = listOf(
                TestCatalogEntity(id = "t_keep", name = "USG - W/A", department = TestDepartment.USG, defaultPricePaise = 800_00L),
                TestCatalogEntity(id = "t_dup", name = "usg - w/a ", department = TestDepartment.USG, defaultPricePaise = 800_00L)
            ),
            doctorTestRates = listOf(
                DoctorTestRateEntity(id = "r1", doctorId = "d_dup", testId = "t_dup", commissionType = CommissionRateType.PERCENT, commissionValue = 4000L)
            ),
            entries = listOf(
                PatientEntryEntity(
                    id = "e1",
                    entryDate = "2026-11-26",
                    serialNo = 1,
                    patientName = "Raju",
                    patientAge = 30,
                    patientGender = Gender.MALE,
                    patientMobile = "",
                    doctorId = "d_dup",
                    doctorNameSnapshot = "Dr. Alpha",
                    totalOriginalPricePaise = 800_00L,
                    discountPaise = 0L,
                    finalCollectedPaise = 800_00L,
                    totalCommissionPaise = 400_00L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L
                )
            ),
            entryTests = listOf(
                EntryTestEntity(
                    id = "et1",
                    entryId = "e1",
                    testId = "t_dup",
                    testNameSnapshot = "USG - W/A",
                    categorySnapshot = "Ultrasound",
                    levelSnapshot = TestLevel.NORMAL,
                    departmentSnapshot = TestDepartment.USG,
                    catalogPricePaise = 800_00L,
                    entryPricePaise = 800_00L
                )
            ),
            entryCommissions = emptyList(),
            payments = listOf(
                PaymentEntity(id = "p1", doctorId = "d_dup", paymentDate = "2026-11-26", amountPaise = 100_00L, method = PaymentMethod.CASH, reference = "R1")
            ),
            lockedMonths = emptyList(),
            serialCounters = emptyList(),
            auditLogs = emptyList()
        )

        backupManager.restoreBackup(payloadWithDupInFile, RestoreMode.REPLACE_ALL) {}

        // Exact deduplicated counts from backup; prior 128 seeded doctors cleared
        val docs = db.doctorDao().getAll()
        assertEquals(1, docs.size)
        assertEquals("d_keep", docs[0].id)
        assertEquals(75_00L, docs[0].openingBalancePaise)
        assertEquals(1, db.testCatalogDao().getAll().size)
        assertEquals("d_keep", db.patientEntryDao().getWithDetailsById("e1")!!.entry.doctorId)
        assertEquals("t_keep", db.patientEntryDao().getAllEntryTests().first().testId)
        assertEquals("d_keep", db.paymentDao().getAll().first().doctorId)
        assertEquals("d_keep", db.doctorTestRateDao().getAll().first().doctorId)
        assertEquals("t_keep", db.doctorTestRateDao().getAll().first().testId)

        // Seeding must NOT run after restore even if tables are empty
        db.patientEntryDao().deleteAllEntryCommissions()
        db.patientEntryDao().deleteAllEntryTests()
        db.patientEntryDao().deleteAllEntries()
        db.paymentDao().deleteAll()
        db.doctorTestRateDao().deleteAll()
        db.doctorDao().deleteAll()
        db.testCatalogDao().deleteAll()
        assertFalse(repo.seedStandardDoctorsOnFreshInstallIfEmpty(alreadySeeded = false) {})
        assertFalse(repo.seedStandardTestsOnFreshInstallIfEmpty(alreadySeeded = false) {})
        assertEquals(0, db.doctorDao().getRawCount())
        assertEquals(0, db.testCatalogDao().getAll().size)
    }

    @Test
    fun `duplicate cleanup and csv export merge duplicates while preserving commissions paid pending and locked months`() = runTest {
        val docKept = DoctorEntity(id = "doc-1", name = "Dr. Verma", clinic = "City Clinic", openingBalancePaise = 100_00L, createdAt = 1000L)
        val docDup = DoctorEntity(id = "doc-2", name = "  dr. verma ", clinic = " city clinic ", openingBalancePaise = 50_00L, createdAt = 2000L)
        val testKept = TestCatalogEntity(id = "test-1", name = "CBC", department = TestDepartment.PATHOLOGY, defaultPricePaise = 400_00L, createdAt = 1000L)
        val testDup = TestCatalogEntity(id = "test-2", name = " cbc ", department = TestDepartment.PATHOLOGY, defaultPricePaise = 400_00L, createdAt = 2000L)

        db.doctorDao().upsertAll(listOf(docKept, docDup))
        db.testCatalogDao().upsertAll(listOf(testKept, testDup))
        db.doctorTestRateDao().upsertAll(
            listOf(
                DoctorTestRateEntity(id = "rate-1", doctorId = "doc-1", testId = "test-1", commissionType = CommissionRateType.FIXED, commissionValue = 120_00L, updatedAt = 100L),
                DoctorTestRateEntity(id = "rate-2", doctorId = "doc-2", testId = "test-2", commissionType = CommissionRateType.FIXED, commissionValue = 150_00L, updatedAt = 200L)
            )
        )

        // Create entries against both duplicate doctor/test ids and lock October
        db.patientEntryDao().insertEntries(
            listOf(
                PatientEntryEntity(
                    id = "e-locked",
                    entryDate = "2026-10-10",
                    serialNo = 1,
                    patientName = "Locked Patient",
                    patientAge = 40,
                    patientGender = Gender.MALE,
                    patientMobile = "",
                    doctorId = "doc-2",
                    doctorNameSnapshot = "dr. verma",
                    totalOriginalPricePaise = 400_00L,
                    discountPaise = 0L,
                    finalCollectedPaise = 400_00L,
                    totalCommissionPaise = 180_00L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L
                ),
                PatientEntryEntity(
                    id = "e-current",
                    entryDate = "2026-11-26",
                    serialNo = 1,
                    patientName = "Current Patient",
                    patientAge = 25,
                    patientGender = Gender.FEMALE,
                    patientMobile = "",
                    doctorId = "doc-1",
                    doctorNameSnapshot = "Dr. Verma",
                    totalOriginalPricePaise = 400_00L,
                    discountPaise = 0L,
                    finalCollectedPaise = 400_00L,
                    totalCommissionPaise = 120_00L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L
                )
            )
        )
        db.patientEntryDao().insertEntryTests(
            listOf(
                EntryTestEntity(id = "et-l", entryId = "e-locked", testId = "test-2", testNameSnapshot = "CBC", categorySnapshot = "Pathology", levelSnapshot = TestLevel.NORMAL, departmentSnapshot = TestDepartment.PATHOLOGY, catalogPricePaise = 400_00L, entryPricePaise = 400_00L),
                EntryTestEntity(id = "et-c", entryId = "e-current", testId = "test-1", testNameSnapshot = "CBC", categorySnapshot = "Pathology", levelSnapshot = TestLevel.NORMAL, departmentSnapshot = TestDepartment.PATHOLOGY, catalogPricePaise = 400_00L, entryPricePaise = 400_00L)
            )
        )
        db.paymentDao().upsertAll(
            listOf(
                PaymentEntity(id = "pay-2", doctorId = "doc-2", paymentDate = "2026-10-12", amountPaise = 110_00L, method = PaymentMethod.CASH, reference = "P2")
            )
        )
        repo.lockMonth("2026-10")

        // Totals before cleanup across both duplicate doctor records:
        // Opening = 100 + 50 = 150; Commission = 180 + 120 = 300; Paid = 110; Pending = 150 + 300 - 110 = 340
        val beforeBalances = repo.doctorBalancesFlow.first()
        val beforeTotalComm = beforeBalances.sumOf { it.totalCommissionPaise }
        val beforeNetPaid = beforeBalances.sumOf { it.netPaidPaise }
        val beforePending = beforeBalances.sumOf { it.pendingPaise }
        assertEquals(300_00L, beforeTotalComm)
        assertEquals(110_00L, beforeNetPaid)
        assertEquals(340_00L, beforePending)

        // Export deduplicates even before running cleanup
        val exportedCsv = backupManager.exportToCsv()
        val (exportCounts, exportedPayload) = backupManager.parseAndValidate(exportedCsv)
        assertEquals(1, exportCounts.doctorsCount)
        assertEquals(1, exportCounts.testsCount)
        assertEquals(150_00L, exportedPayload.doctors[0].openingBalancePaise)

        // Scan & merge duplicates
        val preview = repo.scanDuplicates()
        assertEquals(1, preview.extraDoctorCount)
        assertEquals(1, preview.extraTestCount)

        val cleanupResult = repo.mergeAndRemoveDuplicates()
        assertEquals(1, cleanupResult.mergedDoctorsCount)
        assertEquals(1, cleanupResult.mergedTestsCount)

        assertEquals(1, db.doctorDao().getAll().size)
        assertEquals(1, db.testCatalogDao().getAll().size)
        assertEquals(1, db.doctorTestRateDao().getAll().size)

        // Locked entry keeps exact snapshot price, commission, serialNo, and name snapshot
        val lockedEntry = db.patientEntryDao().getWithDetailsById("e-locked")!!.entry
        assertEquals(180_00L, lockedEntry.totalCommissionPaise)
        assertEquals(1, lockedEntry.serialNo)
        assertEquals("dr. verma", lockedEntry.doctorNameSnapshot)

        val afterBalances = repo.doctorBalancesFlow.first()
        assertEquals(1, afterBalances.size)
        assertEquals(beforeTotalComm, afterBalances[0].totalCommissionPaise)
        assertEquals(beforeNetPaid, afterBalances[0].netPaidPaise)
        assertEquals(beforePending, afterBalances[0].pendingPaise)

        val auditLogs = db.auditLogDao().getAll()
        assertTrue(auditLogs.any { it.action == AuditAction.DUPLICATE_CLEANUP })
    }

    @Test
    @Config(
        sdk = [36],
        application = android.app.Application::class,
        shadows = [ShadowPdfDocumentCompat::class]
    )
    fun `all doctors summary and detailed pdf generate cleanly for 0 1 128 and 500 doctors`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun buildReport(docCount: Int): com.example.domain.AllDoctorsCommissionReport {
            val doctors = (1..docCount).map { i ->
                DoctorEntity(id = "rd_$i", name = "Dr. डॉक्टर $i", clinic = "Address $i")
            }
            val entries = doctors.map { doc ->
                com.example.data.local.entity.PatientEntryWithDetails(
                    entry = PatientEntryEntity(
                        id = "re_${doc.id}",
                        entryDate = "2026-11-20",
                        serialNo = 1,
                        patientName = "Patient ${doc.id}",
                        doctorId = doc.id,
                        doctorNameSnapshot = doc.name,
                        totalOriginalPricePaise = 1000_00L,
                        discountPaise = 0L,
                        finalCollectedPaise = 1000_00L,
                        totalCommissionPaise = 500_00L
                    ),
                    tests = listOf(
                        EntryTestEntity(
                            id = "ret_${doc.id}",
                            entryId = "re_${doc.id}",
                            testId = "t1",
                            testNameSnapshot = "USG W/A",
                            categorySnapshot = "USG",
                            levelSnapshot = TestLevel.NORMAL,
                            departmentSnapshot = TestDepartment.USG,
                            catalogPricePaise = 1000_00L,
                            entryPricePaise = 1000_00L
                        )
                    ),
                    commissions = listOf(
                        EntryCommissionEntity(
                            id = "rec_${doc.id}",
                            entryId = "re_${doc.id}",
                            entryTestId = "ret_${doc.id}",
                            doctorId = doc.id,
                            sourceRule = CommissionRuleSource.TEST_LEVEL,
                            rateType = CommissionRateType.PERCENT,
                            rateValue = 5000L,
                            basePricePaise = 1000_00L,
                            commissionPaise = 500_00L
                        )
                    )
                )
            }
            return com.example.domain.DoctorCommissionCalculator.buildAllDoctorsCommissionReport(
                doctors = doctors,
                allEntries = entries,
                allPayments = emptyList(),
                fromDate = "2026-11-01",
                toDate = "2026-11-30"
            )
        }

        listOf(0, 1, 128, 500).forEach { count ->
            val report = buildReport(count)
            val summaryPdf = com.example.pdf.AllDoctorsPdfGenerator.generateAllDoctorsSummaryPdf(context, report)
            assertTrue(summaryPdf.exists())
            assertTrue(summaryPdf.length() > 0L)
            summaryPdf.delete()

            val detailedPdf = com.example.pdf.AllDoctorsPdfGenerator.generateAllDoctorsDetailedPdf(context, report)
            assertTrue(detailedPdf.exists())
            assertTrue(detailedPdf.length() > 0L)
            detailedPdf.delete()
        }
    }

    @Test
    fun `single query join loads all doctors entries excluding self and including locked months`() = runTest {
        val docB = DoctorEntity(id = "d_b", name = "Dr. Sharma", clinic = "Bawna")
        val docA = DoctorEntity(id = "d_a", name = "Dr. Anil", clinic = "City")
        db.doctorDao().upsertAll(listOf(docB, docA))

        repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-10-15",
                patientName = "Locked Patient",
                patientAge = 35,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = docB.id,
                tests = listOf(EntryTestDraft(testId = null, testName = "USG W/A", category = "USG", level = TestLevel.NORMAL, catalogPricePaise = 800_00L, entryPricePaise = 800_00L)),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )
        // Self entry (must be excluded by INNER JOIN)
        repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-10-15",
                patientName = "Self Excluded",
                patientAge = 20,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = null,
                tests = listOf(EntryTestDraft(testId = null, testName = "CBC", category = "Path", level = TestLevel.NORMAL, department = TestDepartment.PATHOLOGY, catalogPricePaise = 400_00L, entryPricePaise = 400_00L)),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )
        // Same date as Locked Patient, Dr. Anil sorts before Dr. Sharma
        repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-10-15",
                patientName = "Anil Patient",
                patientAge = 28,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = docA.id,
                tests = listOf(EntryTestDraft(testId = null, testName = "CBC", category = "Path", level = TestLevel.NORMAL, department = TestDepartment.PATHOLOGY, catalogPricePaise = 400_00L, entryPricePaise = 400_00L)),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )
        repo.lockMonth("2026-10")

        val joined = repo.getEntriesForAllDoctorsInRange("2026-10-01", "2026-10-31")
        assertEquals(2, joined.size)
        assertTrue(joined.none { it.entry.doctorId == null })
        assertEquals(listOf("Anil Patient", "Locked Patient"), joined.map { it.entry.patientName })
    }

    @Test
    @Config(
        sdk = [36],
        application = android.app.Application::class,
        shadows = [ShadowPdfDocumentCompat::class]
    )
    fun `doctor commission all doctors pdf generates cleanly for 0 1 200 and 1000 rows flat and grouped`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val docs = (1..20).map { i ->
            DoctorEntity(id = "ad_$i", name = "Dr. डॉक्टर $i", clinic = "पता $i")
        }

        listOf(0, 1, 200, 1000).forEach { rowCount ->
            val entries = (1..rowCount).map { idx ->
                val doc = docs[(idx - 1) % docs.size]
                val day = ((idx - 1) % 28) + 1
                com.example.data.local.entity.PatientEntryWithDetails(
                    entry = PatientEntryEntity(
                        id = "e_$idx",
                        entryDate = String.format("2026-11-%02d", day),
                        serialNo = idx,
                        patientName = "मरीज़ Patient $idx",
                        doctorId = doc.id,
                        doctorNameSnapshot = doc.name,
                        totalOriginalPricePaise = 1000_00L,
                        discountPaise = 0L,
                        finalCollectedPaise = 1000_00L,
                        totalCommissionPaise = 500_00L
                    ),
                    tests = listOf(
                        EntryTestEntity(
                            id = "et_$idx",
                            entryId = "e_$idx",
                            testId = "t1",
                            testNameSnapshot = "USG Whole Abdomen",
                            categorySnapshot = "USG",
                            levelSnapshot = TestLevel.NORMAL,
                            departmentSnapshot = TestDepartment.USG,
                            catalogPricePaise = 1000_00L,
                            entryPricePaise = 1000_00L
                        )
                    ),
                    commissions = listOf(
                        EntryCommissionEntity(
                            id = "ec_$idx",
                            entryId = "e_$idx",
                            entryTestId = "et_$idx",
                            doctorId = doc.id,
                            sourceRule = CommissionRuleSource.TEST_LEVEL,
                            rateType = CommissionRateType.PERCENT,
                            rateValue = 5000L,
                            basePricePaise = 1000_00L,
                            commissionPaise = 500_00L
                        )
                    )
                )
            }
            val report = com.example.domain.DoctorCommissionCalculator.buildAllDoctorsStatementReport(
                doctors = docs,
                allEntries = entries,
                allPayments = emptyList(),
                fromDate = "2026-11-01",
                toDate = "2026-11-30"
            )

            val flatPdf = com.example.pdf.DoctorStatementPdfGenerator.generateDoctorCommissionPdf(
                context = context,
                report = report,
                groupByDoctor = false
            )
            assertTrue(flatPdf.exists())
            assertTrue(flatPdf.length() > 0L)
            flatPdf.delete()

            val groupedPdf = com.example.pdf.DoctorStatementPdfGenerator.generateDoctorCommissionPdf(
                context = context,
                report = report,
                groupByDoctor = true
            )
            assertTrue(groupedPdf.exists())
            assertTrue(groupedPdf.length() > 0L)
            groupedPdf.delete()
        }
    }

    @Test
    fun `gemini register response parser handles valid markdown wrapped empty invalid and error json`() {
        // 1. Valid structured JSON response
        val validJson = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "text": "{\"rows\":[{\"patientName\":\"Ram Kumar\",\"age\":\"35\",\"doctorName\":\"P.K Sarkar\",\"tests\":[\"W/A\",\"LFT\"]},{\"patientName\":\"Sita Devi\",\"age\":\"\",\"doctorName\":\"\",\"tests\":[\"CBC\"]}]}"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val parsedValid = com.example.scan.GeminiRegisterScanner.parseGeminiRegisterResponse(validJson)
        assertTrue(parsedValid.isSuccess)
        assertEquals(2, parsedValid.rows.size)
        assertEquals("Ram Kumar", parsedValid.rows[0].patientName)
        assertEquals("35", parsedValid.rows[0].age)
        assertEquals(listOf("W/A", "LFT"), parsedValid.rows[0].tests)

        // 2. Markdown-wrapped JSON inside text part
        val fencedJson = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "text": "```json\n{\"rows\":[{\"patientName\":\"Raju\",\"age\":\"22\",\"doctorName\":\"Self\",\"tests\":[\"HB %\"]}]}\n```"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val parsedFenced = com.example.scan.GeminiRegisterScanner.parseGeminiRegisterResponse(fencedJson)
        assertTrue(parsedFenced.isSuccess)
        assertEquals(1, parsedFenced.rows.size)
        assertEquals("Raju", parsedFenced.rows[0].patientName)

        // 3. Empty rows list is valid
        val emptyRowsJson = """{"candidates":[{"content":{"parts":[{"text":"{\"rows\":[]}"}]}}]}"""
        val parsedEmpty = com.example.scan.GeminiRegisterScanner.parseGeminiRegisterResponse(emptyRowsJson)
        assertTrue(parsedEmpty.isSuccess)
        assertTrue(parsedEmpty.rows.isEmpty())

        // 4. Invalid / corrupted JSON returns friendly error without crashing
        val malformed = com.example.scan.GeminiRegisterScanner.parseGeminiRegisterResponse("{not json")
        assertFalse(malformed.isSuccess)
        assertTrue(!malformed.errorMessage.isNullOrBlank())

        // 5. Gemini API error payload maps HTTP status cleanly
        val apiError = """{"error":{"code":403,"message":"API key invalid"}}"""
        val parsedErr = com.example.scan.GeminiRegisterScanner.parseGeminiRegisterResponse(apiError)
        assertFalse(parsedErr.isSuccess)
        assertTrue(parsedErr.errorMessage!!.contains("403"))
    }

    @Test
    fun `savePatientEntriesAtomic assigns gap-filled serials in order creates auto payments and rolls back completely on failure`() = runTest {
        val doc = DoctorEntity(
            id = "doc_batch",
            name = "Dr. Batch",
            defaultCommissionType = CommissionRateType.PERCENT,
            defaultCommissionValue = 5000L
        )
        repo.saveDoctor(doc)
        val usgTest = TestCatalogEntity(
            id = "t_usg",
            name = "USG - W/A",
            category = "Ultrasound",
            defaultPricePaise = 800_00L,
            level = TestLevel.NORMAL,
            department = TestDepartment.USG
        )
        repo.saveTest(usgTest)

        // Pre-seed serials 1 & 2 on 2026-11-28 then delete serial 1 to create a gap at #1
        val existing1 = repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-11-28",
                patientName = "Pre 1",
                patientAge = 20,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(EntryTestDraft(testId = usgTest.id, testName = usgTest.name, category = usgTest.category, level = usgTest.level, department = usgTest.department, catalogPricePaise = 800_00L, entryPricePaise = 800_00L)),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = false
            )
        )
        repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-11-28",
                patientName = "Pre 2",
                patientAge = 25,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(EntryTestDraft(testId = usgTest.id, testName = usgTest.name, category = usgTest.category, level = usgTest.level, department = usgTest.department, catalogPricePaise = 800_00L, entryPricePaise = 800_00L)),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = false
            )
        )
        repo.updateRenumberSerialsAfterDelete(false)
        repo.deletePatientEntry(existing1.entry.id)

        // Atomic batch save of 2 entries: should fill serial #1 then #3 in exact list order + auto-pay 400 each
        val batchResults = repo.savePatientEntriesAtomic(
            listOf(
                EntrySaveRequest(
                    entryDate = "2026-11-28",
                    patientName = "Batch Alpha",
                    patientAge = 35,
                    patientGender = Gender.OTHER,
                    patientMobile = "",
                    doctorId = doc.id,
                    tests = listOf(EntryTestDraft(testId = usgTest.id, testName = usgTest.name, category = usgTest.category, level = usgTest.level, department = usgTest.department, catalogPricePaise = 800_00L, entryPricePaise = 800_00L)),
                    discountPaise = 0L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L,
                    payCommissionNow = true
                ),
                EntrySaveRequest(
                    entryDate = "2026-11-28",
                    patientName = "Batch Beta",
                    patientAge = null,
                    patientGender = Gender.FEMALE,
                    patientMobile = "",
                    doctorId = doc.id,
                    tests = listOf(EntryTestDraft(testId = usgTest.id, testName = usgTest.name, category = usgTest.category, level = usgTest.level, department = usgTest.department, catalogPricePaise = 800_00L, entryPricePaise = 1000_00L)),
                    discountPaise = 0L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L,
                    payCommissionNow = true
                )
            )
        )
        assertEquals(2, batchResults.size)
        assertEquals(1, batchResults[0].details.entry.serialNo)
        assertEquals(400_00L, batchResults[0].autoPaidPaise)
        assertEquals(3, batchResults[1].details.entry.serialNo)
        assertEquals(500_00L, batchResults[1].autoPaidPaise)

        val entriesCountBeforeFail = db.patientEntryDao().getAllEntries().size
        val paymentsCountBeforeFail = db.paymentDao().observeAll().first().size

        // Failing 2nd entry (blank name) MUST roll back the 1st entry in the same transaction
        var failedRolledBack = false
        try {
            repo.savePatientEntriesAtomic(
                listOf(
                    EntrySaveRequest(
                        entryDate = "2026-11-29",
                        patientName = "Valid First",
                        patientAge = 30,
                        patientGender = Gender.MALE,
                        patientMobile = "",
                        doctorId = doc.id,
                        tests = listOf(EntryTestDraft(testId = usgTest.id, testName = usgTest.name, category = usgTest.category, level = usgTest.level, department = usgTest.department, catalogPricePaise = 800_00L, entryPricePaise = 800_00L)),
                        discountPaise = 0L,
                        manualOverrideType = CommissionRateType.NONE,
                        manualOverrideValue = 0L,
                        payCommissionNow = true
                    ),
                    EntrySaveRequest(
                        entryDate = "2026-11-29",
                        patientName = "", // triggers failure inside transaction
                        patientAge = 40,
                        patientGender = Gender.MALE,
                        patientMobile = "",
                        doctorId = doc.id,
                        tests = listOf(EntryTestDraft(testId = usgTest.id, testName = usgTest.name, category = usgTest.category, level = usgTest.level, department = usgTest.department, catalogPricePaise = 800_00L, entryPricePaise = 800_00L)),
                        discountPaise = 0L,
                        manualOverrideType = CommissionRateType.NONE,
                        manualOverrideValue = 0L,
                        payCommissionNow = true
                    )
                )
            )
        } catch (_: IllegalArgumentException) {
            failedRolledBack = true
        }
        assertTrue(failedRolledBack)
        assertEquals(entriesCountBeforeFail, db.patientEntryDao().getAllEntries().size)
        assertEquals(paymentsCountBeforeFail, db.paymentDao().observeAll().first().size)
    }

    @Test
    fun `mergeTestsIntoExistingEntry preserves serial and existing lines updates totals fills blank fields and writes audit log`() = runTest {
        val doc = DoctorEntity(
            id = "doc_merge_1",
            name = "Dr. Merge",
            defaultCommissionType = CommissionRateType.PERCENT,
            defaultCommissionValue = 2500L // 25%
        )
        repo.saveDoctor(doc)
        val usgTest = TestCatalogEntity(
            id = "t_usg_m",
            name = "USG Whole Abdomen",
            category = "Ultrasound",
            defaultPricePaise = 800_00L,
            level = TestLevel.NORMAL,
            department = TestDepartment.USG
        )
        val cbcTest = TestCatalogEntity(
            id = "t_cbc_m",
            name = "CBC",
            category = "Pathology",
            defaultPricePaise = 400_00L,
            level = TestLevel.NORMAL,
            department = TestDepartment.PATHOLOGY
        )
        repo.saveTest(usgTest)
        repo.saveTest(cbcTest)
        repo.updateAutoPaySettings(enabled = false, method = PaymentMethod.CASH)

        val initial = repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-12-03",
                patientName = "Ramesh Kumar",
                patientAge = 34,
                patientGender = Gender.OTHER,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(
                    EntryTestDraft(
                        testId = usgTest.id,
                        testName = usgTest.name,
                        category = usgTest.category,
                        level = usgTest.level,
                        department = usgTest.department,
                        catalogPricePaise = 800_00L,
                        entryPricePaise = 800_00L
                    )
                ),
                discountPaise = 50_00L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )
        val origTestId = initial.tests.single().id
        val origCommId = initial.commissions.single().id
        val origCommPaise = initial.commissions.single().commissionPaise

        val mergeRes = repo.mergeTestsIntoExistingEntry(
            EntryMergeRequest(
                targetEntryId = initial.entry.id,
                addedTests = listOf(
                    EntryTestDraft(
                        testId = cbcTest.id,
                        testName = cbcTest.name,
                        category = cbcTest.category,
                        level = cbcTest.level,
                        department = cbcTest.department,
                        catalogPricePaise = 400_00L,
                        entryPricePaise = 400_00L
                    )
                ),
                incomingGender = Gender.MALE,
                incomingMobile = "9876543210",
                payCommissionNow = false
            )
        )

        val merged = mergeRes.details
        assertEquals(initial.entry.serialNo, merged.entry.serialNo)
        assertEquals("Ramesh Kumar", merged.entry.patientName)
        assertEquals(Gender.MALE, merged.entry.patientGender)
        assertEquals("9876543210", merged.entry.patientMobile)
        assertEquals(2, merged.tests.size)
        assertEquals(2, merged.commissions.size)
        // Original test & commission untouched
        val keptTest = merged.tests.first { it.id == origTestId }
        val keptComm = merged.commissions.first { it.id == origCommId }
        assertEquals(800_00L, keptTest.entryPricePaise)
        assertEquals(origCommPaise, keptComm.commissionPaise)
        // Totals equal old + new (preserving existing discount 50)
        assertEquals(1200_00L, merged.entry.totalOriginalPricePaise)
        assertEquals(1150_00L, merged.entry.finalCollectedPaise)
        assertEquals(origCommPaise + mergeRes.addedCommissionPaise, merged.entry.totalCommissionPaise)

        // AuditLog ENTRY_MERGE present
        val mergeAudit = db.auditLogDao().observeAll().first().first { it.action == AuditAction.ENTRY_MERGE }
        assertEquals(initial.entry.id, mergeAudit.entityId)
        val snap = JSONObject(mergeAudit.snapshotJson)
        assertEquals(initial.entry.serialNo, snap.getInt("serial"))
        assertEquals(400_00L, snap.getLong("addedTotalPaise"))
        assertEquals(100_00L, snap.getLong("addedCommissionPaise"))
        assertEquals("CBC", snap.getJSONArray("addedTestNames").getString(0))
    }

    @Test
    fun `mergeTestsIntoExistingEntry with auto-pay updates single AUTO payment in place`() = runTest {
        val doc = DoctorEntity(
            id = "doc_merge_pay",
            name = "Dr. AutoMerge",
            defaultCommissionType = CommissionRateType.PERCENT,
            defaultCommissionValue = 5000L // 50%
        )
        repo.saveDoctor(doc)
        val usgTest = TestCatalogEntity(
            id = "t_usg_ap",
            name = "USG Pelvis",
            category = "Ultrasound",
            defaultPricePaise = 600_00L,
            level = TestLevel.NORMAL,
            department = TestDepartment.USG
        )
        val pathTest = TestCatalogEntity(
            id = "t_path_ap",
            name = "Lipid Profile",
            category = "Pathology",
            defaultPricePaise = 500_00L,
            level = TestLevel.NORMAL,
            department = TestDepartment.PATHOLOGY
        )
        repo.saveTest(usgTest)
        repo.saveTest(pathTest)
        repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.UPI)

        val initialRes = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-12-03",
                patientName = "Sita",
                patientAge = 29,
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
                        catalogPricePaise = 600_00L,
                        entryPricePaise = 600_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = true
            )
        )
        val firstAutoPayment = initialRes.autoPayment!!
        assertEquals(300_00L, firstAutoPayment.amountPaise)

        val mergeRes = repo.mergeTestsIntoExistingEntry(
            EntryMergeRequest(
                targetEntryId = initialRes.details.entry.id,
                addedTests = listOf(
                    EntryTestDraft(
                        testId = pathTest.id,
                        testName = pathTest.name,
                        category = pathTest.category,
                        level = pathTest.level,
                        department = pathTest.department,
                        catalogPricePaise = 500_00L,
                        entryPricePaise = 500_00L
                    )
                ),
                payCommissionNow = true
            )
        )
        assertEquals(250_00L, mergeRes.addedCommissionPaise)
        assertEquals(550_00L, mergeRes.autoPaidPaise)

        val entryPayments = db.paymentDao().getByEntryId(initialRes.details.entry.id)
        assertEquals(1, entryPayments.size)
        val updatedAuto = entryPayments.single()
        assertEquals(firstAutoPayment.id, updatedAuto.id)
        assertEquals(550_00L, updatedAuto.amountPaise)
        assertEquals(PaymentSource.AUTO, updatedAuto.source)
        assertEquals("AUTO #1 Sita", updatedAuto.reference)
    }

    @Test
    fun `deletePatientEntry after merge hard-removes AUTO payments and saves deletedAutoPayments in AuditLog snapshot`() = runTest {
        val doc = DoctorEntity(
            id = "doc_merge_del",
            name = "Dr. DelMerge",
            defaultCommissionType = CommissionRateType.PERCENT,
            defaultCommissionValue = 5000L
        )
        repo.saveDoctor(doc)
        val t1 = TestCatalogEntity(id = "td1", name = "USG KUB", category = "Ultrasound", defaultPricePaise = 600_00L, level = TestLevel.NORMAL, department = TestDepartment.USG)
        val t2 = TestCatalogEntity(id = "td2", name = "KFT", category = "Pathology", defaultPricePaise = 400_00L, level = TestLevel.NORMAL, department = TestDepartment.PATHOLOGY)
        repo.saveTest(t1)
        repo.saveTest(t2)
        repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.CASH)

        val initial = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-12-03",
                patientName = "Mohan",
                patientAge = 45,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(EntryTestDraft(testId = t1.id, testName = t1.name, category = t1.category, level = t1.level, department = t1.department, catalogPricePaise = 600_00L, entryPricePaise = 600_00L)),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = true
            )
        )
        repo.mergeTestsIntoExistingEntry(
            EntryMergeRequest(
                targetEntryId = initial.details.entry.id,
                addedTests = listOf(EntryTestDraft(testId = t2.id, testName = t2.name, category = t2.category, level = t2.level, department = t2.department, catalogPricePaise = 400_00L, entryPricePaise = 400_00L)),
                payCommissionNow = true
            )
        )

        // Delete merged entry
        repo.deletePatientEntry(initial.details.entry.id)

        val allEntryPayments = db.paymentDao().getByEntryId(initial.details.entry.id)
        assertTrue(allEntryPayments.isEmpty())

        val deleteAudit = db.auditLogDao().observeAll().first().first { it.action == AuditAction.ENTRY_DELETE }
        val snap = JSONObject(deleteAudit.snapshotJson)
        assertTrue(snap.has("entryPayments"))
        assertTrue(snap.has("deletedAutoPayments"))
        assertEquals(1, snap.getJSONArray("entryPayments").length())
        assertEquals(1, snap.getJSONArray("deletedAutoPayments").length())
        assertEquals(500_00L, snap.getLong("deletedAutoAmountPaise"))
    }

    @Test
    fun `mergeTestsIntoExistingEntry blocks locked month with MonthLockedException`() = runTest {
        val doc = DoctorEntity(id = "doc_ml", name = "Dr. Lock")
        repo.saveDoctor(doc)
        val t1 = TestCatalogEntity(id = "tl1", name = "USG", category = "Ultrasound", defaultPricePaise = 500_00L, level = TestLevel.NORMAL, department = TestDepartment.USG)
        val t2 = TestCatalogEntity(id = "tl2", name = "CBC", category = "Pathology", defaultPricePaise = 300_00L, level = TestLevel.NORMAL, department = TestDepartment.PATHOLOGY)
        repo.saveTest(t1)
        repo.saveTest(t2)

        val entry = repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-10-12",
                patientName = "Locked Patient",
                patientAge = 30,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(EntryTestDraft(testId = t1.id, testName = t1.name, category = t1.category, level = t1.level, department = t1.department, catalogPricePaise = 500_00L, entryPricePaise = 500_00L)),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )
        repo.lockMonth("2026-10")

        var blocked = false
        try {
            repo.mergeTestsIntoExistingEntry(
                EntryMergeRequest(
                    targetEntryId = entry.entry.id,
                    addedTests = listOf(EntryTestDraft(testId = t2.id, testName = t2.name, category = t2.category, level = t2.level, department = t2.department, catalogPricePaise = 300_00L, entryPricePaise = 300_00L))
                )
            )
        } catch (e: MonthLockedException) {
            blocked = e.monthKey == "2026-10"
        }
        assertTrue(blocked)
    }

    @Test
    fun `saveAndMergeScannedEntriesAtomic rolls back merge and new entries completely if any item fails`() = runTest {
        val doc = DoctorEntity(id = "doc_atomic_m", name = "Dr. Atomic", defaultCommissionType = CommissionRateType.PERCENT, defaultCommissionValue = 5000L)
        repo.saveDoctor(doc)
        val t1 = TestCatalogEntity(id = "tam1", name = "USG", category = "Ultrasound", defaultPricePaise = 500_00L, level = TestLevel.NORMAL, department = TestDepartment.USG)
        val t2 = TestCatalogEntity(id = "tam2", name = "CBC", category = "Pathology", defaultPricePaise = 300_00L, level = TestLevel.NORMAL, department = TestDepartment.PATHOLOGY)
        repo.saveTest(t1)
        repo.saveTest(t2)
        repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.CASH)

        val existing = repo.savePatientEntry(
            EntrySaveRequest(
                entryDate = "2026-12-04",
                patientName = "Pre Existing",
                patientAge = 40,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc.id,
                tests = listOf(EntryTestDraft(testId = t1.id, testName = t1.name, category = t1.category, level = t1.level, department = t1.department, catalogPricePaise = 500_00L, entryPricePaise = 500_00L)),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = true
            )
        )
        val initialEntriesCount = db.patientEntryDao().getAllEntries().size
        val initialPaymentsCount = db.paymentDao().observeAll().first().size

        // Valid new entry + invalid merge (empty addedTests triggers require() inside transaction after first new entry & valid merge)
        val anotherValidEntry = EntrySaveRequest(
            entryDate = "2026-12-04",
            patientName = "Second Patient",
            patientAge = 22,
            patientGender = Gender.FEMALE,
            patientMobile = "",
            doctorId = doc.id,
            tests = listOf(EntryTestDraft(testId = t2.id, testName = t2.name, category = t2.category, level = t2.level, department = t2.department, catalogPricePaise = 300_00L, entryPricePaise = 300_00L)),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            payCommissionNow = true
        )
        val validMerge = EntryMergeRequest(
            targetEntryId = existing.entry.id,
            addedTests = listOf(EntryTestDraft(testId = t2.id, testName = t2.name, category = t2.category, level = t2.level, department = t2.department, catalogPricePaise = 300_00L, entryPricePaise = 300_00L)),
            payCommissionNow = true
        )
        val failingMerge = EntryMergeRequest(
            targetEntryId = existing.entry.id,
            addedTests = emptyList(),
            payCommissionNow = true
        )

        var rolledBack = false
        try {
            repo.saveAndMergeScannedEntriesAtomic(
                ScanBatchSaveRequest(
                    newEntries = listOf(anotherValidEntry),
                    mergeEntries = listOf(validMerge, failingMerge)
                )
            )
        } catch (_: IllegalArgumentException) {
            rolledBack = true
        }
        assertTrue(rolledBack)
        assertEquals(initialEntriesCount, db.patientEntryDao().getAllEntries().size)
        assertEquals(initialPaymentsCount, db.paymentDao().observeAll().first().size)
        val reloaded = db.patientEntryDao().getWithDetailsById(existing.entry.id)!!
        assertEquals(1, reloaded.tests.size)
        assertEquals(500_00L, reloaded.entry.finalCollectedPaise)
    }
}
