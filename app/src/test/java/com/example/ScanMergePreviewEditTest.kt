package com.example

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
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
import com.example.domain.MergedPatientEntry
import com.example.domain.RegisterMerger
import com.example.domain.RegisterPageType
import com.example.domain.ScanMergePlanner
import com.example.domain.SourcePatientRow
import com.example.domain.TestMatchResult
import com.example.scan.ProposedMergeType
import com.example.scan.ScanDraftCodec
import com.example.scan.ScanMatchMode
import com.example.scan.ScanMergeStepState
import com.example.ui.LabViewModel
import com.example.ui.screens.MergePreviewDialog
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi", application = MedicoApp::class)
class ScanMergePreviewEditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: MedicoApp
    private lateinit var db: AppDatabase
    private lateinit var repo: LabRepository
    private lateinit var viewModel: LabViewModel

    private lateinit var docA: DoctorEntity
    private lateinit var usgWa: TestCatalogEntity
    private lateinit var usgKub: TestCatalogEntity
    private lateinit var cbc: TestCatalogEntity
    private lateinit var lft: TestCatalogEntity
    private lateinit var kft: TestCatalogEntity
    private lateinit var xrayChest: TestCatalogEntity

    private val scanDate = "2026-12-10"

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

            // 50% default doctor commission (5000 bps) for deterministic commission assertions
            docA = DoctorEntity(
                id = "doc-mpe-a",
                name = "Dr. Sharma",
                defaultCommissionType = CommissionRateType.PERCENT,
                defaultCommissionValue = 5000L
            )
            repo.saveDoctor(docA)

            usgWa = TestCatalogEntity(
                id = "t-mpe-usg-wa",
                name = "USG - W/A",
                category = "Ultrasound",
                department = TestDepartment.USG,
                level = TestLevel.NORMAL,
                defaultPricePaise = 800_00L
            )
            usgKub = TestCatalogEntity(
                id = "t-mpe-usg-kub",
                name = "USG - KUB",
                category = "Ultrasound",
                department = TestDepartment.USG,
                level = TestLevel.NORMAL,
                defaultPricePaise = 600_00L
            )
            cbc = TestCatalogEntity(
                id = "t-mpe-cbc",
                name = "CBC",
                category = "Pathology",
                department = TestDepartment.PATHOLOGY,
                level = TestLevel.NORMAL,
                defaultPricePaise = 400_00L
            )
            lft = TestCatalogEntity(
                id = "t-mpe-lft",
                name = "LFT",
                category = "Pathology",
                department = TestDepartment.PATHOLOGY,
                level = TestLevel.NORMAL,
                defaultPricePaise = 600_00L
            )
            kft = TestCatalogEntity(
                id = "t-mpe-kft",
                name = "KFT",
                category = "Pathology",
                department = TestDepartment.PATHOLOGY,
                level = TestLevel.NORMAL,
                defaultPricePaise = 500_00L
            )
            xrayChest = TestCatalogEntity(
                id = "t-mpe-xray",
                name = "X-Ray Chest",
                category = "Radiology",
                department = TestDepartment.XRAY,
                level = TestLevel.NORMAL,
                defaultPricePaise = 300_00L
            )
            listOf(usgWa, usgKub, cbc, lft, kft, xrayChest).forEach { repo.saveTest(it) }
            repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.CASH)

            viewModel = LabViewModel(app, SavedStateHandle())
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            app.settingsDataStore.clearScanDraft()
            app.settingsDataStore.clearScanMemory()
            clearDatabase()
        }
    }

    private fun makeEntry(
        id: String,
        pageType: RegisterPageType,
        name: String,
        age: String = "35",
        vararg tests: TestCatalogEntity
    ): MergedPatientEntry {
        val lines = tests.map { t ->
            MatchedTestLine(
                pageType = pageType,
                rawTestName = t.name,
                matchResult = TestMatchResult.Matched(t),
                matchedTest = t,
                catalogPricePaise = t.defaultPricePaise,
                entryPricePaise = t.defaultPricePaise,
                listPricePaise = t.defaultPricePaise
            )
        }
        val src = SourcePatientRow(
            sourceId = "src-$id",
            pageType = pageType,
            pageIndex = 0,
            rawPatientName = name,
            rawAge = age,
            parsedAge = age.toIntOrNull(),
            rawDoctorName = docA.name,
            doctorMatch = DoctorMatchResult.Matched(docA),
            tests = lines
        )
        return RegisterMerger.singleSourceToMerged(src).copy(id = id)
    }

    private fun mountWithEntries(
        entries: List<MergedPatientEntry>,
        expectedExistingEntries: Int = 0
    ) {
        val payload = ScanDraftCodec.fromReviewEntries(
            entryDate = scanDate,
            payCommissionNow = true,
            entries = entries,
            preMergeEntries = entries,
            mergeStepState = ScanMergeStepState.AWAITING_CHOICE
        )
        val json = ScanDraftCodec.encodeDraft(payload)
        runBlocking { app.settingsDataStore.saveScanDraft(json) }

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
            viewModel.doctors.value.size == 1 &&
                viewModel.activeTests.value.size == 6 &&
                viewModel.entries.value.size == expectedExistingEntries &&
                viewModel.preferences.value.scanDraftJson == json
        }
        composeRule.runOnUiThread { viewModel.resumeSavedScanDraft() }
        composeRule.waitForIdle()
    }

    @Test
    fun `1_2_3_4 remove in preview writes through to source row, cancel keeps it removed, undo restores, merge omits it`() {
        val usgRow = makeEntry("u1", RegisterPageType.USG, "Ram Kumar", "35", usgWa)
        val pathRow = makeEntry("p1", RegisterPageType.PATHOLOGY, "Ram Kumar", "35", cbc, lft)
        mountWithEntries(listOf(usgRow, pathRow))

        composeRule.runOnUiThread { viewModel.openMergePreview() }
        composeRule.waitForIdle()

        val initialProposal = viewModel.scanState.value.proposedMerges.single()
        val cbcItem = initialProposal.testItems.first { it.testName == "CBC" }

        // 1. Tap X on CBC -> immediately removed from source scan row
        composeRule.onNodeWithTag("merge_preview_remove_test_${cbcItem.lineId}").performClick()
        composeRule.waitForIdle()

        val updatedPath = viewModel.scanState.value.reviewEntries.first { it.id == "p1" }
        assertEquals(listOf("LFT"), updatedPath.tests.map { it.matchedTest?.name })
        assertEquals(1, updatedPath.removedTests.size)
        val removedId = updatedPath.removedTests.single().removedId

        // 2. Cancel does NOT restore removed test
        composeRule.onNodeWithTag("merge_preview_cancel_btn").performClick()
        composeRule.waitForIdle()
        assertFalse(viewModel.scanState.value.isMergePreviewOpen)
        val pathAfterCancel = viewModel.scanState.value.reviewEntries.first { it.id == "p1" }
        assertEquals(listOf("LFT"), pathAfterCancel.tests.map { it.matchedTest?.name })

        // 3. Re-open preview and tap Undo on struck-through CBC -> restored in both preview and source row
        composeRule.runOnUiThread { viewModel.openMergePreview() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("merge_preview_undo_test_$removedId").performClick()
        composeRule.waitForIdle()
        val pathAfterUndo = viewModel.scanState.value.reviewEntries.first { it.id == "p1" }
        assertEquals(setOf("CBC", "LFT"), pathAfterUndo.tests.map { it.matchedTest?.name }.toSet())
        assertTrue(pathAfterUndo.removedTests.isEmpty())
        val restoredProposal = viewModel.scanState.value.proposedMerges.single()
        assertEquals(3, restoredProposal.afterMergeTestCount)

        // 4. Remove CBC again and apply merge -> removed test is absent and merged row records it
        val cbcItem2 = restoredProposal.testItems.first { it.testName == "CBC" && !it.isRemoved }
        composeRule.onNodeWithTag("merge_preview_remove_test_${cbcItem2.lineId}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("merge_preview_apply_btn").performClick()
        composeRule.waitForIdle()

        val merged = viewModel.scanState.value.reviewEntries.single()
        assertEquals(setOf("USG - W/A", "LFT"), merged.tests.map { it.matchedTest?.name }.toSet())
        assertEquals(listOf("CBC"), merged.removedTestDisplayNames)
    }

    @Test
    fun `5 totals, received total allocation, and commission recalculate after removal, addition, and price edit`() {
        val usgRow = makeEntry("u2", RegisterPageType.USG, "Sita Devi", "40", usgWa) // 800
        val pathRow = makeEntry("p2", RegisterPageType.PATHOLOGY, "Sita Devi", "40", cbc, lft) // 400 + 600 = 1000
        mountWithEntries(listOf(usgRow, pathRow))

        // Set Total received = 800 on PATH row (splits proportionally 320 + 480)
        composeRule.runOnUiThread {
            viewModel.updateScannedReceivedTotal("p2", "800")
            viewModel.openMergePreview()
        }
        composeRule.waitForIdle()

        val pBefore = viewModel.scanState.value.proposedMerges.single()
        // USG 800 + PATH 800 = 1600; 50% commission = 800
        assertEquals(1600_00L, pBefore.afterMergeTotalPaise)
        assertEquals(800_00L, pBefore.afterMergeCommissionPaise)

        // Remove CBC -> PATH row keeps typed received total 800 on LFT alone!
        val cbcLineId = pBefore.testItems.first { it.testName == "CBC" }.lineId
        composeRule.runOnUiThread { viewModel.removeTestInMergePreview("p2", cbcLineId) }
        composeRule.waitForIdle()
        val pathAfterRem = viewModel.scanState.value.reviewEntries.first { it.id == "p2" }
        assertEquals(800_00L, pathAfterRem.receivedTotalPaise)
        assertEquals(800_00L, pathAfterRem.tests.single().entryPricePaise)

        // Add USG KUB (600) to USG row (no received total on USG row) -> 800 + 600 + 800 = 2200, comm = 1100
        composeRule.runOnUiThread {
            viewModel.addTestsInMergePreview(pBefore.proposalId, "u2", "p2", null, listOf(usgKub))
        }
        composeRule.waitForIdle()
        val pAfterAdd = viewModel.scanState.value.proposedMerges.single()
        assertEquals(2200_00L, pAfterAdd.afterMergeTotalPaise)
        assertEquals(1100_00L, pAfterAdd.afterMergeCommissionPaise)

        // Edit added USG KUB price from 600 to 1000 -> 800 + 1000 + 800 = 2600, comm = 1300
        val kubLineId = pAfterAdd.testItems.first { it.testName == "USG - KUB" && it.isAdded }.lineId
        composeRule.runOnUiThread { viewModel.updateTestPriceInMergePreview("u2", kubLineId, 1000_00L) }
        composeRule.waitForIdle()
        val pAfterEdit = viewModel.scanState.value.proposedMerges.single()
        assertEquals(2600_00L, pAfterEdit.afterMergeTotalPaise)
        assertEquals(1300_00L, pAfterEdit.afterMergeCommissionPaise)
    }

    @Test
    fun `6 removing last test of a side shows confirm, drops card with No merge needed, shows Empty, and adding restores card`() {
        val usgRow = makeEntry("u3", RegisterPageType.USG, "Mohan Lal", "50", usgWa)
        val pathRow = makeEntry("p3", RegisterPageType.PATHOLOGY, "Mohan Lal", "50", cbc)
        mountWithEntries(listOf(usgRow, pathRow))

        composeRule.runOnUiThread { viewModel.openMergePreview() }
        composeRule.waitForIdle()

        val proposal = viewModel.scanState.value.proposedMerges.single()
        val cbcLineId = proposal.testItems.first { it.testName == "CBC" }.lineId

        // Tapping X on last test of PATH side asks confirmation
        composeRule.onNodeWithTag("merge_preview_remove_test_$cbcLineId").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("merge_preview_confirm_remove_last_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("merge_preview_confirm_remove_last_btn").performClick()
        composeRule.waitForIdle()

        // Card removed from proposals; "No merge needed" notice shown
        assertTrue(viewModel.scanState.value.proposedMerges.isEmpty())
        assertEquals(1, viewModel.scanState.value.previewDroppedCardNotices.size)
        composeRule.onNodeWithText("No merge needed").assertIsDisplayed()

        // Close preview -> empty row shows "Empty, remove?"
        composeRule.onNodeWithTag("merge_preview_cancel_btn").performClick()
        composeRule.waitForIdle()
        assertTrue(viewModel.scanState.value.reviewEntries.first { it.id == "p3" }.tests.isEmpty())
        composeRule.onNodeWithTag("scan_register_list")
            .performScrollToNode(hasTestTag("scan_review_card_p3"))
        composeRule.waitForIdle()
        composeRule.onNode(hasTestTag("scan_empty_remove_btn_p3")).assertExists()

        // Adding a PATH test back makes the cross-page merge card valid again
        composeRule.runOnUiThread {
            viewModel.openMergePreview()
            viewModel.addTestsInMergePreview(proposal.proposalId, "u3", "p3", null, listOf(lft))
        }
        composeRule.waitForIdle()
        assertEquals(1, viewModel.scanState.value.proposedMerges.size)
        assertTrue(viewModel.scanState.value.previewDroppedCardNotices.isEmpty())
    }

    @Test
    fun `7 split and undo merge all keep preview removals and additions`() {
        val usgRow = makeEntry("u4", RegisterPageType.USG, "Gita Rani", "28", usgWa)
        val pathRow = makeEntry("p4", RegisterPageType.PATHOLOGY, "Gita Rani", "28", cbc, lft)
        mountWithEntries(listOf(usgRow, pathRow))

        composeRule.runOnUiThread { viewModel.openMergePreview() }
        composeRule.waitForIdle()

        val prop = viewModel.scanState.value.proposedMerges.single()
        val cbcLineId = prop.testItems.first { it.testName == "CBC" }.lineId
        composeRule.runOnUiThread {
            viewModel.removeTestInMergePreview("p4", cbcLineId)
            viewModel.addTestsInMergePreview(prop.proposalId, "u4", "p4", null, listOf(kft, usgKub))
            viewModel.applySelectedMerges()
        }
        composeRule.waitForIdle()

        val merged = viewModel.scanState.value.reviewEntries.single()
        assertEquals(setOf("USG - W/A", "USG - KUB", "LFT", "KFT"), merged.tests.map { it.matchedTest?.name }.toSet())

        // Split -> keeps removal of CBC and additions of USG - KUB (in USG) and KFT (in PATH)
        composeRule.runOnUiThread { viewModel.splitScannedEntry(merged.id) }
        composeRule.waitForIdle()
        val afterSplit = viewModel.scanState.value.reviewEntries
        assertEquals(2, afterSplit.size)
        val splitUsg = afterSplit.first { it.sourceRows.first().pageType == RegisterPageType.USG }
        val splitPath = afterSplit.first { it.sourceRows.first().pageType == RegisterPageType.PATHOLOGY }
        assertEquals(setOf("USG - W/A", "USG - KUB"), splitUsg.tests.map { it.matchedTest?.name }.toSet())
        assertEquals(setOf("LFT", "KFT"), splitPath.tests.map { it.matchedTest?.name }.toSet())
        assertEquals(listOf("CBC"), splitPath.removedTestDisplayNames)
        assertTrue(splitPath.tests.first { it.matchedTest?.id == kft.id }.isAddedInPreview)

        // Undo merge all -> also keeps removals and additions
        composeRule.runOnUiThread { viewModel.undoMergeAll() }
        composeRule.waitForIdle()
        val afterUndoAll = viewModel.scanState.value.reviewEntries
        assertEquals(2, afterUndoAll.size)
        val undoPath = afterUndoAll.first { it.id == "p4" }
        assertEquals(setOf("LFT", "KFT"), undoPath.tests.map { it.matchedTest?.name }.toSet())
        assertEquals(listOf("CBC"), undoPath.removedTestDisplayNames)
    }

    @Test
    fun `8 existing entry tests in INTO_EXISTING card are frozen and cannot be removed or edited`() {
        runBlocking {
            repo.savePatientEntry(
                EntrySaveRequest(
                    entryDate = scanDate,
                    patientName = "Ramesh Verma",
                    patientAge = 45,
                    patientGender = Gender.MALE,
                    patientMobile = "",
                    doctorId = docA.id,
                    tests = listOf(
                        EntryTestDraft(
                            testId = usgWa.id,
                            testName = usgWa.name,
                            category = usgWa.category,
                            level = usgWa.level,
                            department = usgWa.department,
                            catalogPricePaise = usgWa.defaultPricePaise,
                            entryPricePaise = usgWa.defaultPricePaise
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
        val pathRow = makeEntry("p5", RegisterPageType.PATHOLOGY, "Ramesh Verma", "45", cbc, lft)
        mountWithEntries(listOf(pathRow), expectedExistingEntries = 1)

        composeRule.runOnUiThread { viewModel.openMergePreview() }
        composeRule.waitForIdle()

        val prop = viewModel.scanState.value.proposedMerges.single()
        assertEquals(ProposedMergeType.INTO_EXISTING, prop.type)
        val frozenItem = prop.testItems.first { it.isExistingFrozen }
        assertEquals("USG - W/A", frozenItem.testName)

        // Frozen existing row is displayed, has NO remove button and NO price input
        composeRule.onNodeWithTag("merge_preview_existing_test_${frozenItem.lineId}").assertIsDisplayed()
        composeRule.onNodeWithTag("merge_preview_remove_test_${frozenItem.lineId}").assertDoesNotExist()
        composeRule.onNodeWithTag("merge_preview_price_input_${frozenItem.lineId}").assertDoesNotExist()

        // New test IS removable
        val cbcItem = prop.testItems.first { !it.isExistingFrozen && it.testName == "CBC" }
        composeRule.onNodeWithTag("merge_preview_remove_test_${cbcItem.lineId}").assertIsDisplayed()

        // Adding USG - W/A again is blocked because it's already in the existing entry
        composeRule.runOnUiThread {
            viewModel.addTestsInMergePreview(prop.proposalId, "p5", null, prop.targetExistingEntryId, listOf(usgWa))
        }
        composeRule.waitForIdle()
        val msg = viewModel.scanState.value.previewSnackbar?.message.orEmpty()
        assertTrue("Expected duplicate message, got: $msg", msg.contains("Already in this row"))
        assertEquals(setOf("CBC", "LFT"), viewModel.scanState.value.reviewEntries.single().tests.map { it.matchedTest?.name }.toSet())
    }

    @Test
    fun `9_10 adding tests routes USG, PATH, XRAY to right row, dedupes with message, and displays Added tag`() {
        val usgRow = makeEntry("u6", RegisterPageType.USG, "Anil Gupta", "33", usgWa)
        val pathRow = makeEntry("p6", RegisterPageType.PATHOLOGY, "Anil Gupta", "33", cbc)
        mountWithEntries(listOf(usgRow, pathRow))

        composeRule.runOnUiThread { viewModel.openMergePreview() }
        composeRule.waitForIdle()

        val prop = viewModel.scanState.value.proposedMerges.single()
        composeRule.runOnUiThread {
            viewModel.addTestsInMergePreview(
                proposalId = prop.proposalId,
                primaryEntryId = "u6",
                secondaryEntryId = "p6",
                targetExistingEntryId = null,
                testsToAdd = listOf(usgKub, lft, xrayChest, cbc) // cbc is duplicate
            )
        }
        composeRule.waitForIdle()

        val uAfter = viewModel.scanState.value.reviewEntries.first { it.id == "u6" }
        val pAfter = viewModel.scanState.value.reviewEntries.first { it.id == "p6" }
        assertEquals(setOf("USG - W/A", "USG - KUB", "X-Ray Chest"), uAfter.tests.map { it.matchedTest?.name }.toSet())
        assertEquals(setOf("CBC", "LFT"), pAfter.tests.map { it.matchedTest?.name }.toSet())

        val snackMsg = viewModel.scanState.value.previewSnackbar?.message.orEmpty()
        assertTrue("Expected duplicate notice in snackbar, got: $snackMsg", snackMsg.contains("Already in this row: CBC"))

        // "Added" tag shows in preview card for added tests
        val lftAddedItem = viewModel.scanState.value.proposedMerges.single().testItems.first { it.testName == "LFT" }
        assertTrue(lftAddedItem.isAdded)
        composeRule.onNodeWithTag("merge_preview_added_tag_${lftAddedItem.lineId}").assertIsDisplayed()

        // Editable price input exists for added test
        composeRule.onNodeWithTag("merge_preview_price_input_${lftAddedItem.lineId}").assertExists()

        // Same test name on both sides: removing only tapped side's lineId leaves the other side intact
        val dupLineOnUsg = MatchedTestLine(
            lineId = "dup-usg-cbc",
            pageType = RegisterPageType.USG,
            rawTestName = "CBC",
            matchResult = TestMatchResult.NotMatched("CBC"),
            matchedTest = null,
            entryPricePaise = 400_00L
        )
        val dupLineOnPath = MatchedTestLine(
            lineId = "dup-path-cbc",
            pageType = RegisterPageType.PATHOLOGY,
            rawTestName = "CBC",
            matchResult = TestMatchResult.NotMatched("CBC"),
            matchedTest = null,
            entryPricePaise = 400_00L
        )
        val entryLeft = makeEntry("dl", RegisterPageType.USG, "Dup Test").copy(tests = listOf(dupLineOnUsg))
        val entryRight = makeEntry("dr", RegisterPageType.PATHOLOGY, "Dup Test").copy(tests = listOf(dupLineOnPath))
        val leftRemoved = ScanMergePlanner.removeTestFromEntry(entryLeft, "dup-usg-cbc")?.first
        assertNotNull(leftRemoved)
        assertTrue(leftRemoved!!.tests.isEmpty())
        assertEquals(listOf("dup-path-cbc"), entryRight.tests.map { it.lineId })
    }

    @Test
    fun `11 draft codec saves and restores removals and preview additions`() {
        val pathRow = makeEntry("p7", RegisterPageType.PATHOLOGY, "Kavita Joshi", "30", cbc, lft)
        val cbcLineId = pathRow.tests.first { it.matchedTest?.id == cbc.id }.lineId
        val afterRemove = ScanMergePlanner.removeTestFromEntry(pathRow, cbcLineId)!!.first
        val afterAdd = ScanMergePlanner.addTestToEntry(afterRemove, kft, markAddedInPreview = true).entry

        val payload = ScanDraftCodec.fromReviewEntries(
            entryDate = scanDate,
            payCommissionNow = true,
            entries = listOf(afterAdd),
            preMergeEntries = listOf(afterAdd),
            mergeStepState = ScanMergeStepState.AWAITING_CHOICE
        )
        val json = ScanDraftCodec.encodeDraft(payload)
        val decoded = ScanDraftCodec.decodeDraft(json)
        assertNotNull(decoded)

        val restored = ScanDraftCodec.toReviewEntries(
            draft = decoded!!,
            doctors = listOf(docA),
            testsCatalog = listOf(usgWa, usgKub, cbc, lft, kft, xrayChest)
        ).single()

        assertEquals(setOf("LFT", "KFT"), restored.tests.map { it.matchedTest?.name }.toSet())
        assertTrue(restored.tests.first { it.matchedTest?.id == kft.id }.isAddedInPreview)
        assertFalse(restored.tests.first { it.matchedTest?.id == lft.id }.isAddedInPreview)
        assertEquals(listOf("CBC"), restored.removedTestDisplayNames)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun `12 merge preview bottom bar buttons are fully visible and at least 48dp tall even with many cards`() {
        val entries = mutableListOf<MergedPatientEntry>()
        for (i in 1..10) {
            entries.add(makeEntry("mu-$i", RegisterPageType.USG, "Patient $i", "${20 + i}", usgWa))
            entries.add(makeEntry("mp-$i", RegisterPageType.PATHOLOGY, "Patient $i", "${20 + i}", cbc))
        }
        val proposals = ScanMergePlanner.buildProposedMerges(
            reviewEntries = entries,
            existingEntries = emptyList(),
            entryDate = scanDate,
            doctors = listOf(docA)
        )
        assertEquals(10, proposals.size)

        composeRule.setContent {
            ProvideAppLanguage(AppLanguage.ENGLISH) {
                MedicoTheme {
                    MergePreviewDialog(
                        proposals = proposals,
                        onToggleChecked = {},
                        onMarkDifferentPerson = {},
                        onMergeSelected = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("merge_preview_bottom_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("merge_preview_cancel_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertIsEnabled()
        composeRule.onNodeWithTag("merge_preview_apply_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertIsEnabled()
            .assertTextContains("Merge selected (10)")

        // Scroll list to bottom card and confirm buttons remain visible outside the scroll container
        composeRule.onNodeWithTag("merge_preview_list")
            .performScrollToNode(hasTestTag("merge_preview_card_${proposals.last().proposalId}"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("merge_preview_cancel_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("merge_preview_apply_btn").assertIsDisplayed()
    }
}
