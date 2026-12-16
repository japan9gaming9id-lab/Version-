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

enum class ScanMatchMode {
    STRICT,
    NORMAL,
    LOOSE
}

data class DifferentPersonPair(
    val pairKey: String,
    val displayLabel: String
) {
    companion object {
        fun canonicalKey(sideAKey: String, sideBKey: String): String {
            return if (sideAKey <= sideBKey) "$sideAKey||$sideBKey" else "$sideBKey||$sideAKey"
        }
    }
}

data class RegisterPagePhoto(
    val id: String,
    val uriString: String,
    val pageType: RegisterPageType,
    val rotationDegrees: Int = 0,
    val splitPage: Boolean = false,
    val cropRect: NormalizedCropRect? = null,
    val imageHash: String? = null,
    val status: PageReadStatus = PageReadStatus.PENDING,
    val errorMessage: String? = null,
    val errorDetail: GeminiScanErrorDetail? = null,
    val extractedRows: List<GeminiRegisterRow> = emptyList(),
    val readRowCount: Int = 0,
    val rawReadCount: Int = 0,
    val duplicatesJoinedCount: Int = 0,
    val joinedDroppedTestNames: List<List<String>> = emptyList(),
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
    NOT_MERGED,
    CHECK,
    ALREADY_ENTERED
}

enum class ProposedMergeType {
    ACROSS_PAGES,
    INTO_EXISTING
}

enum class PreviewTestSide {
    LEFT,
    RIGHT,
    EXISTING
}

data class ProposedMergeTestItem(
    val lineId: String,
    val sourceEntryId: String,
    val side: PreviewTestSide,
    val pageType: RegisterPageType,
    val testName: String,
    val pricePaise: Long,
    val isExistingFrozen: Boolean = false,
    val isRemoved: Boolean = false,
    val isAdded: Boolean = false,
    val isDuplicateAlreadyInExisting: Boolean = false,
    val isDuplicateAcrossSides: Boolean = false,
    val removedId: String? = null
)

sealed class PreviewUndoAction {
    data class RestoreRemovedTest(val entryId: String, val removedId: String) : PreviewUndoAction()
    data class RemoveAddedTests(val addedRefs: List<Pair<String, String>>) : PreviewUndoAction()
}

data class PreviewUndoSnackbar(
    val id: String = java.util.UUID.randomUUID().toString(),
    val message: String,
    val undoAction: PreviewUndoAction? = null
)

data class PreviewDroppedCardNotice(
    val proposalId: String,
    val title: String,
    val type: ProposedMergeType,
    val primaryEntryId: String,
    val secondaryEntryId: String? = null,
    val targetExistingEntryId: String? = null,
    val targetSerialNo: Int? = null,
    val removedItems: List<ProposedMergeTestItem> = emptyList()
)

data class ProposedMergeCard(
    val proposalId: String,
    val type: ProposedMergeType,
    val primaryEntryId: String,
    val secondaryEntryId: String? = null,
    val targetExistingEntryId: String? = null,
    val targetSerialNo: Int? = null,
    val pairKey: String,
    val differentPersonDisplayLabel: String,
    val leftName: String,
    val leftAge: String,
    val leftDoctor: String,
    val leftTags: List<RegisterPageType>,
    val rightName: String,
    val rightAge: String,
    val rightDoctor: String,
    val rightTags: List<RegisterPageType>,
    val reasonLine: String,
    val isUnsure: Boolean,
    val isChecked: Boolean,
    val isMonthLocked: Boolean = false,
    val afterMergeTestCount: Int,
    val afterMergeUsgCount: Int,
    val afterMergePathCount: Int,
    val afterMergeTotalPaise: Long,
    val duplicateTestsRemovedCount: Int = 0,
    val duplicateTestsRemovedNames: List<String> = emptyList(),
    val testItems: List<ProposedMergeTestItem> = emptyList(),
    val afterMergeCommissionPaise: Long = 0L,
    val hasMatchedDoctor: Boolean = false,
    val leftActiveTestCount: Int = 0,
    val rightActiveTestCount: Int = 0
)

data class ScanMergePreviewCounts(
    val totalReadRows: Int = 0,
    val usgRowsCount: Int = 0,
    val pathologyRowsCount: Int = 0,
    val crossPageMergeCount: Int = 0,
    val existingMergeCount: Int = 0,
    val checkNeededCount: Int = 0
) {
    val totalProposedCount: Int get() = crossPageMergeCount + existingMergeCount
}

data class ScanSaveSummary(
    val newCount: Int,
    val mergedCount: Int,
    val skippedCount: Int,
    val repeatedTestsRemovedCount: Int = 0
)

data class ScanRegisterUiState(
    val entryDate: String = DateUtils.todayIso(),
    val isDateValid: Boolean = true,
    val isOfflineMode: Boolean = true,
    val matchMode: ScanMatchMode = ScanMatchMode.NORMAL,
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
    val proposedMerges: List<ProposedMergeCard> = emptyList(),
    val isMergePreviewOpen: Boolean = false,
    val previewSnackbar: PreviewUndoSnackbar? = null,
    val previewDroppedCardNotices: List<PreviewDroppedCardNotice> = emptyList(),
    val lastMergeResultMessage: String? = null,
    val newMergeBannerPatientName: String? = null,
    val newMergeBannerRowCount: Int = 0,
    val selectedMergeRowIds: Set<String> = emptySet(),
    val duplicatePhotoWarning: String? = null,
    val differentPersonPairs: List<DifferentPersonPair> = emptyList(),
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
    val mergedCount: Int get() = reviewEntries.count { it.isCrossPageMerged || it.isMergeAction || it.canSplit }
    val notMergedCount: Int get() = reviewEntries.size - mergedCount
    val repeatedTestsRemovedCount: Int
        get() = reviewEntries.sumOf { entry ->
            entry.removedDuplicateTestNames.size +
                if (entry.isMergeAction) entry.existingMatch.duplicateLineIds.size else 0
        }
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
    val isManualSelectionMode: Boolean get() = selectedMergeRowIds.isNotEmpty()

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
    val isMerged = isCrossPageMerged || isMergeAction || canSplit
    return when (filter) {
        ScanReviewFilter.ALL -> true
        ScanReviewFilter.MERGED -> isMerged
        ScanReviewFilter.NOT_MERGED -> !isMerged
        ScanReviewFilter.CHECK -> hasProblem || needsCheck || sameNameCheck ||
            existingMatch.classification == com.example.domain.ExistingMatchClassification.UNSURE
        ScanReviewFilter.ALREADY_ENTERED -> existingMatch.classification == com.example.domain.ExistingMatchClassification.TRUE_DUPLICATE ||
            existingMatch.duplicateLineIds.isNotEmpty()
    }
}
