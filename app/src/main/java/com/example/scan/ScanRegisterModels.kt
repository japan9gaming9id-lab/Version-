package com.example.scan

import com.example.domain.DateUtils
import com.example.domain.MergedPatientEntry
import com.example.domain.RegisterPageType

enum class PageReadStatus {
    PENDING,
    READING,
    DONE,
    ERROR
}

data class RegisterPagePhoto(
    val id: String,
    val uriString: String,
    val pageType: RegisterPageType,
    val rotationDegrees: Int = 0,
    val splitPage: Boolean = false,
    val cropRect: NormalizedCropRect? = null,
    val status: PageReadStatus = PageReadStatus.PENDING,
    val errorMessage: String? = null,
    val errorDetail: GeminiScanErrorDetail? = null,
    val extractedRows: List<GeminiRegisterRow> = emptyList(),
    val readRowCount: Int = 0,
    val rawReplyInfo: GeminiRawReplyInfo? = null,
    val isOfflineRead: Boolean = false,
    val isLowConfidence: Boolean = false,
    val emptyNameCount: Int = 0
) {
    val isMostlyEmptyNames: Boolean
        get() = extractedRows.isNotEmpty() && emptyNameCount * 2 > extractedRows.size

    val needsRetakeOrColumnHint: Boolean
        get() = status == PageReadStatus.DONE && isOfflineRead && (extractedRows.isEmpty() || isMostlyEmptyNames)
}

data class GeminiModelOption(
    val id: String,
    val displayName: String,
    val description: String = ""
)

sealed class GeminiConnectionTestState {
    data object Idle : GeminiConnectionTestState()
    data object Testing : GeminiConnectionTestState()
    data class Success(val modelUsed: String, val replyText: String) : GeminiConnectionTestState()
    data class Failure(val errorDetail: GeminiScanErrorDetail) : GeminiConnectionTestState()
}

sealed class GeminiAvailableModelsState {
    data object Idle : GeminiAvailableModelsState()
    data object Loading : GeminiAvailableModelsState()
    data class Loaded(val models: List<GeminiModelOption>) : GeminiAvailableModelsState()
    data class Error(val errorDetail: GeminiScanErrorDetail) : GeminiAvailableModelsState()
}

enum class ScanMergeStepState {
    NONE,
    AWAITING_CHOICE,
    MERGED,
    SKIPPED_MERGE
}

enum class ScanReviewFilter {
    ALL,
    MERGED,
    CHECK,
    SINGLE_PAGE,
    ALREADY_ENTERED
}

data class ScanMergePreviewCounts(
    val totalReadRows: Int = 0,
    val usgRowsCount: Int = 0,
    val pathologyRowsCount: Int = 0,
    val crossPageMergeCount: Int = 0,
    val existingMergeCount: Int = 0,
    val checkNeededCount: Int = 0
)

data class ScanSaveSummary(
    val newCount: Int,
    val mergedCount: Int,
    val skippedCount: Int
)

data class ScanRegisterUiState(
    val entryDate: String = DateUtils.todayIso(),
    val isDateValid: Boolean = true,
    val isOfflineMode: Boolean = true,
    val usgPages: List<RegisterPagePhoto> = emptyList(),
    val pathologyPages: List<RegisterPagePhoto> = emptyList(),
    val isReading: Boolean = false,
    val readingCurrent: Int = 0,
    val readingTotal: Int = 0,
    val readingIsOffline: Boolean = true,
    val readingAttemptStatus: ScanAttemptStatus? = null,
    val reviewEntries: List<MergedPatientEntry> = emptyList(),
    val preMergeEntries: List<MergedPatientEntry> = emptyList(),
    val mergeStepState: ScanMergeStepState = ScanMergeStepState.NONE,
    val activeFilter: ScanReviewFilter = ScanReviewFilter.ALL,
    val mergePreviewCounts: ScanMergePreviewCounts = ScanMergePreviewCounts(),
    val hasReadAtLeastOnce: Boolean = false,
    val isSaving: Boolean = false,
    val savedSummary: ScanSaveSummary? = null,
    val saveError: String? = null,
    val payCommissionNow: Boolean = true,
    val payCheckboxTouched: Boolean = false,
    val savedDraftRowCount: Int = 0,
    val pendingColumnSetupQueue: List<RegisterPageType> = emptyList(),
    val pendingColumnSetupRetryPageId: String? = null
) {
    val savedCount: Int? get() = savedSummary?.let { it.newCount + it.mergedCount }
    val hasSavedDraft: Boolean get() = savedDraftRowCount > 0 && reviewEntries.isEmpty()
    val allPages: List<RegisterPagePhoto> get() = usgPages + pathologyPages
    val failedPages: List<RegisterPagePhoto> get() = allPages.filter { it.status == PageReadStatus.ERROR }
    val readDonePageCount: Int get() = allPages.count { it.status == PageReadStatus.DONE }
    val totalReadRows: Int
        get() = mergePreviewCounts.totalReadRows.takeIf { it > 0 }
            ?: allPages.filter { it.status == PageReadStatus.DONE }.sumOf { it.extractedRows.size }
    val hasPages: Boolean get() = usgPages.isNotEmpty() || pathologyPages.isNotEmpty()
    val problemRowCount: Int get() = reviewEntries.count { it.hasProblem }
    val newEntryCount: Int get() = reviewEntries.count { !it.isSkippedAction && !it.isMergeAction }
    val mergeEntryCount: Int get() = reviewEntries.count { it.isMergeAction }
    val skipEntryCount: Int get() = reviewEntries.count { it.isSkippedAction }
    val actionableCount: Int get() = newEntryCount + mergeEntryCount
    val unresolvedUnsureCount: Int
        get() = reviewEntries.count { it.unresolvedUnsureMatch || it.unresolvedCrossPageCheck }
    val hasPendingMergeCandidates: Boolean
        get() = reviewEntries.any {
            val cand = it.existingMatch.selectedCandidate
            it.existingMatch.classification == com.example.domain.ExistingMatchClassification.MERGE_CANDIDATE &&
                cand != null &&
                !cand.isMonthLocked &&
                cand.newLineIds.isNotEmpty() &&
                it.mergeAction != com.example.domain.ScanMergeAction.MERGE
        }
    val hasPendingDuplicates: Boolean
        get() = reviewEntries.any {
            it.existingMatch.classification == com.example.domain.ExistingMatchClassification.TRUE_DUPLICATE &&
                it.mergeAction != com.example.domain.ScanMergeAction.SKIP
        }
    val duplicateWarningCount: Int get() = reviewEntries.count { it.showDuplicateWarning }
    val hasUnsavedReviewData: Boolean get() = reviewEntries.isNotEmpty() && savedSummary == null
    val activeColumnSetupType: RegisterPageType? get() = pendingColumnSetupQueue.firstOrNull()
    val filteredReviewEntries: List<MergedPatientEntry>
        get() = reviewEntries.filter { it.matchesFilter(activeFilter) }

    fun countForFilter(filter: ScanReviewFilter): Int =
        reviewEntries.count { it.matchesFilter(filter) }

    val canSaveAll: Boolean
        get() = reviewEntries.isNotEmpty() &&
            actionableCount > 0 &&
            problemRowCount == 0 &&
            unresolvedUnsureCount == 0 &&
            isDateValid &&
            !isReading &&
            !isSaving
}

fun MergedPatientEntry.matchesFilter(filter: ScanReviewFilter): Boolean {
    return when (filter) {
        ScanReviewFilter.ALL -> true
        ScanReviewFilter.MERGED -> isCrossPageMerged || isMergeAction || canSplit
        ScanReviewFilter.CHECK -> hasProblem || needsCheck || existingMatch.classification == com.example.domain.ExistingMatchClassification.UNSURE
        ScanReviewFilter.SINGLE_PAGE -> !canSplit && !isCrossPageMerged
        ScanReviewFilter.ALREADY_ENTERED -> existingMatch.classification == com.example.domain.ExistingMatchClassification.TRUE_DUPLICATE ||
            existingMatch.duplicateLineIds.isNotEmpty()
    }
}

