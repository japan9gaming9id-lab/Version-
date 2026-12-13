package com.example

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.backup.CsvBackupManager
import com.example.backup.RestoreMode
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
import com.example.data.repository.PriceAdjustAuditLine
import com.example.data.repository.PriceAdjustmentAuditInfo
import com.example.domain.AllocationLineInput
import com.example.domain.CommissionEngine
import com.example.domain.DoctorMatchResult
import com.example.domain.MatchedTestLine
import com.example.domain.MergedPatientEntry
import com.example.domain.PriceAllocationMode
import com.example.domain.PriceAllocator
import com.example.domain.RegisterMerger
import com.example.domain.RegisterPageType
import com.example.domain.SourcePatientRow
import com.example.domain.TestMatchResult
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.scan.ScanDraftCodec
import com.example.scan.ScanMergeStepState
import com.example.ui.LabViewModel
import com.example.ui.screens.ScanRegisterScreen
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.MedicoTheme
import com.example.ui.theme.ProvideAppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import android.os.Looper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = MedicoApp::class)
class TotalAmountReceivedSplitTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: MedicoApp
    private lateinit var db: AppDatabase
    private lateinit var repo: LabRepository
    private lateinit var backupManager: CsvBackupManager

    private lateinit var doc50: DoctorEntity
    private lateinit var usgWa: TestCatalogEntity
    private lateinit var pathCbc: TestCatalogEntity
    private lateinit var pathLft: TestCatalogEntity

    private suspend fun clearDb() {
        withContext(Dispatchers.IO) {
            db.clearAllTables()
        }
    }

    @Before
    fun setup() {
        runBlocking {
            app = ApplicationProvider.getApplicationContext()
            db = app.database
            repo = app.repository
            backupManager = CsvBackupManager(db, repo)
            clearDb()
            app.settingsDataStore.clearScanDraft()

            doc50 = DoctorEntity(
                id = "doc-split-50",
                name = "Dr. Sharma",
                defaultCommissionType = CommissionRateType.PERCENT,
                defaultCommissionValue = 5000L
            )
            usgWa = TestCatalogEntity(
                id = "test-wa",
                name = "USG W/A",
                category = "Ultrasound",
                department = TestDepartment.USG,
                level = TestLevel.NORMAL,
                defaultPricePaise = 800_00L
            )
            pathCbc = TestCatalogEntity(
                id = "test-cbc",
                name = "CBC",
                category = "Pathology",
                department = TestDepartment.PATHOLOGY,
                level = TestLevel.NORMAL,
                defaultPricePaise = 400_00L
            )
            pathLft = TestCatalogEntity(
                id = "test-lft",
                name = "LFT",
                category = "Pathology",
                department = TestDepartment.PATHOLOGY,
                level = TestLevel.NORMAL,
                defaultPricePaise = 400_00L
            )
            repo.saveDoctor(doc50)
            repo.saveTest(usgWa)
            repo.saveTest(pathCbc)
            repo.saveTest(pathLft)
            repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.CASH)
        }
    }

    @After
    fun teardown() {
        runBlocking {
            app.settingsDataStore.clearScanDraft()
            clearDb()
        }
    }

    @Test
    fun `1 proportional split 800 plus 400 with received 800 yields 533 plus 267 equals 800`() {
        val result = PriceAllocator.allocateTotal(
            lines = listOf(
                AllocationLineInput("wa", 800_00L),
                AllocationLineInput("cbc", 400_00L)
            ),
            receivedPaise = 800_00L,
            mode = PriceAllocationMode.PROPORTIONAL
        )

        assertFalse(result.hasError)
        assertFalse(result.hasOverchargeWarning)
        assertEquals(1200_00L, result.listTotalPaise)
        assertEquals(800_00L, result.adjustedTotalPaise)
        assertEquals(400_00L, result.discountPaise)
        assertEquals(0L, result.overchargePaise)
        assertEquals(533_00L, result.adjustedPricesByLineId["wa"])
        assertEquals(267_00L, result.adjustedPricesByLineId["cbc"])
        assertEquals(800_00L, result.adjustedPricesByLineId.values.sum())
    }

    @Test
    fun `2 rounding case with 3 tests received 1000 sums to exactly 1000`() {
        val resultEqual = PriceAllocator.allocateTotal(
            lines = listOf(
                AllocationLineInput("t1", 400_00L),
                AllocationLineInput("t2", 400_00L),
                AllocationLineInput("t3", 400_00L)
            ),
            receivedPaise = 1000_00L
        )
        assertFalse(resultEqual.hasError)
        assertEquals(1000_00L, resultEqual.adjustedPricesByLineId.values.sum())
        assertEquals(334_00L, resultEqual.adjustedPricesByLineId["t1"])
        assertEquals(333_00L, resultEqual.adjustedPricesByLineId["t2"])
        assertEquals(333_00L, resultEqual.adjustedPricesByLineId["t3"])

        val resultUnequal = PriceAllocator.allocateTotal(
            lines = listOf(
                AllocationLineInput("a", 500_00L),
                AllocationLineInput("b", 400_00L),
                AllocationLineInput("c", 300_00L)
            ),
            receivedPaise = 1000_00L
        )
        assertFalse(resultUnequal.hasError)
        assertEquals(1000_00L, resultUnequal.adjustedTotalPaise)
        assertEquals(1000_00L, resultUnequal.adjustedPricesByLineId.values.sum())
    }

    @Test
    fun `3 manual lock WA 800 with received 800 sets CBC to 0 totaling 800`() {
        val result = PriceAllocator.allocateTotal(
            lines = listOf(
                AllocationLineInput("wa", 800_00L, lockedPricePaise = 800_00L),
                AllocationLineInput("cbc", 400_00L)
            ),
            receivedPaise = 800_00L,
            mode = PriceAllocationMode.MANUAL_LOCK,
            lockedLineIds = setOf("wa")
        )

        assertFalse(result.hasError)
        assertEquals(800_00L, result.adjustedPricesByLineId["wa"])
        assertEquals(0L, result.adjustedPricesByLineId["cbc"])
        assertEquals(800_00L, result.adjustedTotalPaise)
        assertEquals(setOf("wa"), result.lockedLineIds)
    }

    @Test
    fun `4 locked prices exceeding total returns error and marks entry invalid`() {
        val result = PriceAllocator.allocateTotal(
            lines = listOf(
                AllocationLineInput("wa", 800_00L, lockedPricePaise = 900_00L),
                AllocationLineInput("cbc", 400_00L)
            ),
            receivedPaise = 800_00L,
            mode = PriceAllocationMode.MANUAL_LOCK,
            lockedLineIds = setOf("wa")
        )

        assertTrue(result.hasError)
        assertEquals(PriceAllocator.ERROR_LOCKED_EXCEEDS_TOTAL, result.errorMessage)

        val scanRow = MergedPatientEntry(
            patientName = "Ramesh",
            age = "30",
            rawDoctorName = doc50.name,
            doctorMatch = DoctorMatchResult.Matched(doc50),
            tests = listOf(
                MatchedTestLine(
                    lineId = "wa",
                    pageType = RegisterPageType.USG,
                    rawTestName = "USG W/A",
                    matchResult = TestMatchResult.Matched(usgWa),
                    catalogPricePaise = 800_00L,
                    entryPricePaise = 900_00L,
                    listPricePaise = 800_00L,
                    isPriceLocked = true
                ),
                MatchedTestLine(
                    lineId = "cbc",
                    pageType = RegisterPageType.PATHOLOGY,
                    rawTestName = "CBC",
                    matchResult = TestMatchResult.Matched(pathCbc),
                    catalogPricePaise = 400_00L,
                    entryPricePaise = 0L,
                    listPricePaise = 400_00L
                )
            ),
            receivedTotalText = "800",
            receivedTotalPaise = 800_00L,
            allocationMode = PriceAllocationMode.MANUAL_LOCK,
            lockedLineIds = setOf("wa")
        )
        assertTrue(scanRow.hasAllocationError)
        assertTrue(scanRow.hasProblem)
    }

    @Test
    fun `5 received greater than list total scales up proportionally with overcharge warning`() {
        val result = PriceAllocator.allocateTotal(
            lines = listOf(
                AllocationLineInput("wa", 800_00L),
                AllocationLineInput("cbc", 400_00L)
            ),
            receivedPaise = 1500_00L,
            mode = PriceAllocationMode.PROPORTIONAL
        )

        assertFalse(result.hasError)
        assertTrue(result.hasOverchargeWarning)
        assertEquals(PriceAllocator.WARNING_RECEIVED_MORE_THAN_LIST, result.warningMessage)
        assertEquals(0L, result.discountPaise)
        assertEquals(300_00L, result.overchargePaise)
        assertEquals(1000_00L, result.adjustedPricesByLineId["wa"])
        assertEquals(500_00L, result.adjustedPricesByLineId["cbc"])
        assertEquals(1500_00L, result.adjustedTotalPaise)
    }

    @Test
    fun `6 adding a test re-splits preserving typed total`() {
        val sourceRow = SourcePatientRow(
            pageType = RegisterPageType.USG,
            pageIndex = 0,
            rawPatientName = "Sita Devi",
            rawAge = "30",
            parsedAge = 30,
            rawDoctorName = doc50.name,
            doctorMatch = DoctorMatchResult.Matched(doc50),
            tests = listOf(
                MatchedTestLine(
                    lineId = "l1",
                    pageType = RegisterPageType.USG,
                    rawTestName = usgWa.name,
                    matchResult = TestMatchResult.Matched(usgWa)
                ),
                MatchedTestLine(
                    lineId = "l2",
                    pageType = RegisterPageType.PATHOLOGY,
                    rawTestName = pathCbc.name,
                    matchResult = TestMatchResult.Matched(pathCbc)
                )
            )
        )
        val initialRow = RegisterMerger.singleSourceToMerged(sourceRow)
        val draftJson = ScanDraftCodec.encodeDraft(
            ScanDraftCodec.fromReviewEntries(
                entryDate = "2026-12-10",
                payCommissionNow = true,
                entries = listOf(initialRow),
                preMergeEntries = listOf(initialRow),
                mergeStepState = ScanMergeStepState.SKIPPED_MERGE
            )
        )
        val viewModel = LabViewModel(app, SavedStateHandle())
        mountScanScreenAndLoadDraft(viewModel, draftJson)

        composeRule.runOnUiThread {
            viewModel.updateScannedReceivedTotal(initialRow.id, "800")
        }
        composeRule.waitForIdle()
        var updated = viewModel.scanState.value.reviewEntries.single()
        assertEquals(533_00L, updated.tests[0].entryPricePaise)
        assertEquals(267_00L, updated.tests[1].entryPricePaise)

        composeRule.runOnUiThread {
            viewModel.addScannedTest(initialRow.id, pathLft)
        }
        composeRule.waitForIdle()
        updated = viewModel.scanState.value.reviewEntries.single()

        assertEquals(3, updated.tests.size)
        assertEquals(800_00L, updated.receivedTotalPaise)
        assertEquals(1600_00L, updated.allocationResult().listTotalPaise)
        assertEquals(800_00L, updated.tests.sumOf { it.entryPricePaise })
        assertEquals(400_00L, updated.tests[0].entryPricePaise)
        assertEquals(200_00L, updated.tests[1].entryPricePaise)
        assertEquals(200_00L, updated.tests[2].entryPricePaise)
        assertEquals("Total kept at ₹800, prices re-split", updated.resplitNote)
    }

    @Test
    fun `7 commission for 1200 list and 800 received at 50 percent equals 400`() = runBlocking {
        val alloc = PriceAllocator.allocateTotal(
            lines = listOf(
                AllocationLineInput("wa", 800_00L),
                AllocationLineInput("cbc", 400_00L)
            ),
            receivedPaise = 800_00L
        )
        val waAdj = alloc.adjustedPricesByLineId.getValue("wa")
        val cbcAdj = alloc.adjustedPricesByLineId.getValue("cbc")

        val result = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-12-10",
                patientName = "Rohan",
                patientAge = 32,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc50.id,
                tests = listOf(
                    EntryTestDraft(
                        draftId = "wa",
                        testId = usgWa.id,
                        testName = usgWa.name,
                        category = usgWa.category,
                        level = usgWa.level,
                        department = usgWa.department,
                        catalogPricePaise = 800_00L,
                        entryPricePaise = waAdj,
                        listPricePaise = 800_00L
                    ),
                    EntryTestDraft(
                        draftId = "cbc",
                        testId = pathCbc.id,
                        testName = pathCbc.name,
                        category = pathCbc.category,
                        level = pathCbc.level,
                        department = pathCbc.department,
                        catalogPricePaise = 400_00L,
                        entryPricePaise = cbcAdj,
                        listPricePaise = 400_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                priceAdjustment = PriceAdjustmentAuditInfo(
                    listTotalPaise = 1200_00L,
                    receivedTotalPaise = 800_00L,
                    allocationMode = PriceAllocationMode.PROPORTIONAL,
                    lines = listOf(
                        PriceAdjustAuditLine("USG W/A", 800_00L, waAdj, 266_50L),
                        PriceAdjustAuditLine("CBC", 400_00L, cbcAdj, 133_50L)
                    )
                )
            )
        )

        assertEquals(800_00L, result.details.entry.totalOriginalPricePaise)
        assertEquals(800_00L, result.details.entry.finalCollectedPaise)
        assertEquals(400_00L, result.details.entry.totalCommissionPaise)
        assertEquals(listOf(533_00L, 267_00L), result.details.tests.map { it.entryPricePaise })
        assertEquals(listOf(800_00L, 400_00L), result.details.tests.map { it.listPricePaise })
    }

    @Test
    fun `8 per-test manual rupee commission exceeding adjusted price is rejected`() = runBlocking {
        val validation = CommissionEngine.validateLineManualCommission(
            pricePaise = 267_00L,
            manualType = CommissionRateType.FIXED,
            manualValue = 300_00L
        )
        assertTrue(validation is CommissionEngine.LineCommissionValidation.ExceedsPrice)

        var threw = false
        try {
            repo.savePatientEntryWithResult(
                EntrySaveRequest(
                    entryDate = "2026-12-10",
                    patientName = "Invalid Comm",
                    patientAge = 28,
                    patientGender = Gender.MALE,
                    patientMobile = "",
                    doctorId = doc50.id,
                    tests = listOf(
                        EntryTestDraft(
                            draftId = "cbc",
                            testId = pathCbc.id,
                            testName = pathCbc.name,
                            category = pathCbc.category,
                            level = pathCbc.level,
                            department = pathCbc.department,
                            catalogPricePaise = 400_00L,
                            entryPricePaise = 267_00L,
                            listPricePaise = 400_00L,
                            manualCommissionType = CommissionRateType.FIXED,
                            manualCommissionValue = 300_00L
                        )
                    ),
                    discountPaise = 0L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L
                )
            )
        } catch (e: IllegalArgumentException) {
            threw = e.message?.contains("cannot exceed", ignoreCase = true) == true
        }
        assertTrue(threw)
    }

    @Test
    fun `9 empty total keeps list prices and commission 600`() = runBlocking {
        val alloc = PriceAllocator.allocateTotal(
            lines = listOf(
                AllocationLineInput("wa", 800_00L),
                AllocationLineInput("cbc", 400_00L)
            ),
            receivedPaise = null
        )
        assertFalse(alloc.isActive)
        assertEquals(800_00L, alloc.adjustedPricesByLineId["wa"])
        assertEquals(400_00L, alloc.adjustedPricesByLineId["cbc"])
        assertEquals(1200_00L, alloc.adjustedTotalPaise)

        val saved = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-12-10",
                patientName = "List Price Patient",
                patientAge = 40,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = doc50.id,
                tests = listOf(
                    EntryTestDraft(
                        draftId = "wa",
                        testId = usgWa.id,
                        testName = usgWa.name,
                        category = usgWa.category,
                        level = usgWa.level,
                        department = usgWa.department,
                        catalogPricePaise = 800_00L,
                        entryPricePaise = 800_00L,
                        listPricePaise = 800_00L
                    ),
                    EntryTestDraft(
                        draftId = "cbc",
                        testId = pathCbc.id,
                        testName = pathCbc.name,
                        category = pathCbc.category,
                        level = pathCbc.level,
                        department = pathCbc.department,
                        catalogPricePaise = 400_00L,
                        entryPricePaise = 400_00L,
                        listPricePaise = 400_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )

        assertEquals(1200_00L, saved.details.entry.totalOriginalPricePaise)
        assertEquals(600_00L, saved.details.entry.totalCommissionPaise)
    }

    @Test
    fun `10 auto payment syncs to 400 after price adjustment and logs PRICE_ADJUST audit`() = runBlocking {
        val initial = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-12-10",
                patientName = "AutoSync Patient",
                patientAge = 35,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc50.id,
                tests = listOf(
                    EntryTestDraft(
                        draftId = "wa",
                        testId = usgWa.id,
                        testName = usgWa.name,
                        category = usgWa.category,
                        level = usgWa.level,
                        department = usgWa.department,
                        catalogPricePaise = 800_00L,
                        entryPricePaise = 800_00L,
                        listPricePaise = 800_00L
                    ),
                    EntryTestDraft(
                        draftId = "cbc",
                        testId = pathCbc.id,
                        testName = pathCbc.name,
                        category = pathCbc.category,
                        level = pathCbc.level,
                        department = pathCbc.department,
                        catalogPricePaise = 400_00L,
                        entryPricePaise = 400_00L,
                        listPricePaise = 400_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = true
            )
        )
        assertEquals(600_00L, initial.autoPaidPaise)

        val edited = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                existingEntryId = initial.details.entry.id,
                entryDate = "2026-12-10",
                patientName = "AutoSync Patient",
                patientAge = 35,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doc50.id,
                tests = listOf(
                    EntryTestDraft(
                        draftId = "wa",
                        testId = usgWa.id,
                        testName = usgWa.name,
                        category = usgWa.category,
                        level = usgWa.level,
                        department = usgWa.department,
                        catalogPricePaise = 800_00L,
                        entryPricePaise = 533_00L,
                        listPricePaise = 800_00L
                    ),
                    EntryTestDraft(
                        draftId = "cbc",
                        testId = pathCbc.id,
                        testName = pathCbc.name,
                        category = pathCbc.category,
                        level = pathCbc.level,
                        department = pathCbc.department,
                        catalogPricePaise = 400_00L,
                        entryPricePaise = 267_00L,
                        listPricePaise = 400_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = true,
                priceAdjustment = PriceAdjustmentAuditInfo(
                    listTotalPaise = 1200_00L,
                    receivedTotalPaise = 800_00L,
                    allocationMode = PriceAllocationMode.PROPORTIONAL,
                    lines = listOf(
                        PriceAdjustAuditLine("USG W/A", 800_00L, 533_00L, 266_50L),
                        PriceAdjustAuditLine("CBC", 400_00L, 267_00L, 133_50L)
                    )
                )
            )
        )

        assertEquals(400_00L, edited.details.entry.totalCommissionPaise)
        val autoPayments = db.paymentDao().observeAll().first()
            .filter { it.entryId == initial.details.entry.id && !it.isReversal && it.source == PaymentSource.AUTO }
        assertEquals(1, autoPayments.size)
        assertEquals(400_00L, autoPayments.single().amountPaise)

        val audits = db.auditLogDao().getAll()
        assertTrue(audits.any { it.action == AuditAction.PRICE_ADJUST && it.entityId == initial.details.entry.id })
    }

    @Test
    fun `11 Room MIGRATION_6_7 keeps old rows with listPricePaise equal to entryPricePaise`() {
        val dbName = "migration_6_7_test.db"
        val dbFile = app.getDatabasePath(dbName)
        if (dbFile.exists()) dbFile.delete()
        File("${dbFile.path}-wal").delete()
        File("${dbFile.path}-shm").delete()

        val v6Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(app)
                .name(dbFile.path)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `patient_entries` (
                                `id` TEXT NOT NULL,
                                `entryDate` TEXT NOT NULL,
                                `serialNo` INTEGER NOT NULL,
                                `patientName` TEXT NOT NULL,
                                `patientAge` INTEGER,
                                `patientGender` TEXT NOT NULL,
                                `patientMobile` TEXT NOT NULL,
                                `doctorId` TEXT,
                                `doctorNameSnapshot` TEXT NOT NULL,
                                `totalOriginalPricePaise` INTEGER NOT NULL,
                                `discountPaise` INTEGER NOT NULL,
                                `finalCollectedPaise` INTEGER NOT NULL,
                                `totalCommissionPaise` INTEGER NOT NULL,
                                `manualOverrideType` TEXT NOT NULL,
                                `manualOverrideValue` INTEGER NOT NULL,
                                `notes` TEXT NOT NULL,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `entry_tests` (
                                `id` TEXT NOT NULL,
                                `entryId` TEXT NOT NULL,
                                `testId` TEXT,
                                `testNameSnapshot` TEXT NOT NULL,
                                `categorySnapshot` TEXT NOT NULL,
                                `levelSnapshot` TEXT NOT NULL,
                                `departmentSnapshot` TEXT NOT NULL,
                                `catalogPricePaise` INTEGER NOT NULL,
                                `entryPricePaise` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`id`),
                                FOREIGN KEY(`entryId`) REFERENCES `patient_entries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val rawV6Db = v6Helper.writableDatabase
        rawV6Db.execSQL(
            """
            INSERT INTO patient_entries (
                id, entryDate, serialNo, patientName, patientAge, patientGender, patientMobile,
                doctorId, doctorNameSnapshot, totalOriginalPricePaise, discountPaise, finalCollectedPaise,
                totalCommissionPaise, manualOverrideType, manualOverrideValue, notes, createdAt, updatedAt
            ) VALUES (
                'e-v6', '2026-11-01', 1, 'Legacy Patient', 30, 'MALE', '',
                NULL, 'Self / No Doctor', 55000, 0, 55000,
                0, 'NONE', 0, '', 1700000000000, 1700000000000
            )
            """.trimIndent()
        )
        rawV6Db.execSQL(
            """
            INSERT INTO entry_tests (
                id, entryId, testId, testNameSnapshot, categorySnapshot, levelSnapshot,
                departmentSnapshot, catalogPricePaise, entryPricePaise, updatedAt
            ) VALUES (
                'et-v6', 'e-v6', 'test-wa', 'USG W/A', 'Ultrasound', 'NORMAL',
                'USG', 80000, 55000, 1700000000000
            )
            """.trimIndent()
        )

        AppDatabase.MIGRATION_6_7.migrate(rawV6Db)

        val cursor = rawV6Db.query("SELECT catalogPricePaise, entryPricePaise, listPricePaise FROM entry_tests WHERE id = 'et-v6'")
        assertTrue(cursor.moveToFirst())
        assertEquals(800_00L, cursor.getLong(0))
        assertEquals(550_00L, cursor.getLong(1))
        assertEquals(550_00L, cursor.getLong(2))
        cursor.close()
        rawV6Db.close()
        v6Helper.close()
        dbFile.delete()
    }

    @Test
    fun `12 CSV backup round-trip preserves listPricePaise and legacy 9 or 10 col CSV defaults listPricePaise to entryPricePaise`() = runBlocking {
        repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = "2026-12-10",
                patientName = "Backup Split Patient",
                patientAge = 29,
                patientGender = Gender.FEMALE,
                patientMobile = "",
                doctorId = doc50.id,
                tests = listOf(
                    EntryTestDraft(
                        draftId = "wa",
                        testId = usgWa.id,
                        testName = usgWa.name,
                        category = usgWa.category,
                        level = usgWa.level,
                        department = usgWa.department,
                        catalogPricePaise = 800_00L,
                        entryPricePaise = 533_00L,
                        listPricePaise = 800_00L
                    ),
                    EntryTestDraft(
                        draftId = "cbc",
                        testId = pathCbc.id,
                        testName = pathCbc.name,
                        category = pathCbc.category,
                        level = pathCbc.level,
                        department = pathCbc.department,
                        catalogPricePaise = 400_00L,
                        entryPricePaise = 267_00L,
                        listPricePaise = 400_00L
                    )
                ),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L
            )
        )

        val csv = backupManager.exportToCsv()
        assertTrue(csv.contains("id,entryId,testId,testNameSnapshot,categorySnapshot,levelSnapshot,departmentSnapshot,catalogPricePaise,entryPricePaise,updatedAt,listPricePaise"))

        val (_, roundTripPayload) = CsvBackupManager.parseAndValidate(csv)
        clearDb()
        backupManager.restoreBackup(roundTripPayload, RestoreMode.REPLACE_ALL) {}

        val restoredEntries = db.patientEntryDao().getAllEntries()
        assertEquals(1, restoredEntries.size)
        val restoredDetails = db.patientEntryDao().getWithDetailsById(restoredEntries.single().id)!!
        val byName = restoredDetails.tests.associateBy { it.testNameSnapshot }
        assertEquals(533_00L, byName.getValue("USG W/A").entryPricePaise)
        assertEquals(800_00L, byName.getValue("USG W/A").listPricePaise)
        assertEquals(267_00L, byName.getValue("CBC").entryPricePaise)
        assertEquals(400_00L, byName.getValue("CBC").listPricePaise)

        // Legacy 9-column and 10-column ENTRY_TESTS CSVs default listPricePaise = entryPricePaise
        val legacy10ColCsv = """
            ${CsvBackupManager.HEADER_VERSION}
            ## SECTION:SETTINGS
            id,normalPercentBps,level2PercentBps,globalPercentBps,updatedAt
            default,5000,3000,4000,1700000000000
            ## SECTION:DOCTORS
            id,name,phone,clinic,defaultCommissionType,defaultCommissionValue,openingBalancePaise,isActive,createdAt,updatedAt
            ## SECTION:TESTS
            id,name,category,defaultPricePaise,level,department,isActive,createdAt,updatedAt
            ## SECTION:DOCTOR_TEST_RATES
            id,doctorId,testId,commissionType,commissionValue,updatedAt
            ## SECTION:ENTRIES
            id,entryDate,serialNo,patientName,patientAge,patientGender,patientMobile,doctorId,doctorNameSnapshot,totalOriginalPricePaise,discountPaise,finalCollectedPaise,totalCommissionPaise,manualOverrideType,manualOverrideValue,notes,createdAt,updatedAt
            e-old,2026-12-01,1,Old Patient,40,MALE,,,Self / No Doctor,65000,0,65000,0,NONE,0,,1700000000000,1700000000000
            ## SECTION:ENTRY_TESTS
            id,entryId,testId,testNameSnapshot,categorySnapshot,levelSnapshot,departmentSnapshot,catalogPricePaise,entryPricePaise,updatedAt
            et-old,e-old,,USG Pelvis,Ultrasound,NORMAL,USG,80000,65000,1700000000000
            ## SECTION:ENTRY_COMMISSIONS
            id,entryId,entryTestId,doctorId,sourceRule,rateType,rateValue,basePricePaise,commissionPaise,updatedAt
            ## SECTION:PAYMENTS
            id,doctorId,paymentDate,amountPaise,method,reference,notes,isReversal,reversedPaymentId,createdAt,updatedAt
            ## SECTION:LOCKED_MONTHS
            id,monthKey,lockedAt,updatedAt
            ## SECTION:SERIAL_COUNTERS
            id,entryDate,highestSerial,updatedAt
        """.trimIndent()
        val (_, legacyPayload) = CsvBackupManager.parseAndValidate(legacy10ColCsv)
        assertEquals(1, legacyPayload.entryTests.size)
        assertEquals(650_00L, legacyPayload.entryTests[0].entryPricePaise)
        assertEquals(650_00L, legacyPayload.entryTests[0].listPricePaise)
    }

    @Test
    fun `13 scan Save All stores adjusted prices summing to typed total and preserves draft split`() {
        val sourceRow = SourcePatientRow(
            pageType = RegisterPageType.USG,
            pageIndex = 0,
            rawPatientName = "Scan Split Patient",
            rawAge = "27",
            parsedAge = 27,
            rawDoctorName = doc50.name,
            doctorMatch = DoctorMatchResult.Matched(doc50),
            tests = listOf(
                MatchedTestLine(
                    lineId = "scan-wa",
                    pageType = RegisterPageType.USG,
                    rawTestName = usgWa.name,
                    matchResult = TestMatchResult.Matched(usgWa),
                    catalogPricePaise = 800_00L,
                    entryPricePaise = 800_00L,
                    listPricePaise = 800_00L
                ),
                MatchedTestLine(
                    lineId = "scan-cbc",
                    pageType = RegisterPageType.PATHOLOGY,
                    rawTestName = pathCbc.name,
                    matchResult = TestMatchResult.Matched(pathCbc),
                    catalogPricePaise = 400_00L,
                    entryPricePaise = 400_00L,
                    listPricePaise = 400_00L
                )
            )
        )
        val initialRow = RegisterMerger.singleSourceToMerged(sourceRow).copy(
            receivedTotalText = "800",
            receivedTotalPaise = 800_00L,
            allocationMode = PriceAllocationMode.MANUAL_LOCK,
            lockedLineIds = setOf("scan-wa")
        )
        val draftJson = ScanDraftCodec.encodeDraft(
            ScanDraftCodec.fromReviewEntries(
                entryDate = "2026-12-10",
                payCommissionNow = true,
                entries = listOf(initialRow),
                preMergeEntries = listOf(initialRow),
                mergeStepState = ScanMergeStepState.SKIPPED_MERGE
            )
        )
        // Verify ScanDraftCodec round-trip restores split state and recomputes allocation cleanly
        val decodedPayload = ScanDraftCodec.decodeDraft(draftJson)
        assertNotNull(decodedPayload)
        val decodedRows = ScanDraftCodec.toReviewEntries(
            draft = decodedPayload!!,
            doctors = listOf(doc50),
            testsCatalog = listOf(usgWa, pathCbc, pathLft)
        )
        val decodedRow = decodedRows.single()
        assertEquals("800", decodedRow.receivedTotalText)
        assertEquals(800_00L, decodedRow.receivedTotalPaise)
        assertEquals(PriceAllocationMode.MANUAL_LOCK, decodedRow.allocationMode)
        assertEquals(800_00L, decodedRow.tests[0].entryPricePaise)
        assertEquals(0L, decodedRow.tests[1].entryPricePaise)

        // Reset draft to Proportional 800 split via ViewModel and run Save All
        val propRow = RegisterMerger.singleSourceToMerged(sourceRow)
        val propJson = ScanDraftCodec.encodeDraft(
            ScanDraftCodec.fromReviewEntries(
                entryDate = "2026-12-10",
                payCommissionNow = true,
                entries = listOf(propRow),
                preMergeEntries = listOf(propRow),
                mergeStepState = ScanMergeStepState.SKIPPED_MERGE
            )
        )
        val viewModel = LabViewModel(app, SavedStateHandle())
        mountScanScreenAndLoadDraft(viewModel, propJson)

        composeRule.runOnUiThread {
            viewModel.updateScannedReceivedTotal(propRow.id, "800")
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            viewModel.saveAllScannedEntries()
        }
        composeRule.waitUntil(10_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            viewModel.entries.value.size == 1 && !viewModel.scanState.value.isSaving
        }
        assertNull(viewModel.scanState.value.saveError)

        val savedDetails = viewModel.entries.value.single()
        assertEquals(800_00L, savedDetails.entry.totalOriginalPricePaise)
        assertEquals(800_00L, savedDetails.tests.sumOf { it.entryPricePaise })
        assertEquals(1200_00L, savedDetails.tests.sumOf { it.listPricePaise })
        assertEquals(400_00L, savedDetails.entry.totalCommissionPaise)

        val autoPayment = runBlocking {
            db.paymentDao().observeAll().first()
                .single { it.entryId == savedDetails.entry.id && !it.isReversal && it.source == PaymentSource.AUTO }
        }
        assertEquals(400_00L, autoPayment.amountPaise)
    }

    private fun mountScanScreenAndLoadDraft(viewModel: LabViewModel, draftJson: String) {
        runBlocking {
            app.settingsDataStore.saveScanDraft(draftJson)
        }
        composeRule.setContent {
            ProvideAppLanguage(AppLanguage.ENGLISH) {
                MedicoTheme {
                    ScanRegisterScreen(
                        viewModel = viewModel,
                        onNavigateToSettings = {},
                        onOpenEntries = {},
                        onBack = {}
                    )
                }
            }
        }
        composeRule.waitUntil(5_000) {
            viewModel.doctors.value.isNotEmpty() &&
                viewModel.activeTests.value.size >= 3 &&
                viewModel.preferences.value.scanDraftJson == draftJson
        }
        composeRule.runOnUiThread {
            viewModel.resumeSavedScanDraft()
        }
        composeRule.waitForIdle()
    }
}
