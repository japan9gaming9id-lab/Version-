package com.example.domain

import com.example.data.local.entity.PatientEntryWithDetails
import com.example.scan.DifferentPersonPair
import com.example.scan.ProposedMergeCard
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
        differentPersonKeys: Set<String> = emptySet()
    ): List<ProposedMergeCard> {
        if (reviewEntries.isEmpty()) return emptyList()

        val proposals = mutableListOf<ProposedMergeCard>()

        // 1. Across-pages proposals among currently unmerged single-department rows
        val unmergedIndexed = reviewEntries.withIndex().filter { (_, entry) ->
            !entry.canSplit && !entry.isCrossPageMerged && !entry.isSkippedAction && !entry.isMergeAction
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
                    duplicateTestsRemovedNames = combinedDeduped.droppedNames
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

                val existingUsgCount = cand.targetEntry.tests.count { it.departmentSnapshot == com.example.data.model.TestDepartment.USG }
                val existingPathCount = cand.targetEntry.tests.size - existingUsgCount
                val addedUsgCount = newLinesToAdd.count { it.pageType == RegisterPageType.USG }
                val addedPathCount = newLinesToAdd.count { it.pageType == RegisterPageType.PATHOLOGY }
                val afterTotalPaise = cand.existingTotalPaise + newLinesToAdd.sumOf { it.entryPricePaise }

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
                            if (it.departmentSnapshot == com.example.data.model.TestDepartment.USG) RegisterPageType.USG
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
                        duplicateTestsRemovedNames = dupNames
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
}
