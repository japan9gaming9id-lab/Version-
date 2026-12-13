package com.example

import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.data.repository.EntrySaveRequest
import com.example.data.repository.EntryTestDraft
import com.example.data.repository.LabRepository
import com.example.domain.DoctorMatchResult
import com.example.domain.ExistingMatchClassification
import com.example.domain.MatchedTestLine
import com.example.domain.RegisterMerger
import com.example.domain.RegisterPageType
import com.example.domain.ScanMergeAction
import com.example.domain.SourcePatientRow
import com.example.domain.TestMatchResult
import com.example.scan.ScanDraftCodec
import com.example.scan.ScanMergeStepState
import com.example.scan.ScanRegisterUiState
import com.example.scan.ScanReviewFilter
import com.example.ui.LabViewModel
import com.example.ui.screens.ScanRegisterScreen
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.MedicoTheme
import com.example.ui.theme.ProvideAppLanguage
import kotlinx.coroutines.Dispatchers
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = MedicoApp::class)
class ScanMergeStepTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: MedicoApp
    private lateinit var db: AppDatabase
    private lateinit var repo: LabRepository
    private lateinit var viewModel: LabViewModel

    private lateinit var docA: DoctorEntity
    private lateinit var docB: DoctorEntity
    private lateinit var usgTest: TestCatalogEntity
    private lateinit var cbcTest: TestCatalogEntity
    private lateinit var lftTest: TestCatalogEntity

    private val scanDate = "2026-12-06"

    private suspend fun clearDatabase() {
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
            clearDatabase()
            app.settingsDataStore.clearScanDraft()

            docA = DoctorEntity(
                id = "doc-scan-a",
                name = "Dr. Sharma",
                defaultCommissionType = CommissionRateType.NONE,
                defaultCommissionValue = 0L
            )
            docB = DoctorEntity(
                id = "doc-scan-b",
                name = "Dr. Verma",
                defaultCommissionType = CommissionRateType.NONE,
                defaultCommissionValue = 0L
            )
            repo.saveDoctor(docA)
            repo.saveDoctor(docB)

            usgTest = TestCatalogEntity(
                id = "t-scan-usg",
                name = "USG - W/A",
                category = "Ultrasound",
                department = TestDepartment.USG,
                level = TestLevel.NORMAL,
                defaultPricePaise = 800_00L
            )
            cbcTest = TestCatalogEntity(
                id = "t-scan-cbc",
                name = "CBC",
                category = "Pathology",
                department = TestDepartment.PATHOLOGY,
                level = TestLevel.NORMAL,
                defaultPricePaise = 500_00L
            )
            lftTest = TestCatalogEntity(
                id = "t-scan-lft",
                name = "L.F.T.",
                category = "Pathology",
                department = TestDepartment.PATHOLOGY,
                level = TestLevel.NORMAL,
                defaultPricePaise = 500_00L
            )
            repo.saveTest(usgTest)
            repo.saveTest(cbcTest)
            repo.saveTest(lftTest)
            repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.CASH)

            viewModel = LabViewModel(app, SavedStateHandle())
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            app.settingsDataStore.clearScanDraft()
            clearDatabase()
        }
    }

    private fun mountScanScreenAndLoadDraft(
        draftJson: String,
        expectedEntriesCount: Int = 0
    ) {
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
            viewModel.doctors.value.size == 2 &&
                viewModel.activeTests.value.size == 3 &&
                viewModel.entries.value.size == expectedEntriesCount &&
                viewModel.preferences.value.scanDraftJson == draftJson
        }
        composeRule.runOnUiThread {
            viewModel.resumeSavedScanDraft()
        }
        composeRule.waitForIdle()
    }

    private fun makeSource(
        pageType: RegisterPageType,
        name: String,
        age: String,
        doctor: DoctorEntity,
        vararg tests: TestCatalogEntity
    ): SourcePatientRow {
        return SourcePatientRow(
            pageType = pageType,
            pageIndex = 0,
            rawPatientName = name,
            rawAge = age,
            parsedAge = RegisterMerger.parseAgeInt(age),
            rawDoctorName = doctor.name,
            doctorMatch = DoctorMatchResult.Matched(doctor),
            tests = tests.map { t ->
                MatchedTestLine(
                    pageType = pageType,
                    rawTestName = t.name,
                    matchResult = TestMatchResult.Matched(t)
                )
            }
        )
    }

    @Test
    fun `1 Merge all combines Ram Kumar and Ramkumar USG plus Pathology rows into one`() {
        val usgRam = makeSource(RegisterPageType.USG, "Ram Kumar", "35", docA, usgTest)
        val pathRam = makeSource(RegisterPageType.PATHOLOGY, "Ramkumar", "35", docA, cbcTest)
        val preMerge = listOf(usgRam, pathRam).map { RegisterMerger.singleSourceToMerged(it) }

        val plan = RegisterMerger.computeMergeAllPlan(
            preMergeEntries = preMerge,
            existingEntries = emptyList(),
            entryDate = scanDate
        )

        assertEquals(2, plan.counts.totalReadRows)
        assertEquals(1, plan.counts.usgRowsCount)
        assertEquals(1, plan.counts.pathologyRowsCount)
        assertEquals(1, plan.counts.crossPageMergeCount)
        assertEquals(0, plan.counts.existingMergeCount)
        assertEquals(0, plan.counts.checkNeededCount)

        assertEquals(1, plan.mergedRows.size)
        val mergedRam = plan.mergedRows.single()
        assertEquals("Ram Kumar", mergedRam.patientName)
        assertTrue(mergedRam.canSplit)
        assertTrue(mergedRam.isCrossPageMerged)
        assertEquals(2, mergedRam.tests.size)
        assertEquals(
            setOf(RegisterPageType.USG, RegisterPageType.PATHOLOGY),
            mergedRam.tests.map { it.pageType }.toSet()
        )
    }

    @Test
    fun `2 UNSURE rows stay separate with Check badge and block Save All until resolved`() {
        val usgMohan = makeSource(RegisterPageType.USG, "Mohan Lal", "40", docA, usgTest)
        val pathMohan = makeSource(RegisterPageType.PATHOLOGY, "Mohan Lal", "41", docA, lftTest)
        val preMerge = listOf(usgMohan, pathMohan).map { RegisterMerger.singleSourceToMerged(it) }

        val plan = RegisterMerger.computeMergeAllPlan(
            preMergeEntries = preMerge,
            existingEntries = emptyList(),
            entryDate = scanDate
        )

        assertEquals(2, plan.mergedRows.size)
        assertTrue(plan.mergedRows.all { it.needsCheck })
        assertTrue(plan.mergedRows.all { !it.canSplit })
        assertTrue(plan.mergedRows.all { it.hasProblem })
        assertEquals(2, plan.counts.checkNeededCount)
        assertEquals(0, plan.counts.crossPageMergeCount)

        val blockedState = ScanRegisterUiState(
            entryDate = scanDate,
            reviewEntries = plan.mergedRows,
            preMergeEntries = preMerge,
            mergeStepState = ScanMergeStepState.MERGED
        )
        assertFalse(blockedState.canSaveAll)
        assertEquals(2, blockedState.unresolvedUnsureCount)

        // Resolving Check via Save as new entry clears Check block
        val resolved = plan.mergedRows.map { it.copy(mergeAction = ScanMergeAction.SAVE_AS_NEW) }
        assertTrue(resolved.none { it.hasProblem })
        val readyState = blockedState.copy(reviewEntries = resolved)
        assertTrue(readyState.canSaveAll)
    }

    @Test
    fun `3 Split restores original two rows and 4 Undo merge all restores full pre-merge list`() {
        val usgRam = makeSource(RegisterPageType.USG, "Ram Kumar", "35", docA, usgTest)
        val pathRam = makeSource(RegisterPageType.PATHOLOGY, "Ramkumar", "35", docA, cbcTest)
        val pathSingle = makeSource(RegisterPageType.PATHOLOGY, "Sita Devi", "28", docB, lftTest)
        val preMerge = listOf(usgRam, pathRam, pathSingle).map { RegisterMerger.singleSourceToMerged(it) }

        val draftJson = ScanDraftCodec.encodeDraft(
            ScanDraftCodec.fromReviewEntries(
                entryDate = scanDate,
                payCommissionNow = true,
                entries = preMerge,
                preMergeEntries = preMerge,
                mergeStepState = ScanMergeStepState.AWAITING_CHOICE
            )
        )
        mountScanScreenAndLoadDraft(draftJson)

        // Step A: Default awaiting choice -> NOT silently merged (3 rows)
        assertEquals(ScanMergeStepState.AWAITING_CHOICE, viewModel.scanState.value.mergeStepState)
        assertEquals(3, viewModel.scanState.value.reviewEntries.size)
        assertEquals(1, viewModel.scanState.value.mergePreviewCounts.crossPageMergeCount)

        // Step B: Merge all matches -> 2 rows (Ram merged, Sita single)
        composeRule.runOnUiThread { viewModel.applyMergeAllMatches() }
        composeRule.waitForIdle()
        assertEquals(ScanMergeStepState.MERGED, viewModel.scanState.value.mergeStepState)
        assertEquals(2, viewModel.scanState.value.reviewEntries.size)
        val mergedRam = viewModel.scanState.value.reviewEntries.first { it.patientName == "Ram Kumar" }
        assertTrue(mergedRam.canSplit)
        assertTrue(mergedRam.isCrossPageMerged)

        // Scenario 3: Split restores the two original rows (total 3 rows)
        composeRule.runOnUiThread { viewModel.splitScannedEntry(mergedRam.id) }
        composeRule.waitForIdle()
        assertEquals(3, viewModel.scanState.value.reviewEntries.size)
        assertTrue(viewModel.scanState.value.reviewEntries.none { it.canSplit })

        // Re-merge and test Scenario 4: Undo merge all restores pre-merge list
        composeRule.runOnUiThread { viewModel.applyMergeAllMatches() }
        composeRule.waitForIdle()
        assertEquals(2, viewModel.scanState.value.reviewEntries.size)

        composeRule.runOnUiThread { viewModel.undoMergeAll() }
        composeRule.waitForIdle()
        assertEquals(ScanMergeStepState.AWAITING_CHOICE, viewModel.scanState.value.mergeStepState)
        assertEquals(3, viewModel.scanState.value.reviewEntries.size)
        assertTrue(viewModel.scanState.value.reviewEntries.none { it.canSplit })
    }

    @Test
    fun `5 Existing-entry match labels Will merge into Serial #N and existing test is not added twice`() {
        val saved = runBlocking {
            repo.savePatientEntry(
                EntrySaveRequest(
                    existingEntryId = null,
                    entryDate = scanDate,
                    patientName = "Ram Kumar",
                    patientAge = 35,
                    patientGender = Gender.MALE,
                    patientMobile = "",
                    doctorId = docA.id,
                    tests = listOf(
                        EntryTestDraft(
                            testId = usgTest.id,
                            testName = usgTest.name,
                            category = usgTest.category,
                            level = usgTest.level,
                            department = usgTest.department,
                            catalogPricePaise = usgTest.defaultPricePaise,
                            entryPricePaise = usgTest.defaultPricePaise
                        ),
                        EntryTestDraft(
                            testId = cbcTest.id,
                            testName = cbcTest.name,
                            category = cbcTest.category,
                            level = cbcTest.level,
                            department = cbcTest.department,
                            catalogPricePaise = cbcTest.defaultPricePaise,
                            entryPricePaise = cbcTest.defaultPricePaise
                        )
                    ),
                    discountPaise = 0L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L,
                    payCommissionNow = true,
                    autoPayMethod = PaymentMethod.CASH
                )
            )
        }
        assertEquals(1, saved.entry.serialNo)

        val pathRam = makeSource(RegisterPageType.PATHOLOGY, "Ramkumar", "35", docA, cbcTest, lftTest)
        val preMerge = listOf(RegisterMerger.singleSourceToMerged(pathRam))

        val draftJson = ScanDraftCodec.encodeDraft(
            ScanDraftCodec.fromReviewEntries(
                entryDate = scanDate,
                payCommissionNow = true,
                entries = preMerge,
                preMergeEntries = preMerge,
                mergeStepState = ScanMergeStepState.AWAITING_CHOICE
            )
        )
        mountScanScreenAndLoadDraft(draftJson, expectedEntriesCount = 1)

        // Before clicking Merge All: NOT auto-merged silently
        assertNull(viewModel.scanState.value.reviewEntries.single().mergeAction)
        assertEquals(1, viewModel.scanState.value.mergePreviewCounts.existingMergeCount)

        // Click Merge all matches
        composeRule.runOnUiThread { viewModel.applyMergeAllMatches() }
        composeRule.waitForIdle()
        val row = viewModel.scanState.value.reviewEntries.single()
        assertEquals(ExistingMatchClassification.MERGE_CANDIDATE, row.existingMatch.classification)
        assertEquals(ScanMergeAction.MERGE, row.mergeAction)
        assertEquals(1, row.existingMatch.selectedCandidate?.serialNo)
        // CBC is flagged as already entered and excluded from linesEffectiveForSave; only L.F.T. will be added
        assertEquals(1, row.existingMatch.duplicateLineIds.size)
        assertEquals(listOf(lftTest.id), row.linesEffectiveForSave.map { it.matchedTest?.id })
    }

    @Test
    fun `6 ScanDraftCodec restores mergeStepState preMergeEntries sourceRows and per-row actions`() {
        val usgRam = makeSource(RegisterPageType.USG, "Ram Kumar", "35", docA, usgTest)
        val pathRam = makeSource(RegisterPageType.PATHOLOGY, "Ramkumar", "35", docA, cbcTest)
        val preMerge = listOf(usgRam, pathRam).map { RegisterMerger.singleSourceToMerged(it) }
        val plan = RegisterMerger.computeMergeAllPlan(preMerge, emptyList(), scanDate)

        val encoded = ScanDraftCodec.encodeDraft(
            ScanDraftCodec.fromReviewEntries(
                entryDate = scanDate,
                payCommissionNow = true,
                entries = plan.mergedRows,
                preMergeEntries = preMerge,
                mergeStepState = ScanMergeStepState.MERGED
            )
        )
        assertFalse(encoded.contains("content://"))
        assertFalse(encoded.contains("apiKey", ignoreCase = true))

        val decoded = ScanDraftCodec.decodeDraft(encoded)
        assertNotNull(decoded)
        assertEquals(ScanMergeStepState.MERGED, decoded!!.mergeStepState)
        assertEquals(2, decoded.preMergeRows.size)
        assertEquals(1, decoded.rows.size)

        val restoredRows = ScanDraftCodec.toReviewEntries(decoded, listOf(docA, docB), listOf(usgTest, cbcTest, lftTest))
        val restoredPreMerge = ScanDraftCodec.toPreMergeEntries(decoded, listOf(docA, docB), listOf(usgTest, cbcTest, lftTest))
        assertEquals(1, restoredRows.size)
        assertTrue(restoredRows.single().canSplit)
        assertTrue(restoredRows.single().isCrossPageMerged)
        assertEquals(2, restoredRows.single().sourceRows.size)
        assertEquals(2, restoredPreMerge.size)

        // Verify Split still works on draft-restored merged row
        val splitAfterRestore = RegisterMerger.splitMergedEntry(restoredRows.single())
        assertEquals(2, splitAfterRestore.size)
    }

    @Test
    fun `7 Save All counts new merged skipped correctly and blocks unresolved Check`() {
        runBlocking {
            // Serial #1: Existing Patient (USG) -> incoming Path CBC will MERGE into #1
            repo.savePatientEntry(
                EntrySaveRequest(
                    existingEntryId = null,
                    entryDate = scanDate,
                    patientName = "Existing Patient",
                    patientAge = 45,
                    patientGender = Gender.FEMALE,
                    patientMobile = "",
                    doctorId = docA.id,
                    tests = listOf(
                        EntryTestDraft(
                            testId = usgTest.id,
                            testName = usgTest.name,
                            category = usgTest.category,
                            level = usgTest.level,
                            department = usgTest.department,
                            catalogPricePaise = usgTest.defaultPricePaise,
                            entryPricePaise = usgTest.defaultPricePaise
                        )
                    ),
                    discountPaise = 0L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L,
                    payCommissionNow = true,
                    autoPayMethod = PaymentMethod.CASH
                )
            )
            // Serial #2: Duplicate Patient (USG) -> incoming identical USG will be TRUE_DUPLICATE -> SKIP
            repo.savePatientEntry(
                EntrySaveRequest(
                    existingEntryId = null,
                    entryDate = scanDate,
                    patientName = "Duplicate Patient",
                    patientAge = 50,
                    patientGender = Gender.MALE,
                    patientMobile = "",
                    doctorId = docA.id,
                    tests = listOf(
                        EntryTestDraft(
                            testId = usgTest.id,
                            testName = usgTest.name,
                            category = usgTest.category,
                            level = usgTest.level,
                            department = usgTest.department,
                            catalogPricePaise = usgTest.defaultPricePaise,
                            entryPricePaise = usgTest.defaultPricePaise
                        )
                    ),
                    discountPaise = 0L,
                    manualOverrideType = CommissionRateType.NONE,
                    manualOverrideValue = 0L,
                    payCommissionNow = true,
                    autoPayMethod = PaymentMethod.CASH
                )
            )
        }

        val usgRam = makeSource(RegisterPageType.USG, "Ram Kumar", "35", docA, usgTest)
        val pathRam = makeSource(RegisterPageType.PATHOLOGY, "Ramkumar", "35", docA, cbcTest)
        val pathExisting = makeSource(RegisterPageType.PATHOLOGY, "Existing Patient", "45", docA, cbcTest)
        val usgDup = makeSource(RegisterPageType.USG, "Duplicate Patient", "50", docA, usgTest)
        val usgMohan = makeSource(RegisterPageType.USG, "Mohan Lal", "40", docB, usgTest)
        val pathMohan = makeSource(RegisterPageType.PATHOLOGY, "Mohan Lal", "41", docB, lftTest)

        val preMerge = listOf(usgRam, pathRam, pathExisting, usgDup, usgMohan, pathMohan)
            .map { RegisterMerger.singleSourceToMerged(it) }

        val draftJson = ScanDraftCodec.encodeDraft(
            ScanDraftCodec.fromReviewEntries(
                entryDate = scanDate,
                payCommissionNow = true,
                entries = preMerge,
                preMergeEntries = preMerge,
                mergeStepState = ScanMergeStepState.AWAITING_CHOICE
            )
        )
        mountScanScreenAndLoadDraft(draftJson, expectedEntriesCount = 2)

        composeRule.runOnUiThread { viewModel.applyMergeAllMatches() }
        composeRule.waitForIdle()

        // Mohan rows stay separate with Check and block Save All
        assertFalse(viewModel.scanState.value.canSaveAll)
        val mohans = viewModel.scanState.value.reviewEntries.filter { it.patientName == "Mohan Lal" }
        assertEquals(2, mohans.size)
        composeRule.runOnUiThread {
            viewModel.setScannedMergeAction(mohans[0].id, ScanMergeAction.SAVE_AS_NEW)
            viewModel.setScannedMergeAction(mohans[1].id, ScanMergeAction.SAVE_AS_NEW)
        }
        composeRule.waitForIdle()

        val st = viewModel.scanState.value
        assertTrue(st.canSaveAll)
        // New: Ram Kumar + 2 Mohans = 3; Merged: Existing Patient (CBC into #1) = 1; Skipped: usgDup (#2) = 1
        assertEquals(3, st.newEntryCount)
        assertEquals(1, st.mergeEntryCount)
        assertEquals(1, st.skipEntryCount)

        composeRule.runOnUiThread { viewModel.saveAllScannedEntries() }
        runCatching {
            composeRule.waitUntil(10_000) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                viewModel.scanState.value.savedSummary != null || viewModel.scanState.value.saveError != null
            }
        }.onFailure { err ->
            val cur = viewModel.scanState.value
            throw AssertionError(
                "Timed out waiting for save: isSaving=${cur.isSaving}, saveError=${cur.saveError}, savedSummary=${cur.savedSummary}, entries=${viewModel.entries.value.size}, review=${cur.reviewEntries.size}",
                err
            )
        }
        assertNull(viewModel.scanState.value.saveError)
        val savedSummary = viewModel.scanState.value.savedSummary!!
        assertEquals(3, savedSummary.newCount)
        assertEquals(1, savedSummary.mergedCount)
        assertEquals(1, savedSummary.skippedCount)
        composeRule.waitUntil(10_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            viewModel.entries.value.size == 5
        }

        val existingAfter = viewModel.entries.value.first { it.entry.serialNo == 1 }
        assertEquals(2, existingAfter.tests.size)
    }

    @Test
    fun `Compose UI renders Merge All summary card, filter chips, Merged badge, and Undo merge all`() {
        val usgRam = makeSource(RegisterPageType.USG, "Ram Kumar", "35", docA, usgTest)
        val pathRam = makeSource(RegisterPageType.PATHOLOGY, "Ramkumar", "35", docA, cbcTest)
        val usgMohan = makeSource(RegisterPageType.USG, "Mohan Lal", "40", docB, usgTest)
        val pathMohan = makeSource(RegisterPageType.PATHOLOGY, "Mohan Lal", "41", docB, lftTest)
        val preMerge = listOf(usgRam, pathRam, usgMohan, pathMohan).map { RegisterMerger.singleSourceToMerged(it) }

        val draftJson = ScanDraftCodec.encodeDraft(
            ScanDraftCodec.fromReviewEntries(
                entryDate = scanDate,
                payCommissionNow = true,
                entries = preMerge,
                preMergeEntries = preMerge,
                mergeStepState = ScanMergeStepState.AWAITING_CHOICE
            )
        )
        mountScanScreenAndLoadDraft(draftJson)

        composeRule.onNodeWithTag("scan_register_list")
            .performScrollToNode(hasTestTag("scan_merge_step_card"))
        composeRule.onNodeWithTag("scan_merge_step_card").assertIsDisplayed()
        composeRule.onNodeWithTag("scan_pre_merge_summary_text")
            .assertTextContains("Read 4 rows (USG 2, Pathology 2)", substring = true)
        composeRule.onNodeWithTag("scan_open_merge_preview_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("merge_preview_apply_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Now Undo merge all & Merged (USG + PATH) badge & Check filter chip work
        composeRule.onNodeWithTag("scan_register_list")
            .performScrollToNode(hasTestTag("scan_undo_merge_all_btn"))
        composeRule.onNodeWithTag("scan_undo_merge_all_btn").assertIsDisplayed()

        composeRule.onNodeWithTag("scan_register_list")
            .performScrollToNode(hasText("Merged (USG + PATH)"))
        composeRule.onNodeWithText("Merged (USG + PATH)", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("scan_register_list")
            .performScrollToNode(hasTestTag("scan_filter_chips_row"))
        composeRule.onNodeWithTag("scan_filter_chips_row")
            .performScrollToNode(hasTestTag("scan_filter_CHECK"))
        composeRule.onNodeWithTag("scan_filter_CHECK").performClick()
        composeRule.waitForIdle()
        assertEquals(ScanReviewFilter.CHECK, viewModel.scanState.value.activeFilter)
        assertEquals(2, viewModel.scanState.value.filteredReviewEntries.size)

        composeRule.onNodeWithTag("scan_filter_chips_row")
            .performScrollToNode(hasTestTag("scan_filter_MERGED"))
        composeRule.onNodeWithTag("scan_filter_MERGED").performClick()
        composeRule.waitForIdle()
        assertEquals(1, viewModel.scanState.value.filteredReviewEntries.size)

        composeRule.onNodeWithTag("scan_register_list")
            .performScrollToNode(hasTestTag("scan_undo_merge_all_btn"))
        composeRule.onNodeWithTag("scan_undo_merge_all_btn").performClick()
        composeRule.waitForIdle()
        assertEquals(ScanMergeStepState.AWAITING_CHOICE, viewModel.scanState.value.mergeStepState)
        assertEquals(4, viewModel.scanState.value.reviewEntries.size)
    }
}
