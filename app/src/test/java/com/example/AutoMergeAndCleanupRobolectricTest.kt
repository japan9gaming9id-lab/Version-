package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.AuditAction
import com.example.data.model.CommissionRateType
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.data.repository.EntrySaveRequest
import com.example.data.repository.EntryTestDraft
import com.example.data.repository.LabRepository
import com.example.data.repository.MonthLockedException
import com.example.data.repository.PatientEntrySaveOutcome
import com.example.domain.DuplicateEntryPlanner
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
class AutoMergeAndCleanupRobolectricTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: LabRepository

    private lateinit var docA: DoctorEntity
    private lateinit var docB: DoctorEntity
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

        docA = DoctorEntity(
            id = "doc-a",
            name = "Dr. Sharma",
            defaultCommissionType = CommissionRateType.NONE,
            defaultCommissionValue = 0L
        )
        docB = DoctorEntity(
            id = "doc-b",
            name = "Dr. Verma",
            defaultCommissionType = CommissionRateType.NONE,
            defaultCommissionValue = 0L
        )
        repo.saveDoctor(docA)
        repo.saveDoctor(docB)

        usgTest = TestCatalogEntity(
            id = "t-usg",
            name = "USG - W/A",
            category = "Ultrasound",
            department = TestDepartment.USG,
            level = TestLevel.NORMAL,
            defaultPricePaise = 800_00L // 50% default = 400
        )
        cbcTest = TestCatalogEntity(
            id = "t-cbc",
            name = "CBC",
            category = "Pathology",
            department = TestDepartment.PATHOLOGY,
            level = TestLevel.NORMAL,
            defaultPricePaise = 500_00L // 30% default = 150
        )
        lftTest = TestCatalogEntity(
            id = "t-lft",
            name = "L.F.T.",
            category = "Pathology",
            department = TestDepartment.PATHOLOGY,
            level = TestLevel.NORMAL,
            defaultPricePaise = 500_00L // 30% default = 150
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

    private fun draftOf(
        test: TestCatalogEntity,
        pricePaise: Long = test.defaultPricePaise,
        manualType: CommissionRateType = CommissionRateType.NONE,
        manualValue: Long = 0L
    ) = EntryTestDraft(
        testId = test.id,
        testName = test.name,
        category = test.category,
        level = test.level,
        department = test.department,
        catalogPricePaise = test.defaultPricePaise,
        entryPricePaise = pricePaise,
        manualCommissionType = manualType,
        manualCommissionValue = manualValue
    )

    private fun req(
        date: String = "2026-12-04",
        name: String = "Ram Kumar",
        age: Int? = 32,
        doctorId: String? = docA.id,
        tests: List<EntryTestDraft> = listOf(draftOf(usgTest)),
        payNow: Boolean? = true
    ) = EntrySaveRequest(
        entryDate = date,
        patientName = name,
        patientAge = age,
        patientGender = Gender.MALE,
        patientMobile = "",
        doctorId = doctorId,
        tests = tests,
        discountPaise = 0L,
        manualOverrideType = CommissionRateType.NONE,
        manualOverrideValue = 0L,
        payCommissionNow = payNow,
        autoPayMethod = PaymentMethod.CASH
    )

    @Test
    fun `same day USG then Pathology auto-merges into lowest serial updates totals auto-pay and audits`() = runTest {
        val first = repo.saveOrAutoMergePatientEntry(
            request = req(tests = listOf(draftOf(usgTest))),
            autoMergeEnabled = true
        )
        assertTrue(first is PatientEntrySaveOutcome.SavedNew)
        val firstEntry = (first as PatientEntrySaveOutcome.SavedNew).result.details
        assertEquals(1, firstEntry.entry.serialNo)

        val second = repo.saveOrAutoMergePatientEntry(
            request = req(name = "Ramkumar", age = null, tests = listOf(draftOf(cbcTest))),
            autoMergeEnabled = true
        )
        assertTrue(second is PatientEntrySaveOutcome.Merged)
        val merged = (second as PatientEntrySaveOutcome.Merged).result
        assertEquals(1, merged.targetSerialNo)
        assertEquals(listOf("CBC"), merged.addedTestNames)
        assertEquals(2, merged.details.tests.size)
        assertEquals(1300_00L, merged.details.entry.finalCollectedPaise)
        assertEquals(550_00L, merged.details.entry.totalCommissionPaise)
        assertEquals(550_00L, merged.autoPaidPaise)

        // Still only ONE entry for this date
        val allEntries = repo.entriesFlow.first()
        assertEquals(1, allEntries.size)

        val doctorPayments = db.paymentDao().getAll().filter { it.doctorId == docA.id }
        assertEquals(1, doctorPayments.size)
        assertEquals(550_00L, doctorPayments.single().amountPaise)
        assertEquals(PaymentSource.AUTO, doctorPayments.single().source)
        assertEquals("AUTO #1 Ram Kumar", doctorPayments.single().reference)

        val mergeAudits = db.auditLogDao().observeAll().first().filter { it.action == AuditAction.ENTRY_MERGE }
        assertEquals(1, mergeAudits.size)
    }

    @Test
    fun `all duplicate tests returns AlreadyEntered without modifying existing entry`() = runTest {
        repo.saveOrAutoMergePatientEntry(req(tests = listOf(draftOf(cbcTest))), autoMergeEnabled = true)
        val second = repo.saveOrAutoMergePatientEntry(
            request = req(tests = listOf(draftOf(cbcTest))),
            autoMergeEnabled = true
        )
        assertTrue(second is PatientEntrySaveOutcome.AlreadyEntered)
        val ae = second as PatientEntrySaveOutcome.AlreadyEntered
        assertEquals(1, ae.targetEntry.entry.serialNo)
        assertEquals(listOf("CBC"), ae.skippedTestNames)
        assertEquals(1, repo.entriesFlow.first().size)
        assertEquals(1, repo.entriesFlow.first().single().tests.size)
    }

    @Test
    fun `partial duplicate plus new test drops duplicate and adds only new test`() = runTest {
        repo.saveOrAutoMergePatientEntry(req(tests = listOf(draftOf(cbcTest))), autoMergeEnabled = true)
        val second = repo.saveOrAutoMergePatientEntry(
            request = req(tests = listOf(draftOf(cbcTest), draftOf(lftTest))),
            autoMergeEnabled = true
        )
        assertTrue(second is PatientEntrySaveOutcome.Merged)
        val merged = (second as PatientEntrySaveOutcome.Merged).result
        assertEquals(listOf("L.F.T."), merged.addedTestNames)
        assertEquals(listOf("CBC"), merged.skippedTestNames)
        assertEquals(2, merged.details.tests.size)
        assertEquals(1000_00L, merged.details.entry.finalCollectedPaise)
        assertEquals(300_00L, merged.details.entry.totalCommissionPaise)
    }

    @Test
    fun `unsure 1-2yr age diff or close name returns NeedsMergeChoice even when autoMergeEnabled is true`() = runTest {
        val first = repo.saveOrAutoMergePatientEntry(
            req(name = "Ramesh Sharma", age = 35, tests = listOf(draftOf(usgTest))),
            autoMergeEnabled = true
        ) as PatientEntrySaveOutcome.SavedNew

        val ageDiff = repo.saveOrAutoMergePatientEntry(
            req(name = "Ramesh Sharma", age = 37, tests = listOf(draftOf(cbcTest))),
            autoMergeEnabled = true
        )
        assertTrue(ageDiff is PatientEntrySaveOutcome.NeedsMergeChoice)
        val c1 = (ageDiff as PatientEntrySaveOutcome.NeedsMergeChoice).candidates
        assertEquals(1, c1.size)
        assertTrue(c1[0].isUnsure)

        val closeName = repo.saveOrAutoMergePatientEntry(
            req(name = "Ramesha Sharma", age = 35, tests = listOf(draftOf(cbcTest))),
            autoMergeEnabled = true
        )
        assertTrue(closeName is PatientEntrySaveOutcome.NeedsMergeChoice)
        assertTrue((closeName as PatientEntrySaveOutcome.NeedsMergeChoice).candidates.single().isUnsure)

        // Explicit target still merges cleanly
        val forced = repo.saveOrAutoMergePatientEntry(
            request = req(name = "Ramesh Sharma", age = 37, tests = listOf(draftOf(cbcTest))),
            autoMergeEnabled = true,
            explicitMergeTargetEntryId = first.result.details.entry.id
        )
        assertTrue(forced is PatientEntrySaveOutcome.Merged)
        assertEquals(2, repo.entriesFlow.first().single().tests.size)
    }

    @Test
    fun `different doctor or bypassAutoMerge creates separate entry and autoMergeEnabled=false asks user`() = runTest {
        repo.saveOrAutoMergePatientEntry(req(doctorId = docA.id, tests = listOf(draftOf(usgTest))), autoMergeEnabled = true)

        val diffDoc = repo.saveOrAutoMergePatientEntry(
            req(doctorId = docB.id, tests = listOf(draftOf(cbcTest))),
            autoMergeEnabled = true
        )
        assertTrue(diffDoc is PatientEntrySaveOutcome.SavedNew)
        assertEquals(2, (diffDoc as PatientEntrySaveOutcome.SavedNew).result.details.entry.serialNo)

        val autoOff = repo.saveOrAutoMergePatientEntry(
            req(doctorId = docA.id, tests = listOf(draftOf(cbcTest))),
            autoMergeEnabled = false
        )
        assertTrue(autoOff is PatientEntrySaveOutcome.NeedsMergeChoice)
        assertFalse((autoOff as PatientEntrySaveOutcome.NeedsMergeChoice).candidates.single().isUnsure)

        val bypassed = repo.saveOrAutoMergePatientEntry(
            req(doctorId = docA.id, tests = listOf(draftOf(cbcTest))),
            autoMergeEnabled = true,
            bypassAutoMerge = true
        )
        assertTrue(bypassed is PatientEntrySaveOutcome.SavedNew)
        assertEquals(3, repo.entriesFlow.first().size)
    }

    @Test
    fun `cleanup tool merges old split entries #7 and #17 fixes duplicate commission keeps manual payment and reverses duplicate auto-pay`() = runTest {
        // Save #1-#6 fillers? Just save #7 & #17 via serial manipulation or sequential saves.
        // We save #1 with USG(manual 250) + CBC(manual 100) [comm 350? Let's match 550->350 exact math]:
        // Entry #1: USG(600, manual 150) + CBC dup(500, manual 200) -> 350 comm
        // Wait: even simpler:
        // Entry A (serial 1): USG (comm 250)
        // Entry B (serial 2): CBC dup (comm 200) + LFT (comm 100) -> old group = 250 + 300 = 550! Wait: if Entry A already has CBC (comm 200) + X (50)?
        // Better:
        // Entry A: USG(manual 150) + CBC(manual 200) = 350 total comm
        // Entry B: CBC(manual 200) = 200 comm
        // Old combined comm = 350 + 200 = 550; after merge (CBC dropped once) = 350!
        val e1 = repo.savePatientEntryWithResult(
            req(
                tests = listOf(
                    draftOf(usgTest, pricePaise = 800_00L, manualType = CommissionRateType.FIXED, manualValue = 150_00L),
                    draftOf(cbcTest, pricePaise = 500_00L, manualType = CommissionRateType.FIXED, manualValue = 200_00L)
                )
            )
        )
        // Entry 2 has repeated CBC (manual 200) AND new LFT (manual 100) -> wait: if Entry 2 has repeated CBC(200) only: 350+200=550 -> 350.
        // Better also add a new LFT on Entry 2 (manual 100) with Entry 1 having USG(150)+CBC(100) -> 250, Entry 2 has CBC(200)+LFT(100) -> 300 => old = 550, new kept = 250+100 = 350!
        // Reset cleanly: let's actually write exactly that!
        repo.deletePatientEntry(e1.details.entry.id)

        val keptInit = repo.savePatientEntryWithResult(
            req(
                tests = listOf(
                    draftOf(usgTest, pricePaise = 800_00L, manualType = CommissionRateType.FIXED, manualValue = 150_00L),
                    draftOf(cbcTest, pricePaise = 500_00L, manualType = CommissionRateType.FIXED, manualValue = 100_00L)
                ),
                payNow = false // paid manually via recordPayment
            )
        )
        // Record a MANUAL payment of 100 on docA (should stay completely untouched!)
        repo.recordPayment(docA.id, "2026-12-04", 100_00L, PaymentMethod.UPI, "MANUAL-REF-1", "Manual settle")

        // Create second entry (bypassing auto-merge) with overlapping CBC(200) + new LFT(100), auto-paid 300
        val dupEntry = repo.savePatientEntryWithResult(
            req(
                name = "Ramkumar",
                tests = listOf(
                    draftOf(cbcTest, pricePaise = 500_00L, manualType = CommissionRateType.FIXED, manualValue = 200_00L),
                    draftOf(lftTest, pricePaise = 500_00L, manualType = CommissionRateType.FIXED, manualValue = 100_00L)
                ),
                payNow = true
            )
        )
        assertEquals(1, keptInit.details.entry.serialNo)
        assertEquals(2, dupEntry.details.entry.serialNo)

        val scan = DuplicateEntryPlanner.scan(repo.entriesFlow.first(), emptySet())
        assertEquals(1, scan.exactGroupsCount)
        val group = scan.groups.single()
        assertEquals(550_00L, group.oldGroupCommissionPaise)
        assertEquals(350_00L, group.newKeptCommissionPaise)
        assertEquals(200_00L, group.commissionReductionPaise)

        val result = repo.mergeDuplicateEntryGroupsAtomic(listOf(group))
        assertEquals(1, result.groupsMergedCount)
        assertEquals(1, result.entriesRemovedCount)
        assertEquals(200_00L, result.commissionCorrectedPaise)

        val remainingEntries = repo.entriesFlow.first()
        assertEquals(1, remainingEntries.size)
        val survivor = remainingEntries.single()
        assertEquals(1, survivor.entry.serialNo)
        assertEquals(3, survivor.tests.size) // USG + CBC + LFT
        assertEquals(350_00L, survivor.entry.totalCommissionPaise)
        assertEquals(1800_00L, survivor.entry.finalCollectedPaise)

        val payments = db.paymentDao().getAll().filter { it.doctorId == docA.id }
        // Manual payment still intact
        assertTrue(payments.any { it.source == PaymentSource.MANUAL && it.reference == "MANUAL-REF-1" && it.amountPaise == 100_00L })
        // Duplicate entry AUTO payment hard-deleted and survivor entry gets single updated AUTO row (350)
        val autoPayments = payments.filter { it.source == PaymentSource.AUTO }
        assertEquals(1, autoPayments.size)
        assertEquals(survivor.entry.id, autoPayments.single().entryId)
        assertEquals(350_00L, autoPayments.single().amountPaise)
        assertEquals(-100_00L, repo.getDoctorPendingPaise(docA.id)) // 100 manual advance

        val auditLogs = db.auditLogDao().observeAll().first()
        assertTrue(auditLogs.any { it.action == AuditAction.DUPLICATE_ENTRY_MERGE })
    }

    @Test
    fun `cleanup tool refuses to modify locked month`() = runTest {
        repo.savePatientEntryWithResult(req(date = "2026-10-12", tests = listOf(draftOf(usgTest))))
        repo.savePatientEntryWithResult(req(date = "2026-10-12", tests = listOf(draftOf(cbcTest))))
        val unlockedScan = DuplicateEntryPlanner.scan(repo.entriesFlow.first(), emptySet())
        assertEquals(1, unlockedScan.groups.size)

        repo.lockMonth("2026-10")
        var blocked = false
        try {
            repo.mergeDuplicateEntryGroupsAtomic(unlockedScan.groups)
        } catch (_: MonthLockedException) {
            blocked = true
        }
        assertTrue(blocked)
        assertEquals(2, repo.entriesFlow.first().size)
    }
}
