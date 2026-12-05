package com.example

import com.example.data.catalog.StandardDoctors
import com.example.data.catalog.StandardTests
import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.local.entity.EntryCommissionEntity
import com.example.data.local.entity.EntryTestEntity
import com.example.data.local.entity.PatientEntryEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.Gender
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.domain.DoctorMatchResult
import com.example.domain.DuplicateEntryPlanner
import com.example.domain.ExistingEntryMatcher
import com.example.domain.ExistingMatchClassification
import com.example.domain.MatchedTestLine
import com.example.domain.MergedPatientEntry
import com.example.domain.RegisterPageType
import com.example.domain.ScanMergeAction
import com.example.domain.TestMatchResult
import com.example.scan.ScanDraftCodec
import com.example.scan.ScanRegisterUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExistingEntryMatcherTest {

    private val catalog = StandardTests.buildCatalogEntities(now = 1L)
    private val doctors = StandardDoctors.prepareMergeInsert(emptyList(), now = 1L).insertedDoctors

    private val usgTest: TestCatalogEntity = catalog.first { it.department == TestDepartment.USG }
    private val pathCbc: TestCatalogEntity = catalog.first {
        it.department == TestDepartment.PATHOLOGY && it.name.equals("CBC", ignoreCase = true)
    }
    private val pathLft: TestCatalogEntity = catalog.first {
        it.department == TestDepartment.PATHOLOGY && it.name.contains("L.F.T", ignoreCase = true)
    }

    private fun makeExistingEntry(
        id: String = "e-1",
        entryDate: String = "2026-12-01",
        serialNo: Int = 5,
        patientName: String = "Ramesh Kumar",
        patientAge: Int? = 32,
        doctorId: String? = doctors[0].id,
        doctorNameSnapshot: String = doctors[0].name,
        existingTests: List<TestCatalogEntity> = listOf(usgTest),
        existingTotalPaise: Long = existingTests.sumOf { it.defaultPricePaise },
        existingCommissionPaise: Long = 200_00L,
        manualOverrideType: CommissionRateType = CommissionRateType.NONE,
        manualOverrideValue: Long = 0L
    ): PatientEntryWithDetails {
        val entryTests = existingTests.mapIndexed { idx, t ->
            EntryTestEntity(
                id = "$id-et-$idx",
                entryId = id,
                testId = t.id,
                testNameSnapshot = t.name,
                categorySnapshot = t.category,
                levelSnapshot = t.level,
                departmentSnapshot = t.department,
                catalogPricePaise = t.defaultPricePaise,
                entryPricePaise = t.defaultPricePaise
            )
        }
        val entryComms = entryTests.mapIndexed { idx, et ->
            EntryCommissionEntity(
                id = "$id-ec-$idx",
                entryId = id,
                entryTestId = et.id,
                doctorId = doctorId,
                sourceRule = CommissionRuleSource.GLOBAL_DEFAULT,
                rateType = CommissionRateType.PERCENT,
                rateValue = 2000L,
                basePricePaise = et.entryPricePaise,
                commissionPaise = if (idx == 0) existingCommissionPaise else 0L
            )
        }
        return PatientEntryWithDetails(
            entry = PatientEntryEntity(
                id = id,
                entryDate = entryDate,
                serialNo = serialNo,
                patientName = patientName,
                patientAge = patientAge,
                patientGender = Gender.MALE,
                patientMobile = "",
                doctorId = doctorId,
                doctorNameSnapshot = doctorNameSnapshot,
                totalOriginalPricePaise = existingTotalPaise,
                discountPaise = 0L,
                finalCollectedPaise = existingTotalPaise,
                totalCommissionPaise = existingCommissionPaise,
                manualOverrideType = manualOverrideType,
                manualOverrideValue = manualOverrideValue
            ),
            tests = entryTests,
            commissions = entryComms
        )
    }

    private fun makeScanLine(
        lineId: String,
        test: TestCatalogEntity,
        pageType: RegisterPageType = if (test.department == TestDepartment.USG) RegisterPageType.USG else RegisterPageType.PATHOLOGY,
        entryPricePaise: Long = test.defaultPricePaise,
        manualCommissionType: CommissionRateType = CommissionRateType.NONE,
        manualCommissionValue: Long = 0L
    ): MatchedTestLine {
        return MatchedTestLine(
            lineId = lineId,
            pageType = pageType,
            rawTestName = test.name,
            matchResult = TestMatchResult.Matched(test),
            matchedTest = test,
            catalogPricePaise = test.defaultPricePaise,
            entryPricePaise = entryPricePaise,
            manualCommissionType = manualCommissionType,
            manualCommissionValue = manualCommissionValue
        )
    }

    @Test
    fun `USG existing entry plus Pathology scan row classifies as MERGE_CANDIDATE with default MERGE`() {
        val existing = listOf(makeExistingEntry(serialNo = 7, existingTests = listOf(usgTest)))
        val scanRow = MergedPatientEntry(
            id = "row-1",
            patientName = "Ramesh Kumar",
            age = "32",
            rawDoctorName = doctors[0].name,
            doctorMatch = DoctorMatchResult.Matched(doctors[0]),
            tests = listOf(makeScanLine("l-cbc", pathCbc))
        )

        val matched = ExistingEntryMatcher.matchReviewRows(
            reviewEntries = listOf(scanRow),
            existingEntries = existing,
            entryDate = "2026-12-01"
        ).single()

        assertEquals(ExistingMatchClassification.MERGE_CANDIDATE, matched.existingMatch.classification)
        assertEquals(ScanMergeAction.MERGE, matched.mergeAction)
        assertEquals(7, matched.existingMatch.selectedCandidate?.serialNo)
        assertTrue(matched.isMergeAction)
        assertFalse(matched.hasProblem)
    }

    @Test
    fun `all duplicate tests classify as TRUE_DUPLICATE with SKIP while mixed duplicate plus new auto-drops duplicates on MERGE`() {
        val existing = listOf(makeExistingEntry(serialNo = 3, existingTests = listOf(pathCbc)))
        val dupLine = makeScanLine("l-dup", pathCbc)
        val newLine = makeScanLine("l-new", pathLft)

        val allDupRow = MergedPatientEntry(
            id = "row-all-dup",
            patientName = "Ramesh Kumar",
            age = "32",
            rawDoctorName = doctors[0].name,
            doctorMatch = DoctorMatchResult.Matched(doctors[0]),
            tests = listOf(dupLine)
        )
        val allDupMatched = ExistingEntryMatcher.matchReviewRows(
            reviewEntries = listOf(allDupRow),
            existingEntries = existing,
            entryDate = "2026-12-01"
        ).single()
        assertEquals(ExistingMatchClassification.TRUE_DUPLICATE, allDupMatched.existingMatch.classification)
        assertEquals(ScanMergeAction.SKIP, allDupMatched.mergeAction)
        assertTrue(allDupMatched.linesEffectiveForSave.isEmpty())

        val mixedRow = MergedPatientEntry(
            id = "row-mixed",
            patientName = "Ramesh Kumar",
            age = "32",
            rawDoctorName = doctors[0].name,
            doctorMatch = DoctorMatchResult.Matched(doctors[0]),
            tests = listOf(dupLine, newLine)
        )
        val mixedMatched = ExistingEntryMatcher.matchReviewRows(
            reviewEntries = listOf(mixedRow),
            existingEntries = existing,
            entryDate = "2026-12-01"
        ).single()

        assertEquals(ExistingMatchClassification.MERGE_CANDIDATE, mixedMatched.existingMatch.classification)
        assertEquals(ScanMergeAction.MERGE, mixedMatched.mergeAction)
        assertTrue(mixedMatched.existingMatch.duplicateLineIds.contains("l-dup"))
        assertTrue(mixedMatched.existingMatch.newLineIds.contains("l-new"))
        assertEquals(listOf("l-new"), mixedMatched.linesEffectiveForSave.map { it.lineId })

        val preview = ExistingEntryMatcher.computeAfterMergePreview(
            row = mixedMatched,
            candidate = mixedMatched.existingMatch.selectedCandidate!!,
            action = ScanMergeAction.MERGE,
            doctors = doctors,
            doctorTestRates = emptyList(),
            commissionSettings = CommissionSettingsEntity()
        )!!
        assertEquals(2, preview.totalTestCount) // 1 existing + 1 new (duplicate ignored)
        assertEquals(1, preview.addedTestCount)
        assertEquals(pathLft.defaultPricePaise, preview.addedAmountPaise)
        assertEquals(pathCbc.defaultPricePaise + pathLft.defaultPricePaise, preview.totalAmountPaise)
    }

    @Test
    fun `close name or 1-2 year age difference classifies as UNSURE with no default and blocks Save All`() {
        val existing = listOf(
            makeExistingEntry(
                id = "e-unsure",
                serialNo = 9,
                patientName = "Ramesh Sharma",
                patientAge = 35
            )
        )
        // Age differs by 2 years (35 vs 37) with exact name
        val ageDiffRow = MergedPatientEntry(
            id = "r-age",
            patientName = "Ramesh Sharma",
            age = "37",
            rawDoctorName = doctors[0].name,
            doctorMatch = DoctorMatchResult.Matched(doctors[0]),
            tests = listOf(makeScanLine("l-1", pathCbc))
        )
        // Close name (~0.75..0.84) with same age
        val closeNameRow = MergedPatientEntry(
            id = "r-name",
            patientName = "Ramesh Sharm", // minor typo or slightly different: let's test "Ramesha Shrma"
            age = "35",
            rawDoctorName = doctors[0].name,
            doctorMatch = DoctorMatchResult.Matched(doctors[0]),
            tests = listOf(makeScanLine("l-2", pathLft))
        )

        val matchedAge = ExistingEntryMatcher.matchReviewRows(listOf(ageDiffRow), existing, "2026-12-01").single()
        assertEquals(ExistingMatchClassification.UNSURE, matchedAge.existingMatch.classification)
        assertNull(matchedAge.mergeAction)
        assertTrue(matchedAge.unresolvedUnsureMatch)
        assertTrue(matchedAge.hasProblem)

        val uiBlocked = ScanRegisterUiState(
            entryDate = "2026-12-01",
            reviewEntries = listOf(matchedAge)
        )
        assertEquals(1, uiBlocked.unresolvedUnsureCount)
        assertFalse(uiBlocked.canSaveAll)

        // Once user chooses MERGE (or SAVE_AS_NEW), save becomes unblocked
        val resolved = ExistingEntryMatcher.selectTargetAndAction(
            row = matchedAge,
            existingEntries = existing,
            entryDate = "2026-12-01",
            lockedMonths = emptySet(),
            targetEntryId = "e-unsure",
            action = ScanMergeAction.MERGE,
            isUserActionSelection = true
        )
        assertFalse(resolved.unresolvedUnsureMatch)
        assertFalse(resolved.hasProblem)
        assertTrue(ScanRegisterUiState(entryDate = "2026-12-01", reviewEntries = listOf(resolved)).canSaveAll)

        val matchedCloseName = ExistingEntryMatcher.matchReviewRows(
            listOf(closeNameRow.copy(patientName = "Ramesha Sharma")),
            existing,
            "2026-12-01"
        ).single()
        assertEquals(ExistingMatchClassification.UNSURE, matchedCloseName.existingMatch.classification)
        assertNull(matchedCloseName.mergeAction)
    }

    @Test
    fun `different doctor or Self mismatch classifies as NEW`() {
        val existing = listOf(
            makeExistingEntry(
                id = "e-doc1",
                patientName = "Sita Devi",
                patientAge = 28,
                doctorId = doctors[0].id,
                doctorNameSnapshot = doctors[0].name
            )
        )
        val differentDoctorRow = MergedPatientEntry(
            id = "r-doc2",
            patientName = "Sita Devi",
            age = "28",
            rawDoctorName = doctors[1].name,
            doctorMatch = DoctorMatchResult.Matched(doctors[1]),
            tests = listOf(makeScanLine("l1", pathCbc))
        )
        val selfRow = differentDoctorRow.copy(
            id = "r-self",
            rawDoctorName = "Self",
            doctorMatch = DoctorMatchResult.Self
        )

        val matched = ExistingEntryMatcher.matchReviewRows(
            listOf(differentDoctorRow, selfRow),
            existing,
            "2026-12-01"
        )
        assertEquals(ExistingMatchClassification.NEW, matched[0].existingMatch.classification)
        assertNull(matched[0].mergeAction)
        assertEquals(ExistingMatchClassification.NEW, matched[1].existingMatch.classification)
        assertNull(matched[1].mergeAction)
    }

    @Test
    fun `multiple matching entries on same date expose candidates and allow switching target`() {
        val e1 = makeExistingEntry(
            id = "e-morning",
            serialNo = 2,
            patientName = "Sunil Kumar",
            patientAge = 40,
            existingTests = listOf(usgTest),
            existingCommissionPaise = 200_00L
        )
        val e2 = makeExistingEntry(
            id = "e-afternoon",
            serialNo = 14,
            patientName = "Sunil Kumar",
            patientAge = 40,
            existingTests = listOf(pathCbc),
            existingCommissionPaise = 90_00L
        )
        val row = MergedPatientEntry(
            id = "r-multi",
            patientName = "Sunil Kumar",
            age = "40",
            rawDoctorName = doctors[0].name,
            doctorMatch = DoctorMatchResult.Matched(doctors[0]),
            tests = listOf(makeScanLine("l-cbc", pathCbc), makeScanLine("l-lft", pathLft))
        )

        val initial = ExistingEntryMatcher.matchReviewRows(
            reviewEntries = listOf(row),
            existingEntries = listOf(e1, e2),
            entryDate = "2026-12-01"
        ).single()

        assertEquals(2, initial.existingMatch.candidates.size)
        assertNull(initial.existingMatch.selectedTargetEntryId)
        assertNull(initial.mergeAction)
        assertTrue(initial.needsTargetSelection)
        assertTrue(initial.hasProblem)

        // Picking e-morning resolves ambiguity and defaults to MERGE
        val pickedMorning = ExistingEntryMatcher.selectTargetAndAction(
            row = initial,
            existingEntries = listOf(e1, e2),
            entryDate = "2026-12-01",
            lockedMonths = emptySet(),
            targetEntryId = "e-morning"
        )
        assertEquals("e-morning", pickedMorning.existingMatch.selectedTargetEntryId)
        assertEquals(ExistingMatchClassification.MERGE_CANDIDATE, pickedMorning.existingMatch.classification)
        assertEquals(ScanMergeAction.MERGE, pickedMorning.mergeAction)
        assertFalse(pickedMorning.needsTargetSelection)

        // Switching target to e-afternoon (which already has CBC) drops CBC and keeps only LFT
        val switched = ExistingEntryMatcher.selectTargetAndAction(
            row = pickedMorning,
            existingEntries = listOf(e1, e2),
            entryDate = "2026-12-01",
            lockedMonths = emptySet(),
            targetEntryId = "e-afternoon"
        )
        assertEquals("e-afternoon", switched.existingMatch.selectedTargetEntryId)
        assertEquals(ExistingMatchClassification.MERGE_CANDIDATE, switched.existingMatch.classification)
        assertEquals(ScanMergeAction.MERGE, switched.mergeAction)
        assertEquals(setOf("l-cbc"), switched.existingMatch.duplicateLineIds)
        assertEquals(setOf("l-lft"), switched.existingMatch.newLineIds)
        assertEquals(listOf("l-lft"), switched.linesEffectiveForSave.map { it.lineId })
    }

    @Test
    fun `locked month blocks MERGE and requires SAVE_AS_NEW or SKIP`() {
        val existing = listOf(makeExistingEntry(entryDate = "2026-11-15", serialNo = 4, existingTests = listOf(usgTest)))
        val row = MergedPatientEntry(
            id = "r-locked",
            patientName = "Ramesh Kumar",
            age = "32",
            rawDoctorName = doctors[0].name,
            doctorMatch = DoctorMatchResult.Matched(doctors[0]),
            tests = listOf(makeScanLine("l-cbc", pathCbc))
        )

        val matched = ExistingEntryMatcher.matchReviewRows(
            reviewEntries = listOf(row),
            existingEntries = existing,
            entryDate = "2026-11-15",
            lockedMonths = setOf("2026-11")
        ).single()

        assertTrue(matched.existingMatch.selectedCandidate!!.isMonthLocked)
        assertNull(matched.mergeAction) // MERGE cannot be auto-selected on locked month
        assertTrue(matched.blockedLockedMerge)
        assertTrue(matched.hasProblem)

        val saveAsNew = ExistingEntryMatcher.selectTargetAndAction(
            row = matched,
            existingEntries = existing,
            entryDate = "2026-11-15",
            lockedMonths = setOf("2026-11"),
            targetEntryId = existing[0].entry.id,
            action = ScanMergeAction.SAVE_AS_NEW,
            isUserActionSelection = true
        )
        assertEquals(ScanMergeAction.SAVE_AS_NEW, saveAsNew.mergeAction)
        assertFalse(saveAsNew.blockedLockedMerge)
        assertFalse(saveAsNew.hasProblem)
    }

    @Test
    fun `ScanDraftCodec preserves mergeAction selectedTargetEntryId and user flag without URIs or keys`() {
        val existing = listOf(makeExistingEntry(id = "e-draft-1", serialNo = 11))
        val row = MergedPatientEntry(
            id = "r-draft",
            patientName = "Ramesh Kumar",
            age = "32",
            rawDoctorName = doctors[0].name,
            doctorMatch = DoctorMatchResult.Matched(doctors[0]),
            tests = listOf(makeScanLine("l1", pathCbc))
        )
        val matched = ExistingEntryMatcher.selectTargetAndAction(
            row = row,
            existingEntries = existing,
            entryDate = "2026-12-01",
            lockedMonths = emptySet(),
            targetEntryId = "e-draft-1",
            action = ScanMergeAction.SAVE_AS_NEW,
            isUserActionSelection = true
        )

        val encoded = ScanDraftCodec.encodeDraft(
            ScanDraftCodec.fromReviewEntries(
                entryDate = "2026-12-01",
                payCommissionNow = true,
                entries = listOf(matched)
            )
        )
        assertFalse(encoded.contains("content://"))
        assertFalse(encoded.contains("apiKey", ignoreCase = true))

        val decoded = ScanDraftCodec.decodeDraft(encoded)!!
        val restored = ScanDraftCodec.toReviewEntries(decoded, doctors, catalog)
        assertEquals(ScanMergeAction.SAVE_AS_NEW, restored[0].mergeAction)
        assertEquals("e-draft-1", restored[0].existingMatch.selectedTargetEntryId)
        assertTrue(restored[0].mergeActionIsUserSelected)

        val rematched = ExistingEntryMatcher.matchReviewRows(restored, existing, "2026-12-01")
        assertEquals(ScanMergeAction.SAVE_AS_NEW, rematched[0].mergeAction)
        assertEquals("e-draft-1", rematched[0].existingMatch.selectedTargetEntryId)
        assertTrue(rematched[0].mergeActionIsUserSelected)
    }

    @Test
    fun `computeAfterMergePreview skips parent FIXED override and honors per-test manual commission`() {
        val doc = doctors[0]
        val existing = makeExistingEntry(
            id = "e-fixed-parent",
            serialNo = 1,
            existingTests = listOf(usgTest),
            existingTotalPaise = 800_00L,
            existingCommissionPaise = 250_00L,
            manualOverrideType = CommissionRateType.FIXED,
            manualOverrideValue = 250_00L
        )
        val row = MergedPatientEntry(
            id = "r-prev",
            patientName = "Ramesh Kumar",
            age = "32",
            rawDoctorName = doc.name,
            doctorMatch = DoctorMatchResult.Matched(doc),
            tests = listOf(
                makeScanLine(
                    lineId = "l-manual",
                    test = pathCbc,
                    entryPricePaise = 500_00L,
                    manualCommissionType = CommissionRateType.FIXED,
                    manualCommissionValue = 100_00L
                )
            )
        )
        val matched = ExistingEntryMatcher.matchReviewRows(listOf(row), listOf(existing), "2026-12-01").single()
        val preview = ExistingEntryMatcher.computeAfterMergePreview(
            row = matched,
            candidate = matched.existingMatch.selectedCandidate!!,
            action = ScanMergeAction.MERGE,
            doctors = doctors,
            doctorTestRates = listOf(
                DoctorTestRateEntity(
                    id = "r1",
                    doctorId = doc.id,
                    testId = pathCbc.id,
                    commissionType = CommissionRateType.PERCENT,
                    commissionValue = 4000L
                )
            ),
            commissionSettings = CommissionSettingsEntity()
        )
        assertNotNull(preview)
        assertEquals(2, preview!!.totalTestCount)
        assertEquals(500_00L, preview.addedAmountPaise)
        assertEquals(100_00L, preview.addedCommissionPaise)
        assertEquals(1300_00L, preview.totalAmountPaise)
        assertEquals(350_00L, preview.totalCommissionPaise)
    }

    @Test
    fun `compactNameKey matches spaced punctuated variants and autoMergeEnabled=false requires choice`() {
        assertEquals("RAMKUMAR", ExistingEntryMatcher.compactNameKey("Ram Kumar"))
        assertEquals("RAMKUMAR", ExistingEntryMatcher.compactNameKey("Ramkumar"))
        assertEquals("RAMKUMAR", ExistingEntryMatcher.compactNameKey("Ram. Kumar"))

        val existing = listOf(
            makeExistingEntry(
                id = "e-compact",
                serialNo = 2,
                patientName = "Ram Kumar",
                patientAge = 35,
                existingTests = listOf(usgTest)
            )
        )
        val row = MergedPatientEntry(
            id = "r-compact",
            patientName = "Ramkumar",
            age = "",
            rawDoctorName = doctors[0].name,
            doctorMatch = DoctorMatchResult.Matched(doctors[0]),
            tests = listOf(makeScanLine("l-cbc", pathCbc))
        )

        val autoOn = ExistingEntryMatcher.matchReviewRows(
            reviewEntries = listOf(row),
            existingEntries = existing,
            entryDate = "2026-12-01",
            autoMergeEnabled = true
        ).single()
        assertEquals(ExistingMatchClassification.MERGE_CANDIDATE, autoOn.existingMatch.classification)
        assertEquals(ScanMergeAction.MERGE, autoOn.mergeAction)
        assertFalse(autoOn.needsExplicitMergeChoice)

        val autoOff = ExistingEntryMatcher.matchReviewRows(
            reviewEntries = listOf(row),
            existingEntries = existing,
            entryDate = "2026-12-01",
            autoMergeEnabled = false
        ).single()
        assertEquals(ExistingMatchClassification.MERGE_CANDIDATE, autoOff.existingMatch.classification)
        assertNull(autoOff.mergeAction)
        assertTrue(autoOff.needsExplicitMergeChoice)
        assertTrue(autoOff.hasProblem)
    }

    @Test
    fun `DuplicateEntryPlanner groups same-date same-doctor duplicates keeps lowest serial drops overlapping tests and flags unsure`() {
        val doc = doctors[0]
        val otherDoc = doctors[1]

        val e7 = makeExistingEntry(
            id = "e-7",
            entryDate = "2026-12-05",
            serialNo = 7,
            patientName = "Ram Kumar",
            patientAge = 32,
            doctorId = doc.id,
            existingTests = listOf(usgTest, pathCbc),
            existingCommissionPaise = 250_00L
        )
        val e17 = makeExistingEntry(
            id = "e-17",
            entryDate = "2026-12-05",
            serialNo = 17,
            patientName = "Ramkumar",
            patientAge = 32,
            doctorId = doc.id,
            existingTests = listOf(pathCbc, pathLft),
            existingCommissionPaise = 300_00L
        )
        val eDiffDoc = makeExistingEntry(
            id = "e-20",
            entryDate = "2026-12-05",
            serialNo = 20,
            patientName = "Ram Kumar",
            patientAge = 32,
            doctorId = otherDoc.id,
            doctorNameSnapshot = otherDoc.name,
            existingTests = listOf(usgTest)
        )
        val eUnsure1 = makeExistingEntry(
            id = "e-30",
            entryDate = "2026-11-10",
            serialNo = 1,
            patientName = "Sohan Lal",
            patientAge = 40,
            doctorId = doc.id,
            existingTests = listOf(usgTest)
        )
        val eUnsure2 = makeExistingEntry(
            id = "e-31",
            entryDate = "2026-11-10",
            serialNo = 4,
            patientName = "Sohan Lal",
            patientAge = 42,
            doctorId = doc.id,
            existingTests = listOf(pathCbc)
        )

        val scan = DuplicateEntryPlanner.scan(
            entries = listOf(e17, e7, eDiffDoc, eUnsure1, eUnsure2),
            lockedMonths = setOf("2026-11")
        )
        assertEquals(2, scan.groups.size)

        val exactGroup = scan.groups.first { it.entryDate == "2026-12-05" }
        assertEquals(7, exactGroup.keptEntry.entry.serialNo)
        assertEquals(listOf(17), exactGroup.removedEntries.map { it.entry.serialNo })
        assertFalse(exactGroup.isUnsure)
        assertFalse(exactGroup.isMonthLocked)
        assertTrue(exactGroup.checkedByDefault)
        assertEquals(listOf(pathLft.id), exactGroup.testsToMove.map { it.entryTest.testId })
        assertEquals(listOf(pathCbc.id), exactGroup.testsToDrop.map { it.entryTest.testId })

        val lockedUnsureGroup = scan.groups.first { it.entryDate == "2026-11-10" }
        assertTrue(lockedUnsureGroup.isUnsure)
        assertTrue(lockedUnsureGroup.isMonthLocked)
        assertFalse(lockedUnsureGroup.checkedByDefault)
    }
}
