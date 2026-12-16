package com.example.domain

import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.scan.DifferentPersonPair
import com.example.scan.PreviewTestSide
import com.example.scan.ProposedMergeCard
import com.example.scan.ProposedMergeTestItem
import com.example.scan.ProposedMergeType
import com.example.scan.ScanMatchMode
import com.example.scan.ScanMergePreviewCounts

data class ApplySelectedMergesResult(
    val entries: List<MergedPatientEntry>,
    val mergedCount: Int,
    val mergedNames: List<String>,
    val repeatedTestsRemovedCount: Int
)

data class MoveTestResult(
    val entries: List<MergedPatientEntry>,
    val movedTestName: String,
    val droppedAsDuplicate: Boolean,
    val sourceNowEmpty: Boolean
)

data class AddPreviewTestResult(
    val entry: MergedPatientEntry,
    val addedLine: MatchedTestLine?,
    val alreadyPresentName: String?
)

/**
 * Pure Kotlin planner for Clear, Safe Merge:
 * - Builds Merge Preview cards (Across pages + Into existing Serial #N) with explicit reasons
 * - Applies only user-checked proposals (nothing merges silently)
 * - Supports Manual multi-row merge, Move test between rows (with dedupeTests), and Different Person exclusion
 */
object ScanMergePlanner {

    fun entrySideKey(entry: MergedPatientEntry): String {
        val ageInt = RegisterMerger.parseAgeInt(entry.age)
        val docKey = ExistingEntryMatcher.doctorIdentityKey(entry.doctorMatch, entry.rawDoctorName)
        return ExistingEntryMatcher.sideIdentityKey(entry.patientName, ageInt, docKey)
    }

    fun sourceSideKey(src: SourcePatientRow): String {
        val docKey = ExistingEntryMatcher.doctorIdentityKey(src.doctorMatch, src.rawDoctorName)
        return ExistingEntryMatcher.sideIdentityKey(src.rawPatientName, src.parsedAge, docKey)
    }

    fun doctorDisplayLabel(doctorMatch: DoctorMatchResult, rawDoctorName: String): String {
        return when (doctorMatch) {
            is DoctorMatchResult.Matched -> doctorMatch.doctor.name
            DoctorMatchResult.Self -> "Self"
            is DoctorMatchResult.ChooseDoctor -> doctorMatch.rawName.ifBlank { rawDoctorName.ifBlank { "Choose doctor" } }
            is DoctorMatchResult.NotMatched -> doctorMatch.rawName.ifBlank { rawDoctorName.ifBlank { "Unknown" } }
        }
    }

    fun buildPreviewCounts(
        preMergeEntries: List<MergedPatientEntry>,
        proposedMerges: List<ProposedMergeCard>
    ): ScanMergePreviewCounts {
        val usgCount = preMergeEntries.count {
            (it.sourceRows.firstOrNull()?.pageType ?: it.tests.firstOrNull()?.pageType) == RegisterPageType.USG
        }
        val pathCount = preMergeEntries.count {
            (it.sourceRows.firstOrNull()?.pageType ?: it.tests.firstOrNull()?.pageType) == RegisterPageType.PATHOLOGY
        }
        val crossCount = proposedMerges.count { it.type == ProposedMergeType.ACROSS_PAGES }
        val existingCount = proposedMerges.count { it.type == ProposedMergeType.INTO_EXISTING }
        val checkCount = proposedMerges.count { it.isUnsure || it.isMonthLocked }
        return ScanMergePreviewCounts(
            totalReadRows = preMergeEntries.size,
            usgRowsCount = usgCount,
            pathologyRowsCount = pathCount,
            crossPageMergeCount = crossCount,
            existingMergeCount = existingCount,
            checkNeededCount = checkCount
        )
    }

    fun syncUnsureCrossPageFlags(
        reviewEntries: List<MergedPatientEntry>,
        proposals: List<ProposedMergeCard>,
        isMergedPhase: Boolean
    ): List<MergedPatientEntry> {
        if (!isMergedPhase) {
            return reviewEntries.map { entry ->
                if (entry.needsCheck || entry.checkReason != null) {
                    entry.copy(needsCheck = false, checkReason = null)
                } else {
                    entry
                }
            }
        }
        val unsureReasonByEntryId = HashMap<String, String>()
        proposals.forEach { card ->
            if (card.type == ProposedMergeType.ACROSS_PAGES && card.isUnsure) {
                unsureReasonByEntryId.putIfAbsent(card.primaryEntryId, card.reasonLine)
                card.secondaryEntryId?.let { secId ->
                    unsureReasonByEntryId.putIfAbsent(secId, card.reasonLine)
                }
            }
        }
        return reviewEntries.map { entry ->
            val reason = unsureReasonByEntryId[entry.id]
            when {
                reason != null && !entry.canSplit -> entry.copy(
                    needsCheck = true,
                    checkReason = reason
                )
                entry.needsCheck || entry.checkReason != null -> entry.copy(
                    needsCheck = false,
                    checkReason = null
                )
                else -> entry
            }
        }
    }

    fun buildProposedMerges(
        reviewEntries: List<MergedPatientEntry>,
        existingEntries: List<PatientEntryWithDetails>,
        entryDate: String,
        lockedMonths: Set<String> = emptySet(),
        matchMode: ScanMatchMode = ScanMatchMode.NORMAL,
        differentPersonKeys: Set<String> = emptySet(),
        doctors: List<DoctorEntity> = emptyList(),
        doctorTestRates: List<DoctorTestRateEntity> = emptyList(),
        commissionSettings: CommissionSettingsEntity = CommissionSettingsEntity()
    ): List<ProposedMergeCard> {
        if (reviewEntries.isEmpty()) return emptyList()

        val proposals = mutableListOf<ProposedMergeCard>()

        // 1. Across-pages proposals among currently unmerged single-department rows (both sides must have tests)
        val unmergedIndexed = reviewEntries.withIndex().filter { (_, entry) ->
            !entry.canSplit && !entry.isCrossPageMerged && !entry.isSkippedAction && !entry.isMergeAction && entry.tests.isNotEmpty()
        }
        val usgItems = unmergedIndexed.filter { (_, entry) ->
            (entry.sourceRows.firstOrNull()?.pageType ?: entry.tests.firstOrNull()?.pageType) == RegisterPageType.USG
        }
        val pathItems = unmergedIndexed.filter { (_, entry) ->
            (entry.sourceRows.firstOrNull()?.pageType ?: entry.tests.firstOrNull()?.pageType) == RegisterPageType.PATHOLOGY
        }

        val crossCandidates = mutableListOf<Triple<IndexedValue<MergedPatientEntry>, IndexedValue<MergedPatientEntry>, RegisterMerger.CandidatePair>>()
        usgItems.forEachIndexed { uIdx, uIndexed ->
            val uSrc = RegisterMerger.toSourceRow(uIndexed.value)
            pathItems.forEachIndexed { pIdx, pIndexed ->
                val pSrc = RegisterMerger.toSourceRow(pIndexed.value)
                val pair = RegisterMerger.evaluateCrossPagePair(
                    u = uSrc,
                    p = pSrc,
                    usgIdx = uIdx,
                    pathIdx = pIdx,
                    matchMode = matchMode,
                    differentPersonKeys = differentPersonKeys
                )
                if (pair != null) {
                    crossCandidates.add(Triple(uIndexed, pIndexed, pair))
                }
            }
        }

        val sortedCross = crossCandidates.sortedWith(
            compareBy<Triple<IndexedValue<MergedPatientEntry>, IndexedValue<MergedPatientEntry>, RegisterMerger.CandidatePair>> {
                if (it.third.kind == RegisterMerger.PairFitKind.CONFIDENT) 0 else 1
            }
                .thenByDescending { it.third.nameSimilarity }
                .thenBy { it.third.ageDiff }
        )

        val usedUsgIds = HashSet<String>()
        val usedPathIds = HashSet<String>()
        val crossPairedIds = HashSet<String>()

        for ((uIndexed, pIndexed, pair) in sortedCross) {
            val uEntry = uIndexed.value
            val pEntry = pIndexed.value
            if (uEntry.id in usedUsgIds || pEntry.id in usedPathIds) continue
            usedUsgIds.add(uEntry.id)
            usedPathIds.add(pEntry.id)
            crossPairedIds.add(uEntry.id)
            crossPairedIds.add(pEntry.id)

            val combinedDeduped = RegisterMerger.dedupeTests(uEntry.tests + pEntry.tests)
            val isUnsure = pair.kind == RegisterMerger.PairFitKind.UNCERTAIN
            val pairKey = DifferentPersonPair.canonicalKey(entrySideKey(uEntry), entrySideKey(pEntry))
            val docA = doctorDisplayLabel(uEntry.doctorMatch, uEntry.rawDoctorName)
            val docB = doctorDisplayLabel(pEntry.doctorMatch, pEntry.rawDoctorName)
            val usgTestCount = combinedDeduped.tests.count { it.pageType == RegisterPageType.USG }
            val pathTestCount = combinedDeduped.tests.count { it.pageType == RegisterPageType.PATHOLOGY }
            val totalPaise = combinedDeduped.tests.sumOf { it.entryPricePaise }

            val chosenDoctor = (uEntry.doctorMatch as? DoctorMatchResult.Matched)?.doctor
                ?: (pEntry.doctorMatch as? DoctorMatchResult.Matched)?.doctor
            val docRates = if (chosenDoctor != null) {
                doctorTestRates.filter { it.doctorId == chosenDoctor.id }.associateBy { it.testId }
            } else {
                emptyMap()
            }
            val commPreview = CommissionEngine.calculateEntryCommissions(
                doctor = chosenDoctor,
                lines = combinedDeduped.tests.map { line ->
                    val dept = line.matchedTest?.department ?: if (line.pageType == RegisterPageType.USG) {
                        TestDepartment.USG
                    } else {
                        TestDepartment.PATHOLOGY
                    }
                    CommissionEngine.TestLineInput(
                        tempLineId = line.lineId,
                        testId = line.matchedTest?.id,
                        testName = line.matchedTest?.name ?: line.rawTestName,
                        level = line.matchedTest?.level ?: TestLevel.NORMAL,
                        originalPricePaise = line.entryPricePaise.coerceAtLeast(0L),
                        department = dept,
                        manualCommissionType = line.manualCommissionType,
                        manualCommissionValue = line.manualCommissionValue
                    )
                },
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                doctorTestRates = docRates,
                settings = commissionSettings
            )

            val items = buildList {
                uEntry.tests.forEach { line ->
                    add(
                        ProposedMergeTestItem(
                            lineId = line.lineId,
                            sourceEntryId = uEntry.id,
                            side = PreviewTestSide.LEFT,
                            pageType = line.pageType,
                            testName = (line.matchedTest?.name ?: line.rawTestName).ifBlank { "Test" },
                            pricePaise = line.entryPricePaise,
                            isAdded = line.isAddedInPreview
                        )
                    )
                }
                pEntry.tests.forEach { line ->
                    val isDupAcross = uEntry.tests.any { RegisterMerger.sameTestIdentity(it, line) }
                    add(
                        ProposedMergeTestItem(
                            lineId = line.lineId,
                            sourceEntryId = pEntry.id,
                            side = PreviewTestSide.RIGHT,
                            pageType = line.pageType,
                            testName = (line.matchedTest?.name ?: line.rawTestName).ifBlank { "Test" },
                            pricePaise = line.entryPricePaise,
                            isAdded = line.isAddedInPreview,
                            isDuplicateAcrossSides = isDupAcross
                        )
                    )
                }
                uEntry.removedTests.forEach { rem ->
                    add(
                        ProposedMergeTestItem(
                            lineId = rem.line.lineId,
                            sourceEntryId = uEntry.id,
                            side = PreviewTestSide.LEFT,
                            pageType = rem.line.pageType,
                            testName = (rem.line.matchedTest?.name ?: rem.line.rawTestName).ifBlank { "Test" },
                            pricePaise = rem.line.entryPricePaise,
                            isRemoved = true,
                            removedId = rem.removedId
                        )
                    )
                }
                pEntry.removedTests.forEach { rem ->
                    add(
                        ProposedMergeTestItem(
                            lineId = rem.line.lineId,
                            sourceEntryId = pEntry.id,
                            side = PreviewTestSide.RIGHT,
                            pageType = rem.line.pageType,
                            testName = (rem.line.matchedTest?.name ?: rem.line.rawTestName).ifBlank { "Test" },
                            pricePaise = rem.line.entryPricePaise,
                            isRemoved = true,
                            removedId = rem.removedId
                        )
                    )
                }
            }

            proposals.add(
                ProposedMergeCard(
                    proposalId = "CROSS:${uEntry.id}:${pEntry.id}",
                    type = ProposedMergeType.ACROSS_PAGES,
                    primaryEntryId = uEntry.id,
                    secondaryEntryId = pEntry.id,
                    pairKey = pairKey,
                    differentPersonDisplayLabel = "${uEntry.patientName.ifBlank { "Patient" }} (USG) ≠ ${pEntry.patientName.ifBlank { "Patient" }} (PATH)",
                    leftName = uEntry.patientName,
                    leftAge = uEntry.age,
                    leftDoctor = docA,
                    leftTags = uEntry.tests.map { it.pageType }.distinct().ifEmpty { listOf(RegisterPageType.USG) },
                    rightName = pEntry.patientName,
                    rightAge = pEntry.age,
                    rightDoctor = docB,
                    rightTags = pEntry.tests.map { it.pageType }.distinct().ifEmpty { listOf(RegisterPageType.PATHOLOGY) },
                    reasonLine = pair.mergeReasonLine,
                    isUnsure = isUnsure,
                    isChecked = !isUnsure,
                    afterMergeTestCount = combinedDeduped.tests.size,
                    afterMergeUsgCount = usgTestCount,
                    afterMergePathCount = pathTestCount,
                    afterMergeTotalPaise = totalPaise,
                    duplicateTestsRemovedCount = combinedDeduped.droppedCount,
                    duplicateTestsRemovedNames = combinedDeduped.droppedNames,
                    testItems = items,
                    afterMergeCommissionPaise = commPreview.totalCommissionPaise,
                    hasMatchedDoctor = chosenDoctor != null,
                    leftActiveTestCount = uEntry.tests.size,
                    rightActiveTestCount = pEntry.tests.size
                )
            )
        }

        // 2. Into-existing proposals for rows not already merged with an existing entry
        val entriesForExistingCheck = reviewEntries.filter { entry ->
            !entry.isMergeAction && !entry.isSkippedAction && entry.id !in crossPairedIds
        }
        if (entriesForExistingCheck.isNotEmpty() && existingEntries.isNotEmpty()) {
            val matchedAgainstExisting = ExistingEntryMatcher.matchReviewRows(
                reviewEntries = entriesForExistingCheck,
                existingEntries = existingEntries,
                entryDate = entryDate,
                lockedMonths = lockedMonths,
                autoMergeEnabled = true,
                applyDefaultAction = false,
                matchMode = matchMode,
                differentPersonKeys = differentPersonKeys
            )
            for (row in matchedAgainstExisting) {
                val cand = row.existingMatch.selectedCandidate ?: row.existingMatch.candidates.firstOrNull() ?: continue
                if (row.existingMatch.classification == ExistingMatchClassification.NEW) continue
                // Skip pure TRUE_DUPLICATE rows where 0 new tests can be added
                if (cand.newLineIds.isEmpty()) continue

                val isUnsure = cand.isUnsure || row.existingMatch.classification == ExistingMatchClassification.UNSURE
                val newLinesToAdd = row.tests.filter { it.lineId in cand.newLineIds }
                val dupNames = row.tests.filter { it.lineId in cand.duplicateLineIds }
                    .map { (it.matchedTest?.name ?: it.rawTestName).ifBlank { "Test" } }

                val existingUsgCount = cand.targetEntry.tests.count { it.departmentSnapshot == TestDepartment.USG }
                val existingPathCount = cand.targetEntry.tests.size - existingUsgCount
                val addedUsgCount = newLinesToAdd.count { it.pageType == RegisterPageType.USG }
                val addedPathCount = newLinesToAdd.count { it.pageType == RegisterPageType.PATHOLOGY }
                val afterPreview = ExistingEntryMatcher.computeAfterMergePreview(
                    row = row,
                    candidate = cand,
                    action = ScanMergeAction.MERGE,
                    doctors = doctors,
                    doctorTestRates = doctorTestRates,
                    commissionSettings = commissionSettings
                )
                val afterTotalPaise = afterPreview?.totalAmountPaise
                    ?: (cand.existingTotalPaise + newLinesToAdd.sumOf { it.entryPricePaise })
                val afterCommPaise = afterPreview?.totalCommissionPaise
                    ?: cand.targetEntry.entry.totalCommissionPaise

                val items = buildList {
                    cand.targetEntry.tests.forEach { et ->
                        add(
                            ProposedMergeTestItem(
                                lineId = "existing:${et.id}",
                                sourceEntryId = "",
                                side = PreviewTestSide.EXISTING,
                                pageType = if (et.departmentSnapshot == TestDepartment.USG) {
                                    RegisterPageType.USG
                                } else {
                                    RegisterPageType.PATHOLOGY
                                },
                                testName = et.testNameSnapshot.ifBlank { "Test" },
                                pricePaise = et.entryPricePaise,
                                isExistingFrozen = true
                            )
                        )
                    }
                    row.tests.forEach { line ->
                        add(
                            ProposedMergeTestItem(
                                lineId = line.lineId,
                                sourceEntryId = row.id,
                                side = PreviewTestSide.LEFT,
                                pageType = line.pageType,
                                testName = (line.matchedTest?.name ?: line.rawTestName).ifBlank { "Test" },
                                pricePaise = line.entryPricePaise,
                                isAdded = line.isAddedInPreview,
                                isDuplicateAlreadyInExisting = line.lineId in cand.duplicateLineIds
                            )
                        )
                    }
                    row.removedTests.forEach { rem ->
                        add(
                            ProposedMergeTestItem(
                                lineId = rem.line.lineId,
                                sourceEntryId = row.id,
                                side = PreviewTestSide.LEFT,
                                pageType = rem.line.pageType,
                                testName = (rem.line.matchedTest?.name ?: rem.line.rawTestName).ifBlank { "Test" },
                                pricePaise = rem.line.entryPricePaise,
                                isRemoved = true,
                                removedId = rem.removedId
                            )
                        )
                    }
                }

                val leftDoc = doctorDisplayLabel(row.doctorMatch, row.rawDoctorName)
                val rightDoc = cand.doctorNameSnapshot.ifBlank { "Self" }

                proposals.add(
                    ProposedMergeCard(
                        proposalId = "EXISTING:${row.id}:${cand.entryId}",
                        type = ProposedMergeType.INTO_EXISTING,
                        primaryEntryId = row.id,
                        targetExistingEntryId = cand.entryId,
                        targetSerialNo = cand.serialNo,
                        pairKey = cand.pairKey.ifBlank {
                            DifferentPersonPair.canonicalKey(entrySideKey(row), ExistingEntryMatcher.existingSideIdentityKey(cand.targetEntry))
                        },
                        differentPersonDisplayLabel = "${row.patientName.ifBlank { "Patient" }} ≠ Serial #${cand.serialNo} ${cand.patientName}",
                        leftName = row.patientName,
                        leftAge = row.age,
                        leftDoctor = leftDoc,
                        leftTags = row.tests.map { it.pageType }.distinct(),
                        rightName = cand.patientName,
                        rightAge = cand.patientAge?.toString().orEmpty(),
                        rightDoctor = rightDoc,
                        rightTags = cand.targetEntry.tests.map {
                            if (it.departmentSnapshot == TestDepartment.USG) RegisterPageType.USG
                            else RegisterPageType.PATHOLOGY
                        }.distinct(),
                        reasonLine = cand.matchReason.ifBlank { cand.unsureReason ?: "Same date patient match" },
                        isUnsure = isUnsure,
                        isChecked = !isUnsure && !cand.isMonthLocked,
                        isMonthLocked = cand.isMonthLocked,
                        afterMergeTestCount = cand.targetEntry.tests.size + newLinesToAdd.size,
                        afterMergeUsgCount = existingUsgCount + addedUsgCount,
                        afterMergePathCount = existingPathCount + addedPathCount,
                        afterMergeTotalPaise = afterTotalPaise,
                        duplicateTestsRemovedCount = dupNames.size,
                        duplicateTestsRemovedNames = dupNames,
                        testItems = items,
                        afterMergeCommissionPaise = afterCommPaise,
                        hasMatchedDoctor = cand.targetEntry.entry.doctorId != null,
                        leftActiveTestCount = newLinesToAdd.size,
                        rightActiveTestCount = cand.targetEntry.tests.size
                    )
                )
            }
        }

        // Also check cross-paired rows against existing entries?
        // If a cross-page pair gets merged first, Re-check merges or Existing match runs right after.
        return proposals
    }

    fun applySelectedMerges(
        reviewEntries: List<MergedPatientEntry>,
        selectedProposals: List<ProposedMergeCard>,
        existingEntries: List<PatientEntryWithDetails>,
        entryDate: String,
        lockedMonths: Set<String> = emptySet(),
        autoMergeEnabled: Boolean = true,
        matchMode: ScanMatchMode = ScanMatchMode.NORMAL,
        differentPersonKeys: Set<String> = emptySet()
    ): ApplySelectedMergesResult {
        val checked = selectedProposals.filter { it.isChecked }
        if (checked.isEmpty()) {
            return ApplySelectedMergesResult(reviewEntries, 0, emptyList(), 0)
        }

        val current = reviewEntries.toMutableList()
        val mergedPatientNames = mutableListOf<String>()
        var mergedOpsCount = 0
        var droppedCount = 0

        // 1. Apply checked Across-Pages merges
        checked.filter { it.type == ProposedMergeType.ACROSS_PAGES }.forEach { card ->
            val primaryIdx = current.indexOfFirst { it.id == card.primaryEntryId }
            val secondaryIdx = card.secondaryEntryId?.let { secId -> current.indexOfFirst { it.id == secId } } ?: -1
            if (primaryIdx >= 0 && secondaryIdx >= 0 && primaryIdx != secondaryIdx) {
                val primary = current[primaryIdx]
                val secondary = current[secondaryIdx]
                if (primary.tests.isEmpty() || secondary.tests.isEmpty()) return@forEach
                val combined = RegisterMerger.mergeTwoEntries(
                    primary = primary,
                    secondary = secondary,
                    mergeReason = card.reasonLine
                )
                val newlyDropped = combined.removedDuplicateTestNames.size -
                    (primary.removedDuplicateTestNames.size + secondary.removedDuplicateTestNames.size)
                if (newlyDropped > 0) droppedCount += newlyDropped
                current[primaryIdx] = combined
                current.removeAt(secondaryIdx)
                mergedOpsCount++
                mergedPatientNames.add(combined.patientName.ifBlank { "Patient" })
            }
        }

        // 2. Apply checked Into-Existing merges
        val existingByEntryId = checked
            .filter { it.type == ProposedMergeType.INTO_EXISTING && !it.isMonthLocked }
            .associateBy { it.primaryEntryId }

        val rematched = ExistingEntryMatcher.matchReviewRows(
            reviewEntries = current,
            existingEntries = existingEntries,
            entryDate = entryDate,
            lockedMonths = lockedMonths,
            autoMergeEnabled = autoMergeEnabled,
            applyDefaultAction = false,
            matchMode = matchMode,
            differentPersonKeys = differentPersonKeys
        ).map { row ->
            val card = existingByEntryId[row.id]
            if (card != null && card.targetExistingEntryId != null) {
                val updated = ExistingEntryMatcher.selectTargetAndAction(
                    row = row,
                    existingEntries = existingEntries,
                    entryDate = entryDate,
                    lockedMonths = lockedMonths,
                    targetEntryId = card.targetExistingEntryId,
                    action = ScanMergeAction.MERGE,
                    isUserActionSelection = true,
                    autoMergeEnabled = autoMergeEnabled,
                    applyDefaultAction = false,
                    matchMode = matchMode,
                    differentPersonKeys = differentPersonKeys
                ).copy(mergeReason = card.reasonLine)
                if (updated.isMergeAction) {
                    mergedOpsCount++
                    mergedPatientNames.add(updated.patientName.ifBlank { "Patient" })
                    droppedCount += updated.existingMatch.duplicateLineIds.size
                }
                updated
            } else if (autoMergeEnabled &&
                row.existingMatch.classification == ExistingMatchClassification.TRUE_DUPLICATE &&
                row.mergeAction == null &&
                row.existingMatch.selectedCandidate != null
            ) {
                ExistingEntryMatcher.selectTargetAndAction(
                    row = row,
                    existingEntries = existingEntries,
                    entryDate = entryDate,
                    lockedMonths = lockedMonths,
                    targetEntryId = row.existingMatch.selectedTargetEntryId
                        ?: row.existingMatch.candidates.firstOrNull()?.entryId,
                    action = ScanMergeAction.SKIP,
                    isUserActionSelection = false,
                    autoMergeEnabled = true,
                    applyDefaultAction = true,
                    matchMode = matchMode,
                    differentPersonKeys = differentPersonKeys
                )
            } else {
                row
            }
        }

        return ApplySelectedMergesResult(
            entries = rematched,
            mergedCount = mergedOpsCount,
            mergedNames = mergedPatientNames,
            repeatedTestsRemovedCount = droppedCount
        )
    }

    fun mergeManualEntries(
        reviewEntries: List<MergedPatientEntry>,
        selectedIds: Set<String>,
        chosenName: String,
        chosenAge: String,
        chosenDoctorMatch: DoctorMatchResult,
        chosenRawDoctorName: String
    ): List<MergedPatientEntry> {
        val selected = reviewEntries.filter { it.id in selectedIds }
        if (selected.size < 2) return reviewEntries

        val primary = selected.first()
        var merged = primary.copy(
            patientName = chosenName.trim(),
            age = chosenAge.trim(),
            doctorMatch = chosenDoctorMatch,
            rawDoctorName = chosenRawDoctorName
        )
        for (idx in 1 until selected.size) {
            merged = RegisterMerger.mergeTwoEntries(
                primary = merged,
                secondary = selected[idx],
                mergeReason = "Manual merge (${selected.size} rows)"
            )
        }
        // Re-apply user-selected identity on top of mergeTwoEntries
        merged = merged.copy(
            patientName = chosenName.trim(),
            age = chosenAge.trim(),
            doctorMatch = chosenDoctorMatch,
            rawDoctorName = chosenRawDoctorName,
            mergeReason = "Manual merge (${selected.size} rows)",
            needsCheck = false,
            checkReason = null,
            sameNameCheck = false
        ).reapplyPriceAllocation(showResplitNoteIfActive = merged.receivedTotalPaise != null)

        var inserted = false
        return reviewEntries.mapNotNull { row ->
            if (row.id !in selectedIds) {
                row
            } else if (!inserted) {
                inserted = true
                merged
            } else {
                null
            }
        }
    }

    fun moveTestBetweenEntries(
        reviewEntries: List<MergedPatientEntry>,
        sourceEntryId: String,
        lineId: String,
        targetEntryId: String
    ): MoveTestResult? {
        if (sourceEntryId == targetEntryId) return null
        val source = reviewEntries.firstOrNull { it.id == sourceEntryId } ?: return null
        val target = reviewEntries.firstOrNull { it.id == targetEntryId } ?: return null
        val line = source.tests.firstOrNull { it.lineId == lineId } ?: return null
        val lineDisplayName = (line.matchedTest?.name ?: line.rawTestName).ifBlank { "Test" }

        val remainingSourceTests = source.tests.filterNot { it.lineId == lineId }
        val targetDeduped = RegisterMerger.dedupeTests(target.tests + line)
        val droppedAsDup = targetDeduped.droppedCount > 0
        val updatedRemovedNames = if (droppedAsDup) {
            (target.removedDuplicateTestNames + targetDeduped.droppedNames).distinct()
        } else {
            target.removedDuplicateTestNames
        }

        val updatedEntries = reviewEntries.map { entry ->
            when (entry.id) {
                sourceEntryId -> entry.copy(tests = remainingSourceTests)
                    .reapplyPriceAllocation(showResplitNoteIfActive = entry.receivedTotalPaise != null)
                targetEntryId -> entry.copy(
                    tests = targetDeduped.tests,
                    removedDuplicateTestNames = updatedRemovedNames
                ).reapplyPriceAllocation(showResplitNoteIfActive = entry.receivedTotalPaise != null)
                else -> entry
            }
        }
        return MoveTestResult(
            entries = updatedEntries,
            movedTestName = lineDisplayName,
            droppedAsDuplicate = droppedAsDup,
            sourceNowEmpty = remainingSourceTests.isEmpty()
        )
    }

    /**
     * Removes a single test from [entry] and its matching [SourcePatientRow], recording it in
     * [MergedPatientEntry.removedTests] so it can be undone or restored during the scan session.
     * Re-applies price allocation immediately (preserving any typed received total).
     */
    fun removeTestFromEntry(
        entry: MergedPatientEntry,
        lineId: String,
        removedIdOverride: String? = null,
        fallbackIdentityLine: MatchedTestLine? = null
    ): Pair<MergedPatientEntry, RemovedScanTest>? {
        val targetLine = entry.tests.firstOrNull { it.lineId == lineId }
            ?: fallbackIdentityLine?.let { fb -> entry.tests.firstOrNull { RegisterMerger.sameTestIdentity(it, fb) } }
            ?: return null
        val (updatedSources, matchedSourceId) = removeLineFromSources(entry.sourceRows, targetLine)
        val record = RemovedScanTest(
            removedId = removedIdOverride ?: java.util.UUID.randomUUID().toString(),
            sourceRowId = matchedSourceId ?: entry.sourceRows.firstOrNull { it.pageType == targetLine.pageType }?.sourceId
                ?: entry.sourceRows.firstOrNull()?.sourceId,
            line = targetLine
        )
        val remaining = entry.tests.filterNot { it.lineId == targetLine.lineId }
        val updated = entry.copy(
            tests = remaining,
            sourceRows = updatedSources,
            removedTests = entry.removedTests + record
        ).reapplyPriceAllocation(showResplitNoteIfActive = entry.receivedTotalPaise != null)
        return updated to record
    }

    /**
     * Removes a test matching [targetLine] by lineId (or fallback identity after draft restore)
     * without appending to [MergedPatientEntry.removedTests]. Used when undoing a newly added test.
     */
    fun removeTestWithoutHistory(
        entry: MergedPatientEntry,
        lineId: String,
        fallbackIdentityLine: MatchedTestLine? = null
    ): MergedPatientEntry? {
        val targetLine = entry.tests.firstOrNull { it.lineId == lineId }
            ?: fallbackIdentityLine?.let { fb -> entry.tests.firstOrNull { RegisterMerger.sameTestIdentity(it, fb) } }
            ?: return null
        val (updatedSources, _) = removeLineFromSources(entry.sourceRows, targetLine)
        return entry.copy(
            tests = entry.tests.filterNot { it.lineId == targetLine.lineId },
            sourceRows = updatedSources
        ).reapplyPriceAllocation(showResplitNoteIfActive = entry.receivedTotalPaise != null)
    }

    /**
     * Restores a previously removed test from [MergedPatientEntry.removedTests] into both
     * [MergedPatientEntry.tests] and its matching [SourcePatientRow].
     */
    fun restoreRemovedTestInEntry(
        entry: MergedPatientEntry,
        removedId: String
    ): Pair<MergedPatientEntry, MatchedTestLine>? {
        val record = entry.removedTests.firstOrNull { it.removedId == removedId } ?: return null
        val deduped = RegisterMerger.dedupeTests(entry.tests + record.line)
        val updatedSources = if (entry.sourceRows.isEmpty()) {
            entry.sourceRows
        } else {
            val targetIdx = entry.sourceRows.indexOfFirst {
                record.sourceRowId != null && it.sourceId == record.sourceRowId
            }.takeIf { it >= 0 }
                ?: entry.sourceRows.indexOfFirst { it.pageType == record.line.pageType }.takeIf { it >= 0 }
                ?: 0
            entry.sourceRows.mapIndexed { idx, src ->
                if (idx == targetIdx) {
                    src.copy(tests = RegisterMerger.dedupeTests(src.tests + record.line).tests)
                } else {
                    src
                }
            }
        }
        val updated = entry.copy(
            tests = deduped.tests,
            sourceRows = updatedSources,
            removedTests = entry.removedTests.filterNot { it.removedId == removedId }
        ).reapplyPriceAllocation(showResplitNoteIfActive = entry.receivedTotalPaise != null)
        return updated to record.line
    }

    /**
     * Adds [test] to [entry] and its matching [SourcePatientRow], running [RegisterMerger.dedupeTests].
     * If already present, returns [AddPreviewTestResult.addedLine] = null with [AddPreviewTestResult.alreadyPresentName].
     */
    fun addTestToEntry(
        entry: MergedPatientEntry,
        test: TestCatalogEntity,
        markAddedInPreview: Boolean = true,
        existingLineOverride: MatchedTestLine? = null
    ): AddPreviewTestResult {
        val pageType = if (test.department == TestDepartment.USG) {
            RegisterPageType.USG
        } else {
            RegisterPageType.PATHOLOGY
        }
        val newLine = existingLineOverride ?: MatchedTestLine(
            pageType = pageType,
            rawTestName = test.name,
            matchResult = TestMatchResult.Matched(test),
            matchedTest = test,
            catalogPricePaise = test.defaultPricePaise,
            entryPricePaise = test.defaultPricePaise,
            listPricePaise = test.defaultPricePaise,
            isAddedInPreview = markAddedInPreview
        )
        val deduped = RegisterMerger.dedupeTests(entry.tests + newLine)
        if (deduped.droppedCount > 0) {
            return AddPreviewTestResult(
                entry = entry,
                addedLine = null,
                alreadyPresentName = test.name
            )
        }
        val updatedSources = if (entry.sourceRows.isEmpty()) {
            entry.sourceRows
        } else {
            val targetIdx = entry.sourceRows.indexOfFirst { it.pageType == pageType }.takeIf { it >= 0 } ?: 0
            entry.sourceRows.mapIndexed { idx, src ->
                if (idx == targetIdx) {
                    src.copy(tests = RegisterMerger.dedupeTests(src.tests + newLine).tests)
                } else {
                    src
                }
            }
        }
        val updated = entry.copy(
            tests = deduped.tests,
            sourceRows = updatedSources,
            removedTests = entry.removedTests.filterNot { RegisterMerger.sameTestIdentity(it.line, newLine) }
        ).reapplyPriceAllocation(showResplitNoteIfActive = entry.receivedTotalPaise != null)
        return AddPreviewTestResult(
            entry = updated,
            addedLine = newLine,
            alreadyPresentName = null
        )
    }

    /**
     * Updates a test line's price inside [entry] and its matching [SourcePatientRow].
     * Keeps any active typed received total via [MergedPatientEntry.reapplyPriceAllocation].
     */
    fun updateTestPriceInEntry(
        entry: MergedPatientEntry,
        lineId: String,
        pricePaise: Long,
        fallbackIdentityLine: MatchedTestLine? = null
    ): MergedPatientEntry {
        val safePrice = pricePaise.coerceAtLeast(0L)
        val targetLine = entry.tests.firstOrNull { it.lineId == lineId }
            ?: fallbackIdentityLine?.let { fb -> entry.tests.firstOrNull { RegisterMerger.sameTestIdentity(it, fb) } }
            ?: return entry
        val isManualLockActive = entry.receivedTotalPaise != null &&
            entry.allocationMode == PriceAllocationMode.MANUAL_LOCK
        val updated = if (isManualLockActive) {
            val updatedTests = entry.tests.map { line ->
                if (line.lineId == targetLine.lineId) {
                    line.copy(entryPricePaise = safePrice, isPriceLocked = true)
                } else {
                    line
                }
            }
            entry.copy(
                tests = updatedTests,
                lockedLineIds = entry.lockedLineIds + targetLine.lineId
            ).reapplyPriceAllocation(showResplitNoteIfActive = false)
        } else {
            val updatedTests = entry.tests.map { line ->
                if (line.lineId == targetLine.lineId) {
                    line.copy(listPricePaise = safePrice, entryPricePaise = safePrice)
                } else {
                    line
                }
            }
            entry.copy(tests = updatedTests)
                .reapplyPriceAllocation(showResplitNoteIfActive = entry.receivedTotalPaise != null)
        }
        val syncedLine = updated.tests.firstOrNull { it.lineId == targetLine.lineId } ?: targetLine
        val updatedSources = updateLineInSources(updated.sourceRows, targetLine, syncedLine)
        return updated.copy(sourceRows = updatedSources)
    }

    private fun removeLineFromSources(
        sources: List<SourcePatientRow>,
        targetLine: MatchedTestLine
    ): Pair<List<SourcePatientRow>, String?> {
        if (sources.isEmpty()) return sources to null
        var removed = false
        var matchedSourceId: String? = null
        val byId = sources.map { src ->
            if (!removed && src.tests.any { it.lineId == targetLine.lineId }) {
                removed = true
                matchedSourceId = src.sourceId
                src.copy(tests = src.tests.filterNot { it.lineId == targetLine.lineId })
            } else {
                src
            }
        }
        if (removed) return byId to matchedSourceId
        // Fallback by identity (e.g. after draft restore regenerates lineIds)
        val byIdentity = sources.map { src ->
            val idx = if (!removed) {
                src.tests.indexOfFirst { it.pageType == targetLine.pageType && RegisterMerger.sameTestIdentity(it, targetLine) }
            } else -1
            if (idx >= 0) {
                removed = true
                matchedSourceId = src.sourceId
                src.copy(tests = src.tests.filterIndexed { i, _ -> i != idx })
            } else {
                src
            }
        }
        return byIdentity to matchedSourceId
    }

    private fun updateLineInSources(
        sources: List<SourcePatientRow>,
        originalLine: MatchedTestLine,
        updatedLine: MatchedTestLine
    ): List<SourcePatientRow> {
        if (sources.isEmpty()) return sources
        var replaced = false
        val byId = sources.map { src ->
            if (!replaced && src.tests.any { it.lineId == originalLine.lineId }) {
                replaced = true
                src.copy(tests = src.tests.map { if (it.lineId == originalLine.lineId) updatedLine else it })
            } else {
                src
            }
        }
        if (replaced) return byId
        return sources.map { src ->
            val idx = if (!replaced) {
                src.tests.indexOfFirst { it.pageType == originalLine.pageType && RegisterMerger.sameTestIdentity(it, originalLine) }
            } else -1
            if (idx >= 0) {
                replaced = true
                src.copy(tests = src.tests.mapIndexed { i, l -> if (i == idx) updatedLine.copy(lineId = l.lineId) else l })
            } else {
                src
            }
        }
    }
}
