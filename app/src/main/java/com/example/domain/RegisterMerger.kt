package com.example.domain

import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.Gender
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
    val hasCommissionInputError: Boolean = false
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
    val isPossibleDuplicate: Boolean = false,
    val duplicateDismissed: Boolean = false,
    val existingMatch: ExistingMatchInfo = ExistingMatchInfo(),
    val mergeAction: ScanMergeAction? = null,
    val mergeActionIsUserSelected: Boolean = false,
    val sourceRows: List<SourcePatientRow> = emptyList()
) {
    val canSplit: Boolean get() = sourceRows.size > 1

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
                needsExplicitMergeChoice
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

    private enum class PairFitKind {
        NONE,
        CONFIDENT,
        UNCERTAIN
    }

    private data class CandidatePair(
        val usgIdx: Int,
        val pathIdx: Int,
        val kind: PairFitKind,
        val nameSimilarity: Double,
        val ageDiff: Int,
        val reason: String?
    )

    fun mergeRegisterRows(
        usgRows: List<SourcePatientRow>,
        pathRows: List<SourcePatientRow>
    ): List<MergedPatientEntry> {
        val candidates = mutableListOf<CandidatePair>()

        for (uIdx in usgRows.indices) {
            val u = usgRows[uIdx]
            if (RegisterMatcher.normalizeToken(u.rawPatientName).isEmpty()) continue
            for (pIdx in pathRows.indices) {
                val p = pathRows[pIdx]
                if (RegisterMatcher.normalizeToken(p.rawPatientName).isEmpty()) continue
                if (!doctorsMatchForMerge(u.doctorMatch, p.doctorMatch)) continue

                val nameSim = RegisterMatcher.similarityRatio(u.rawPatientName, p.rawPatientName)
                if (nameSim < 0.72) continue

                val ageU = u.parsedAge
                val ageP = p.parsedAge
                val ageCompatible = ageU == null || ageP == null || ageU == ageP
                val ageDiff = if (ageU != null && ageP != null) abs(ageU - ageP) else 0

                if (nameSim >= 0.85 && ageCompatible) {
                    candidates.add(
                        CandidatePair(
                            usgIdx = uIdx,
                            pathIdx = pIdx,
                            kind = PairFitKind.CONFIDENT,
                            nameSimilarity = nameSim,
                            ageDiff = ageDiff,
                            reason = null
                        )
                    )
                } else if (
                    (nameSim in 0.72..<0.85 && ageDiff <= 2) ||
                    (nameSim >= 0.85 && ageDiff in 1..2)
                ) {
                    val reason = buildString {
                        if (nameSim < 0.85) append("Similar name (${u.rawPatientName} / ${p.rawPatientName})")
                        if (ageDiff in 1..2) {
                            if (isNotEmpty()) append("; ")
                            append("Age ${u.rawAge} vs ${p.rawAge}")
                        }
                    }
                    candidates.add(
                        CandidatePair(
                            usgIdx = uIdx,
                            pathIdx = pIdx,
                            kind = PairFitKind.UNCERTAIN,
                            nameSimilarity = nameSim,
                            ageDiff = ageDiff,
                            reason = reason.ifBlank { "Possible match" }
                        )
                    )
                }
            }
        }

        // Greedy optimal pairing: confident first, then highest similarity, lowest age diff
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
                            checkReason = null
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

    fun singleSourceToMerged(source: SourcePatientRow): MergedPatientEntry {
        return MergedPatientEntry(
            patientName = source.rawPatientName.trim(),
            age = source.parsedAge?.toString() ?: source.rawAge.trim(),
            gender = null,
            rawDoctorName = source.rawDoctorName,
            doctorMatch = source.doctorMatch,
            tests = source.tests.map { it.copy() },
            needsCheck = false,
            checkReason = null,
            sourceRows = listOf(source)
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
        autoMergeEnabled: Boolean = true
    ): MergeAllPlanResult {
        val sources = preMergeEntries.map { toSourceRow(it) }
        val usgSources = sources.filter { it.pageType == RegisterPageType.USG }
        val pathSources = sources.filter { it.pageType == RegisterPageType.PATHOLOGY }
        val crossMerged = mergeRegisterRows(usgSources, pathSources)
        val matched = ExistingEntryMatcher.matchReviewRows(
            reviewEntries = crossMerged,
            existingEntries = existingEntries,
            entryDate = entryDate,
            lockedMonths = lockedMonths,
            autoMergeEnabled = autoMergeEnabled,
            applyDefaultAction = true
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
        checkReason: String? = null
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
        return MergedPatientEntry(
            patientName = chosenName,
            age = chosenAge,
            gender = null,
            rawDoctorName = first.rawDoctorName.ifBlank { second.rawDoctorName },
            doctorMatch = chosenDoctor,
            tests = (first.tests + second.tests).map { it.copy(lineId = UUID.randomUUID().toString()) },
            needsCheck = needsCheck,
            checkReason = checkReason,
            sourceRows = listOf(first, second)
        )
    }

    fun splitMergedEntry(entry: MergedPatientEntry): List<MergedPatientEntry> {
        if (entry.sourceRows.size <= 1) return listOf(entry)
        return entry.sourceRows.map { src -> singleSourceToMerged(src) }
    }

    fun mergeTwoEntries(primary: MergedPatientEntry, secondary: MergedPatientEntry): MergedPatientEntry {
        val combinedName = primary.patientName.ifBlank { secondary.patientName }
        val combinedAge = primary.age.ifBlank { secondary.age }
        val combinedGender = primary.gender ?: secondary.gender
        val combinedDoctor = when {
            primary.doctorMatch is DoctorMatchResult.Matched -> primary.doctorMatch
            secondary.doctorMatch is DoctorMatchResult.Matched -> secondary.doctorMatch
            primary.doctorMatch is DoctorMatchResult.Self -> primary.doctorMatch
            else -> secondary.doctorMatch
        }
        val combinedSources = primary.sourceRows + secondary.sourceRows
        return primary.copy(
            patientName = combinedName,
            age = combinedAge,
            gender = combinedGender,
            doctorMatch = combinedDoctor,
            tests = primary.tests + secondary.tests,
            needsCheck = false,
            checkReason = null,
            sourceRows = combinedSources
        )
    }
}
