package com.example.domain

import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.local.entity.EntryTestEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.model.CommissionRateType
import com.example.data.model.TestDepartment
import java.util.Locale
import kotlin.math.abs

enum class ExistingMatchClassification {
    MERGE_CANDIDATE,
    TRUE_DUPLICATE,
    UNSURE,
    NEW
}

enum class ScanMergeAction {
    MERGE,
    MERGE_NEW_ONLY,
    SAVE_AS_NEW,
    SKIP
}

data class ExistingEntryMatchCandidate(
    val entryId: String,
    val targetEntry: PatientEntryWithDetails,
    val serialNo: Int,
    val patientName: String,
    val patientAge: Int?,
    val doctorId: String?,
    val doctorNameSnapshot: String,
    val existingTestNames: List<String>,
    val existingTotalPaise: Long,
    val existingCommissionPaise: Long,
    val isMonthLocked: Boolean,
    val nameSimilarity: Double,
    val ageDiff: Int,
    val isUnsure: Boolean,
    val unsureReason: String? = null,
    val duplicateLineIds: Set<String> = emptySet(),
    val newLineIds: Set<String> = emptySet()
)

data class ExistingMatchInfo(
    val classification: ExistingMatchClassification = ExistingMatchClassification.NEW,
    val candidates: List<ExistingEntryMatchCandidate> = emptyList(),
    val selectedTargetEntryId: String? = null,
    val needsMergeChoice: Boolean = false
) {
    val selectedCandidate: ExistingEntryMatchCandidate?
        get() = selectedTargetEntryId?.let { id -> candidates.firstOrNull { it.entryId == id } }

    val isMatched: Boolean
        get() = classification != ExistingMatchClassification.NEW && candidates.isNotEmpty()

    val duplicateLineIds: Set<String>
        get() = selectedCandidate?.duplicateLineIds.orEmpty()

    val newLineIds: Set<String>
        get() = selectedCandidate?.newLineIds.orEmpty()
}

data class AfterMergePreview(
    val totalTestCount: Int,
    val totalAmountPaise: Long,
    val totalCommissionPaise: Long,
    val addedTestCount: Int,
    val addedAmountPaise: Long,
    val addedCommissionPaise: Long
)

data class NewEntryFormExistingMatch(
    val targetEntry: PatientEntryWithDetails,
    val isUnsure: Boolean
)

/**
 * Pure Kotlin matcher for finding same-date existing patient entries that a scanned row
 * (or New Entry form) can merge into, classifying duplicate vs new tests, and previewing totals.
 */
object ExistingEntryMatcher {

    /**
     * Normalizes a patient name by uppercasing and stripping spaces, dots, and punctuation,
     * so e.g. "Ram Kumar" and "Ramkumar" and "Ram.Kumar" both produce "RAMKUMAR".
     */
    fun compactNameKey(raw: String): String {
        return raw.trim()
            .uppercase(Locale.ROOT)
            .replace(Regex("[^A-Z0-9\\u0900-\\u097F]"), "")
    }

    fun isTestAlreadyPresent(
        testId: String?,
        testName: String,
        department: TestDepartment,
        existingTests: List<EntryTestEntity>,
        allowPathologyXrayFallback: Boolean = false
    ): Boolean {
        val normName = RegisterMatcher.normalizeToken(testName)
        return existingTests.any { et ->
            (testId != null && et.testId == testId) || (
                normName.isNotEmpty() &&
                    RegisterMatcher.normalizeToken(et.testNameSnapshot) == normName &&
                    if (allowPathologyXrayFallback) {
                        et.departmentSnapshot == TestDepartment.PATHOLOGY ||
                            et.departmentSnapshot == TestDepartment.XRAY
                    } else {
                        et.departmentSnapshot == department
                    }
                )
        }
    }

    fun matchReviewRows(
        reviewEntries: List<MergedPatientEntry>,
        existingEntries: List<PatientEntryWithDetails>,
        entryDate: String,
        lockedMonths: Set<String> = emptySet(),
        autoMergeEnabled: Boolean = true,
        applyDefaultAction: Boolean = true
    ): List<MergedPatientEntry> {
        val entriesOnDate = existingEntries.filter { it.entry.entryDate == entryDate }
        val isDateMonthLocked = lockedMonths.contains(DateUtils.monthKeyOf(entryDate))
        return reviewEntries.map { row ->
            evaluateRow(
                row = row,
                entriesOnDate = entriesOnDate,
                isDateMonthLocked = isDateMonthLocked,
                explicitTargetId = row.existingMatch.selectedTargetEntryId,
                explicitAction = if (row.mergeActionIsUserSelected) row.mergeAction else null,
                autoMergeEnabled = autoMergeEnabled,
                applyDefaultAction = applyDefaultAction
            )
        }
    }

    fun selectTargetAndAction(
        row: MergedPatientEntry,
        existingEntries: List<PatientEntryWithDetails>,
        entryDate: String,
        lockedMonths: Set<String>,
        targetEntryId: String? = row.existingMatch.selectedTargetEntryId,
        action: ScanMergeAction? = null,
        isUserActionSelection: Boolean = false,
        autoMergeEnabled: Boolean = true,
        applyDefaultAction: Boolean = true
    ): MergedPatientEntry {
        val entriesOnDate = existingEntries.filter { it.entry.entryDate == entryDate }
        val isDateMonthLocked = lockedMonths.contains(DateUtils.monthKeyOf(entryDate))
        val explicitAction = if (isUserActionSelection) {
            action
        } else if (row.mergeActionIsUserSelected) {
            row.mergeAction
        } else {
            null
        }
        return evaluateRow(
            row = row,
            entriesOnDate = entriesOnDate,
            isDateMonthLocked = isDateMonthLocked,
            explicitTargetId = targetEntryId,
            explicitAction = explicitAction,
            forceUserSelectedFlag = isUserActionSelection,
            autoMergeEnabled = autoMergeEnabled,
            applyDefaultAction = applyDefaultAction
        )
    }

    fun findMatchesForNewEntryForm(
        patientName: String,
        patientAge: Int?,
        doctorId: String?,
        entryDate: String,
        existingEntries: List<PatientEntryWithDetails>
    ): List<NewEntryFormExistingMatch> {
        val compactInput = compactNameKey(patientName)
        if (compactInput.isEmpty()) return emptyList()
        return existingEntries
            .asSequence()
            .filter { it.entry.entryDate == entryDate }
            .filter { it.entry.doctorId == doctorId }
            .mapNotNull { candidate ->
                val compactCandidate = compactNameKey(candidate.entry.patientName)
                if (compactCandidate.isEmpty()) return@mapNotNull null

                val namesEqual = compactInput == compactCandidate
                val nameSim = if (namesEqual) 1.0 else RegisterMatcher.similarityRatio(patientName, candidate.entry.patientName)
                val candAge = candidate.entry.patientAge
                val ageCompatible = patientAge == null || candAge == null || patientAge == candAge
                val ageDiff = if (patientAge != null && candAge != null) abs(patientAge - candAge) else 0

                val isExact = namesEqual && ageCompatible
                val isUnsure = !isExact && (
                    (!namesEqual && nameSim >= 0.85 && ageDiff <= 2) ||
                        (namesEqual && ageDiff in 1..2)
                    )
                if (!isExact && !isUnsure) return@mapNotNull null
                Triple(candidate, isUnsure, Pair(nameSim, ageDiff))
            }
            .sortedWith(
                compareBy<Triple<PatientEntryWithDetails, Boolean, Pair<Double, Int>>> { if (it.second) 1 else 0 }
                    .thenByDescending { it.third.first }
                    .thenBy { it.third.second }
                    .thenBy { it.first.entry.serialNo }
            )
            .map { (entry, isUnsure, _) -> NewEntryFormExistingMatch(targetEntry = entry, isUnsure = isUnsure) }
            .toList()
    }

    fun computeAfterMergePreview(
        row: MergedPatientEntry,
        candidate: ExistingEntryMatchCandidate,
        action: ScanMergeAction?,
        doctors: List<DoctorEntity>,
        doctorTestRates: List<DoctorTestRateEntity>,
        commissionSettings: CommissionSettingsEntity
    ): AfterMergePreview? {
        if (action != ScanMergeAction.MERGE && action != ScanMergeAction.MERGE_NEW_ONLY) {
            return null
        }
        val linesToAdd = row.tests.filter { it.lineId in candidate.newLineIds }
        val targetEntry = candidate.targetEntry
        val doctor = targetEntry.entry.doctorId?.let { id -> doctors.firstOrNull { it.id == id } }
        val ratesMap = if (doctor != null) {
            doctorTestRates.filter { it.doctorId == doctor.id }.associateBy { it.testId }
        } else {
            emptyMap()
        }
        val overrideType = if (targetEntry.entry.manualOverrideType == CommissionRateType.FIXED) {
            CommissionRateType.NONE
        } else {
            targetEntry.entry.manualOverrideType
        }
        val overrideVal = if (targetEntry.entry.manualOverrideType == CommissionRateType.FIXED) {
            0L
        } else {
            targetEntry.entry.manualOverrideValue
        }

        val addedCommResult = if (linesToAdd.isEmpty()) {
            CommissionEngine.EntryCommissionResult(
                totalOriginalPricePaise = 0L,
                discountPaise = 0L,
                finalCollectedPaise = 0L,
                totalCommissionPaise = 0L,
                lineResults = emptyList()
            )
        } else {
            CommissionEngine.calculateEntryCommissions(
                doctor = doctor,
                lines = linesToAdd.map { line ->
                    val dept = line.matchedTest?.department ?: when (line.pageType) {
                        RegisterPageType.USG -> TestDepartment.USG
                        RegisterPageType.PATHOLOGY -> TestDepartment.PATHOLOGY
                    }
                    CommissionEngine.TestLineInput(
                        tempLineId = line.lineId,
                        testId = line.matchedTest?.id,
                        testName = line.matchedTest?.name ?: line.rawTestName,
                        level = line.matchedTest?.level ?: com.example.data.model.TestLevel.NORMAL,
                        originalPricePaise = line.entryPricePaise.coerceAtLeast(0L),
                        department = dept,
                        manualCommissionType = line.manualCommissionType,
                        manualCommissionValue = line.manualCommissionValue
                    )
                },
                discountPaise = 0L,
                manualOverrideType = overrideType,
                manualOverrideValue = overrideVal,
                doctorTestRates = ratesMap,
                settings = commissionSettings
            )
        }

        val newTotalOriginal = targetEntry.entry.totalOriginalPricePaise + addedCommResult.totalOriginalPricePaise
        val afterFinalTotal = (newTotalOriginal - targetEntry.entry.discountPaise).coerceAtLeast(0L)
        val afterCommission = targetEntry.entry.totalCommissionPaise + addedCommResult.totalCommissionPaise

        return AfterMergePreview(
            totalTestCount = targetEntry.tests.size + linesToAdd.size,
            totalAmountPaise = afterFinalTotal,
            totalCommissionPaise = afterCommission,
            addedTestCount = linesToAdd.size,
            addedAmountPaise = addedCommResult.totalOriginalPricePaise,
            addedCommissionPaise = addedCommResult.totalCommissionPaise
        )
    }

    private fun evaluateRow(
        row: MergedPatientEntry,
        entriesOnDate: List<PatientEntryWithDetails>,
        isDateMonthLocked: Boolean,
        explicitTargetId: String?,
        explicitAction: ScanMergeAction?,
        forceUserSelectedFlag: Boolean = false,
        autoMergeEnabled: Boolean = true,
        applyDefaultAction: Boolean = true
    ): MergedPatientEntry {
        val compactRowName = compactNameKey(row.patientName)
        val rowDoctorMatch = row.doctorMatch
        val rowDoctorReady = rowDoctorMatch is DoctorMatchResult.Matched || rowDoctorMatch is DoctorMatchResult.Self

        val preservedStandaloneAction = if (
            explicitAction == ScanMergeAction.SAVE_AS_NEW || explicitAction == ScanMergeAction.SKIP
        ) {
            explicitAction
        } else {
            null
        }
        val preservedStandaloneUserFlag = preservedStandaloneAction != null &&
            (forceUserSelectedFlag || row.mergeActionIsUserSelected)

        if (compactRowName.isEmpty() || !rowDoctorReady || entriesOnDate.isEmpty()) {
            return row.copy(
                existingMatch = ExistingMatchInfo(classification = ExistingMatchClassification.NEW),
                mergeAction = preservedStandaloneAction,
                mergeActionIsUserSelected = preservedStandaloneUserFlag,
                isPossibleDuplicate = false
            )
        }

        val rowAge = RegisterMerger.parseAgeInt(row.age)
        val candidates = entriesOnDate.mapNotNull { existing ->
            val doctorSame = when (rowDoctorMatch) {
                is DoctorMatchResult.Matched -> existing.entry.doctorId == rowDoctorMatch.doctor.id
                DoctorMatchResult.Self -> existing.entry.doctorId == null
                is DoctorMatchResult.ChooseDoctor, is DoctorMatchResult.NotMatched -> false
            }
            if (!doctorSame) return@mapNotNull null

            val compactExistingName = compactNameKey(existing.entry.patientName)
            if (compactExistingName.isEmpty()) return@mapNotNull null

            val namesEqual = compactRowName == compactExistingName
            val nameSim = if (namesEqual) 1.0 else RegisterMatcher.similarityRatio(row.patientName, existing.entry.patientName)

            val existingAge = existing.entry.patientAge
            val ageCompatible = rowAge == null || existingAge == null || rowAge == existingAge
            val ageDiff = if (rowAge != null && existingAge != null) abs(rowAge - existingAge) else 0

            val isExact = namesEqual && ageCompatible
            val isUnsure = !isExact && (
                (!namesEqual && nameSim >= 0.85 && ageDiff <= 2) ||
                    (namesEqual && ageDiff in 1..2)
                )
            if (!isExact && !isUnsure) return@mapNotNull null

            val duplicateIds = HashSet<String>()
            val newIds = HashSet<String>()
            row.tests.forEach { line ->
                if (isLineDuplicateInExisting(line, existing.tests)) {
                    duplicateIds.add(line.lineId)
                } else {
                    newIds.add(line.lineId)
                }
            }

            val reason = if (isUnsure) {
                buildString {
                    if (!namesEqual) {
                        append("Similar name (${row.patientName.trim()} / ${existing.entry.patientName})")
                    }
                    if (ageDiff in 1..2) {
                        if (isNotEmpty()) append("; ")
                        append("Age ${rowAge ?: "?"} vs ${existingAge ?: "?"}")
                    }
                }.ifBlank { "Check patient details" }
            } else {
                null
            }

            ExistingEntryMatchCandidate(
                entryId = existing.entry.id,
                targetEntry = existing,
                serialNo = existing.entry.serialNo,
                patientName = existing.entry.patientName,
                patientAge = existing.entry.patientAge,
                doctorId = existing.entry.doctorId,
                doctorNameSnapshot = existing.entry.doctorNameSnapshot,
                existingTestNames = existing.tests.map { it.testNameSnapshot },
                existingTotalPaise = existing.entry.finalCollectedPaise,
                existingCommissionPaise = existing.entry.totalCommissionPaise,
                isMonthLocked = isDateMonthLocked,
                nameSimilarity = nameSim,
                ageDiff = ageDiff,
                isUnsure = isUnsure,
                unsureReason = reason,
                duplicateLineIds = duplicateIds,
                newLineIds = newIds
            )
        }.sortedWith(
            compareBy<ExistingEntryMatchCandidate> { if (it.isUnsure) 1 else 0 }
                .thenByDescending { it.nameSimilarity }
                .thenBy { it.ageDiff }
                .thenBy { it.serialNo }
        )

        if (candidates.isEmpty()) {
            return row.copy(
                existingMatch = ExistingMatchInfo(classification = ExistingMatchClassification.NEW),
                mergeAction = preservedStandaloneAction,
                mergeActionIsUserSelected = preservedStandaloneUserFlag,
                isPossibleDuplicate = false
            )
        }

        val matchedExplicitTarget = explicitTargetId?.let { tid -> candidates.firstOrNull { it.entryId == tid } }

        // Multiple matches: NEVER auto-pick. User must click a target chip or choose Save as new / Skip.
        if (candidates.size > 1 && matchedExplicitTarget == null) {
            val allUnsure = candidates.all { it.isUnsure }
            val multiClassification = when {
                allUnsure -> ExistingMatchClassification.UNSURE
                candidates.any { it.newLineIds.isEmpty() && row.tests.isNotEmpty() } -> ExistingMatchClassification.TRUE_DUPLICATE
                else -> ExistingMatchClassification.MERGE_CANDIDATE
            }
            val resolvedGlobalAction = if (explicitAction == ScanMergeAction.SAVE_AS_NEW || explicitAction == ScanMergeAction.SKIP) {
                explicitAction
            } else {
                null
            }
            val resolvedUserSelected = resolvedGlobalAction != null &&
                (forceUserSelectedFlag || row.mergeActionIsUserSelected)
            return row.copy(
                existingMatch = ExistingMatchInfo(
                    classification = multiClassification,
                    candidates = candidates,
                    selectedTargetEntryId = null,
                    needsMergeChoice = true
                ),
                mergeAction = resolvedGlobalAction,
                mergeActionIsUserSelected = resolvedUserSelected,
                isPossibleDuplicate = multiClassification == ExistingMatchClassification.TRUE_DUPLICATE ||
                    multiClassification == ExistingMatchClassification.MERGE_CANDIDATE
            )
        }

        val selected = matchedExplicitTarget ?: candidates.first()

        val allTestsDuplicate = selected.newLineIds.isEmpty() && row.tests.isNotEmpty()
        val classification = when {
            selected.isUnsure -> ExistingMatchClassification.UNSURE
            allTestsDuplicate -> ExistingMatchClassification.TRUE_DUPLICATE
            else -> ExistingMatchClassification.MERGE_CANDIDATE
        }

        val defaultAction: ScanMergeAction? = when {
            !applyDefaultAction -> null
            classification == ExistingMatchClassification.UNSURE -> null
            !autoMergeEnabled -> null
            allTestsDuplicate -> ScanMergeAction.SKIP
            selected.isMonthLocked -> null
            else -> ScanMergeAction.MERGE
        }

        val resolvedAction: ScanMergeAction?
        val resolvedUserSelected: Boolean
        if (explicitAction != null && isActionAllowed(explicitAction, selected)) {
            resolvedAction = explicitAction
            resolvedUserSelected = forceUserSelectedFlag || row.mergeActionIsUserSelected
        } else {
            resolvedAction = defaultAction
            resolvedUserSelected = false
        }

        val matchInfo = ExistingMatchInfo(
            classification = classification,
            candidates = candidates,
            selectedTargetEntryId = selected.entryId,
            needsMergeChoice = applyDefaultAction && !autoMergeEnabled && classification != ExistingMatchClassification.UNSURE
        )

        return row.copy(
            existingMatch = matchInfo,
            mergeAction = resolvedAction,
            mergeActionIsUserSelected = resolvedUserSelected,
            isPossibleDuplicate = classification == ExistingMatchClassification.TRUE_DUPLICATE ||
                classification == ExistingMatchClassification.MERGE_CANDIDATE
        )
    }

    private fun isActionAllowed(action: ScanMergeAction, candidate: ExistingEntryMatchCandidate): Boolean {
        return when (action) {
            ScanMergeAction.MERGE,
            ScanMergeAction.MERGE_NEW_ONLY -> !candidate.isMonthLocked && candidate.newLineIds.isNotEmpty()
            ScanMergeAction.SAVE_AS_NEW, ScanMergeAction.SKIP -> true
        }
    }

    private fun isLineDuplicateInExisting(
        line: MatchedTestLine,
        existingTests: List<EntryTestEntity>
    ): Boolean {
        val matched = line.matchedTest
        if (matched != null) {
            return isTestAlreadyPresent(
                testId = matched.id,
                testName = matched.name,
                department = matched.department,
                existingTests = existingTests,
                allowPathologyXrayFallback = false
            )
        }
        val rawNorm = RegisterMatcher.normalizeToken(line.rawTestName)
        if (rawNorm.isEmpty()) return false
        val dept = when (line.pageType) {
            RegisterPageType.USG -> TestDepartment.USG
            RegisterPageType.PATHOLOGY -> TestDepartment.PATHOLOGY
        }
        return isTestAlreadyPresent(
            testId = null,
            testName = line.rawTestName,
            department = dept,
            existingTests = existingTests,
            allowPathologyXrayFallback = line.pageType == RegisterPageType.PATHOLOGY
        )
    }
}

