package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.AuditAction
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionSource
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.data.repository.EntrySaveRequest
import com.example.data.repository.EntryTestDraft
import com.example.data.repository.LabRepository
import com.example.data.repository.MonthLockedException
import com.example.ui.LabViewModel
import com.example.ui.screens.DoctorDetailScreen
import com.example.ui.screens.EntriesScreen
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.MedicoTheme
import com.example.ui.theme.ProvideAppLanguage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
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
@Config(sdk = [36], application = MedicoApp::class)
class DirectEntryDeleteAndUndoTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: MedicoApp
    private lateinit var repo: LabRepository
    private lateinit var db: AppDatabase
    private lateinit var viewModel: LabViewModel

    private lateinit var doc: DoctorEntity
    private lateinit var usgTest: TestCatalogEntity
    private lateinit var cbcTest: TestCatalogEntity

    @Before
    fun setup() {
        runBlocking {
            app = ApplicationProvider.getApplicationContext()
            db = app.database
            repo = app.repository
            clearDatabase()

            doc = DoctorEntity(
                id = "doc-del-ui",
                name = "Dr. Sharma",
                defaultCommissionType = CommissionRateType.PERCENT,
                defaultCommissionValue = 5000L // 50%
            )
            usgTest = TestCatalogEntity(
                id = "test-usg-del",
                name = "USG Abdomen",
                category = "Ultrasound",
                department = TestDepartment.USG,
                level = TestLevel.NORMAL,
                defaultPricePaise = 1000_00L
            )
            cbcTest = TestCatalogEntity(
                id = "test-cbc-del",
                name = "CBC",
                category = "Pathology",
                department = TestDepartment.PATHOLOGY,
                level = TestLevel.NORMAL,
                defaultPricePaise = 500_00L
            )
            repo.saveDoctor(doc)
            repo.saveTest(usgTest)
            repo.saveTest(cbcTest)
            repo.updateAutoPaySettings(enabled = true, method = PaymentMethod.CASH)
            repo.updateRenumberSerialsAfterDelete(true)

            viewModel = LabViewModel(app, SavedStateHandle())
        }
    }

    @After
    fun teardown() {
        runBlocking {
            clearDatabase()
        }
    }

    private suspend fun clearDatabase() {
        db.paymentDao().deleteAll()
        db.patientEntryDao().deleteAllEntryCommissions()
        db.patientEntryDao().deleteAllEntryTests()
        db.patientEntryDao().deleteAllEntries()
        db.lockedMonthDao().deleteAll()
        db.serialCounterDao().deleteAll()
        db.auditLogDao().deleteAll()
        db.doctorTestRateDao().deleteAll()
        db.testCatalogDao().deleteAll()
        db.doctorDao().deleteAll()
    }

    private suspend fun insertEntry(
        date: String,
        patientName: String,
        test: TestCatalogEntity = usgTest,
        pricePaise: Long = test.defaultPricePaise,
        manualCommissionPaise: Long? = null,
        payNow: Boolean = true
    ): String {
        val draft = if (manualCommissionPaise != null) {
            EntryTestDraft(
                testId = test.id,
                testName = test.name,
                category = test.category,
                level = test.level,
                department = test.department,
                catalogPricePaise = test.defaultPricePaise,
                entryPricePaise = pricePaise,
                manualCommissionType = CommissionRateType.FIXED,
                manualCommissionValue = manualCommissionPaise
            )
        } else {
            EntryTestDraft(
                testId = test.id,
                testName = test.name,
                category = test.category,
                level = test.level,
                department = test.department,
                catalogPricePaise = test.defaultPricePaise,
                entryPricePaise = pricePaise
            )
        }
        val res = repo.savePatientEntryWithResult(
            EntrySaveRequest(
                entryDate = date,
                patientName = patientName,
                patientAge = 32,
                patientGender = Gender.MALE,
                patientMobile = "9876543210",
                doctorId = doc.id,
                tests = listOf(draft),
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                payCommissionNow = payNow
            )
        )
        return res.details.entry.id
    }

    private fun mountEntriesWithSnackbar() {
        composeRule.setContent {
            ProvideAppLanguage(AppLanguage.ENGLISH) {
                MedicoTheme {
                val snackbarHostState = remember { SnackbarHostState() }
                LaunchedEffect(Unit) {
                    launch {
                        viewModel.events.collect { msg -> snackbarHostState.showSnackbar(msg) }
                    }
                    var snackJob: Job? = null
                    var timerJob: Job? = null
                    launch {
                        viewModel.actionEvents.collect { evt ->
                            timerJob?.cancel()
                            snackJob?.cancel()
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackJob = launch {
                                val res = snackbarHostState.showSnackbar(
                                    message = evt.message,
                                    actionLabel = evt.actionLabel,
                                    duration = if (evt.autoDismissMillis != null) SnackbarDuration.Indefinite else SnackbarDuration.Long
                                )
                                timerJob?.cancel()
                                if (res == SnackbarResult.ActionPerformed && evt.undoDeleteAuditLogIds.isNotEmpty()) {
                                    viewModel.undoDeletedEntries(evt.undoDeleteAuditLogIds)
                                }
                            }
                            if (evt.autoDismissMillis != null) {
                                timerJob = launch {
                                    delay(evt.autoDismissMillis)
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                }
                            }
                        }
                    }
                }
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) }
                ) { padding ->
                    Box(modifier = Modifier.padding(padding)) {
                        EntriesScreen(
                            viewModel = viewModel,
                            onNewEntry = {},
                            onEditEntry = {}
                        )
                    }
                    }
                }
            }
        }
    }

    private fun waitForEntriesCount(expectedCount: Int) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { db.patientEntryDao().getAllEntries().size == expectedCount }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `1_single_delete_from_list_removes_entry_and_auto_payment`() {
        val id1 = runBlocking { insertEntry("2026-12-01", "Ramesh Kumar") }
        runBlocking { assertEquals(1, db.paymentDao().getByEntryId(id1).size) }

        mountEntriesWithSnackbar()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("entry_card_1").fetchSemanticsNodes().isNotEmpty()
        }

        // Tap trash icon -> opens single delete dialog with auto-payment note
        composeRule.onNodeWithTag("entry_delete_btn_1").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Delete Serial #1, Ramesh Kumar, USG Abdomen, total ₹1,000, commission ₹500?")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Its auto payment will also be removed").assertIsDisplayed()

        composeRule.onNodeWithTag("confirm_single_delete_btn").performClick()
        waitForEntriesCount(0)

        runBlocking {
            assertTrue(db.patientEntryDao().getAllEntries().isEmpty())
            assertTrue(db.paymentDao().getByEntryId(id1).isEmpty())
            assertEquals(0L, db.paymentDao().getNetPaidForDoctor(doc.id))
        }
        composeRule.onNodeWithText("Entry deleted").assertIsDisplayed()
        composeRule.onNodeWithText("Undo").assertIsDisplayed()
    }

    @Test
    fun `2_locked_month_entry_has_no_delete_action_and_cannot_be_selected`() {
        runBlocking {
            insertEntry("2026-11-10", "Locked Patient")
            insertEntry("2026-12-01", "Unlocked Patient")
            repo.lockMonth("2026-11")
        }

        mountEntriesWithSnackbar()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Locked Patient").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("entry_locked_icon_1").fetchSemanticsNodes().isNotEmpty()
        }

        // Locked entry (serial #1 in Nov) shows lock icon and has NO trash icon
        val (lockedEntry, unlockedEntry) = runBlocking {
            val all = db.patientEntryDao().getAllEntries()
            all.first { it.patientName == "Locked Patient" } to all.first { it.patientName == "Unlocked Patient" }
        }
        assertEquals(1, lockedEntry.serialNo)
        assertEquals(1, unlockedEntry.serialNo)

        assertEquals(1, composeRule.onAllNodesWithTag("entry_locked_icon_1").fetchSemanticsNodes().size)
        // Only 1 trash icon (for the unlocked entry), not 2
        assertEquals(1, composeRule.onAllNodesWithTag("entry_delete_btn_1").fetchSemanticsNodes().size)

        // Long press locked entry does NOT enter selection mode
        composeRule.onNodeWithText("Locked Patient").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("entry_selection_bar").fetchSemanticsNodes().size)

        // Swipe left on locked entry does NOT open delete dialog
        composeRule.onNodeWithText("Locked Patient").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("confirm_single_delete_btn").fetchSemanticsNodes().size)

        // Long press unlocked entry enters selection mode; "Select all" selects only the unlocked entry (1 selected)
        composeRule.onNodeWithText("Unlocked Patient").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("entry_selection_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("selection_select_all_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 selected").assertIsDisplayed()

        // Locked row checkbox is disabled
        val checkboxes = composeRule.onAllNodesWithTag("entry_select_checkbox_1")
        assertEquals(2, checkboxes.fetchSemanticsNodes().size)
        // Clicking locked patient row in selection mode keeps count at 1
        composeRule.onNodeWithText("Locked Patient").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 selected").assertIsDisplayed()
    }

    @Test
    fun `3_cancel_keeps_the_entry`() {
        val id1 = runBlocking { insertEntry("2026-12-01", "Sita Devi") }
        mountEntriesWithSnackbar()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("entry_delete_btn_1").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("entry_delete_btn_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cancel_single_delete_btn").performClick()
        composeRule.waitForIdle()

        runBlocking {
            assertNotNull(db.patientEntryDao().getWithDetailsById(id1))
            assertEquals(1, db.paymentDao().getByEntryId(id1).size)
        }
        composeRule.onNodeWithText("Sita Devi").assertIsDisplayed()
    }

    @Test
    fun `4_swipe_opens_dialog_and_does_not_delete_on_its_own`() {
        val id1 = runBlocking { insertEntry("2026-12-01", "Swipe Patient") }
        mountEntriesWithSnackbar()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("entry_card_1").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("entry_card_1").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()

        // Dialog opens, entry is NOT deleted yet
        composeRule.onNodeWithTag("confirm_single_delete_btn").assertIsDisplayed()
        runBlocking { assertNotNull(db.patientEntryDao().getWithDetailsById(id1)) }

        // Cancel snaps row back and keeps entry
        composeRule.onNodeWithTag("cancel_single_delete_btn").performClick()
        composeRule.waitForIdle()
        runBlocking { assertNotNull(db.patientEntryDao().getWithDetailsById(id1)) }
        composeRule.onNodeWithText("Swipe Patient").assertIsDisplayed()
    }

    @Test
    fun `5_multi_delete_removes_only_selected_and_renumbers_serials_correctly`() {
        runBlocking {
            insertEntry("2026-12-01", "Pat One")
            insertEntry("2026-12-01", "Pat Two")
            insertEntry("2026-12-01", "Pat Three")
            insertEntry("2026-12-01", "Pat Four")
            insertEntry("2026-12-01", "Pat Five")
            insertEntry("2026-12-01", "Pat Six")
            insertEntry("2026-12-01", "Pat Seven") // Kept unselected!
        }

        mountEntriesWithSnackbar()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("entry_card_7").fetchSemanticsNodes().isNotEmpty()
        }

        // Scroll to #1, long-press #1 to enter selection mode, then select #2..#6 (leaving #7 unselected)
        composeRule.onNodeWithTag("entries_list").performScrollToNode(hasTestTag("entry_card_1"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("entry_card_1").performTouchInput { longClick() }
        composeRule.waitForIdle()
        listOf(2, 3, 4, 5, 6).forEach { serial ->
            composeRule.onNodeWithTag("entries_list")
                .performScrollToNode(hasTestTag("entry_select_checkbox_$serial"))
            composeRule.onNodeWithTag("entry_select_checkbox_$serial").performClick()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("6 selected").assertIsDisplayed()

        composeRule.onNodeWithTag("selection_delete_btn").performClick()
        composeRule.waitForIdle()

        // Multi-delete confirmation shows count, totals, and "and 1 more" since 6 > 5
        composeRule.onNodeWithText("Delete 6 entries? Total ₹6,000, commission ₹3,000").assertIsDisplayed()
        composeRule.onNodeWithText("and 1 more").assertIsDisplayed()

        composeRule.onNodeWithTag("confirm_multi_delete_btn").performClick()
        waitForEntriesCount(1)

        runBlocking {
            val remaining = db.patientEntryDao().getEntriesByDateAscending("2026-12-01")
            assertEquals(1, remaining.size)
            assertEquals("Pat Seven", remaining[0].patientName)
            // Renumbered from #7 down to #1!
            assertEquals(1, remaining[0].serialNo)
            // Only 1 AUTO payment remains (for Pat Seven), updated reference to #1
            val remPayments = db.paymentDao().getByEntryId(remaining[0].id)
            assertEquals(1, remPayments.size)
            assertTrue(remPayments[0].reference.contains("#1"))
        }
        composeRule.onNodeWithText("6 entries deleted").assertIsDisplayed()
    }

    @Test
    fun `6_undo_restores_entry_tests_commission_and_payment_and_serial_renumbering`() {
        val (id1, id2, id3) = runBlocking {
            val a = insertEntry("2026-12-02", "Alpha", test = usgTest, pricePaise = 1000_00L)
            val b = insertEntry("2026-12-02", "Beta", test = cbcTest, pricePaise = 500_00L, manualCommissionPaise = 125_00L)
            val c = insertEntry("2026-12-02", "Gamma", test = usgTest, pricePaise = 1000_00L)
            Triple(a, b, c)
        }

        mountEntriesWithSnackbar()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("entry_delete_btn_2").fetchSemanticsNodes().isNotEmpty()
        }

        // Delete #2 (Beta with manual commission 125) -> #3 (Gamma) renumbers to #2
        composeRule.onNodeWithTag("entry_delete_btn_2").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_single_delete_btn").performClick()
        waitForEntriesCount(2)

        runBlocking {
            assertEquals(2, db.patientEntryDao().getWithDetailsById(id3)!!.entry.serialNo)
            assertTrue(db.paymentDao().getByEntryId(id2).isEmpty())
        }

        // Tap Undo on snackbar
        composeRule.onNodeWithText("Undo").performClick()
        waitForEntriesCount(3)

        runBlocking {
            val restoredBeta = db.patientEntryDao().getWithDetailsById(id2)!!
            val restoredGamma = db.patientEntryDao().getWithDetailsById(id3)!!
            // Beta reclaimed serial #2 and Gamma shifted back to #3!
            assertEquals(2, restoredBeta.entry.serialNo)
            assertEquals(3, restoredGamma.entry.serialNo)
            assertEquals("Beta", restoredBeta.entry.patientName)
            assertEquals(1, restoredBeta.tests.size)
            assertEquals("CBC", restoredBeta.tests[0].testNameSnapshot)
            assertEquals(500_00L, restoredBeta.tests[0].entryPricePaise)
            assertEquals(125_00L, restoredBeta.entry.totalCommissionPaise)
            assertEquals(CommissionSource.MANUAL, restoredBeta.commissions[0].commissionSource)
            assertEquals(125_00L, restoredBeta.commissions[0].commissionPaise)

            // AUTO payment restored too
            val restoredPays = db.paymentDao().getByEntryId(id2)
            assertEquals(1, restoredPays.size)
            assertEquals(125_00L, restoredPays[0].amountPaise)
            assertTrue(db.auditLogDao().getAll().any { it.action == AuditAction.ENTRY_RESTORE && it.entityId == id2 })

            // Also verify Undo is blocked when month is locked after delete
            val delRes = repo.deletePatientEntry(id1)!!
            repo.lockMonth("2026-12")
            var blocked = false
            try {
                repo.restoreEntriesFromAuditSnapshots(listOf(delRes.auditLogId))
            } catch (_: MonthLockedException) {
                blocked = true
            }
            assertTrue(blocked)
        }
    }

    @Test
    fun `7_tapping_trash_icon_does_not_open_entry_detail`() {
        runBlocking { insertEntry("2026-12-01", "No Detail Open") }
        mountEntriesWithSnackbar()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("entry_delete_btn_1").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("entry_delete_btn_1").performClick()
        composeRule.waitForIdle()

        // Confirmation dialog is open, ReceiptDetailSheet is NOT open
        composeRule.onNodeWithTag("confirm_single_delete_btn").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("receipt_detail_sheet").fetchSemanticsNodes().size)
    }

    @Test
    fun `doctor_detail_entry_history_supports_trash_lock_swipe_and_multi_select`() {
        val id2 = runBlocking {
            insertEntry("2026-11-05", "Doc Locked")
            val active1 = insertEntry("2026-12-05", "Doc Active 1")
            insertEntry("2026-12-05", "Doc Active 2")
            repo.lockMonth("2026-11")
            active1
        }

        composeRule.setContent {
            ProvideAppLanguage(AppLanguage.ENGLISH) {
                MedicoTheme {
                    DoctorDetailScreen(
                        doctorId = doc.id,
                        viewModel = viewModel,
                        initialTab = 0,
                        onBack = {}
                    )
                }
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("doctor_detail_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("doctor_detail_list")
            .performScrollToNode(hasTestTag("doctor_entry_card_2"))
        composeRule.waitForIdle()

        // Trash icon visible for unlocked #2, lock icon visible for locked #1
        composeRule.onNodeWithTag("doctor_entry_delete_btn_2").assertIsDisplayed()
        composeRule.onNodeWithTag("doctor_detail_list")
            .performScrollToNode(hasTestTag("doctor_entry_locked_icon_1"))
        composeRule.onNodeWithTag("doctor_entry_locked_icon_1").assertIsDisplayed()

        // Tap trash on #2 -> opens confirm dialog without opening receipt detail
        composeRule.onNodeWithTag("doctor_detail_list")
            .performScrollToNode(hasTestTag("doctor_entry_card_2"))
        composeRule.onNodeWithTag("doctor_entry_delete_btn_2").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_single_delete_btn").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("receipt_detail_sheet").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("cancel_single_delete_btn").performClick()
        composeRule.waitForIdle()

        // Swipe left on #1 (unlocked Dec entry) -> opens dialog, confirm deletes it
        composeRule.onNodeWithTag("doctor_entry_delete_btn_1").assertIsDisplayed()
        composeRule.onNode(hasTestTag("doctor_entry_card_1") and hasText("Doc Active 1", substring = true))
            .performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_single_delete_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_single_delete_btn").performClick()
        waitForEntriesCount(2)
        runBlocking { assertTrue(db.patientEntryDao().getWithDetailsById(id2) == null) }

        // Multi-select in DoctorDetailScreen: Doc Active 2 was renumbered to #1; long-press it, Select all selects only 1 (Doc Locked is unselectable)
        val docActive2Matcher = hasTestTag("doctor_entry_card_1") and hasText("Doc Active 2", substring = true)
        composeRule.onNodeWithTag("doctor_detail_list")
            .performScrollToNode(docActive2Matcher)
        composeRule.onNode(docActive2Matcher).performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("entry_selection_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("selection_select_all_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 selected").assertIsDisplayed()
    }

    @Test
    fun `repo_undo_uses_smallest_free_serial_when_renumber_off_and_gap_filled`() = runTest {
        val localContext = ApplicationProvider.getApplicationContext<Context>()
        val memDb = Room.inMemoryDatabaseBuilder(localContext, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val memRepo = LabRepository(memDb)
        try {
            memRepo.saveDoctor(doc)
            memRepo.saveTest(usgTest)
            memRepo.updateRenumberSerialsAfterDelete(false)

            suspend fun add(name: String) = memRepo.savePatientEntryWithResult(
                EntrySaveRequest(
                    entryDate = "2026-12-03",
                    patientName = name,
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
                    manualOverrideValue = 0L
                )
            ).details.entry

            add("E1") // #1
            val e2 = add("E2") // #2
            add("E3") // #3

            val del = memRepo.deletePatientEntry(e2.id)!!
            // Gap #2 is now filled by a new entry E4
            val e4 = add("E4")
            assertEquals(2, e4.serialNo)

            // Undo E2 -> since #2 is occupied and renumber was off, smallest free serial #4 is assigned
            val undo = memRepo.restoreEntriesFromAuditSnapshots(listOf(del.auditLogId))
            assertEquals(1, undo.restoredCount)
            assertEquals(listOf(4), undo.restoredSerials)
            assertEquals(4, memDb.patientEntryDao().getWithDetailsById(e2.id)!!.entry.serialNo)
        } finally {
            memDb.close()
        }
    }
}
