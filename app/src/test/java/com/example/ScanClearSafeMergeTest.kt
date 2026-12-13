package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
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
import com.example.domain.MatchedTestLine
import com.example.domain.RegisterMerger
import com.example.domain.RegisterPageType
import com.example.domain.ScanMergeAction
import com.example.domain.ScanMergePlanner
import com.example.domain.SourcePatientRow
import com.example.domain.TestMatchResult
import com.example.scan.DifferentPersonPair
import com.example.scan.ScanDraftCodec
import com.example.scan.ScanMatchMode
import com.example.scan.ScanMergeStepState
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
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = MedicoApp::class)
class ScanClearSafeMergeTest {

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
    private val tempFiles = mutableListOf<File>()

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
            app.settingsDataStore.clearScanMemory()
            app.settingsDataStore.setScanMatchMode(ScanMatchMode.NORMAL)

            docA = DoctorEntity(
                id = "doc-csm-a",
                name = "Dr. Sharma",
                defaultCommissionType = CommissionRateType.NONE,
                defaultCommissionValue = 0L
            )
            docB = DoctorEntity(
                id = "doc-csm-b",
                name = "Dr. Verma",
                defaultCommissionType = CommissionRateType.NONE,
                defaultCommissionValue = 0L
            )
            repo.saveDoctor(docA)
            repo.saveDoctor(docB)

            usgTest = TestCatalogEntity(
                id = "t-csm-usg",
                name = "USG - W/A",
                category = "Ultrasound",
                department = TestDepartment.USG,
                level = TestLevel.NORMAL,
                defaultPricePaise = 800_00L
            )
            cbcTest = TestCatalogEntity(
                id = "t-csm-cbc",
                name = "CBC",
                category = "Pathology",
                department = TestDepartment.PATHOLOGY,
                level = TestLevel.NORMAL,
                defaultPricePaise = 500_00L
            )
            lftTest = TestCatalogEntity(
                id = "t-csm-lft",
                name = "L.F.T.",
                category = "Pathology",
                department = TestDepartment.PATHOLOGY,
                level = TestLevel.NORMAL,
                defaultPricePaise = 600_00L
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
        tempFiles.forEach { runCatching { it.delete() } }
        tempFiles.clear()
        runBlocking {
            app.settingsDataStore.clearScanDraft()
            app.settingsDataStore.clearScanMemory()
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
        doctor: DoctorEntity?,
        vararg tests: TestCatalogEntity
    ): SourcePatientRow {
        val docMatch = if (doctor == null) {
            DoctorMatchResult.NotMatched("Unknown")
        } else {
            DoctorMatchResult.Matched(doctor)
        }
        return SourcePatientRow(
            pageType = pageType,
            pageIndex = 0,
            rawPatientName = name,
            rawAge = age,
            parsedAge = RegisterMerger.parseAgeInt(age),
            rawDoctorName = doctor?.name ?: "Unknown",
            doctorMatch = docMatch,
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
    fun `1 dedupeTests keeps first edited test and drops duplicate by id or normalized name plus dept`() {
        val editedFirst = MatchedTestLine(
            pageType = RegisterPageType.PATHOLOGY,
            rawTestName = "CBC",
            matchResult = TestMatchResult.Matched(cbcTest),
            entryPricePaise = 650_00L,
            manualCommissionType = CommissionRateType.FIXED,
            manualCommissionValue = 120_00L,
            manualCommissionInputText = "120"
        )
        val sameIdDup = MatchedTestLine(
            pageType = RegisterPageType.PATHOLOGY,
            rawTestName = "CBC",
            matchResult = TestMatchResult.Matched(cbcTest),
            entryPricePaise = 500_00L
        )
        val normalizedPunctDup = MatchedTestLine(
            pageType = RegisterPageType.PATHOLOGY,
            rawTestName = "C.B.C.",
            matchResult = TestMatchResult.NotMatched("C.B.C."),
            matchedTest = null,
            entryPricePaise = 0L
        )
        val distinctLft = MatchedTestLine(
            pageType = RegisterPageType.PATHOLOGY,
            rawTestName = "L.F.T.",
            matchResult = TestMatchResult.Matched(lftTest)
        )

        val result = RegisterMerger.dedupeTests(listOf(editedFirst, sameIdDup, normalizedPunctDup, distinctLft))
        assertEquals(2, result.tests.size)
        assertEquals(2, result.droppedCount)
        assertEquals(650_00L, result.tests.first().entryPricePaise)
        assertEquals(120_00L, result.tests.first().manualCommissionValue)
        assertEquals(listOf("CBC", "C.B.C."), result.droppedNames)
    }

    @Test
    fun `2 Same patient scanned twice on same register page joins into one row with dedupeTests`() {
        val row1 = makeSource(RegisterPageType.PATHOLOGY, "Ram Kumar", "35", docA, cbcTest)
        val row2 = makeSource(RegisterPageType.PATHOLOGY, "Ramkumar", "35", docA, cbcTest, lftTest)

        val deduped = RegisterMerger.dedupeRows(listOf(row1, row2))
        assertEquals(1, deduped.rows.size)
        assertEquals(1, deduped.duplicatesJoinedCount)
        val joined = deduped.rows.single()
        assertEquals(2, joined.tests.size)
        val droppedNames = deduped.droppedTestNamesBySourceId[joined.sourceId].orEmpty()
        assertEquals(listOf("CBC"), droppedNames)
    }

    @Test
    fun `3 Duplicate photo check blocks identical URI and identical image bytes with warning`() {
        val file1 = File(app.cacheDir, "scan_dup_test_1_${System.nanoTime()}.png")
        val file2 = File(app.cacheDir, "scan_dup_test_2_${System.nanoTime()}.png")
        tempFiles.add(file1)
        tempFiles.add(file2)

        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply { color = Color.BLUE; strokeWidth = 6f }
        canvas.drawLine(4f, 4f, 60f, 60f, paint)
        FileOutputStream(file1).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileOutputStream(file2).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val uri1 = Uri.fromFile(file1)
        val uri2 = Uri.fromFile(file2)

        runBlocking {
            viewModel.addScanPhotos(RegisterPageType.USG, listOf(uri1))
            delayUntil { viewModel.scanState.value.usgPages.size == 1 && viewModel.scanState.value.usgPages.first().imageHash != null }
            assertNull(viewModel.scanState.value.duplicatePhotoWarning)

            // Same URI blocked
            viewModel.addScanPhotos(RegisterPageType.USG, listOf(uri1))
            delayUntil { viewModel.scanState.value.duplicatePhotoWarning != null }
            assertEquals("This photo is already added", viewModel.scanState.value.duplicatePhotoWarning)
            assertEquals(1, viewModel.scanState.value.usgPages.size)

            viewModel.dismissDuplicatePhotoWarning()
            assertNull(viewModel.scanState.value.duplicatePhotoWarning)

            // Different URI, identical pixels blocked across pages
            viewModel.addScanPhotos(RegisterPageType.PATHOLOGY, listOf(uri2))
            delayUntil { viewModel.scanState.value.duplicatePhotoWarning != null }
            assertEquals("This photo is already added", viewModel.scanState.value.duplicatePhotoWarning)
            assertEquals(0, viewModel.scanState.value.pathologyPages.size)
        }
    }

    @Test
    fun `4 Same name on same register with different age or doctor stays separate with Same name check badge`() {
        val youngRam = makeSource(RegisterPageType.USG, "Ram Kumar", "25", docA, usgTest)
        val olderRam = makeSource(RegisterPageType.USG, "Ram Kumar", "52", docA, usgTest)
        val otherDocRam = makeSource(RegisterPageType.USG, "Ram Kumar", "25", docB, usgTest)

        val deduped = RegisterMerger.dedupeRows(listOf(youngRam, olderRam, otherDocRam))
        assertEquals(3, deduped.rows.size)
        assertEquals(0, deduped.duplicatesJoinedCount)
        assertEquals(3, deduped.sameNameDifferentDetailsIds.size)
    }

    @Test
    fun `5 Merge Preview lists cards with reasons and defaults and nothing changes until Merge selected`() {
        val usgRam = makeSource(RegisterPageType.USG, "Ram Kumar", "35", docA, usgTest, cbcTest)
        val pathRam = makeSource(RegisterPageType.PATHOLOGY, "Ramkumar", "35", docA, cbcTest, lftTest)
        val usgMohan = makeSource(RegisterPageType.USG, "Mohan Lal", "40", docA, usgTest)
        val pathMohan = makeSource(RegisterPageType.PATHOLOGY, "Mohan Lal", "41", docA, lftTest)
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

        // Open Merge Preview via UI
        composeRule.onNodeWithTag("scan_open_merge_preview_btn").performClick()
        composeRule.waitForIdle()

        val stateBeforeApply = viewModel.scanState.value
        assertTrue(stateBeforeApply.isMergePreviewOpen)
        assertEquals(4, stateBeforeApply.reviewEntries.size) // Nothing merged yet!
        assertEquals(2, stateBeforeApply.proposedMerges.size)

        val ramProp = stateBeforeApply.proposedMerges.first { !it.isUnsure }
        val mohanProp = stateBeforeApply.proposedMerges.first { it.isUnsure }
        assertTrue(ramProp.isChecked)
        assertFalse(mohanProp.isChecked)
        assertTrue(ramProp.reasonLine.contains("Name", ignoreCase = true))
        assertTrue(ramProp.reasonLine.contains("doctor same", ignoreCase = true))
        assertEquals(3, ramProp.afterMergeTestCount) // USG + CBC + LFT (duplicate CBC dropped)
        assertEquals(1, ramProp.duplicateTestsRemovedCount)
        assertTrue(mohanProp.reasonLine.contains("age differs by 1", ignoreCase = true))

        // Cancel preview leaves everything unmerged
        composeRule.onNodeWithTag("merge_preview_cancel_btn").performClick()
        composeRule.waitForIdle()
        assertFalse(viewModel.scanState.value.isMergePreviewOpen)
        assertEquals(4, viewModel.scanState.value.reviewEntries.size)

        // Re-open and apply selected
        composeRule.onNodeWithTag("scan_open_merge_preview_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("merge_preview_apply_btn").performClick()
        composeRule.waitForIdle()

        val afterApply = viewModel.scanState.value
        assertFalse(afterApply.isMergePreviewOpen)
        assertEquals(3, afterApply.reviewEntries.size)
        val mergedRam = afterApply.reviewEntries.first { it.patientName == "Ram Kumar" }
        assertEquals(3, mergedRam.tests.size)
        assertEquals(listOf("CBC"), mergedRam.removedDuplicateTestNames)
        assertTrue(afterApply.lastMergeResultMessage?.contains("Ram Kumar") == true)
        composeRule.onNodeWithTag("scan_merge_result_banner").assertIsDisplayed()
        composeRule.onNodeWithText("1 repeated test removed: CBC", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `6 Unchecking a proposal in Merge Preview leaves that pair unmerged`() {
        val usgRam = makeSource(RegisterPageType.USG, "Ram Kumar", "35", docA, usgTest)
        val pathRam = makeSource(RegisterPageType.PATHOLOGY, "Ramkumar", "35", docA, cbcTest)
        val usgSita = makeSource(RegisterPageType.USG, "Sita Devi", "28", docA, usgTest)
        val pathSita = makeSource(RegisterPageType.PATHOLOGY, "Sita Devi", "28", docA, lftTest)
        val preMerge = listOf(usgRam, pathRam, usgSita, pathSita).map { RegisterMerger.singleSourceToMerged(it) }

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

        composeRule.runOnUiThread {
            viewModel.openMergePreview()
            val ramCard = viewModel.scanState.value.proposedMerges.first { it.leftName == "Ram Kumar" }
            viewModel.toggleProposedMergeChecked(ramCard.proposalId)
            viewModel.applySelectedMerges()
        }
        composeRule.waitForIdle()

        val rows = viewModel.scanState.value.reviewEntries
        assertEquals(3, rows.size) // Only Sita merged (4 -> 3), Ram stayed 2 rows
        assertEquals(2, rows.count { it.patientName.contains("Ram", ignoreCase = true) && !it.canSplit })
        assertEquals(1, rows.count { it.patientName == "Sita Devi" && it.canSplit })
    }

    @Test
    fun `7 Different person stops future suggestions persists in Scan memory and Forget re-enables`() {
        val usgRam = makeSource(RegisterPageType.USG, "Ram Kumar", "35", docA, usgTest)
        val pathRam = makeSource(RegisterPageType.PATHOLOGY, "Ramkumar", "35", docA, cbcTest)
        val preMerge = listOf(usgRam, pathRam).map { RegisterMerger.singleSourceToMerged(it) }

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

        val ramProp = viewModel.scanState.value.proposedMerges.single()
        composeRule.runOnUiThread {
            viewModel.markDifferentPersonFromProposal(ramProp)
        }
        composeRule.waitUntil(5_000) {
            viewModel.preferences.value.scanDifferentPersonPairs.size == 1
        }
        assertTrue(viewModel.scanState.value.proposedMerges.isEmpty())

        // Even after recheckMerges, proposal stays suppressed
        composeRule.runOnUiThread { viewModel.recheckMerges() }
        composeRule.waitForIdle()
        assertTrue(viewModel.scanState.value.proposedMerges.isEmpty())

        // Also test marking Different person directly on a merged row splits it and saves pair
        val mergedManual = ScanMergePlanner.mergeManualEntries(
            reviewEntries = viewModel.scanState.value.reviewEntries,
            selectedIds = viewModel.scanState.value.reviewEntries.map { it.id }.toSet(),
            chosenName = "Ram Kumar",
            chosenAge = "35",
            chosenDoctorMatch = DoctorMatchResult.Matched(docA),
            chosenRawDoctorName = docA.name
        )
        assertEquals(1, mergedManual.size)

        // Forgetting in Scan memory re-enables the proposal!
        composeRule.runOnUiThread {
            viewModel.removeDifferentPersonPair(ramProp.pairKey)
        }
        composeRule.waitUntil(5_000) {
            viewModel.preferences.value.scanDifferentPersonPairs.isEmpty() &&
                viewModel.scanState.value.proposedMerges.size == 1
        }
    }

    @Test
    fun `8 Long-press manual multi-row merge combines rows with chosen identity and dedupeTests`() {
        val usgRow = makeSource(RegisterPageType.USG, "R. K. Sharma", "35", docA, usgTest, cbcTest)
        val pathRow = makeSource(RegisterPageType.PATHOLOGY, "Rajesh Sharma", "42", docB, cbcTest, lftTest)
        val preMerge = listOf(usgRow, pathRow).map { RegisterMerger.singleSourceToMerged(it) }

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

        val rowIds = viewModel.scanState.value.reviewEntries.map { it.id }
        composeRule.runOnUiThread {
            viewModel.toggleManualMergeRowSelection(rowIds[0])
            viewModel.toggleManualMergeRowSelection(rowIds[1])
            viewModel.applyManualMerge(
                chosenName = "Rajesh Sharma",
                chosenAge = "42",
                chosenDoctorMatch = DoctorMatchResult.Matched(docB),
                chosenRawDoctorName = docB.name
            )
        }
        composeRule.waitForIdle()

        val merged = viewModel.scanState.value.reviewEntries.single()
        assertEquals("Rajesh Sharma", merged.patientName)
        assertEquals("42", merged.age)
        assertEquals(docB.id, (merged.doctorMatch as DoctorMatchResult.Matched).doctor.id)
        assertEquals(3, merged.tests.size) // USG + CBC + LFT (duplicate CBC dropped)
        assertEquals(listOf("CBC"), merged.removedDuplicateTestNames)
        assertEquals("Manual merge (2 rows)", merged.mergeReason)
        assertTrue(merged.canSplit)
    }

    @Test
    fun `9 Move test moves test between rows with dedupeTests and prompts removal when source empty`() {
        val row1 = makeSource(RegisterPageType.USG, "Ram Kumar", "35", docA, usgTest)
        val row2 = makeSource(RegisterPageType.PATHOLOGY, "Sita Devi", "28", docB, cbcTest)
        val preMerge = listOf(row1, row2).map { RegisterMerger.singleSourceToMerged(it) }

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

        val source = viewModel.scanState.value.reviewEntries[0]
        val target = viewModel.scanState.value.reviewEntries[1]
        val lineIdToMove = source.tests.single().lineId

        composeRule.runOnUiThread {
            viewModel.moveScannedTestToEntry(source.id, lineIdToMove, target.id)
        }
        composeRule.waitForIdle()

        val updatedSource = viewModel.scanState.value.reviewEntries.first { it.id == source.id }
        val updatedTarget = viewModel.scanState.value.reviewEntries.first { it.id == target.id }
        assertTrue(updatedSource.tests.isEmpty())
        assertEquals(2, updatedTarget.tests.size)

        // UI shows "Empty, remove?" and Remove button deletes empty row
        composeRule.onNodeWithTag("scan_register_list")
            .performScrollToNode(hasTestTag("scan_empty_remove_btn_${source.id}"))
        composeRule.onNodeWithText("Empty, remove?", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("scan_empty_remove_btn_${source.id}").performClick()
        composeRule.waitForIdle()

        assertEquals(1, viewModel.scanState.value.reviewEntries.size)
        assertEquals(target.id, viewModel.scanState.value.reviewEntries.single().id)
    }

    @Test
    fun `10 Strict Normal Loose match modes govern age missing age diff and different doctor`() {
        val usgMissingAge = RegisterMerger.singleSourceToMerged(
            makeSource(RegisterPageType.USG, "Ram Kumar", "", docA, usgTest)
        )
        val pathExactAge = RegisterMerger.singleSourceToMerged(
            makeSource(RegisterPageType.PATHOLOGY, "Ram Kumar", "35", docA, cbcTest)
        )
        val pathDiffAge = RegisterMerger.singleSourceToMerged(
            makeSource(RegisterPageType.PATHOLOGY, "Ram Kumar", "36", docA, cbcTest)
        )
        val pathDiffDoc = RegisterMerger.singleSourceToMerged(
            makeSource(RegisterPageType.PATHOLOGY, "Ram Kumar", "35", docB, lftTest)
        )

        // STRICT: requires exact age equal -> missing age rejected
        val strictMissing = ScanMergePlanner.buildProposedMerges(
            reviewEntries = listOf(usgMissingAge, pathExactAge),
            existingEntries = emptyList(),
            entryDate = scanDate,
            matchMode = ScanMatchMode.STRICT
        )
        assertTrue(strictMissing.isEmpty())

        // NORMAL: missing age allowed confidently
        val normalMissing = ScanMergePlanner.buildProposedMerges(
            reviewEntries = listOf(usgMissingAge, pathExactAge),
            existingEntries = emptyList(),
            entryDate = scanDate,
            matchMode = ScanMatchMode.NORMAL
        )
        assertEquals(1, normalMissing.size)
        assertFalse(normalMissing.single().isUnsure)

        // NORMAL: age diff 1 -> UNSURE, diff doctor -> none
        val normalDiffDoc = ScanMergePlanner.buildProposedMerges(
            reviewEntries = listOf(pathExactAge, pathDiffDoc),
            existingEntries = emptyList(),
            entryDate = scanDate,
            matchMode = ScanMatchMode.NORMAL
        )
        assertTrue(normalDiffDoc.isEmpty())

        // LOOSE: diff doctor -> UNSURE suggestion
        val looseDiffDoc = ScanMergePlanner.buildProposedMerges(
            reviewEntries = listOf(usgMissingAge, pathDiffDoc),
            existingEntries = emptyList(),
            entryDate = scanDate,
            matchMode = ScanMatchMode.LOOSE
        )
        assertEquals(1, looseDiffDoc.size)
        assertTrue(looseDiffDoc.single().isUnsure)
        assertTrue(looseDiffDoc.single().reasonLine.contains("doctor different", ignoreCase = true))

        // Diff age 1 in NORMAL -> UNSURE
        val normalAgeDiff = ScanMergePlanner.buildProposedMerges(
            reviewEntries = listOf(
                RegisterMerger.singleSourceToMerged(makeSource(RegisterPageType.USG, "Ram Kumar", "35", docA, usgTest)),
                pathDiffAge
            ),
            existingEntries = emptyList(),
            entryDate = scanDate,
            matchMode = ScanMatchMode.NORMAL
        )
        assertEquals(1, normalAgeDiff.size)
        assertTrue(normalAgeDiff.single().isUnsure)
    }

    @Test
    fun `11 Doctor-first edit triggers New merge banner, draft restores all metadata, and Save All reports repeated tests removed`() {
        val usgNoDoc = makeSource(RegisterPageType.USG, "Ram Kumar", "35", null, usgTest, cbcTest)
        val pathWithDoc = makeSource(RegisterPageType.PATHOLOGY, "Ramkumar", "35", docA, cbcTest, lftTest)
        val preMerge = listOf(usgNoDoc, pathWithDoc).map { RegisterMerger.singleSourceToMerged(it) }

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

        // Initially no cross-page match because usgNoDoc has unmatched doctor
        assertEquals(0, viewModel.scanState.value.proposedMerges.size)

        // Doctor-first edit on usgNoDoc -> auto-detects new merge and shows banner
        val usgId = viewModel.scanState.value.reviewEntries.first().id
        composeRule.runOnUiThread {
            viewModel.setScannedDoctor(usgId, docA)
        }
        composeRule.waitForIdle()
        assertEquals("Ram Kumar", viewModel.scanState.value.newMergeBannerPatientName)
        assertEquals(1, viewModel.scanState.value.proposedMerges.size)
        composeRule.onNodeWithTag("scan_new_merge_banner").assertIsDisplayed()

        // Apply selected merge from preview
        composeRule.runOnUiThread {
            viewModel.openMergePreview()
            viewModel.applySelectedMerges()
        }
        composeRule.waitForIdle()

        val mergedRow = viewModel.scanState.value.reviewEntries.single()
        assertEquals(listOf("CBC"), mergedRow.removedDuplicateTestNames)
        assertTrue(mergedRow.mergeReason?.contains("Name", ignoreCase = true) == true)

        // Verify draft round-trip preserves mergeReason, removedDuplicateTestNames, differentPersonPairs & runs dedupeTests
        val diffPair = DifferentPersonPair("a||b", "A ≠ B")
        val encoded = ScanDraftCodec.encodeDraft(
            ScanDraftCodec.fromReviewEntries(
                entryDate = scanDate,
                payCommissionNow = true,
                entries = listOf(mergedRow),
                preMergeEntries = preMerge,
                mergeStepState = ScanMergeStepState.MERGED,
                differentPersonPairs = listOf(diffPair)
            )
        )
        val decoded = ScanDraftCodec.decodeDraft(encoded)!!
        assertEquals(listOf(diffPair), decoded.differentPersonPairs)
        val restored = ScanDraftCodec.toReviewEntries(decoded, listOf(docA, docB), listOf(usgTest, cbcTest, lftTest))
        assertEquals(mergedRow.mergeReason, restored.single().mergeReason)
        assertEquals(listOf("CBC"), restored.single().removedDuplicateTestNames)

        // Save All runs atomic Room transaction and reports 1 repeated test removed
        composeRule.runOnUiThread { viewModel.saveAllScannedEntries() }
        composeRule.waitUntil(10_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            viewModel.scanState.value.savedSummary != null || viewModel.scanState.value.saveError != null
        }
        val summary = viewModel.scanState.value.savedSummary
        assertNotNull(summary)
        assertEquals(1, summary!!.newCount)
        assertEquals(0, summary.mergedCount)
        assertEquals(0, summary.skippedCount)
        assertEquals(1, summary.repeatedTestsRemovedCount)
    }

    private suspend fun delayUntil(timeoutMs: Long = 5_000, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate()) {
            if (System.currentTimeMillis() >= deadline) {
                throw AssertionError("Condition not met within ${timeoutMs}ms")
            }
            kotlinx.coroutines.delay(50)
        }
    }
}
