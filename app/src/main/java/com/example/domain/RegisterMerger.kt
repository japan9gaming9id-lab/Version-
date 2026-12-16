package com.example.domain

import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.Gender
import com.example.data.model.TestDepartment
import com.example.scan.DifferentPersonPair
import com.example.scan.ScanMatchMode
import java.util.UUID
import kotlin.math.abs

data class MatchedTestLine(
    val lineId: String = UUID.randomUUID().toString(),
    val pageType: RegisterPageType,
    val rawTestName: String,
    val matchResult: TestMatchResult,
    val matchedTest: TestCatalogEntity? = (matchResult as? TestMatchResult.Matched)?.test,
    val catalogPricePaise: Long = matchedTest?.defaultPricePaise ?: 0L,
    val entryPricePaise: Long = matchedTest?.defaultPricePaise ?: 0L,
    val manualCommissionType: CommissionRateType = CommissionRateType.NONE,
    val manualCommissionValue: Long = 0L,
    val manualCommissionInputText: String = "",
    val hasCommissionInputError: Boolean = false,
    val listPricePaise: Long = entryPricePaise,
    val isPriceLocked: Boolean = false,
    val isAddedInPreview: Boolean = false
) {
    val isMatched: Boolean get() = matchedTest != null
    val hasInvalidCommission: Boolean
        get() = hasCommissionInputError || (
            manualCommissionType != CommissionRateType.NONE &&
                CommissionEngine.validateLineManualCommission(
                    pricePaise = entryPricePaise,
                    manualType = manualCommissionType,
                    manualValue = manualCommissionValue
                ) !is CommissionEngine.LineCommissionValidation.Valid
            )
}

data class SourcePatientRow(
    val sourceId: String = UUID.randomUUID().toString(),
    val pageType: RegisterPageType,
    val pageIndex: Int,
    val rawPatientName: String,
    val rawAge: String,
    val parsedAge: Int?,
    val rawDoctorName: String,
    val doctorMatch: DoctorMatchResult,
    val tests: List<MatchedTestLine>
)

data class RemovedScanTest(
    val removedId: String = UUID.randomUUID().toString(),
    val sourceRowId: String? = null,
    val line: MatchedTestLine
)

data class DedupeTestsResult(
    val tests: List<MatchedTestLine>,
    val droppedCount: Int,
    val droppedNames: List<String>
)

data class DedupeRowsResult(
    val rows: List<SourcePatientRow>,
    val duplicatesJoinedCount: Int,
    val sameNameDifferentDetailsIds: Set<String>,
    val droppedTestNamesBySourceId: Map<String, List<String>> = emptyMap()
)

data class MergedPatientEntry(
    val id: String = UUID.randomUUID().toString(),
    val patientName: String,
    val age: String,
    val gender: Gender? = null,
    val patientMobile: String = "",
    val rawDoctorName: String,
    val doctorMatch: DoctorMatchResult,
    val tests: List<MatchedTestLine>,
    val needsCheck: Boolean = false,
    val checkReason: String? = null,
    val mergeReason: String? = null,
    val removedDuplicateTestNames: List<String> = emptyList(),
    val sameNameCheck: Boolean = false,
    val isPossibleDuplicate: Boolean = false,
    val duplicateDismissed: Boolean = false,
    val existingMatch: ExistingMatchInfo = ExistingMatchInfo(),
    val mergeAction: ScanMergeAction? = null,
    val mergeActionIsUserSelected: Boolean = false,
    val sourceRows: List<SourcePatientRow> = emptyList(),
    val receivedTotalText: String = "",
    val receivedTotalPaise: Long? = null,
    val allocationMode: PriceAllocationMode = PriceAllocationMode.PROPORTIONAL,
    val lockedLineIds: Set<String> = emptySet(),
    val resplitNote: String? = null,
    val removedTests: List<RemovedScanTest> = emptyList()
) {
    val canSplit: Boolean get() = sourceRows.size > 1

    val removedTestDisplayNames: List<String>
        get() = removedTests.map { (it.line.matchedTest?.name ?: it.line.rawTestName).ifBlank { "Test" } }

    val addedPreviewTestNames: List<String>
        get() = tests.filter { it.isAddedInPreview }
            .map { (it.matchedTest?.name ?: it.rawTestName).ifBlank { "Test" } }

    val isCrossPageMerged: Boolean
        get() = sourceRows.any { it.pageType == RegisterPageType.USG } &&
            sourceRows.any { it.pageType == RegisterPageType.PATHOLOGY }

    val isMergeAction: Boolean
        get() = mergeAction == ScanMergeAction.MERGE || mergeAction == ScanMergeAction.MERGE_NEW_ONLY

    val isSkippedAction: Boolean
        get() = mergeAction == ScanMergeAction.SKIP

    val linesEffectiveForSave: List<MatchedTestLine>
        get() = when (mergeAction) {
            ScanMergeAction.MERGE,
            ScanMergeAction.MERGE_NEW_ONLY ->
                tests.filter { it.lineId !in existingMatch.duplicateLineIds }
            ScanMergeAction.SKIP -> emptyList()
            else -> tests
        }

    fun allocationResult(): AllocationResult {
        val activeLines = linesEffectiveForSave
        if (receivedTotalText.isNotBlank() && receivedTotalPaise == null) {
            return AllocationResult(
                listTotalPaise = activeLines.sumOf { it.listPricePaise.coerceAtLeast(0L) },
                receivedTotalPaise = null,
                adjustedTotalPaise = activeLines.sumOf { it.entryPricePaise.coerceAtLeast(0L) },
                discountPaise = 0L,
                overchargePaise = 0L,
                adjustedPricesByLineId = activeLines.associate { it.lineId to it.entryPricePaise },
                lockedLineIds = if (allocationMode == PriceAllocationMode.MANUAL_LOCK) lockedLineIds else emptySet(),
                errorMessage = "Enter a valid amount",
                warningMessage = null
            )
        }
        return PriceAllocator.allocateTotal(
            lines = activeLines.map { line ->
                AllocationLineInput(
                    lineId = line.lineId,
                    listPricePaise = line.listPricePaise.coerceAtLeast(0L),
                    lockedPricePaise = if (allocationMode == PriceAllocationMode.MANUAL_LOCK && line.lineId in lockedLineIds) {
                        line.entryPricePaise.coerceAtLeast(0L)
                    } else {
                        null
                    }
                )
            },
            receivedPaise = receivedTotalPaise,
            mode = allocationMode,
            lockedLineIds = lockedLineIds
        )
    }

    val hasAllocationError: Boolean
        get() = allocationResult().hasError

    fun reapplyPriceAllocation(showResplitNoteIfActive: Boolean = false): MergedPatientEntry {
        val deduped = RegisterMerger.dedupeTests(tests)
        val combinedRemoved = if (deduped.droppedCount > 0) {
            (removedDuplicateTestNames + deduped.droppedNames).distinct()
        } else {
            removedDuplicateTestNames
        }
        val validLineIds = deduped.tests.map { it.lineId }.toSet()
        val prunedLockedIds = if (allocationMode == PriceAllocationMode.MANUAL_LOCK) {
            lockedLineIds.intersect(validLineIds)
        } else {
            emptySet()
        }
        val intermediate = copy(
            tests = deduped.tests,
            removedDuplicateTestNames = combinedRemoved,
            lockedLineIds = prunedLockedIds
        )
        if (receivedTotalPaise == null) {
            val restored = if (receivedTotalText.isBlank()) {
                intermediate.tests.map { line ->
                    line.copy(entryPricePaise = line.listPricePaise.coerceAtLeast(0L), isPriceLocked = false)
                }
            } else {
                intermediate.tests
            }
            return intermediate.copy(tests = restored, resplitNote = null)
        }
        val result = intermediate.allocationResult()
        val updatedTests = intermediate.tests.map { line ->
            val newPrice = result.adjustedPricesByLineId[line.lineId] ?: line.entryPricePaise
            line.copy(
                entryPricePaise = newPrice,
                isPriceLocked = line.lineId in result.lockedLineIds
            )
        }
        val note = if (showResplitNoteIfActive && !result.hasError) {
            "Total kept at ${MoneyUtils.formatPaise(receivedTotalPaise)}, prices re-split"
        } else if (result.hasError) {
            null
        } else {
            resplitNote
        }
        return intermediate.copy(
            tests = updatedTests,
            lockedLineIds = result.lockedLineIds,
            resplitNote = note
        )
    }

    val unresolvedUnsureMatch: Boolean
        get() = existingMatch.classification == ExistingMatchClassification.UNSURE && mergeAction == null

    val unresolvedCrossPageCheck: Boolean
        get() = needsCheck &&
            mergeAction != ScanMergeAction.SAVE_AS_NEW &&
            mergeAction != ScanMergeAction.SKIP

    val needsTargetSelection: Boolean
        get() = existingMatch.candidates.size > 1 &&
            existingMatch.selectedCandidate == null &&
            mergeAction != ScanMergeAction.SAVE_AS_NEW &&
            mergeAction != ScanMergeAction.SKIP

    val needsExplicitMergeChoice: Boolean
        get() = existingMatch.needsMergeChoice && mergeAction == null

    val blockedLockedMerge: Boolean
        get() = existingMatch.isMatched &&
            existingMatch.selectedCandidate?.isMonthLocked == true &&
            (mergeAction == ScanMergeAction.MERGE ||
                mergeAction == ScanMergeAction.MERGE_NEW_ONLY ||
                (existingMatch.classification == ExistingMatchClassification.MERGE_CANDIDATE && mergeAction == null))

    val showDuplicateWarning: Boolean get() = false

    val hasProblem: Boolean
        get() {
            if (isSkippedAction) return false
            if (unresolvedUnsureMatch ||
                unresolvedCrossPageCheck ||
                blockedLockedMerge ||
                needsTargetSelection ||
                needsExplicitMergeChoice ||
                hasAllocationError
            ) return true
            val effectiveTests = linesEffectiveForSave
            if (patientName.isBlank() || effectiveTests.isEmpty()) return true
            if (effectiveTests.any { !it.isMatched }) return true
            val doctorResolved = doctorMatch is DoctorMatchResult.Matched
            if (doctorResolved && effectiveTests.any { it.hasInvalidCommission }) return true
            return when (doctorMatch) {
                is DoctorMatchResult.Matched -> false
                DoctorMatchResult.Self -> false
                is DoctorMatchResult.ChooseDoctor -> true
                is DoctorMatchResult.NotMatched -> true
            }
        }
}

object RegisterMerger {

    fun parseAgeInt(rawAge: String): Int? {
        val match = Regex("\\d{1,3}").find(rawAge.trim()) ?: return null
        val n = match.value.toIntOrNull() ?: return null
        return n.takeIf { it in 0..125 }
    }

    fun sameTestIdentity(a: MatchedTestLine, b: MatchedTestLine): Boolean {
        val idA = a.matchedTest?.id?.takeIf { it.isNotBlank() }
        val idB = b.matchedTest?.id?.takeIf { it.isNotBlank() }
        if (idA != null && idB != null && idA == idB) return true
        val normA = RegisterMatcher.normalizeToken((a.matchedTest?.name ?: a.rawTestName).trim())
        val normB = RegisterMatcher.normalizeToken((b.matchedTest?.name ?: b.rawTestName).trim())
        if (normA.isEmpty() || normB.isEmpty() || normA != normB) return false
        val deptA = a.matchedTest?.department ?: if (a.pageType == RegisterPageType.USG) TestDepartment.USG else TestDepartment.PATHOLOGY
        val deptB = b.matchedTest?.department ?: if (b.pageType == RegisterPageType.USG) TestDepartment.USG else TestDepartment.PATHOLOGY
        return deptA == deptB
    }

    fun dedupeTests(lines: List<MatchedTestLine>): DedupeTestsResult {
        if (lines.size <= 1) {
            return DedupeTestsResult(tests = lines, droppedCount = 0, droppedNames = emptyList())
        }
        val seenIds = HashSet<String>()
        val seenNameDept = HashSet<String>()
        val kept = ArrayList<MatchedTestLine>(lines.size)
        val droppedNames = mutableListOf<String>()

        for (line in lines) {
            val testId = line.matchedTest?.id?.takeIf { it.isNotBlank() }
            val displayName = (line.matchedTest?.name ?: line.rawTestName).trim()
            val normName = RegisterMatcher.normalizeToken(displayName)
            val dept = line.matchedTest?.department ?: when (line.pageType) {
                RegisterPageType.USG -> TestDepartment.USG
                RegisterPageType.PATHOLOGY -> TestDepartment.PATHOLOGY
            }
            val nameDeptKey = if (normName.isNotEmpty()) "${dept.name}:$normName" else null

            val isDup = (testId != null && seenIds.contains(testId)) ||
                (nameDeptKey != null && seenNameDept.contains(nameDeptKey))

            if (isDup) {
                droppedNames.add(displayName.ifBlank { line.rawTestName.ifBlank { "Test" } })
            } else {
                if (testId != null) seenIds.add(testId)
                if (nameDeptKey != null) seenNameDept.add(nameDeptKey)
                kept.add(line)
            }
        }

        return DedupeTestsResult(
            tests = kept,
            droppedCount = droppedNames.size,
            droppedNames = droppedNames
        )
    }

    private fun normalizedUnmatchedDoctor(docMatch: DoctorMatchResult, rawDoctorName: String): String {
        val raw = when (docMatch) {
            is DoctorMatchResult.NotMatched -> docMatch.rawName.ifBlank { rawDoctorName }
            is DoctorMatchResult.ChooseDoctor -> docMatch.rawName.ifBlank { rawDoctorName }
            else -> rawDoctorName
        }
        return RegisterMatcher.normalizeToken(RegisterMatcher.stripDoctorPrefix(raw))
    }

    fun doctorsSameForDedupe(a: SourcePatientRow, b: SourcePatientRow): Boolean {
        return when {
            a.doctorMatch is DoctorMatchResult.Matched && b.doctorMatch is DoctorMatchResult.Matched ->
                a.doctorMatch.doctor.id == b.doctorMatch.doctor.id
            a.doctorMatch is DoctorMatchResult.Self && b.doctorMatch is DoctorMatchResult.Self -> true
            a.doctorMatch is DoctorMatchResult.NotMatched && b.doctorMatch is DoctorMatchResult.NotMatched -> {
                val na = normalizedUnmatchedDoctor(a.doctorMatch, a.rawDoctorName)
                val nb = normalizedUnmatchedDoctor(b.doctorMatch, b.rawDoctorName)
                na.isNotEmpty() && na == nb
            }
            a.doctorMatch is DoctorMatchResult.ChooseDoctor && b.doctorMatch is DoctorMatchResult.ChooseDoctor -> {
                val na = normalizedUnmatchedDoctor(a.doctorMatch, a.rawDoctorName)
                val nb = normalizedUnmatchedDoctor(b.doctorMatch, b.rawDoctorName)
                (na.isNotEmpty() && na == nb) ||
                    a.doctorMatch.candidates.map { it.id }.toSet()
                        .intersect(b.doctorMatch.candidates.map { it.id }.toSet()).isNotEmpty()
            }
            else -> false
        }
    }

    fun dedupeRows(rows: List<SourcePatientRow>): DedupeRowsResult {
        if (rows.isEmpty()) {
            return DedupeRowsResult(emptyList(), 0, emptySet(), emptyMap())
        }
        val combined = mutableListOf<SourcePatientRow>()
        val droppedTestsBySource = LinkedHashMap<String, MutableList<String>>()
        var duplicatesJoined = 0

        for (incoming in rows) {
            val normName = ExistingEntryMatcher.compactNameKey(incoming.rawPatientName)
            val existingIdx = if (normName.isEmpty()) {
                -1
            } else {
                combined.indexOfFirst { existing ->
                    existing.pageType == incoming.pageType &&
                        ExistingEntryMatcher.compactNameKey(existing.rawPatientName) == normName &&
                        (existing.parsedAge == null || incoming.parsedAge == null || existing.parsedAge == incoming.parsedAge) &&
                        doctorsSameForDedupe(existing, incoming)
                }
            }
            if (existingIdx >= 0) {
                duplicatesJoined++
                val existing = combined[existingIdx]
                val deduped = dedupeTests(existing.tests + incoming.tests)
                if (deduped.droppedCount > 0) {
                    droppedTestsBySource.getOrPut(existing.sourceId) { mutableListOf() }
                        .addAll(deduped.droppedNames)
                }
                combined[existingIdx] = existing.copy(
                    rawAge = existing.rawAge.ifBlank { incoming.rawAge },
                    parsedAge = existing.parsedAge ?: incoming.parsedAge,
                    rawDoctorName = existing.rawDoctorName.ifBlank { incoming.rawDoctorName },
                    tests = deduped.tests
                )
            } else {
                val cleanIncoming = dedupeTests(incoming.tests)
                if (cleanIncoming.droppedCount > 0) {
                    droppedTestsBySource.getOrPut(incoming.sourceId) { mutableListOf() }
                        .addAll(cleanIncoming.droppedNames)
                }
                combined.add(incoming.copy(tests = cleanIncoming.tests))
            }
        }

        // Flag remaining rows of the same register type with same normalized name (different age or doctor)
        val sameNameIds = HashSet<String>()
        for (i in combined.indices) {
            val a = combined[i]
            val nameA = ExistingEntryMatcher.compactNameKey(a.rawPatientName)
            if (nameA.isEmpty()) continue
            for (j in i + 1 until combined.size) {
                val b = combined[j]
                if (a.pageType != b.pageType) continue
                val nameB = ExistingEntryMatcher.compactNameKey(b.rawPatientName)
                if (nameA == nameB) {
                    sameNameIds.add(a.sourceId)
                    sameNameIds.add(b.sourceId)
                }
            }
        }

        return DedupeRowsResult(
            rows = combined,
            duplicatesJoinedCount = duplicatesJoined,
            sameNameDifferentDetailsIds = sameNameIds,
            droppedTestNamesBySourceId = droppedTestsBySource
        )
    }

    fun doctorsMatchForMerge(a: DoctorMatchResult, b: DoctorMatchResult): Boolean {
        return when {
            a is DoctorMatchResult.Matched && b is DoctorMatchResult.Matched -> a.doctor.id == b.doctor.id
            a is DoctorMatchResult.Self && b is DoctorMatchResult.Self -> true
            a is DoctorMatchResult.ChooseDoctor && b is DoctorMatchResult.ChooseDoctor -> {
                val idsA = a.candidates.map { it.id }.toSet()
                val idsB = b.candidates.map { it.id }.toSet()
                idsA.intersect(idsB).isNotEmpty()
            }
            else -> false
        }
    }

    internal enum class PairFitKind {
        NONE,
        CONFIDENT,
        UNCERTAIN
    }

    internal data class CandidatePair(
        val usgIdx: Int,
        val pathIdx: Int,
        val kind: PairFitKind,
        val nameSimilarity: Double,
        val ageDiff: Int,
        val reason: String?,
        val mergeReasonLine: String
    )

    internal fun evaluateCrossPagePair(
        u: SourcePatientRow,
        p: SourcePatientRow,
        usgIdx: Int,
        pathIdx: Int,
        matchMode: ScanMatchMode = ScanMatchMode.NORMAL,
        differentPersonKeys: Set<String> = emptySet()
    ): CandidatePair? {
        val compactU = ExistingEntryMatcher.compactNameKey(u.rawPatientName)
        val compactP = ExistingEntryMatcher.compactNameKey(p.rawPatientName)
        if (compactU.isEmpty() || compactP.isEmpty()) return null

        val uSideKey = ExistingEntryMatcher.sideIdentityKey(
            u.rawPatientName,
            u.parsedAge,
            ExistingEntryMatcher.doctorIdentityKey(u.doctorMatch, u.rawDoctorName)
        )
        val pSideKey = ExistingEntryMatcher.sideIdentityKey(
            p.rawPatientName,
            p.parsedAge,
            ExistingEntryMatcher.doctorIdentityKey(p.doctorMatch, p.rawDoctorName)
        )
        if (DifferentPersonPair.canonicalKey(uSideKey, pSideKey) in differentPersonKeys) {
            return null
        }

        val doctorSame = doctorsMatchForMerge(u.doctorMatch, p.doctorMatch)
        if (matchMode != ScanMatchMode.LOOSE && !doctorSame) return null

        val namesEqual = compactU == compactP
        val nameSim = if (namesEqual) 1.0 else RegisterMatcher.similarityRatio(u.rawPatientName, p.rawPatientName)
        if (nameSim < 0.72) return null

        val ageU = u.parsedAge
        val ageP = p.parsedAge
        val ageExactEqual = ageU == ageP
        val ageCompatible = ageU == null || ageP == null || ageU == ageP
        val ageDiff = if (ageU != null && ageP != null) abs(ageU - ageP) else 0

        val reasonLine = buildString {
            append(if (namesEqual) "Name same" else "Name close (${p.rawPatientName.trim()} / ${u.rawPatientName.trim()})")
            append(", ")
            when {
                ageU != null && ageP != null && ageU == ageP -> append("age same")
                ageU == null || ageP == null -> append("age missing")
                else -> append("age differs by $ageDiff")
            }
            append(", ")
            append(if (doctorSame) "doctor same" else "doctor different")
        }

        return when (matchMode) {
            ScanMatchMode.STRICT -> {
                if (doctorSame && namesEqual && ageExactEqual) {
                    CandidatePair(
                        usgIdx = usgIdx,
                        pathIdx = pathIdx,
                        kind = PairFitKind.CONFIDENT,
                        nameSimilarity = nameSim,
                        ageDiff = 0,
                        reason = null,
                        mergeReasonLine = reasonLine
                    )
                } else {
                    null
                }
            }
            ScanMatchMode.NORMAL -> {
                if (doctorSame && nameSim >= 0.85 && ageCompatible) {
                    CandidatePair(
                        usgIdx = usgIdx,
                        pathIdx = pathIdx,
                        kind = PairFitKind.CONFIDENT,
                        nameSimilarity = nameSim,
                        ageDiff = ageDiff,
                        reason = null,
                        mergeReasonLine = reasonLine
                    )
                } else if (doctorSame && (
                        (nameSim in 0.72..<0.85 && ageDiff <= 2) ||
                            (nameSim >= 0.85 && ageDiff in 1..2)
                        )
                ) {
                    val checkDesc = buildString {
                        if (nameSim < 0.85) append("Similar name (${u.rawPatientName} / ${p.rawPatientName})")
                        if (ageDiff in 1..2) {
                            if (isNotEmpty()) append("; ")
                            append("Age ${u.rawAge} vs ${p.rawAge}")
                        }
                    }.ifBlank { "Possible match" }
                    CandidatePair(
                        usgIdx = usgIdx,
                        pathIdx = pathIdx,
                        kind = PairFitKind.UNCERTAIN,
                        nameSimilarity = nameSim,
                        ageDiff = ageDiff,
                        reason = checkDesc,
                        mergeReasonLine = reasonLine
                    )
                } else {
                    null
                }
            }
            ScanMatchMode.LOOSE -> {
                if (doctorSame && nameSim >= 0.85 && ageCompatible) {
                    CandidatePair(
                        usgIdx = usgIdx,
                        pathIdx = pathIdx,
                        kind = PairFitKind.CONFIDENT,
                        nameSimilarity = nameSim,
                        ageDiff = ageDiff,
                        reason = null,
                        mergeReasonLine = reasonLine
                    )
                } else {
                    val checkDesc = buildString {
                        if (!doctorSame) append("Loose match: doctor different")
                        if (!namesEqual) {
                            if (isNotEmpty()) append("; ")
                            append("Similar name (${u.rawPatientName} / ${p.rawPatientName})")
                        }
                        if (ageDiff > 0) {
                            if (isNotEmpty()) append("; ")
                            append("Age ${u.rawAge} vs ${p.rawAge}")
                        } else if (ageU == null || ageP == null) {
                            if (isNotEmpty()) append("; ")
                            append("Age missing")
                        }
                    }.ifBlank { "Loose match — Check" }
                    CandidatePair(
                        usgIdx = usgIdx,
                        pathIdx = pathIdx,
                        kind = PairFitKind.UNCERTAIN,
                        nameSimilarity = nameSim,
                        ageDiff = ageDiff,
                        reason = checkDesc,
                        mergeReasonLine = reasonLine
                    )
                }
            }
        }
    }

    fun mergeRegisterRows(
        usgRows: List<SourcePatientRow>,
        pathRows: List<SourcePatientRow>,
        matchMode: ScanMatchMode = ScanMatchMode.NORMAL,
        differentPersonKeys: Set<String> = emptySet()
    ): List<MergedPatientEntry> {
        val candidates = mutableListOf<CandidatePair>()
        for (uIdx in usgRows.indices) {
            val u = usgRows[uIdx]
            for (pIdx in pathRows.indices) {
                val p = pathRows[pIdx]
                evaluateCrossPagePair(
                    u = u,
                    p = p,
                    usgIdx = uIdx,
                    pathIdx = pIdx,
                    matchMode = matchMode,
                    differentPersonKeys = differentPersonKeys
                )?.let(candidates::add)
            }
        }

        val sortedPairs = candidates.sortedWith(
            compareBy<CandidatePair> { if (it.kind == PairFitKind.CONFIDENT) 0 else 1 }
                .thenByDescending { it.nameSimilarity }
                .thenBy { it.ageDiff }
        )

        val matchedUsg = HashSet<Int>()
        val matchedPath = HashSet<Int>()
        val pairByUsg = HashMap<Int, CandidatePair>()
        val uncertainByPath = HashMap<Int, CandidatePair>()

        sortedPairs.forEach { pair ->
            if (!matchedUsg.contains(pair.usgIdx) && !matchedPath.contains(pair.pathIdx)) {
                matchedUsg.add(pair.usgIdx)
                matchedPath.add(pair.pathIdx)
                pairByUsg[pair.usgIdx] = pair
                if (pair.kind == PairFitKind.UNCERTAIN) {
                    uncertainByPath[pair.pathIdx] = pair
                }
            }
        }

        val result = mutableListOf<MergedPatientEntry>()
        usgRows.forEachIndexed { uIdx, u ->
            val pair = pairByUsg[uIdx]
            when {
                pair == null -> result.add(singleSourceToMerged(u))
                pair.kind == PairFitKind.CONFIDENT -> {
                    val p = pathRows[pair.pathIdx]
                    result.add(
                        combineSources(
                            first = u,
                            second = p,
                            needsCheck = false,
                            checkReason = null,
                            mergeReason = pair.mergeReasonLine
                        )
                    )
                }
                else -> {
                    result.add(
                        singleSourceToMerged(u).copy(
                            needsCheck = true,
                            checkReason = pair.reason
                        )
                    )
                }
            }
        }
        pathRows.forEachIndexed { pIdx, p ->
            val uncertainPair = uncertainByPath[pIdx]
            if (!matchedPath.contains(pIdx)) {
                result.add(singleSourceToMerged(p))
            } else if (uncertainPair != null) {
                result.add(
                    singleSourceToMerged(p).copy(
                        needsCheck = true,
                        checkReason = uncertainPair.reason
                    )
                )
            }
        }
        return result
    }

    fun singleSourceToMerged(
        source: SourcePatientRow,
        sameNameCheck: Boolean = false,
        removedDuplicateTestNames: List<String> = emptyList()
    ): MergedPatientEntry {
        val clean = dedupeTests(source.tests)
        val dropped = (removedDuplicateTestNames + clean.droppedNames).distinct()
        return MergedPatientEntry(
            patientName = source.rawPatientName.trim(),
            age = source.parsedAge?.toString() ?: source.rawAge.trim(),
            gender = null,
            rawDoctorName = source.rawDoctorName,
            doctorMatch = source.doctorMatch,
            tests = clean.tests.map { it.copy() },
            needsCheck = false,
            checkReason = null,
            mergeReason = null,
            removedDuplicateTestNames = dropped,
            sameNameCheck = sameNameCheck,
            sourceRows = listOf(source.copy(tests = clean.tests))
        )
    }

    fun toSourceRow(entry: MergedPatientEntry): SourcePatientRow {
        val base = entry.sourceRows.firstOrNull()
        val inferredType = base?.pageType
            ?: entry.tests.firstOrNull()?.pageType
            ?: RegisterPageType.PATHOLOGY
        return SourcePatientRow(
            sourceId = base?.sourceId ?: entry.id,
            pageType = inferredType,
            pageIndex = base?.pageIndex ?: 0,
            rawPatientName = entry.patientName.trim(),
            rawAge = entry.age.trim(),
            parsedAge = parseAgeInt(entry.age),
            rawDoctorName = entry.rawDoctorName.ifBlank {
                (entry.doctorMatch as? DoctorMatchResult.Matched)?.doctor?.name ?: ""
            },
            doctorMatch = entry.doctorMatch,
            tests = entry.tests.map { it.copy() }
        )
    }

    data class MergeAllPlanResult(
        val mergedRows: List<MergedPatientEntry>,
        val counts: com.example.scan.ScanMergePreviewCounts
    )

    fun computeMergeAllPlan(
        preMergeEntries: List<MergedPatientEntry>,
        existingEntries: List<com.example.data.local.entity.PatientEntryWithDetails>,
        entryDate: String,
        lockedMonths: Set<String> = emptySet(),
        autoMergeEnabled: Boolean = true,
        matchMode: ScanMatchMode = ScanMatchMode.NORMAL,
        differentPersonKeys: Set<String> = emptySet()
    ): MergeAllPlanResult {
        val sources = preMergeEntries.map { toSourceRow(it) }
        val usgSources = sources.filter { it.pageType == RegisterPageType.USG }
        val pathSources = sources.filter { it.pageType == RegisterPageType.PATHOLOGY }
        val crossMerged = mergeRegisterRows(
            usgRows = usgSources,
            pathRows = pathSources,
            matchMode = matchMode,
            differentPersonKeys = differentPersonKeys
        )
        val matched = ExistingEntryMatcher.matchReviewRows(
            reviewEntries = crossMerged,
            existingEntries = existingEntries,
            entryDate = entryDate,
            lockedMonths = lockedMonths,
            autoMergeEnabled = autoMergeEnabled,
            applyDefaultAction = true,
            matchMode = matchMode,
            differentPersonKeys = differentPersonKeys
        )
        val crossCount = matched.count { it.canSplit }
        val existingMergeCount = matched.count {
            it.existingMatch.classification == ExistingMatchClassification.MERGE_CANDIDATE
        }
        val checkCount = matched.count {
            it.needsCheck ||
                it.existingMatch.classification == ExistingMatchClassification.UNSURE ||
                it.needsTargetSelection ||
                it.blockedLockedMerge
        }
        return MergeAllPlanResult(
            mergedRows = matched,
            counts = com.example.scan.ScanMergePreviewCounts(
                totalReadRows = preMergeEntries.size,
                usgRowsCount = usgSources.size,
                pathologyRowsCount = pathSources.size,
                crossPageMergeCount = crossCount,
                existingMergeCount = existingMergeCount,
                checkNeededCount = checkCount
            )
        )
    }

    fun combineSources(
        first: SourcePatientRow,
        second: SourcePatientRow,
        needsCheck: Boolean = false,
        checkReason: String? = null,
        mergeReason: String? = null
    ): MergedPatientEntry {
        val chosenName = first.rawPatientName.trim().ifBlank { second.rawPatientName.trim() }
        val chosenAge = first.parsedAge?.toString()
            ?: second.parsedAge?.toString()
            ?: first.rawAge.trim().ifBlank { second.rawAge.trim() }
        val chosenDoctor = when {
            first.doctorMatch is DoctorMatchResult.Matched -> first.doctorMatch
            second.doctorMatch is DoctorMatchResult.Matched -> second.doctorMatch
            first.doctorMatch is DoctorMatchResult.Self && second.doctorMatch is DoctorMatchResult.Self -> DoctorMatchResult.Self
            first.doctorMatch is DoctorMatchResult.ChooseDoctor -> first.doctorMatch
            second.doctorMatch is DoctorMatchResult.ChooseDoctor -> second.doctorMatch
            else -> first.doctorMatch
        }
        val rawCombinedTests = (first.tests + second.tests).map { it.copy(lineId = UUID.randomUUID().toString()) }
        val deduped = dedupeTests(rawCombinedTests)
        return MergedPatientEntry(
            patientName = chosenName,
            age = chosenAge,
            gender = null,
            rawDoctorName = first.rawDoctorName.ifBlank { second.rawDoctorName },
            doctorMatch = chosenDoctor,
            tests = deduped.tests,
            needsCheck = needsCheck,
            checkReason = checkReason,
            mergeReason = mergeReason,
            removedDuplicateTestNames = deduped.droppedNames,
            sourceRows = listOf(first, second)
        )
    }

    fun splitMergedEntry(entry: MergedPatientEntry): List<MergedPatientEntry> {
        if (entry.sourceRows.size <= 1) return listOf(entry)
        val removedByIdx = HashMap<Int, MutableList<RemovedScanTest>>()
        entry.removedTests.forEach { rem ->
            val targetIdx = entry.sourceRows.indexOfFirst {
                rem.sourceRowId != null && it.sourceId == rem.sourceRowId
            }.takeIf { it >= 0 }
                ?: entry.sourceRows.indexOfFirst { it.pageType == rem.line.pageType }.takeIf { it >= 0 }
                ?: 0
            removedByIdx.getOrPut(targetIdx) { mutableListOf() }.add(rem)
        }
        return entry.sourceRows.mapIndexed { idx, src ->
            singleSourceToMerged(src).copy(removedTests = removedByIdx[idx].orEmpty())
        }
    }

    fun mergeTwoEntries(
        primary: MergedPatientEntry,
        secondary: MergedPatientEntry,
        mergeReason: String? = null
    ): MergedPatientEntry {
        val combinedName = primary.patientName.ifBlank { secondary.patientName }
        val combinedAge = primary.age.ifBlank { secondary.age }
        val combinedGender = primary.gender ?: secondary.gender
        val combinedDoctor = when {
            primary.doctorMatch is DoctorMatchResult.Matched -> primary.doctorMatch
            secondary.doctorMatch is DoctorMatchResult.Matched -> secondary.doctorMatch
            primary.doctorMatch is DoctorMatchResult.Self -> primary.doctorMatch
            else -> secondary.doctorMatch
        }
        fun syncedSources(e: MergedPatientEntry): List<SourcePatientRow> {
            return when {
                e.sourceRows.isEmpty() -> listOf(toSourceRow(e))
                e.sourceRows.size == 1 -> listOf(e.sourceRows.first().copy(tests = e.tests.map { it.copy() }))
                else -> e.sourceRows
            }
        }
        val combinedSources = syncedSources(primary) + syncedSources(secondary)
        val deduped = dedupeTests(primary.tests + secondary.tests)
        val combinedDropped = (primary.removedDuplicateTestNames + secondary.removedDuplicateTestNames + deduped.droppedNames).distinct()
        val combinedRemovedTests = (primary.removedTests + secondary.removedTests).distinctBy { it.removedId }
        val keptReceivedPaise = primary.receivedTotalPaise ?: secondary.receivedTotalPaise
        val keptReceivedText = if (primary.receivedTotalPaise != null) {
            primary.receivedTotalText
        } else if (secondary.receivedTotalPaise != null) {
            secondary.receivedTotalText
        } else {
            ""
        }
        val combinedMode = if (primary.receivedTotalPaise != null) {
            primary.allocationMode
        } else {
            secondary.allocationMode
        }
        val combinedLocked = primary.lockedLineIds + secondary.lockedLineIds
        return primary.copy(
            patientName = combinedName,
            age = combinedAge,
            gender = combinedGender,
            doctorMatch = combinedDoctor,
            tests = deduped.tests,
            needsCheck = false,
            checkReason = null,
            mergeReason = mergeReason ?: primary.mergeReason,
            removedDuplicateTestNames = combinedDropped,
            sameNameCheck = false,
            sourceRows = combinedSources,
            receivedTotalText = keptReceivedText,
            receivedTotalPaise = keptReceivedPaise,
            allocationMode = combinedMode,
            lockedLineIds = combinedLocked,
            removedTests = combinedRemovedTests
        ).reapplyPriceAllocation(showResplitNoteIfActive = keptReceivedPaise != null)
    }
}
