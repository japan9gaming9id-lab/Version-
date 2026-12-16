package com.example.ui

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.MedicoApp
import com.example.R
import com.example.backup.CsvBackupManager
import com.example.backup.ParsedBackupPayload
import com.example.backup.RestoreMergePreview
import com.example.backup.RestoreMode
import com.example.data.datastore.AppPreferences
import com.example.data.local.entity.AuditLogEntity
import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.local.entity.LockedMonthEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.repository.DoctorBalanceSummary
import com.example.data.repository.DoctorDebugSnapshot
import com.example.data.repository.DuplicateCleanupResult
import com.example.data.repository.DuplicateEntryMergeResult
import com.example.data.repository.DuplicateScanPreview
import com.example.data.repository.EntryMergeRequest
import com.example.data.repository.EntryMergeResult
import com.example.data.repository.EntrySaveRequest
import com.example.data.repository.EntrySaveResult
import com.example.data.repository.EntryTestDraft
import com.example.data.repository.MonthLockedException
import com.example.data.repository.PatientEntrySaveOutcome
import com.example.data.repository.PriceAdjustmentAuditInfo
import com.example.data.repository.ScanBatchSaveRequest
import com.example.domain.AccountSummaryData
import com.example.domain.AllDoctorsCommissionReport
import com.example.domain.CommissionEngine
import com.example.domain.DateUtils
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.DoctorCommissionReport
import com.example.domain.DoctorMatchResult
import com.example.domain.DuplicateEntryPlanner
import com.example.domain.DuplicateEntryScanResult
import com.example.domain.ExistingEntryMatcher
import com.example.domain.ExistingMatchClassification
import com.example.domain.LedgerFixRequest
import com.example.domain.LedgerFixResult
import com.example.domain.LedgerHealthReport
import com.example.domain.MatchedTestLine
import com.example.domain.MergedPatientEntry
import com.example.domain.MoneyUtils
import com.example.domain.NormalizeAutoPreview
import com.example.domain.NormalizeAutoResult
import com.example.domain.PatientLedgerPlanner
import com.example.domain.PriceAllocationMode
import com.example.domain.PriceAllocator
import com.example.domain.RegisterMatcher
import com.example.domain.RegisterMerger
import com.example.domain.RegisterPageType
import com.example.domain.ScanMergeAction
import com.example.domain.ScanMergePlanner
import com.example.domain.SourcePatientRow
import com.example.domain.TestMatchResult
import com.example.pdf.AllDoctorsPdfGenerator
import com.example.pdf.DoctorStatementPdfGenerator
import com.example.pdf.ReportPdfGenerator
import com.example.scan.ColumnDividers
import com.example.scan.DifferentPersonPair
import com.example.scan.GeminiAvailableModelsState
import com.example.scan.GeminiConnectionTestState
import com.example.scan.GeminiRegisterScanner
import com.example.scan.GeminiRetryPolicy
import com.example.scan.NormalizedCropRect
import com.example.scan.OfflineRegisterScanner
import com.example.scan.PageReadStatus
import com.example.scan.PreviewDroppedCardNotice
import com.example.scan.PreviewTestSide
import com.example.scan.PreviewUndoAction
import com.example.scan.PreviewUndoSnackbar
import com.example.scan.ProposedMergeCard
import com.example.scan.ProposedMergeTestItem
import com.example.scan.ProposedMergeType
import com.example.scan.RegisterImageUtils
import com.example.scan.RegisterPagePhoto
import com.example.scan.ScanDraftCodec
import com.example.scan.ScanMatchMode
import com.example.scan.ScanMergePreviewCounts
import com.example.scan.ScanMergeStepState
import com.example.scan.ScanRegisterUiState
import com.example.scan.ScanReviewFilter
import com.example.scan.ScanSaveSummary
import com.example.security.PinHasher
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.ThemeMode
import com.example.worker.AutoBackupWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.YearMonth
import java.util.UUID

data class DayCountPoint(
    val dateIso: String,
    val shortLabel: String,
    val count: Int,
    val isToday: Boolean
)

data class MonthCommissionPoint(
    val monthKey: String,
    val label: String,
    val commissionPaise: Long
)

data class DoctorBarPoint(
    val doctorName: String,
    val commissionPaise: Long
)

enum class BackupWarningType {
    NONE,
    NO_FOLDER,
    STALE_BACKUP
}

data class DashboardState(
    val isLoading: Boolean = true,
    val totalPendingPayoutPaise: Long = 0L,
    val totalPaidPaise: Long = 0L,
    val todayCollectionPaise: Long = 0L,
    val todayCommissionPaise: Long = 0L,
    val todayEntriesCount: Int = 0,
    val backupWarning: BackupWarningType = BackupWarningType.NONE,
    val entries30Days: List<DayCountPoint> = emptyList(),
    val entries30DaysTotal: Int = 0,
    val entries30DaysPeak: Int = 0,
    val monthlyCommission6M: List<MonthCommissionPoint> = emptyList(),
    val top5Doctors: List<DoctorBarPoint> = emptyList(),
    val pendingDoctors: List<DoctorBalanceSummary> = emptyList(),
    val overpaidDoctors: List<DoctorBalanceSummary> = emptyList(),
    val recentEntries: List<PatientEntryWithDetails> = emptyList(),
    val doctorNamesById: Map<String, String> = emptyMap()
)

data class SnackbarActionEvent(
    val message: String,
    val actionLabel: String? = null,
    val openUri: Uri? = null,
    val mimeType: String = "application/pdf",
    val undoDeleteAuditLogIds: List<String> = emptyList(),
    val autoDismissMillis: Long? = null
)

class LabViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {
    private val app = application as MedicoApp
    private val repository = app.repository
    private val settingsStore = app.settingsDataStore
    private val csvManager = app.csvBackupManager

    private val _events = MutableSharedFlow<String>()
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _actionEvents = MutableSharedFlow<SnackbarActionEvent>()
    val actionEvents: SharedFlow<SnackbarActionEvent> = _actionEvents.asSharedFlow()

    private val _isAppLocked = MutableStateFlow(false)
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    private val _isInitialDataLoaded = MutableStateFlow(false)
    val isInitialDataLoaded: StateFlow<Boolean> = _isInitialDataLoaded.asStateFlow()
    private val _isDoctorsLoaded = MutableStateFlow(false)
    val isDoctorsLoaded: StateFlow<Boolean> = _isDoctorsLoaded.asStateFlow()

    private val _doctorDebugState = MutableStateFlow<DoctorDebugSnapshot?>(null)
    val doctorDebugState: StateFlow<DoctorDebugSnapshot?> = _doctorDebugState.asStateFlow()

    private val _isGeneratingPdf = MutableStateFlow(false)
    val isGeneratingPdf: StateFlow<Boolean> = _isGeneratingPdf.asStateFlow()

    private val _isGeneratingCsv = MutableStateFlow(false)
    val isGeneratingCsv: StateFlow<Boolean> = _isGeneratingCsv.asStateFlow()

    private val _isParsingCsv = MutableStateFlow(false)
    val isParsingCsv: StateFlow<Boolean> = _isParsingCsv.asStateFlow()

    private val _isBackupRunning = MutableStateFlow(false)
    val isBackupRunning: StateFlow<Boolean> = _isBackupRunning.asStateFlow()

    private val _isLoadingStandardDoctors = MutableStateFlow(false)
    val isLoadingStandardDoctors: StateFlow<Boolean> = _isLoadingStandardDoctors.asStateFlow()

    private val _duplicateScanPreview = MutableStateFlow<DuplicateScanPreview?>(null)
    val duplicateScanPreview: StateFlow<DuplicateScanPreview?> = _duplicateScanPreview.asStateFlow()

    private val _isCleaningDuplicates = MutableStateFlow(false)
    val isCleaningDuplicates: StateFlow<Boolean> = _isCleaningDuplicates.asStateFlow()

    private val _duplicateEntriesScan = MutableStateFlow<DuplicateEntryScanResult?>(null)
    val duplicateEntriesScan: StateFlow<DuplicateEntryScanResult?> = _duplicateEntriesScan.asStateFlow()

    private val _isMergingDuplicateEntries = MutableStateFlow(false)
    val isMergingDuplicateEntries: StateFlow<Boolean> = _isMergingDuplicateEntries.asStateFlow()

    private val _ledgerHealthReport = MutableStateFlow<LedgerHealthReport?>(null)
    val ledgerHealthReport: StateFlow<LedgerHealthReport?> = _ledgerHealthReport.asStateFlow()

    private val _isScanningLedger = MutableStateFlow(false)
    val isScanningLedger: StateFlow<Boolean> = _isScanningLedger.asStateFlow()

    private val _isFixingLedger = MutableStateFlow(false)
    val isFixingLedger: StateFlow<Boolean> = _isFixingLedger.asStateFlow()

    private val _normalizeAutoPreview = MutableStateFlow<NormalizeAutoPreview?>(null)
    val normalizeAutoPreview: StateFlow<NormalizeAutoPreview?> = _normalizeAutoPreview.asStateFlow()

    private val _isNormalizingAuto = MutableStateFlow(false)
    val isNormalizingAuto: StateFlow<Boolean> = _isNormalizingAuto.asStateFlow()

    private val _showAutoNormalizePrompt = MutableStateFlow(false)
    val showAutoNormalizePrompt: StateFlow<Boolean> = _showAutoNormalizePrompt.asStateFlow()

    private val _isDeletingEntries = MutableStateFlow(false)
    val isDeletingEntries: StateFlow<Boolean> = _isDeletingEntries.asStateFlow()

    private val _scanState = MutableStateFlow(ScanRegisterUiState())
    val scanState: StateFlow<ScanRegisterUiState> = _scanState.asStateFlow()
    private var scanPagesJob: Job? = null

    private val _geminiTestConnectionState =
        MutableStateFlow<GeminiConnectionTestState>(GeminiConnectionTestState.Idle)
    val geminiTestConnectionState: StateFlow<GeminiConnectionTestState> =
        _geminiTestConnectionState.asStateFlow()

    private val _availableModelsState =
        MutableStateFlow<GeminiAvailableModelsState>(GeminiAvailableModelsState.Idle)
    val availableModelsState: StateFlow<GeminiAvailableModelsState> =
        _availableModelsState.asStateFlow()

    @Volatile
    private var ignoreNextLock: Boolean = false

    private var pendingCommissionReport: Pair<DoctorCommissionReport, Boolean>? = null
    private var pendingAllDoctorsReport: Pair<AllDoctorsCommissionReport, Boolean>? = null

    val preferences: StateFlow<AppPreferences> = settingsStore.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())

    val commissionSettings: StateFlow<CommissionSettingsEntity> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CommissionSettingsEntity())

    val doctors: StateFlow<List<DoctorEntity>> = repository.doctorsFlow
        .onEach { _isDoctorsLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeDoctors: StateFlow<List<DoctorEntity>> = repository.activeDoctorsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tests: StateFlow<List<TestCatalogEntity>> = repository.testsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeTests: StateFlow<List<TestCatalogEntity>> = repository.activeTestsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val doctorTestRates: StateFlow<List<DoctorTestRateEntity>> = repository.doctorTestRatesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val entries: StateFlow<List<PatientEntryWithDetails>> = repository.entriesFlow
        .onEach { _isInitialDataLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val payments: StateFlow<List<PaymentEntity>> = repository.paymentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val lockedMonths: StateFlow<List<LockedMonthEntity>> = repository.lockedMonthsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditLogs: StateFlow<List<AuditLogEntity>> = repository.auditLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val doctorBalances: StateFlow<List<DoctorBalanceSummary>> = repository.doctorBalancesFlow
        .onEach { _isDoctorsLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dashboardState: StateFlow<DashboardState> = combine(
        entries,
        doctorBalances,
        preferences,
        _isInitialDataLoaded
    ) { allEntries, balances, prefs, loaded ->
        val today = DateUtils.todayIso()
        val todayEntries = allEntries.filter { it.entry.entryDate == today }
        val todayCollection = todayEntries.sumOf { it.entry.finalCollectedPaise }
        val todayCommission = todayEntries.sumOf { it.entry.totalCommissionPaise }

        val totalPending = balances.sumOf { it.pendingPaise.coerceAtLeast(0L) }
        val totalPaid = balances.sumOf { it.netPaidPaise.coerceAtLeast(0L) }

        val threeDaysMs = 3L * 24L * 60L * 60L * 1000L
        val now = System.currentTimeMillis()
        val warning = when {
            prefs.backupFolderUri.isBlank() -> BackupWarningType.NO_FOLDER
            prefs.lastBackupEpochMs <= 0L || (now - prefs.lastBackupEpochMs) > threeDaysMs -> BackupWarningType.STALE_BACKUP
            else -> BackupWarningType.NONE
        }

        val daysList = DateUtils.lastNDaysIso(30)
        val countByDate = allEntries.groupingBy { it.entry.entryDate }.eachCount()
        val series30 = daysList.map { d ->
            DayCountPoint(
                dateIso = d,
                shortLabel = d.takeLast(2),
                count = countByDate[d] ?: 0,
                isToday = d == today
            )
        }
        val peak30 = series30.maxOfOrNull { it.count } ?: 0
        val total30 = series30.sumOf { it.count }

        val monthsList = DateUtils.lastNMonthsKeys(6)
        val commByMonth = allEntries.groupBy { DateUtils.monthKeyOf(it.entry.entryDate) }
            .mapValues { (_, list) -> list.sumOf { it.entry.totalCommissionPaise } }
        val series6M = monthsList.map { mk ->
            MonthCommissionPoint(
                monthKey = mk,
                label = DateUtils.formatMonthKey(mk).take(3),
                commissionPaise = commByMonth[mk] ?: 0L
            )
        }

        val top5 = balances
            .filter { it.totalCommissionPaise > 0L }
            .sortedByDescending { it.totalCommissionPaise }
            .take(5)
            .map { DoctorBarPoint(it.doctor.name, it.totalCommissionPaise) }

        DashboardState(
            isLoading = !loaded,
            totalPendingPayoutPaise = totalPending,
            totalPaidPaise = totalPaid,
            todayCollectionPaise = todayCollection,
            todayCommissionPaise = todayCommission,
            todayEntriesCount = todayEntries.size,
            backupWarning = warning,
            entries30Days = series30,
            entries30DaysTotal = total30,
            entries30DaysPeak = peak30,
            monthlyCommission6M = series6M,
            top5Doctors = top5,
            pendingDoctors = balances.filter { it.pendingPaise > 0L }.sortedByDescending { it.pendingPaise },
            overpaidDoctors = balances.filter { it.pendingPaise < 0L }.sortedBy { it.pendingPaise },
            recentEntries = allEntries.take(8),
            doctorNamesById = balances.associate { it.doctor.id to it.doctor.name }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardState())

    init {
        restoreSavedScanPhotosIfNeeded()
        viewModelScope.launch {
            val initialPrefs = settingsStore.preferencesFlow.first()
            _isAppLocked.value = initialPrefs.appLockEnabled && initialPrefs.hasPinConfigured
            val roomSettings = repository.getSettings()
            settingsStore.setAutoPaySettings(roomSettings.autoPayOnEntrySave, roomSettings.autoPayMethod)
            val savedDraft = ScanDraftCodec.decodeDraft(initialPrefs.scanDraftJson)
            _scanState.update { state ->
                val withPay = if (state.payCheckboxTouched) state else state.copy(payCommissionNow = roomSettings.autoPayOnEntrySave)
                withPay.copy(
                    isOfflineMode = initialPrefs.scanOfflineMode,
                    matchMode = initialPrefs.scanMatchMode,
                    differentPersonPairs = initialPrefs.scanDifferentPersonPairs,
                    savedDraftRowCount = savedDraft?.rows?.size ?: 0
                )
            }
            repository.seedStandardTestsOnFreshInstallIfEmpty(initialPrefs.standardCatalogSeeded) {
                settingsStore.markStandardCatalogSeeded()
            }
            try {
                repository.seedStandardDoctorsOnFreshInstallIfEmpty(initialPrefs.standardDoctorsSeeded) {
                    settingsStore.markStandardDoctorsSeeded()
                }
            } catch (e: Exception) {
                emitMessage("Doctor seed error: ${e.message ?: e::class.java.simpleName}")
            }
            if (!initialPrefs.autoNormalizePromptHandled) {
                try {
                    _isInitialDataLoaded.first { it }
                    val preview = repository.getNormalizeAutoPaymentsPreview()
                    if (preview.hasAnyActionable) {
                        _normalizeAutoPreview.value = preview
                        _showAutoNormalizePrompt.value = true
                    } else {
                        settingsStore.setAutoNormalizePromptHandled(true)
                    }
                } catch (_: Exception) {
                    // Leave prompt unhandled so next check can retry cleanly
                }
            }
        }
        viewModelScope.launch {
            combine(
                entries,
                lockedMonths,
                preferences.map {
                    Triple(it.autoMergeSamePatient, it.scanMatchMode, it.scanDifferentPersonPairs)
                }.distinctUntilChanged()
            ) { savedList, lockedList, prefTuple ->
                Triple(savedList, lockedList.map { it.monthKey }.toSet(), prefTuple)
            }.collect { (_, lockedKeys, prefTuple) ->
                val (autoMergeEnabled, prefMatchMode, prefDiffPairs) = prefTuple
                val current = _scanState.value
                val diffKeys = differentPersonKeysSet(prefDiffPairs)
                if (current.reviewEntries.isNotEmpty()) {
                    val refreshed = ExistingEntryMatcher.matchReviewRows(
                        reviewEntries = current.reviewEntries,
                        existingEntries = entries.value,
                        entryDate = current.entryDate,
                        lockedMonths = lockedKeys,
                        autoMergeEnabled = autoMergeEnabled,
                        applyDefaultAction = current.mergeStepState == ScanMergeStepState.MERGED,
                        matchMode = prefMatchMode,
                        differentPersonKeys = diffKeys
                    )
                    val refreshedPreMerge = when {
                        current.preMergeEntries.isEmpty() -> refreshed
                        current.mergeStepState == ScanMergeStepState.MERGED -> ExistingEntryMatcher.matchReviewRows(
                            reviewEntries = current.preMergeEntries,
                            existingEntries = entries.value,
                            entryDate = current.entryDate,
                            lockedMonths = lockedKeys,
                            autoMergeEnabled = autoMergeEnabled,
                            applyDefaultAction = false,
                            matchMode = prefMatchMode,
                            differentPersonKeys = diffKeys
                        )
                        else -> refreshed
                    }
                    val proposals = ScanMergePlanner.buildProposedMerges(
                        reviewEntries = refreshed,
                        existingEntries = entries.value,
                        entryDate = current.entryDate,
                        lockedMonths = lockedKeys,
                        matchMode = prefMatchMode,
                        differentPersonKeys = diffKeys
                    )
                    val counts = ScanMergePlanner.buildPreviewCounts(
                        preMergeEntries = refreshedPreMerge,
                        proposedMerges = proposals
                    )
                    _scanState.update {
                        it.copy(
                            matchMode = prefMatchMode,
                            differentPersonPairs = prefDiffPairs,
                            reviewEntries = refreshed,
                            preMergeEntries = refreshedPreMerge,
                            proposedMerges = proposals,
                            mergePreviewCounts = counts
                        )
                    }
                } else if (current.matchMode != prefMatchMode || current.differentPersonPairs != prefDiffPairs) {
                    _scanState.update {
                        it.copy(
                            matchMode = prefMatchMode,
                            differentPersonPairs = prefDiffPairs
                        )
                    }
                }
            }
        }
    }

    fun emitMessage(msg: String) {
        viewModelScope.launch { _events.emit(msg) }
    }

    fun markIgnoreNextLock() {
        ignoreNextLock = true
    }

    fun onAppBackgrounded() {
        if (ignoreNextLock) {
            ignoreNextLock = false
            return
        }
        val prefs = preferences.value
        if (prefs.appLockEnabled && prefs.hasPinConfigured) {
            _isAppLocked.value = true
        }
    }

    fun unlockWithBiometricSuccess() {
        _isAppLocked.value = false
    }

    fun verifyAndUnlockWithPin(pin: String): Boolean {
        val prefs = preferences.value
        val valid = PinHasher.verifySecret(pin, prefs.pinSaltBase64, prefs.pinHashBase64)
        if (valid) _isAppLocked.value = false
        return valid
    }

    fun verifyPinOnly(pin: String): Boolean {
        val prefs = preferences.value
        return PinHasher.verifySecret(pin, prefs.pinSaltBase64, prefs.pinHashBase64)
    }

    fun setupPinAndSecurity(
        pin: String,
        question: String,
        answer: String
    ) {
        viewModelScope.launch {
            val pinHash = withContext(Dispatchers.Default) { PinHasher.hashSecret(pin) }
            val ansHash = withContext(Dispatchers.Default) {
                PinHasher.hashSecret(PinHasher.normalizeSecurityAnswer(answer))
            }
            settingsStore.savePinAndSecurityQuestion(
                pinSaltBase64 = pinHash.saltBase64,
                pinHashBase64 = pinHash.hashBase64,
                securityQuestion = question.trim(),
                answerSaltBase64 = ansHash.saltBase64,
                answerHashBase64 = ansHash.hashBase64
            )
            emitMessage("App Lock PIN saved")
        }
    }

    fun resetPinWithSecurityAnswer(answer: String, newPin: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val prefs = preferences.value
            val valid = withContext(Dispatchers.Default) {
                PinHasher.verifySecret(
                    PinHasher.normalizeSecurityAnswer(answer),
                    prefs.securityAnswerSaltBase64,
                    prefs.securityAnswerHashBase64
                )
            }
            if (!valid) {
                onResult(false)
                return@launch
            }
            val newPinHash = withContext(Dispatchers.Default) { PinHasher.hashSecret(newPin) }
            settingsStore.updatePinOnly(newPinHash.saltBase64, newPinHash.hashBase64)
            _isAppLocked.value = false
            onResult(true)
            emitMessage("PIN reset successfully")
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setAppLockEnabled(enabled) }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setBiometricEnabled(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsStore.setThemeMode(mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { settingsStore.setLanguage(language) }
    }

    fun setAutoMergeSamePatient(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setAutoMergeSamePatient(enabled)
            emitMessage("Settings saved")
        }
    }

    fun setGeminiSettings(apiKey: String, model: String, fallbackModel: String = "") {
        viewModelScope.launch {
            settingsStore.setGeminiSettings(apiKey, model, fallbackModel)
            emitMessage("Gemini settings saved")
        }
    }

    fun selectAvailableGeminiModel(modelId: String) {
        viewModelScope.launch {
            val cleaned = modelId.trim()
            if (cleaned.isNotEmpty()) {
                settingsStore.setGeminiModel(cleaned)
                _availableModelsState.value = GeminiAvailableModelsState.Idle
                _geminiTestConnectionState.value = GeminiConnectionTestState.Idle
                emitMessage("Model set to $cleaned")
            }
        }
    }

    fun testGeminiConnection(apiKey: String, model: String) {
        if (_geminiTestConnectionState.value is GeminiConnectionTestState.Testing) return
        viewModelScope.launch {
            _geminiTestConnectionState.value = GeminiConnectionTestState.Testing
            val result = GeminiRegisterScanner.testConnection(
                apiKey = apiKey,
                model = model.trim().ifBlank { AppPreferences.DEFAULT_GEMINI_MODEL }
            )
            _geminiTestConnectionState.value = result
        }
    }

    fun resetGeminiConnectionTest() {
        if (_geminiTestConnectionState.value !is GeminiConnectionTestState.Idle) {
            _geminiTestConnectionState.value = GeminiConnectionTestState.Idle
        }
    }

    fun loadAvailableGeminiModels(apiKey: String = preferences.value.geminiApiKey) {
        if (_availableModelsState.value is GeminiAvailableModelsState.Loading) return
        viewModelScope.launch {
            _availableModelsState.value = GeminiAvailableModelsState.Loading
            _availableModelsState.value = GeminiRegisterScanner.fetchAvailableModels(apiKey)
        }
    }

    fun dismissAvailableGeminiModels() {
        _availableModelsState.value = GeminiAvailableModelsState.Idle
    }

    fun updateCommissionSettings(
        normalBps: Int,
        level2Bps: Int,
        globalBps: Int,
        pathologyBps: Int = 3000,
        xrayBps: Int = 3000,
        normalCommissionType: CommissionRateType = CommissionRateType.PERCENT,
        normalFixedPaise: Long = 0L,
        level2CommissionType: CommissionRateType = CommissionRateType.PERCENT,
        level2FixedPaise: Long = 0L,
        globalCommissionType: CommissionRateType = CommissionRateType.PERCENT,
        globalFixedPaise: Long = 0L,
        pathologyCommissionType: CommissionRateType = CommissionRateType.PERCENT,
        pathologyFixedPaise: Long = 0L,
        xrayCommissionType: CommissionRateType = CommissionRateType.PERCENT,
        xrayFixedPaise: Long = 0L
    ) {
        viewModelScope.launch {
            repository.updateCommissionSettings(
                normalPercentBps = normalBps,
                level2PercentBps = level2Bps,
                globalPercentBps = globalBps,
                pathologyPercentBps = pathologyBps,
                xrayPercentBps = xrayBps,
                normalCommissionType = normalCommissionType,
                normalFixedPaise = normalFixedPaise,
                level2CommissionType = level2CommissionType,
                level2FixedPaise = level2FixedPaise,
                globalCommissionType = globalCommissionType,
                globalFixedPaise = globalFixedPaise,
                pathologyCommissionType = pathologyCommissionType,
                pathologyFixedPaise = pathologyFixedPaise,
                xrayCommissionType = xrayCommissionType,
                xrayFixedPaise = xrayFixedPaise
            )
            emitMessage("Commission settings updated")
        }
    }

    fun clearScanMemory() {
        viewModelScope.launch {
            settingsStore.clearScanMemory()
            _scanState.update { state ->
                val rematched = if (state.reviewEntries.isNotEmpty()) {
                    rematchScanRows(
                        rows = state.reviewEntries,
                        entryDate = state.entryDate,
                        mergeStepState = state.mergeStepState,
                        matchMode = state.matchMode,
                        differentPersonKeys = emptySet()
                    )
                } else {
                    state.reviewEntries
                }
                val rematchedPre = if (state.preMergeEntries.isNotEmpty()) {
                    if (state.mergeStepState == ScanMergeStepState.MERGED) {
                        rematchScanRows(
                            rows = state.preMergeEntries,
                            entryDate = state.entryDate,
                            mergeStepState = ScanMergeStepState.AWAITING_CHOICE,
                            matchMode = state.matchMode,
                            differentPersonKeys = emptySet()
                        )
                    } else {
                        rematched
                    }
                } else {
                    rematched
                }
                val proposals = computeProposals(rematched, state.entryDate, state.matchMode, emptySet())
                val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                    reviewEntries = rematched,
                    proposals = proposals,
                    isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
                )
                state.copy(
                    differentPersonPairs = emptyList(),
                    reviewEntries = synced,
                    preMergeEntries = rematchedPre,
                    proposedMerges = proposals,
                    mergePreviewCounts = ScanMergePlanner.buildPreviewCounts(
                        rematchedPre.ifEmpty { synced },
                        proposals
                    )
                )
            }
            emitMessage("Scan memory cleared")
        }
    }

    fun removeDifferentPersonPair(pairKey: String) {
        viewModelScope.launch {
            settingsStore.removeDifferentPersonPair(pairKey)
            _scanState.update { state ->
                val nextPairs = state.differentPersonPairs.filterNot { it.pairKey == pairKey }
                val diffKeys = differentPersonKeysSet(nextPairs)
                val rematched = if (state.reviewEntries.isNotEmpty()) {
                    rematchScanRows(
                        rows = state.reviewEntries,
                        entryDate = state.entryDate,
                        mergeStepState = state.mergeStepState,
                        matchMode = state.matchMode,
                        differentPersonKeys = diffKeys
                    )
                } else {
                    state.reviewEntries
                }
                val proposals = computeProposals(rematched, state.entryDate, state.matchMode, diffKeys)
                val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                    reviewEntries = rematched,
                    proposals = proposals,
                    isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
                )
                state.copy(
                    differentPersonPairs = nextPairs,
                    reviewEntries = synced,
                    proposedMerges = proposals,
                    mergePreviewCounts = ScanMergePlanner.buildPreviewCounts(
                        state.preMergeEntries.ifEmpty { synced },
                        proposals
                    )
                )
            }
        }
    }

    fun updateAutoPaySettings(enabled: Boolean, method: PaymentMethod) {
        viewModelScope.launch {
            repository.updateAutoPaySettings(enabled, method)
            settingsStore.setAutoPaySettings(enabled, method)
            emitMessage("Auto-pay settings updated")
        }
    }

    fun updateRenumberSerialsAfterDelete(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateRenumberSerialsAfterDelete(enabled)
            emitMessage(
                if (enabled) "Renumber serials after delete enabled"
                else "Renumber serials after delete disabled"
            )
        }
    }

    suspend fun previewNextSerial(entryDate: String): Int = repository.previewNextSerial(entryDate)

    suspend fun isMonthLocked(monthKey: String): Boolean = repository.isMonthLocked(monthKey)

    fun savePatientEntry(
        request: EntrySaveRequest,
        onSuccess: (EntrySaveResult) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val saved = repository.savePatientEntryWithResult(request)
                onSuccess(saved)
            } catch (e: MonthLockedException) {
                onError("Month ${e.monthKey} is locked. Unlock it first.")
            } catch (e: Exception) {
                onError(e.message ?: "Failed to save entry")
            }
        }
    }

    fun saveOrAutoMergePatientEntry(
        request: EntrySaveRequest,
        bypassAutoMerge: Boolean = false,
        explicitMergeTargetEntryId: String? = null,
        onOutcome: (PatientEntrySaveOutcome) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val autoMergeEnabled = preferences.value.autoMergeSamePatient
                val outcome = repository.saveOrAutoMergePatientEntry(
                    request = request,
                    autoMergeEnabled = autoMergeEnabled,
                    bypassAutoMerge = bypassAutoMerge,
                    explicitMergeTargetEntryId = explicitMergeTargetEntryId
                )
                onOutcome(outcome)
            } catch (e: MonthLockedException) {
                onError("Month ${e.monthKey} is locked. Unlock it first.")
            } catch (e: Exception) {
                onError(e.message ?: "Failed to save entry")
            }
        }
    }

    fun deletePatientEntry(entryId: String) {
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    repository.deletePatientEntry(entryId)
                }
                if (res != null && res.auditLogId.isNotBlank()) {
                    _actionEvents.emit(
                        SnackbarActionEvent(
                            message = app.getString(R.string.entry_deleted_snackbar),
                            actionLabel = app.getString(R.string.undo_action),
                            undoDeleteAuditLogIds = listOf(res.auditLogId),
                            autoDismissMillis = 8_000L
                        )
                    )
                }
            } catch (e: MonthLockedException) {
                emitMessage("Cannot delete: month ${e.monthKey} is locked")
            } catch (e: Exception) {
                emitMessage(e.message ?: "Failed to delete entry")
            }
        }
    }

    fun deletePatientEntries(
        entryIds: List<String>,
        onSuccess: () -> Unit = {}
    ) {
        val distinctIds = entryIds.distinct()
        if (_isDeletingEntries.value || distinctIds.isEmpty()) return
        viewModelScope.launch {
            _isDeletingEntries.value = true
            try {
                val res = withContext(Dispatchers.IO) {
                    repository.deletePatientEntries(distinctIds)
                }
                onSuccess()
                if (res.deletedCount > 0 && res.auditLogIds.isNotEmpty()) {
                    val msg = if (res.deletedCount == 1) {
                        app.getString(R.string.entry_deleted_snackbar)
                    } else {
                        app.getString(R.string.entries_deleted_snackbar_fmt, res.deletedCount)
                    }
                    _actionEvents.emit(
                        SnackbarActionEvent(
                            message = msg,
                            actionLabel = app.getString(R.string.undo_action),
                            undoDeleteAuditLogIds = res.auditLogIds,
                            autoDismissMillis = 8_000L
                        )
                    )
                }
            } catch (e: MonthLockedException) {
                emitMessage("Cannot delete: month ${e.monthKey} is locked")
            } catch (e: Exception) {
                emitMessage(e.message ?: "Failed to delete entries")
            } finally {
                _isDeletingEntries.value = false
            }
        }
    }

    fun undoDeletedEntries(auditLogIds: List<String>) {
        if (auditLogIds.isEmpty()) return
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    repository.restoreEntriesFromAuditSnapshots(auditLogIds)
                }
                if (res.restoredCount > 0) {
                    val msg = if (res.restoredCount == 1) {
                        app.getString(R.string.entry_restored_msg)
                    } else {
                        app.getString(R.string.entries_restored_msg_fmt, res.restoredCount)
                    }
                    emitMessage(msg)
                }
            } catch (e: MonthLockedException) {
                emitMessage(app.getString(R.string.undo_blocked_month_locked_fmt, e.monthKey))
            } catch (e: Exception) {
                emitMessage(e.message ?: "Failed to restore entry")
            }
        }
    }

    fun saveDoctor(doctor: DoctorEntity) {
        viewModelScope.launch {
            repository.saveDoctor(doctor)
            emitMessage("Doctor saved")
        }
    }

    fun toggleDoctorActive(doctorId: String) {
        viewModelScope.launch { repository.toggleDoctorActive(doctorId) }
    }

    fun saveTest(test: TestCatalogEntity) {
        viewModelScope.launch {
            repository.saveTest(test)
            emitMessage("Test saved")
        }
    }

    fun replaceCatalogWithStandardTests() {
        viewModelScope.launch {
            try {
                val count = repository.replaceCatalogWithStandardTests()
                settingsStore.markStandardCatalogSeeded()
                emitMessage("Loaded $count standard tests")
            } catch (e: Exception) {
                emitMessage("Failed to load tests: ${e.message ?: "Unknown error"}")
            }
        }
    }

    fun loadStandardDoctors() {
        if (_isLoadingStandardDoctors.value) return
        viewModelScope.launch {
            _isLoadingStandardDoctors.value = true
            try {
                val result = repository.loadStandardDoctors()
                settingsStore.markStandardDoctorsSeeded()
                _doctorDebugState.value = repository.getDoctorDebugSnapshot()
                emitMessage("${result.addedCount} added, ${result.skippedCount} skipped")
            } catch (e: Exception) {
                emitMessage("Failed to load doctors: ${e.message ?: e::class.java.simpleName}")
            } finally {
                _isLoadingStandardDoctors.value = false
            }
        }
    }

    fun refreshDoctorDebug() {
        viewModelScope.launch {
            try {
                _doctorDebugState.value = repository.getDoctorDebugSnapshot()
            } catch (e: Exception) {
                emitMessage("Doctor debug error: ${e.message ?: e::class.java.simpleName}")
            }
        }
    }

    fun deleteUnusedDoctors() {
        if (_isLoadingStandardDoctors.value) return
        viewModelScope.launch {
            _isLoadingStandardDoctors.value = true
            try {
                val deleted = repository.deleteUnusedDoctors()
                _doctorDebugState.value = repository.getDoctorDebugSnapshot()
                emitMessage("Deleted $deleted unused doctors")
            } catch (e: Exception) {
                emitMessage("Delete failed: ${e.message ?: e::class.java.simpleName}")
            } finally {
                _isLoadingStandardDoctors.value = false
            }
        }
    }

    fun saveDoctorTestRate(doctorId: String, testId: String, type: CommissionRateType, value: Long) {
        viewModelScope.launch {
            repository.saveDoctorTestRate(doctorId, testId, type, value)
            emitMessage("Special rate saved")
        }
    }

    fun deleteDoctorTestRate(rateId: String) {
        viewModelScope.launch {
            repository.deleteDoctorTestRate(rateId)
            emitMessage("Special rate removed")
        }
    }

    fun recordPayment(
        doctorId: String,
        date: String,
        amountPaise: Long,
        method: PaymentMethod,
        reference: String,
        notes: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                repository.recordPayment(doctorId, date, amountPaise, method, reference, notes)
                onSuccess()
            } catch (e: MonthLockedException) {
                onError("Month ${e.monthKey} is locked.")
            } catch (e: Exception) {
                onError(e.message ?: "Failed to save payment")
            }
        }
    }

    fun reversePayment(paymentId: String, reason: String) {
        viewModelScope.launch {
            try {
                repository.reversePayment(paymentId, DateUtils.todayIso(), reason)
                emitMessage("Reversal entry recorded")
            } catch (e: MonthLockedException) {
                emitMessage("Month ${e.monthKey} is locked")
            } catch (e: Exception) {
                emitMessage(e.message ?: "Failed to reverse payment")
            }
        }
    }

    fun undoReversal(reversalPaymentId: String) {
        viewModelScope.launch {
            try {
                repository.undoReversal(reversalPaymentId, DateUtils.todayIso())
                emitMessage("Reversal undone")
            } catch (e: MonthLockedException) {
                emitMessage("Month ${e.monthKey} is locked")
            } catch (e: Exception) {
                emitMessage(e.message ?: "Failed to undo reversal")
            }
        }
    }

    fun deleteManualPayment(
        paymentId: String,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    ensureDailySafetyBackupCsv()
                    repository.deleteManualPayment(paymentId)
                }
                val linkedMsg = if (res.deletedLinkedCount > 0) {
                    " (+${res.deletedLinkedCount} linked)"
                } else {
                    ""
                }
                emitMessage("Payment deleted$linkedMsg • ${res.doctorName}")
                onDone()
            } catch (e: MonthLockedException) {
                emitMessage("Month ${e.monthKey} is locked")
            } catch (e: Exception) {
                emitMessage(e.message ?: "Failed to delete payment")
            }
        }
    }

    private suspend fun ensureDailySafetyBackupCsv() {
        val dir = File(app.filesDir, "backups").apply { mkdirs() }
        val todayPrefix = "safety_backup_${DateUtils.todayIso().replace("-", "")}"
        val alreadyExists = dir.listFiles()?.any {
            it.name.startsWith(todayPrefix) && it.name.endsWith(".csv")
        } == true
        if (!alreadyExists) {
            val csv = csvManager.exportToCsv()
            AutoBackupWorker.writeSafetyBackupFile(app, csv)
        }
    }

    fun refreshNormalizeAutoPreview() {
        viewModelScope.launch {
            try {
                _normalizeAutoPreview.value = repository.getNormalizeAutoPaymentsPreview()
            } catch (e: Exception) {
                emitMessage("Normalize preview failed: ${e.message ?: e::class.java.simpleName}")
            }
        }
    }

    fun dismissAutoNormalizePrompt() {
        _showAutoNormalizePrompt.value = false
        viewModelScope.launch {
            settingsStore.setAutoNormalizePromptHandled(true)
        }
    }

    fun runNormalizeAutoPayments(
        onDone: (NormalizeAutoResult) -> Unit = {},
        onError: (String) -> Unit = { emitMessage(it) }
    ) {
        if (_isNormalizingAuto.value) return
        viewModelScope.launch {
            _isNormalizingAuto.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    val safetyCsv = csvManager.exportToCsv()
                    AutoBackupWorker.writeSafetyBackupFile(app, safetyCsv)
                    val res = repository.normalizeAutoPaymentsAtomic()
                    settingsStore.setAutoNormalizePromptHandled(true)
                    res
                }
                _showAutoNormalizePrompt.value = false
                _normalizeAutoPreview.value = repository.getNormalizeAutoPaymentsPreview()
                val pendingText = if (result.updatedTotalPendingPaise < 0L) {
                    MoneyUtils.formatPendingOrOverpaid(result.updatedTotalPendingPaise, compact = true)
                } else {
                    "pending now ${MoneyUtils.formatPaise(result.updatedTotalPendingPaise)}"
                }
                emitMessage("${result.fixedCount} fixed, ${result.removedCount} removed, $pendingText")
                onDone(result)
            } catch (e: Exception) {
                val msg = "Normalize failed: ${e.message ?: e::class.java.simpleName}"
                onError(msg)
            } finally {
                _isNormalizingAuto.value = false
            }
        }
    }

    fun lockMonth(monthKey: String) {
        viewModelScope.launch {
            repository.lockMonth(monthKey)
            emitMessage("Month $monthKey locked")
        }
    }

    fun unlockMonthWithPin(monthKey: String, pin: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val prefs = preferences.value
            if (prefs.hasPinConfigured && !PinHasher.verifySecret(pin, prefs.pinSaltBase64, prefs.pinHashBase64)) {
                onResult(false)
                return@launch
            }
            repository.unlockMonth(monthKey)
            onResult(true)
            emitMessage("Month $monthKey unlocked")
        }
    }

    fun setBackupFolderUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val label = DocumentFile.fromTreeUri(app, uri)?.name ?: uri.lastPathSegment ?: "Selected Folder"
            settingsStore.setBackupFolder(uri.toString(), label)
            emitMessage("Backup folder set: $label")
        }
    }

    fun backupNow(onComplete: ((String) -> Unit)? = null) {
        viewModelScope.launch {
            _isBackupRunning.value = true
            try {
                val status = withContext(Dispatchers.IO) {
                    try {
                        val csv = csvManager.exportToCsv()
                        val prefs = settingsStore.getSnapshot()
                        val msg = AutoBackupWorker.writeBackupToFolderOrInternal(
                            context = app,
                            folderUriString = prefs.backupFolderUri,
                            csvContent = csv
                        )
                        settingsStore.recordBackupResult(System.currentTimeMillis(), msg)
                        msg
                    } catch (e: Exception) {
                        val err = "Failed: ${e.message ?: "Unknown error"}"
                        settingsStore.recordBackupResult(preferences.value.lastBackupEpochMs, err)
                        err
                    }
                }
                emitMessage(status)
                onComplete?.invoke(status)
            } finally {
                _isBackupRunning.value = false
            }
        }
    }

    fun exportCsvToUri(uri: Uri) {
        viewModelScope.launch {
            _isBackupRunning.value = true
            try {
                val csv = withContext(Dispatchers.IO) { csvManager.exportToCsv() }
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri, "w")?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: throw IllegalStateException("Cannot write to selected file")
                }
                settingsStore.recordBackupResult(System.currentTimeMillis(), "Manual CSV exported")
                emitMessage("Saved")
            } catch (e: Exception) {
                emitMessage("Save failed: ${e.message ?: "Unknown error"}")
            } finally {
                _isBackupRunning.value = false
            }
        }
    }

    fun prepareCsvForShare(onReady: (File) -> Unit) {
        viewModelScope.launch {
            _isBackupRunning.value = true
            try {
                val file = withContext(Dispatchers.IO) {
                    val csv = csvManager.exportToCsv()
                    val dir = File(app.cacheDir, "exports").apply { mkdirs() }
                    val f = File(dir, "Medico_Backup_${System.currentTimeMillis()}.csv")
                    f.writeText(csv, Charsets.UTF_8)
                    f
                }
                settingsStore.recordBackupResult(System.currentTimeMillis(), "CSV backup shared")
                onReady(file)
            } catch (e: Exception) {
                emitMessage("Share export failed: ${e.message}")
            } finally {
                _isBackupRunning.value = false
            }
        }
    }

    fun inspectCsvUri(
        uri: Uri,
        onParsed: (RestoreMergePreview) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            _isParsingCsv.value = true
            try {
                val text = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IllegalStateException("Unable to read selected file")
                }
                val (counts, payload) = withContext(Dispatchers.Default) {
                    csvManager.parseAndValidate(text)
                }
                val preview = withContext(Dispatchers.IO) {
                    csvManager.computeRestoreMergePreview(counts, payload)
                }
                onParsed(preview)
            } catch (e: Exception) {
                onError(e.message ?: "Invalid backup CSV")
            } finally {
                _isParsingCsv.value = false
            }
        }
    }

    fun executeRestore(
        payload: ParsedBackupPayload,
        mode: RestoreMode,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            _isBackupRunning.value = true
            try {
                withContext(Dispatchers.IO) {
                    csvManager.restoreBackup(payload, mode) { safetyCsv ->
                        AutoBackupWorker.writeSafetyBackupFile(app, safetyCsv)
                    }
                    settingsStore.markStandardCatalogSeeded()
                    settingsStore.markStandardDoctorsSeeded()
                    val restoredSettings = repository.getSettings()
                    settingsStore.setAutoPaySettings(
                        restoredSettings.autoPayOnEntrySave,
                        restoredSettings.autoPayMethod
                    )
                }
                emitMessage("Backup restored (${mode.name}). Safety backup saved.")
                onDone()
            } catch (e: Exception) {
                onError("Restore failed (rolled back safely): ${e.message}")
            } finally {
                _isBackupRunning.value = false
            }
        }
    }

    fun scanDuplicates() {
        viewModelScope.launch {
            try {
                _duplicateScanPreview.value = repository.scanDuplicates()
            } catch (e: Exception) {
                emitMessage("Duplicate scan error: ${e.message ?: e::class.java.simpleName}")
            }
        }
    }

    fun removeDuplicates(
        onDone: (DuplicateCleanupResult) -> Unit = {},
        onError: (String) -> Unit = { emitMessage(it) }
    ) {
        if (_isCleaningDuplicates.value) return
        viewModelScope.launch {
            _isCleaningDuplicates.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    val safetyCsv = csvManager.exportToCsv()
                    AutoBackupWorker.writeSafetyBackupFile(app, safetyCsv)
                    repository.mergeAndRemoveDuplicates()
                }
                _duplicateScanPreview.value = repository.scanDuplicates()
                emitMessage("${result.mergedDoctorsCount} doctors, ${result.mergedTestsCount} tests merged")
                onDone(result)
            } catch (e: Exception) {
                onError("Remove duplicates failed: ${e.message ?: e::class.java.simpleName}")
            } finally {
                _isCleaningDuplicates.value = false
            }
        }
    }

    fun scanDuplicateEntries() {
        viewModelScope.launch {
            try {
                val allEntries = withContext(Dispatchers.IO) { repository.entriesFlow.first() }
                val lockedKeys = withContext(Dispatchers.IO) {
                    repository.lockedMonthsFlow.first().map { it.monthKey }.toSet()
                }
                val result = withContext(Dispatchers.Default) {
                    DuplicateEntryPlanner.scan(allEntries, lockedKeys)
                }
                _duplicateEntriesScan.value = result
            } catch (e: Exception) {
                emitMessage("Duplicate entry scan error: ${e.message ?: e::class.java.simpleName}")
            }
        }
    }

    fun mergeDuplicateEntries(
        selectedGroupIds: Set<String>,
        onDone: (DuplicateEntryMergeResult) -> Unit = {},
        onError: (String) -> Unit = { emitMessage(it) }
    ) {
        if (_isMergingDuplicateEntries.value) return
        val currentScan = _duplicateEntriesScan.value ?: return
        val selectedPlans = currentScan.groups.filter { it.groupId in selectedGroupIds && !it.isMonthLocked }
        if (selectedPlans.isEmpty()) return
        viewModelScope.launch {
            _isMergingDuplicateEntries.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    val safetyCsv = csvManager.exportToCsv()
                    AutoBackupWorker.writeSafetyBackupFile(app, safetyCsv)
                    repository.mergeDuplicateEntryGroupsAtomic(selectedPlans)
                }
                val freshEntries = withContext(Dispatchers.IO) { repository.entriesFlow.first() }
                val lockedKeys = withContext(Dispatchers.IO) {
                    repository.lockedMonthsFlow.first().map { it.monthKey }.toSet()
                }
                _duplicateEntriesScan.value = withContext(Dispatchers.Default) {
                    DuplicateEntryPlanner.scan(freshEntries, lockedKeys)
                }
                emitMessage("${result.groupsMergedCount} group(s) merged, ${result.entriesRemovedCount} duplicate(s) removed")
                onDone(result)
            } catch (e: MonthLockedException) {
                onError("Month ${e.monthKey} is locked and cannot be modified.")
            } catch (e: Exception) {
                onError("Merge failed: ${e.message ?: e::class.java.simpleName}")
            } finally {
                _isMergingDuplicateEntries.value = false
            }
        }
    }

    fun scanLedgerHealth(doctorIdFilter: String? = null) {
        viewModelScope.launch {
            _isScanningLedger.value = true
            try {
                val (allDocs, allEntries, allPayments, allBalances, lockedKeys, autoPayMethod) = withContext(Dispatchers.IO) {
                    val d = repository.doctorsFlow.first()
                    val e = repository.entriesFlow.first()
                    val p = repository.paymentsFlow.first()
                    val b = repository.doctorBalancesFlow.first()
                    val l = repository.lockedMonthsFlow.first().mapTo(HashSet()) { it.monthKey }
                    val s = repository.getSettings()
                    LedgerScanInputs(d, e, p, b, l, s.autoPayMethod)
                }
                val report = withContext(Dispatchers.Default) {
                    PatientLedgerPlanner.scanLedgerHealth(
                        doctors = allDocs,
                        allEntries = allEntries,
                        allPayments = allPayments,
                        balances = allBalances,
                        lockedMonthKeys = lockedKeys,
                        preferredAutoPayMethod = autoPayMethod,
                        doctorIdFilter = doctorIdFilter
                    )
                }
                _ledgerHealthReport.value = report
            } catch (e: Exception) {
                emitMessage("Ledger check error: ${e.message ?: e::class.java.simpleName}")
            } finally {
                _isScanningLedger.value = false
            }
        }
    }

    fun fixLedgerItems(
        requests: List<LedgerFixRequest>,
        doctorIdFilter: String? = null,
        onDone: (LedgerFixResult) -> Unit = {},
        onError: (String) -> Unit = { emitMessage(it) }
    ) {
        if (_isFixingLedger.value || requests.isEmpty()) return
        viewModelScope.launch {
            _isFixingLedger.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    val safetyCsv = csvManager.exportToCsv()
                    AutoBackupWorker.writeSafetyBackupFile(app, safetyCsv)
                    repository.fixLedgerItemsAtomic(requests, doctorIdFilter)
                }
                val (allDocs, allEntries, allPayments, allBalances, lockedKeys, autoPayMethod) = withContext(Dispatchers.IO) {
                    val d = repository.doctorsFlow.first()
                    val e = repository.entriesFlow.first()
                    val p = repository.paymentsFlow.first()
                    val b = repository.doctorBalancesFlow.first()
                    val l = repository.lockedMonthsFlow.first().mapTo(HashSet()) { it.monthKey }
                    val s = repository.getSettings()
                    LedgerScanInputs(d, e, p, b, l, s.autoPayMethod)
                }
                _ledgerHealthReport.value = withContext(Dispatchers.Default) {
                    PatientLedgerPlanner.scanLedgerHealth(
                        doctors = allDocs,
                        allEntries = allEntries,
                        allPayments = allPayments,
                        balances = allBalances,
                        lockedMonthKeys = lockedKeys,
                        preferredAutoPayMethod = autoPayMethod,
                        doctorIdFilter = doctorIdFilter
                    )
                }
                val statusLabel = MoneyUtils.formatPendingOrOverpaid(result.updatedPendingPaise, compact = true)
                emitMessage("${result.fixedCount} item(s) fixed • $statusLabel")
                onDone(result)
            } catch (e: MonthLockedException) {
                onError("Month ${e.monthKey} is locked and cannot be modified.")
            } catch (e: Exception) {
                onError("Ledger fix failed: ${e.message ?: e::class.java.simpleName}")
            } finally {
                _isFixingLedger.value = false
            }
        }
    }

    private data class LedgerScanInputs(
        val doctors: List<DoctorEntity>,
        val entries: List<PatientEntryWithDetails>,
        val payments: List<PaymentEntity>,
        val balances: List<DoctorBalanceSummary>,
        val lockedKeys: Set<String>,
        val autoPayMethod: PaymentMethod
    )

    fun generateDoctorStatementPdf(
        doctorId: String,
        fromDate: String,
        toDate: String,
        onPdfReady: (File) -> Unit
    ) {
        viewModelScope.launch {
            _isGeneratingPdf.value = true
            try {
                val file = withContext(Dispatchers.IO) {
                    val doctor = doctors.value.firstOrNull { it.id == doctorId }
                        ?: throw IllegalArgumentException("Doctor not found")
                    val docEntries = entries.value.filter {
                        it.entry.doctorId == doctorId &&
                            it.entry.entryDate >= fromDate &&
                            it.entry.entryDate <= toDate
                    }
                    val allDocEntries = entries.value.filter { it.entry.doctorId == doctorId }
                    val docPayments = payments.value.filter {
                        it.doctorId == doctorId &&
                            it.paymentDate >= fromDate &&
                            it.paymentDate <= toDate
                    }
                    val allDocPayments = payments.value.filter { it.doctorId == doctorId }

                    val totalTests = docEntries.sumOf { it.tests.size }
                    val totalBilled = docEntries.sumOf { it.entry.finalCollectedPaise }
                    val totalComm = docEntries.sumOf { it.entry.totalCommissionPaise }
                    val periodPaid = docPayments.sumOf { it.amountPaise }
                    val cls = PatientLedgerPlanner.classifyAutoPayments(allDocPayments)
                    val breakdown = PatientLedgerPlanner.computeDoctorPendingBreakdown(
                        openingBalancePaise = doctor.openingBalancePaise,
                        docEntries = allDocEntries.map { it.entry },
                        docPayments = allDocPayments
                    )
                    val allTimeComm = breakdown.totalEntriesCommissionPaise
                    val allTimePaid = breakdown.totalPaidAllModesPaise
                    val allTimeReversals = allDocPayments
                        .filter { !cls.isAutoRelated(it) && (it.isReversal || it.source == PaymentSource.REVERSAL_UNDO) }
                        .sumOf { it.amountPaise }
                    val totalPending = breakdown.pendingPaise

                    val entriesById = allDocEntries.associateBy { it.entry.id }
                    val autoIds = PatientLedgerPlanner.collectEntryAutoPaymentIds(allDocPayments)
                    val paymentReportRows = docPayments
                        .sortedWith(compareBy<PaymentEntity> { it.paymentDate }.thenBy { it.createdAt })
                        .map { p -> DoctorCommissionCalculator.toPaymentReportRow(p, doctor.name, entriesById, autoIds) }

                    val summary = DoctorStatementPdfGenerator.StatementSummary(
                        doctor = doctor,
                        periodLabel = "$fromDate to $toDate",
                        entries = docEntries,
                        totalTests = totalTests,
                        totalBilledPaise = totalBilled,
                        totalCommissionPaise = totalComm,
                        totalPaidPaise = periodPaid,
                        pendingPaise = totalPending,
                        accountSummary = AccountSummaryData(
                            openingBalancePaise = doctor.openingBalancePaise,
                            allTimeCommissionPaise = allTimeComm,
                            allTimePaidNetPaise = allTimePaid,
                            allTimeReversalsPaise = allTimeReversals,
                            overallPendingPaise = totalPending
                        ),
                        paymentsInRange = paymentReportRows
                    )
                    DoctorStatementPdfGenerator.generateDoctorStatementPdf(app, summary)
                }
                onPdfReady(file)
            } catch (e: Exception) {
                emitMessage("PDF error: ${e.message}")
            } finally {
                _isGeneratingPdf.value = false
            }
        }
    }

    suspend fun loadAllDoctorsEntriesInRange(
        fromDate: String,
        toDate: String
    ): List<PatientEntryWithDetails> = repository.getEntriesForAllDoctorsInRange(fromDate, toDate)

    fun generateDoctorCommissionPdf(
        report: DoctorCommissionReport,
        groupByDoctor: Boolean = false,
        onPdfReady: (File) -> Unit
    ) {
        viewModelScope.launch {
            _isGeneratingPdf.value = true
            try {
                val file = withContext(Dispatchers.IO) {
                    DoctorStatementPdfGenerator.generateDoctorCommissionPdf(app, report, groupByDoctor)
                }
                onPdfReady(file)
            } catch (e: Exception) {
                val msg = "PDF error: ${e.message ?: "Unable to generate PDF"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingPdf.value = false
            }
        }
    }

    fun setPendingCommissionReport(report: DoctorCommissionReport, groupByDoctor: Boolean = false) {
        pendingCommissionReport = report to groupByDoctor
    }

    fun consumePendingCommissionReport(): Pair<DoctorCommissionReport, Boolean>? =
        pendingCommissionReport.also { pendingCommissionReport = null }

    fun suggestedDoctorCommissionFileName(
        report: DoctorCommissionReport,
        extension: String,
        groupByDoctor: Boolean = false
    ): String {
        val safeDoc = if (report.isAllDoctors) {
            if (groupByDoctor) "AllDoctors_Grouped" else "AllDoctors"
        } else {
            report.doctor.name.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "Doctor" }.take(20)
        }
        return "Commission_${safeDoc}_${report.fromDate}_to_${report.toDate}.$extension"
    }

    fun saveDoctorCommissionPdfToUri(
        uri: Uri?,
        report: DoctorCommissionReport?,
        groupByDoctor: Boolean = false
    ) {
        if (uri == null) return
        if (report == null) {
            val msg = "Save failed: No commission report available"
            emitMessage(msg)
            Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            return
        }
        viewModelScope.launch {
            _isGeneratingPdf.value = true
            try {
                withContext(Dispatchers.IO) {
                    val tempPdf = DoctorStatementPdfGenerator.generateDoctorCommissionPdf(app, report, groupByDoctor)
                    try {
                        val stream = app.contentResolver.openOutputStream(uri, "w")
                            ?: throw IllegalStateException("Cannot open destination file")
                        stream.use { out ->
                            tempPdf.inputStream().use { input ->
                                input.copyTo(out)
                            }
                            out.flush()
                        }
                    } finally {
                        runCatching { tempPdf.delete() }
                    }
                }
                emitMessage("Saved")
                Toast.makeText(app, "Saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                val msg = "Save failed: ${e.message ?: "Write error"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingPdf.value = false
            }
        }
    }

    fun saveDoctorCommissionPdfToDownloads(
        report: DoctorCommissionReport,
        groupByDoctor: Boolean = false
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            emitMessage("Save failed: MediaStore Downloads requires Android 10+")
            return
        }
        viewModelScope.launch {
            _isGeneratingPdf.value = true
            try {
                val savedUri = withContext(Dispatchers.IO) {
                    val tempPdf = DoctorStatementPdfGenerator.generateDoctorCommissionPdf(app, report, groupByDoctor)
                    val bytes = try {
                        tempPdf.readBytes()
                    } finally {
                        runCatching { tempPdf.delete() }
                    }
                    if (bytes.isEmpty()) {
                        throw IllegalStateException("Generated PDF was empty")
                    }
                    saveBytesToDownloadsFolder(
                        displayName = suggestedDoctorCommissionFileName(report, "pdf", groupByDoctor),
                        mimeType = "application/pdf",
                        bytes = bytes
                    )
                }
                _actionEvents.emit(
                    SnackbarActionEvent(
                        message = "Saved to Downloads/MedicoCommission",
                        actionLabel = "Open",
                        openUri = savedUri,
                        mimeType = "application/pdf"
                    )
                )
            } catch (e: Exception) {
                val msg = "Save failed: ${e.message ?: "Downloads write error"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingPdf.value = false
            }
        }
    }

    fun prepareDoctorCommissionCsvForShare(
        report: DoctorCommissionReport,
        groupByDoctor: Boolean = false,
        onCsvReady: (File) -> Unit
    ) {
        viewModelScope.launch {
            _isGeneratingCsv.value = true
            try {
                val file = withContext(Dispatchers.IO) {
                    val csv = CsvBackupManager.exportDoctorCommissionCsv(report, groupByDoctor)
                    val dir = File(app.cacheDir, "exports").apply { mkdirs() }
                    val safeDocName = if (report.isAllDoctors) {
                        if (groupByDoctor) "AllDoctors_Grouped" else "AllDoctors"
                    } else {
                        report.doctor.name.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "Doctor" }.take(24)
                    }
                    val f = File(dir, "Doctor_Commission_${safeDocName}_${System.currentTimeMillis()}.csv")
                    f.writeText(csv, Charsets.UTF_8)
                    f
                }
                onCsvReady(file)
            } catch (e: Exception) {
                val msg = "CSV error: ${e.message ?: "Unable to generate CSV"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingCsv.value = false
            }
        }
    }

    fun saveDoctorCommissionCsvToUri(
        uri: Uri?,
        report: DoctorCommissionReport?,
        groupByDoctor: Boolean = false
    ) {
        if (uri == null) return
        if (report == null) {
            val msg = "Save failed: No commission report available"
            emitMessage(msg)
            Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            return
        }
        viewModelScope.launch {
            _isGeneratingCsv.value = true
            try {
                withContext(Dispatchers.IO) {
                    val bytes = CsvBackupManager.exportDoctorCommissionCsv(report, groupByDoctor).toByteArray(Charsets.UTF_8)
                    val stream = app.contentResolver.openOutputStream(uri, "w")
                        ?: throw IllegalStateException("Cannot open destination file")
                    stream.use { out ->
                        out.write(bytes)
                        out.flush()
                    }
                }
                emitMessage("Saved")
                Toast.makeText(app, "Saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                val msg = "Save failed: ${e.message ?: "Write error"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingCsv.value = false
            }
        }
    }

    fun saveDoctorCommissionCsvToDownloads(
        report: DoctorCommissionReport,
        groupByDoctor: Boolean = false
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            emitMessage("Save failed: MediaStore Downloads requires Android 10+")
            return
        }
        viewModelScope.launch {
            _isGeneratingCsv.value = true
            try {
                val savedUri = withContext(Dispatchers.IO) {
                    val bytes = CsvBackupManager.exportDoctorCommissionCsv(report, groupByDoctor).toByteArray(Charsets.UTF_8)
                    saveBytesToDownloadsFolder(
                        displayName = suggestedDoctorCommissionFileName(report, "csv", groupByDoctor),
                        mimeType = "text/csv",
                        bytes = bytes
                    )
                }
                _actionEvents.emit(
                    SnackbarActionEvent(
                        message = "Saved to Downloads/MedicoCommission",
                        actionLabel = "Open",
                        openUri = savedUri,
                        mimeType = "text/csv"
                    )
                )
            } catch (e: Exception) {
                val msg = "Save failed: ${e.message ?: "Downloads write error"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingCsv.value = false
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveBytesToDownloadsFolder(
        displayName: String,
        mimeType: String,
        bytes: ByteArray
    ): Uri {
        val resolver = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MedicoCommission")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Unable to create Downloads entry")
        try {
            val stream = resolver.openOutputStream(itemUri, "w")
                ?: throw IllegalStateException("Cannot open Downloads output stream")
            stream.use { out ->
                out.write(bytes)
                out.flush()
            }
            val completed = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(itemUri, completed, null, null)
            return itemUri
        } catch (e: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw e
        }
    }

    fun setPendingAllDoctorsReport(report: AllDoctorsCommissionReport, detailed: Boolean) {
        pendingAllDoctorsReport = report to detailed
    }

    fun consumePendingAllDoctorsReport(): Pair<AllDoctorsCommissionReport, Boolean>? =
        pendingAllDoctorsReport.also { pendingAllDoctorsReport = null }

    fun suggestedAllDoctorsCommissionFileName(
        report: AllDoctorsCommissionReport,
        extension: String,
        detailed: Boolean = false
    ): String {
        val kind = if (extension == "pdf" && detailed) "Detailed" else "Summary"
        return "AllDoctors_${kind}_${report.fromDate}_to_${report.toDate}.$extension"
    }

    fun generateAllDoctorsPdf(
        report: AllDoctorsCommissionReport,
        detailed: Boolean,
        onPdfReady: (File) -> Unit
    ) {
        viewModelScope.launch {
            _isGeneratingPdf.value = true
            try {
                val file = withContext(Dispatchers.IO) {
                    if (detailed) {
                        AllDoctorsPdfGenerator.generateAllDoctorsDetailedPdf(app, report)
                    } else {
                        AllDoctorsPdfGenerator.generateAllDoctorsSummaryPdf(app, report)
                    }
                }
                onPdfReady(file)
            } catch (e: Exception) {
                val msg = "PDF error: ${e.message ?: "Unable to generate PDF"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingPdf.value = false
            }
        }
    }

    fun saveAllDoctorsPdfToUri(uri: Uri?, report: AllDoctorsCommissionReport?, detailed: Boolean) {
        if (uri == null) return
        if (report == null) {
            val msg = "Save failed: No All Doctors report available"
            emitMessage(msg)
            Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            return
        }
        viewModelScope.launch {
            _isGeneratingPdf.value = true
            try {
                withContext(Dispatchers.IO) {
                    val tempPdf = if (detailed) {
                        AllDoctorsPdfGenerator.generateAllDoctorsDetailedPdf(app, report)
                    } else {
                        AllDoctorsPdfGenerator.generateAllDoctorsSummaryPdf(app, report)
                    }
                    try {
                        val stream = app.contentResolver.openOutputStream(uri, "w")
                            ?: throw IllegalStateException("Cannot open destination file")
                        stream.use { out ->
                            tempPdf.inputStream().use { input ->
                                input.copyTo(out)
                            }
                            out.flush()
                        }
                    } finally {
                        runCatching { tempPdf.delete() }
                    }
                }
                emitMessage("Saved")
                Toast.makeText(app, "Saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                val msg = "Save failed: ${e.message ?: "Write error"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingPdf.value = false
            }
        }
    }

    fun saveAllDoctorsPdfToDownloads(report: AllDoctorsCommissionReport, detailed: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            emitMessage("Save failed: MediaStore Downloads requires Android 10+")
            return
        }
        viewModelScope.launch {
            _isGeneratingPdf.value = true
            try {
                val savedUri = withContext(Dispatchers.IO) {
                    val tempPdf = if (detailed) {
                        AllDoctorsPdfGenerator.generateAllDoctorsDetailedPdf(app, report)
                    } else {
                        AllDoctorsPdfGenerator.generateAllDoctorsSummaryPdf(app, report)
                    }
                    val bytes = try {
                        tempPdf.readBytes()
                    } finally {
                        runCatching { tempPdf.delete() }
                    }
                    if (bytes.isEmpty()) {
                        throw IllegalStateException("Generated PDF was empty")
                    }
                    saveBytesToDownloadsFolder(
                        displayName = suggestedAllDoctorsCommissionFileName(report, "pdf", detailed),
                        mimeType = "application/pdf",
                        bytes = bytes
                    )
                }
                _actionEvents.emit(
                    SnackbarActionEvent(
                        message = "Saved to Downloads/MedicoCommission",
                        actionLabel = "Open",
                        openUri = savedUri,
                        mimeType = "application/pdf"
                    )
                )
            } catch (e: Exception) {
                val msg = "Save failed: ${e.message ?: "Downloads write error"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingPdf.value = false
            }
        }
    }

    fun prepareAllDoctorsCsvForShare(
        report: AllDoctorsCommissionReport,
        onCsvReady: (File) -> Unit
    ) {
        viewModelScope.launch {
            _isGeneratingCsv.value = true
            try {
                val file = withContext(Dispatchers.IO) {
                    val csv = CsvBackupManager.exportAllDoctorsCommissionCsv(report)
                    val dir = File(app.cacheDir, "exports").apply { mkdirs() }
                    val f = File(dir, "AllDoctors_Commission_${System.currentTimeMillis()}.csv")
                    f.writeText(csv, Charsets.UTF_8)
                    f
                }
                onCsvReady(file)
            } catch (e: Exception) {
                val msg = "CSV error: ${e.message ?: "Unable to generate CSV"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingCsv.value = false
            }
        }
    }

    fun saveAllDoctorsCsvToUri(uri: Uri?, report: AllDoctorsCommissionReport?) {
        if (uri == null) return
        if (report == null) {
            val msg = "Save failed: No All Doctors report available"
            emitMessage(msg)
            Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            return
        }
        viewModelScope.launch {
            _isGeneratingCsv.value = true
            try {
                withContext(Dispatchers.IO) {
                    val bytes = CsvBackupManager.exportAllDoctorsCommissionCsv(report).toByteArray(Charsets.UTF_8)
                    val stream = app.contentResolver.openOutputStream(uri, "w")
                        ?: throw IllegalStateException("Cannot open destination file")
                    stream.use { out ->
                        out.write(bytes)
                        out.flush()
                    }
                }
                emitMessage("Saved")
                Toast.makeText(app, "Saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                val msg = "Save failed: ${e.message ?: "Write error"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingCsv.value = false
            }
        }
    }

    fun saveAllDoctorsCsvToDownloads(report: AllDoctorsCommissionReport) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            emitMessage("Save failed: MediaStore Downloads requires Android 10+")
            return
        }
        viewModelScope.launch {
            _isGeneratingCsv.value = true
            try {
                val savedUri = withContext(Dispatchers.IO) {
                    val bytes = CsvBackupManager.exportAllDoctorsCommissionCsv(report).toByteArray(Charsets.UTF_8)
                    saveBytesToDownloadsFolder(
                        displayName = suggestedAllDoctorsCommissionFileName(report, "csv"),
                        mimeType = "text/csv",
                        bytes = bytes
                    )
                }
                _actionEvents.emit(
                    SnackbarActionEvent(
                        message = "Saved to Downloads/MedicoCommission",
                        actionLabel = "Open",
                        openUri = savedUri,
                        mimeType = "text/csv"
                    )
                )
            } catch (e: Exception) {
                val msg = "Save failed: ${e.message ?: "Downloads write error"}"
                emitMessage(msg)
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
            } finally {
                _isGeneratingCsv.value = false
            }
        }
    }

    fun generateGenericReportPdf(
        spec: ReportPdfGenerator.ReportPdfSpec,
        onPdfReady: (File) -> Unit
    ) {
        viewModelScope.launch {
            _isGeneratingPdf.value = true
            try {
                val file = withContext(Dispatchers.IO) {
                    ReportPdfGenerator.generateReportPdf(app, spec)
                }
                onPdfReady(file)
            } catch (e: Exception) {
                emitMessage("PDF error: ${e.message}")
            } finally {
                _isGeneratingPdf.value = false
            }
        }
    }

    fun recentMonthKeys(): List<String> {
        val fromEntries = entries.value.map { DateUtils.monthKeyOf(it.entry.entryDate) }
        val fromPayments = payments.value.map { DateUtils.monthKeyOf(it.paymentDate) }
        val fromLocked = lockedMonths.value.map { it.monthKey }
        val current = YearMonth.now()
        val rolling = (0..11).map { current.minusMonths(it.toLong()).toString() }
        return (rolling + fromEntries + fromPayments + fromLocked).distinct().sortedDescending()
    }

    // ---- Scan Register Pages Workflow ----

    private fun differentPersonKeysSet(pairs: List<DifferentPersonPair>): Set<String> =
        pairs.mapTo(HashSet()) { it.pairKey }

    private fun rematchScanRows(
        rows: List<MergedPatientEntry>,
        entryDate: String,
        mergeStepState: ScanMergeStepState = _scanState.value.mergeStepState,
        matchMode: ScanMatchMode = _scanState.value.matchMode,
        differentPersonKeys: Set<String> = differentPersonKeysSet(_scanState.value.differentPersonPairs)
    ): List<MergedPatientEntry> {
        val lockedKeys = lockedMonths.value.map { it.monthKey }.toSet()
        val applyDefault = mergeStepState == ScanMergeStepState.MERGED
        return ExistingEntryMatcher.matchReviewRows(
            reviewEntries = rows,
            existingEntries = entries.value,
            entryDate = entryDate,
            lockedMonths = lockedKeys,
            autoMergeEnabled = preferences.value.autoMergeSamePatient,
            applyDefaultAction = applyDefault,
            matchMode = matchMode,
            differentPersonKeys = differentPersonKeys
        )
    }

    private fun computeProposals(
        reviewRows: List<MergedPatientEntry>,
        entryDate: String,
        matchMode: ScanMatchMode = _scanState.value.matchMode,
        differentPersonKeys: Set<String> = differentPersonKeysSet(_scanState.value.differentPersonPairs)
    ): List<ProposedMergeCard> {
        if (reviewRows.isEmpty()) return emptyList()
        val lockedKeys = lockedMonths.value.map { it.monthKey }.toSet()
        return ScanMergePlanner.buildProposedMerges(
            reviewEntries = reviewRows,
            existingEntries = entries.value,
            entryDate = entryDate,
            lockedMonths = lockedKeys,
            matchMode = matchMode,
            differentPersonKeys = differentPersonKeys,
            doctors = doctors.value.ifEmpty { activeDoctors.value },
            doctorTestRates = doctorTestRates.value,
            commissionSettings = commissionSettings.value
        )
    }

    private fun computePreviewCounts(
        preMergeRows: List<MergedPatientEntry>,
        proposedMerges: List<ProposedMergeCard>
    ): ScanMergePreviewCounts {
        if (preMergeRows.isEmpty()) return ScanMergePreviewCounts()
        return ScanMergePlanner.buildPreviewCounts(
            preMergeEntries = preMergeRows,
            proposedMerges = proposedMerges
        )
    }

    fun setScanEntryDate(dateIso: String) {
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val matched = if (state.reviewEntries.isNotEmpty()) {
                rematchScanRows(state.reviewEntries, dateIso, state.mergeStepState, state.matchMode, diffKeys)
            } else {
                state.reviewEntries
            }
            val matchedPre = if (state.preMergeEntries.isNotEmpty()) {
                if (state.mergeStepState == ScanMergeStepState.MERGED) {
                    rematchScanRows(state.preMergeEntries, dateIso, ScanMergeStepState.AWAITING_CHOICE, state.matchMode, diffKeys)
                } else {
                    matched
                }
            } else {
                emptyList()
            }
            val proposals = computeProposals(matched, dateIso, state.matchMode, diffKeys)
            state.copy(
                entryDate = dateIso,
                reviewEntries = matched,
                preMergeEntries = matchedPre,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(matchedPre.ifEmpty { matched }, proposals),
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun setScanDateValid(valid: Boolean) {
        _scanState.update { it.copy(isDateValid = valid) }
    }

    fun setScanPayCommissionNow(enabled: Boolean) {
        _scanState.update { it.copy(payCommissionNow = enabled, payCheckboxTouched = true) }
        persistScanDraft()
    }

    fun dismissDuplicatePhotoWarning() {
        _scanState.update { it.copy(duplicatePhotoWarning = null) }
    }

    fun prepareCameraCapture(pageType: RegisterPageType): Uri? {
        markIgnoreNextLock()
        return try {
            val dir = File(app.cacheDir, "scan").apply { mkdirs() }
            val photoFile = File(dir, "register_${UUID.randomUUID()}.jpg")
            val uri = FileProvider.getUriForFile(app, "${BuildConfig.APPLICATION_ID}.fileprovider", photoFile)
            savedStateHandle[KEY_SCAN_PENDING_CAMERA_URI] = uri.toString()
            savedStateHandle[KEY_SCAN_PENDING_CAMERA_TYPE] = pageType.name
            uri
        } catch (e: Exception) {
            savedStateHandle.remove<String>(KEY_SCAN_PENDING_CAMERA_URI)
            savedStateHandle.remove<String>(KEY_SCAN_PENDING_CAMERA_TYPE)
            emitMessage("Unable to open camera output file: ${e.message ?: e::class.java.simpleName}")
            null
        }
    }

    fun onCameraCaptureResult(success: Boolean) {
        val uriString = savedStateHandle.remove<String>(KEY_SCAN_PENDING_CAMERA_URI)
        val pageTypeName = savedStateHandle.remove<String>(KEY_SCAN_PENDING_CAMERA_TYPE)
        if (uriString.isNullOrBlank()) return
        if (success) {
            val pageType = pageTypeName?.let {
                runCatching { RegisterPageType.valueOf(it) }.getOrNull()
            } ?: RegisterPageType.USG
            addScanPhotos(pageType, listOf(Uri.parse(uriString)))
        } else {
            // Cancelled: delete unused empty temp file silently
            deleteTempScanUriIfOwned(uriString)
        }
    }

    fun prepareGalleryPick(pageType: RegisterPageType) {
        markIgnoreNextLock()
        savedStateHandle[KEY_SCAN_PENDING_GALLERY_TYPE] = pageType.name
    }

    fun onGalleryPickResult(uris: List<Uri>) {
        val pageTypeName = savedStateHandle.remove<String>(KEY_SCAN_PENDING_GALLERY_TYPE)
        if (uris.isEmpty()) return
        val pageType = pageTypeName?.let {
            runCatching { RegisterPageType.valueOf(it) }.getOrNull()
        } ?: RegisterPageType.USG
        uris.forEach { uri ->
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        addScanPhotos(pageType, uris)
    }

    fun addScanPhotos(pageType: RegisterPageType, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val existingUriStrings = _scanState.value.allPages.mapTo(HashSet()) { it.uriString }
        val uniqueUris = mutableListOf<Uri>()
        var foundDup = false
        for (uri in uris) {
            val s = uri.toString()
            if (existingUriStrings.add(s)) {
                uniqueUris.add(uri)
            } else {
                foundDup = true
            }
        }
        if (foundDup) {
            _scanState.update { it.copy(duplicatePhotoWarning = "This photo is already added") }
            emitMessage("This photo is already added")
        }
        if (uniqueUris.isEmpty()) return

        val added = uniqueUris.map { uri ->
            RegisterPagePhoto(
                id = UUID.randomUUID().toString(),
                uriString = uri.toString(),
                pageType = pageType
            )
        }
        _scanState.update { state ->
            when (pageType) {
                RegisterPageType.USG -> state.copy(
                    usgPages = state.usgPages + added,
                    savedSummary = null,
                    saveError = null,
                    duplicatePhotoWarning = if (foundDup) "This photo is already added" else null
                )
                RegisterPageType.PATHOLOGY -> state.copy(
                    pathologyPages = state.pathologyPages + added,
                    savedSummary = null,
                    saveError = null,
                    duplicatePhotoWarning = if (foundDup) "This photo is already added" else null
                )
            }
        }
        persistScanUrisToSavedState()
        viewModelScope.launch {
            for (photo in added) {
                val parsedUri = Uri.parse(photo.uriString)
                val computedHash = withContext(Dispatchers.IO) {
                    RegisterImageUtils.computeDownscaledImageHash(app, parsedUri)
                }
                val shouldSplit = withContext(Dispatchers.IO) {
                    GeminiRegisterScanner.detectDefaultSplitPage(context = app, uri = parsedUri)
                }
                var duplicateRemoved = false
                _scanState.update { state ->
                    val otherHashExists = computedHash != null && state.allPages.any {
                        it.id != photo.id && it.imageHash != null && it.imageHash == computedHash
                    }
                    if (otherHashExists) {
                        duplicateRemoved = true
                        state.copy(
                            usgPages = state.usgPages.filterNot { it.id == photo.id },
                            pathologyPages = state.pathologyPages.filterNot { it.id == photo.id },
                            duplicatePhotoWarning = "This photo is already added"
                        )
                    } else {
                        val updater: (RegisterPagePhoto) -> RegisterPagePhoto = { p ->
                            if (p.id == photo.id) {
                                p.copy(
                                    imageHash = computedHash ?: p.imageHash,
                                    splitPage = if (shouldSplit && p.status == PageReadStatus.PENDING && !p.splitPage) true else p.splitPage
                                )
                            } else {
                                p
                            }
                        }
                        state.copy(
                            usgPages = state.usgPages.map(updater),
                            pathologyPages = state.pathologyPages.map(updater)
                        )
                    }
                }
                if (duplicateRemoved) {
                    deleteTempScanUriIfOwned(photo.uriString)
                    persistScanUrisToSavedState()
                    emitMessage("This photo is already added")
                }
            }
        }
    }

    fun toggleScanPhotoSplitPage(pageId: String) {
        _scanState.update { state ->
            val updater: (RegisterPagePhoto) -> RegisterPagePhoto = { p ->
                if (p.id == pageId) {
                    p.copy(
                        splitPage = !p.splitPage,
                        status = if (p.status == PageReadStatus.ERROR) PageReadStatus.PENDING else p.status,
                        errorMessage = null,
                        errorDetail = null,
                        rawReplyInfo = if (p.status == PageReadStatus.ERROR) null else p.rawReplyInfo
                    )
                } else {
                    p
                }
            }
            state.copy(
                usgPages = state.usgPages.map(updater),
                pathologyPages = state.pathologyPages.map(updater)
            )
        }
    }

    fun enableSplitPageAndRetry(pageId: String) {
        if (_scanState.value.isReading) return
        _scanState.update { state ->
            val updater: (RegisterPagePhoto) -> RegisterPagePhoto = { p ->
                if (p.id == pageId) {
                    p.copy(
                        splitPage = true,
                        status = PageReadStatus.PENDING,
                        errorMessage = null,
                        errorDetail = null,
                        extractedRows = emptyList(),
                        readRowCount = 0,
                        rawReplyInfo = null
                    )
                } else {
                    p
                }
            }
            state.copy(
                usgPages = state.usgPages.map(updater),
                pathologyPages = state.pathologyPages.map(updater)
            )
        }
        startReadScanPages(retryOnlyPageId = pageId)
    }

    fun setScanOfflineMode(offline: Boolean) {
        if (_scanState.value.isReading) return
        _scanState.update {
            it.copy(
                isOfflineMode = offline,
                pendingColumnSetupQueue = emptyList(),
                pendingColumnSetupRetryPageId = null,
                saveError = null
            )
        }
        viewModelScope.launch {
            settingsStore.setScanOfflineMode(offline)
        }
    }

    fun updateScanPhotoCrop(pageId: String, cropRect: NormalizedCropRect?) {
        val cleanCrop = cropRect?.sanitized()?.takeUnless { it.isFullImage }
        _scanState.update { state ->
            val updater: (RegisterPagePhoto) -> RegisterPagePhoto = { p ->
                if (p.id == pageId) {
                    p.copy(
                        cropRect = cleanCrop,
                        status = PageReadStatus.PENDING,
                        errorMessage = null,
                        errorDetail = null,
                        extractedRows = emptyList(),
                        readRowCount = 0,
                        rawReplyInfo = null,
                        isOfflineRead = false,
                        isLowConfidence = false,
                        emptyNameCount = 0
                    )
                } else {
                    p
                }
            }
            state.copy(
                usgPages = state.usgPages.map(updater),
                pathologyPages = state.pathologyPages.map(updater)
            )
        }
    }

    fun confirmFirstTimeColumnDividers(pageType: RegisterPageType, dividers: ColumnDividers) {
        viewModelScope.launch {
            settingsStore.saveScanColumnDividers(pageType, dividers)
            var shouldProceedRead = false
            var retryPageId: String? = null
            _scanState.update { state ->
                val remaining = state.pendingColumnSetupQueue.drop(1)
                if (remaining.isEmpty()) {
                    shouldProceedRead = true
                    retryPageId = state.pendingColumnSetupRetryPageId
                }
                state.copy(
                    pendingColumnSetupQueue = remaining,
                    pendingColumnSetupRetryPageId = if (remaining.isEmpty()) null else state.pendingColumnSetupRetryPageId
                )
            }
            if (shouldProceedRead) {
                startReadScanPages(retryOnlyPageId = retryPageId, skipColumnCheck = true)
            }
        }
    }

    fun dismissColumnSetupQueue() {
        _scanState.update {
            it.copy(
                pendingColumnSetupQueue = emptyList(),
                pendingColumnSetupRetryPageId = null
            )
        }
    }

    fun saveManualColumnDividers(
        pageType: RegisterPageType,
        dividers: ColumnDividers,
        reReadPageId: String? = null
    ) {
        viewModelScope.launch {
            settingsStore.saveScanColumnDividers(pageType, dividers)
            val pagesOfType = when (pageType) {
                RegisterPageType.USG -> _scanState.value.usgPages
                RegisterPageType.PATHOLOGY -> _scanState.value.pathologyPages
            }
            val hadCompletedOfType = pagesOfType.any { it.status == PageReadStatus.DONE || it.status == PageReadStatus.ERROR }
            _scanState.update { state ->
                val resetIfType: (RegisterPagePhoto) -> RegisterPagePhoto = { p ->
                    if (p.pageType == pageType && p.status != PageReadStatus.PENDING) {
                        p.copy(
                            status = PageReadStatus.PENDING,
                            errorMessage = null,
                            errorDetail = null,
                            extractedRows = emptyList(),
                            readRowCount = 0,
                            rawReplyInfo = null,
                            isOfflineRead = false,
                            isLowConfidence = false,
                            emptyNameCount = 0
                        )
                    } else {
                        p
                    }
                }
                state.copy(
                    usgPages = if (pageType == RegisterPageType.USG) state.usgPages.map(resetIfType) else state.usgPages,
                    pathologyPages = if (pageType == RegisterPageType.PATHOLOGY) state.pathologyPages.map(resetIfType) else state.pathologyPages
                )
            }
            if (!_scanState.value.isReading && (reReadPageId != null || hadCompletedOfType)) {
                startReadScanPages(retryOnlyPageId = reReadPageId, skipColumnCheck = true)
            }
        }
    }

    fun resetScanColumnDividers(pageType: RegisterPageType) {
        viewModelScope.launch {
            settingsStore.resetScanColumnDividers(pageType)
        }
    }

    fun rotateScanPhoto90(pageId: String) {
        _scanState.update { state ->
            val updater: (RegisterPagePhoto) -> RegisterPagePhoto = { p ->
                if (p.id == pageId) {
                    p.copy(
                        rotationDegrees = (p.rotationDegrees + 90) % 360,
                        cropRect = null,
                        status = PageReadStatus.PENDING,
                        errorMessage = null,
                        errorDetail = null,
                        extractedRows = emptyList(),
                        readRowCount = 0,
                        rawReplyInfo = null,
                        isOfflineRead = false,
                        isLowConfidence = false,
                        emptyNameCount = 0
                    )
                } else {
                    p
                }
            }
            state.copy(
                usgPages = state.usgPages.map(updater),
                pathologyPages = state.pathologyPages.map(updater)
            )
        }
    }

    fun removeScanPhoto(pageId: String) {
        val target = _scanState.value.allPages.firstOrNull { it.id == pageId }
        if (target != null) {
            deleteTempScanUriIfOwned(target.uriString)
        }
        _scanState.update { state ->
            state.copy(
                usgPages = state.usgPages.filterNot { it.id == pageId },
                pathologyPages = state.pathologyPages.filterNot { it.id == pageId }
            )
        }
        persistScanUrisToSavedState()
    }

    fun startReadScanPages(retryOnlyPageId: String? = null, skipColumnCheck: Boolean = false) {
        if (_scanState.value.isReading) return
        val prefs = preferences.value
        val offlineMode = _scanState.value.isOfflineMode
        val apiKey = prefs.geminiApiKey.trim()
        val model = prefs.geminiModel.trim().ifBlank { AppPreferences.DEFAULT_GEMINI_MODEL }
        val fallbackModel = prefs.geminiFallbackModel.trim()
        if (!offlineMode && apiKey.isBlank()) {
            emitMessage("Add API key in Settings")
            return
        }

        val currentAll = _scanState.value.allPages
        if (currentAll.isEmpty()) return

        val forceAll = retryOnlyPageId == null && currentAll.all { it.status == PageReadStatus.DONE }
        val targetIds: Set<String> = when {
            retryOnlyPageId != null -> setOf(retryOnlyPageId)
            forceAll -> currentAll.map { it.id }.toSet()
            else -> currentAll.filter { it.status != PageReadStatus.DONE }.map { it.id }.toSet()
        }
        if (targetIds.isEmpty()) return

        val pagesToRead = currentAll.filter { it.id in targetIds }

        if (offlineMode && !skipColumnCheck) {
            val unconfiguredTypes = pagesToRead
                .map { it.pageType }
                .distinct()
                .filter { !prefs.isColumnsConfiguredFor(it) }
            if (unconfiguredTypes.isNotEmpty()) {
                _scanState.update {
                    it.copy(
                        pendingColumnSetupQueue = unconfiguredTypes,
                        pendingColumnSetupRetryPageId = retryOnlyPageId
                    )
                }
                return
            }
        }

        scanPagesJob?.cancel()
        scanPagesJob = viewModelScope.launch {
            _scanState.update { state ->
                val resetStatus: (RegisterPagePhoto) -> RegisterPagePhoto = { p ->
                    if (p.id in targetIds) {
                        p.copy(
                            status = PageReadStatus.PENDING,
                            errorMessage = null,
                            errorDetail = null,
                            extractedRows = emptyList(),
                            readRowCount = 0,
                            rawReplyInfo = null,
                            isOfflineRead = false,
                            isLowConfidence = false,
                            emptyNameCount = 0
                        )
                    } else {
                        p
                    }
                }
                state.copy(
                    usgPages = state.usgPages.map(resetStatus),
                    pathologyPages = state.pathologyPages.map(resetStatus),
                    isReading = true,
                    readingCurrent = 0,
                    readingTotal = pagesToRead.size,
                    readingIsOffline = offlineMode,
                    readingAttemptStatus = null,
                    savedSummary = null,
                    saveError = null
                )
            }

            try {
                val latestPrefs = preferences.value
                pagesToRead.forEachIndexed { idx, page ->
                    if (idx > 0 && !offlineMode) {
                        _scanState.update { it.copy(readingAttemptStatus = null) }
                        delay(GeminiRetryPolicy.PAGE_GAP_MS)
                    }

                    _scanState.update { state ->
                        val markReading: (RegisterPagePhoto) -> RegisterPagePhoto = { p ->
                            if (p.id == page.id) {
                                p.copy(
                                    status = PageReadStatus.READING,
                                    errorMessage = null,
                                    errorDetail = null
                                )
                            } else {
                                p
                            }
                        }
                        state.copy(
                            usgPages = state.usgPages.map(markReading),
                            pathologyPages = state.pathologyPages.map(markReading),
                            readingCurrent = idx + 1,
                            readingTotal = pagesToRead.size,
                            readingIsOffline = offlineMode,
                            readingAttemptStatus = null
                        )
                    }

                    val offlineOutcome = if (offlineMode) {
                        OfflineRegisterScanner.scanPageImage(
                            context = app,
                            uri = Uri.parse(page.uriString),
                            extraRotationDegrees = page.rotationDegrees,
                            cropRect = page.cropRect,
                            dividers = latestPrefs.columnDividersFor(page.pageType)
                        )
                    } else {
                        null
                    }

                    val result = offlineOutcome?.pageResult ?: GeminiRegisterScanner.scanPageImage(
                        context = app,
                        uri = Uri.parse(page.uriString),
                        extraRotationDegrees = page.rotationDegrees,
                        splitPage = page.splitPage,
                        apiKey = apiKey,
                        model = model,
                        fallbackModel = fallbackModel,
                        onStatus = { attemptStatus ->
                            _scanState.update { it.copy(readingAttemptStatus = attemptStatus) }
                        }
                    )

                    _scanState.update { state ->
                        val activeDocs = activeDoctors.value.ifEmpty { doctors.value }
                        val activeCatalog = activeTests.value.ifEmpty { tests.value }
                        val docAliases = latestPrefs.scanDoctorAliases
                        val testAliases = latestPrefs.scanTestAliases
                        val markResult: (RegisterPagePhoto) -> RegisterPagePhoto = { p ->
                            if (p.id == page.id) {
                                if (result.isSuccess) {
                                    val rawSources = result.rows.map { rawRow ->
                                        val docMatch = RegisterMatcher.matchDoctor(
                                            rawDoctorName = rawRow.doctorName,
                                            doctors = activeDocs,
                                            doctorAliases = docAliases,
                                            isOfflineMode = offlineMode
                                        )
                                        val matchedTests = rawRow.tests.map { rawTest ->
                                            MatchedTestLine(
                                                pageType = p.pageType,
                                                rawTestName = rawTest,
                                                matchResult = RegisterMatcher.matchTest(
                                                    rawTestName = rawTest,
                                                    pageType = p.pageType,
                                                    catalogTests = activeCatalog,
                                                    testAliases = testAliases,
                                                    isOfflineMode = offlineMode
                                                )
                                            )
                                        }
                                        SourcePatientRow(
                                            pageType = p.pageType,
                                            pageIndex = idx,
                                            rawPatientName = rawRow.patientName,
                                            rawAge = rawRow.age,
                                            parsedAge = RegisterMerger.parseAgeInt(rawRow.age),
                                            rawDoctorName = rawRow.doctorName,
                                            doctorMatch = docMatch,
                                            tests = matchedTests
                                        )
                                    }
                                    val pageDedupe = RegisterMerger.dedupeRows(rawSources)
                                    val dedupedRawRows = pageDedupe.rows.map { src ->
                                        com.example.scan.GeminiRegisterRow(
                                            patientName = src.rawPatientName,
                                            age = src.rawAge,
                                            doctorName = src.rawDoctorName,
                                            tests = src.tests.map { it.rawTestName }
                                        )
                                    }
                                    val droppedPerRow = pageDedupe.rows.map { src ->
                                        pageDedupe.droppedTestNamesBySourceId[src.sourceId].orEmpty()
                                    }
                                    p.copy(
                                        status = PageReadStatus.DONE,
                                        errorMessage = null,
                                        errorDetail = null,
                                        extractedRows = dedupedRawRows,
                                        readRowCount = dedupedRawRows.size,
                                        rawReadCount = result.rows.size,
                                        duplicatesJoinedCount = pageDedupe.duplicatesJoinedCount,
                                        joinedDroppedTestNames = droppedPerRow,
                                        rawReplyInfo = result.rawReplyInfo,
                                        isOfflineRead = offlineMode,
                                        isLowConfidence = offlineOutcome?.isLowConfidence == true,
                                        emptyNameCount = offlineOutcome?.emptyNameCount ?: 0
                                    )
                                } else {
                                    p.copy(
                                        status = PageReadStatus.ERROR,
                                        errorMessage = result.errorDetail?.summary
                                            ?: result.errorMessage
                                            ?: "Scan failed",
                                        errorDetail = result.errorDetail,
                                        extractedRows = emptyList(),
                                        readRowCount = 0,
                                        rawReadCount = 0,
                                        duplicatesJoinedCount = 0,
                                        joinedDroppedTestNames = emptyList(),
                                        rawReplyInfo = result.rawReplyInfo ?: result.errorDetail?.rawReplyInfo,
                                        isOfflineRead = offlineMode,
                                        isLowConfidence = false,
                                        emptyNameCount = 0
                                    )
                                }
                            } else {
                                p
                            }
                        }
                        state.copy(
                            usgPages = state.usgPages.map(markResult),
                            pathologyPages = state.pathologyPages.map(markResult),
                            readingAttemptStatus = null
                        )
                    }
                }
                rebuildMergedReviewRows()
            } catch (_: CancellationException) {
                _scanState.update { state ->
                    val resetReading: (RegisterPagePhoto) -> RegisterPagePhoto = { p ->
                        if (p.status == PageReadStatus.READING) p.copy(status = PageReadStatus.PENDING) else p
                    }
                    state.copy(
                        usgPages = state.usgPages.map(resetReading),
                        pathologyPages = state.pathologyPages.map(resetReading),
                        isReading = false,
                        readingAttemptStatus = null
                    )
                }
                if (_scanState.value.allPages.any { it.status == PageReadStatus.DONE }) {
                    rebuildMergedReviewRows()
                }
            } finally {
                _scanState.update { it.copy(isReading = false, readingAttemptStatus = null) }
            }
        }
    }

    fun cancelScanReading() {
        scanPagesJob?.cancel()
        _scanState.update { state ->
            val resetReading: (RegisterPagePhoto) -> RegisterPagePhoto = { p ->
                if (p.status == PageReadStatus.READING) p.copy(status = PageReadStatus.PENDING) else p
            }
            state.copy(
                usgPages = state.usgPages.map(resetReading),
                pathologyPages = state.pathologyPages.map(resetReading),
                isReading = false,
                readingAttemptStatus = null
            )
        }
    }

    private fun persistScanDraft() {
        val current = _scanState.value
        val rows = current.reviewEntries
        if (rows.isEmpty()) return
        val payload = ScanDraftCodec.fromReviewEntries(
            entryDate = current.entryDate,
            payCommissionNow = current.payCommissionNow,
            entries = rows,
            preMergeEntries = current.preMergeEntries,
            mergeStepState = current.mergeStepState,
            differentPersonPairs = current.differentPersonPairs
        )
        val json = ScanDraftCodec.encodeDraft(payload)
        _scanState.update { it.copy(savedDraftRowCount = rows.size) }
        viewModelScope.launch {
            settingsStore.saveScanDraft(json)
        }
    }

    fun resumeSavedScanDraft() {
        val draft = ScanDraftCodec.decodeDraft(preferences.value.scanDraftJson)
        if (draft == null || draft.rows.isEmpty()) {
            _scanState.update { it.copy(savedDraftRowCount = 0) }
            viewModelScope.launch { settingsStore.clearScanDraft() }
            return
        }
        val docsList = doctors.value.ifEmpty { activeDoctors.value }
        val testsList = tests.value.ifEmpty { activeTests.value }
        val restored = ScanDraftCodec.toReviewEntries(draft, docsList, testsList)
        val restoredPreMerge = ScanDraftCodec.toPreMergeEntries(draft, docsList, testsList)
        val stepState = if (draft.mergeStepState != ScanMergeStepState.NONE) {
            draft.mergeStepState
        } else if (restored.any { it.canSplit }) {
            ScanMergeStepState.MERGED
        } else {
            ScanMergeStepState.SKIPPED_MERGE
        }
        val currentPrefs = preferences.value
        val combinedPairs = (currentPrefs.scanDifferentPersonPairs + draft.differentPersonPairs)
            .distinctBy { it.pairKey }
        val diffKeys = differentPersonKeysSet(combinedPairs)
        val matchMode = currentPrefs.scanMatchMode

        val matched = rematchScanRows(restored, draft.entryDate, stepState, matchMode, diffKeys)
        val effectivePreMerge = if (restoredPreMerge.isNotEmpty()) {
            if (stepState == ScanMergeStepState.MERGED) {
                rematchScanRows(restoredPreMerge, draft.entryDate, ScanMergeStepState.AWAITING_CHOICE, matchMode, diffKeys)
            } else {
                matched
            }
        } else {
            matched
        }
        val proposals = computeProposals(matched, draft.entryDate, matchMode, diffKeys)
        val syncedMatched = ScanMergePlanner.syncUnsureCrossPageFlags(
            reviewEntries = matched,
            proposals = proposals,
            isMergedPhase = stepState == ScanMergeStepState.MERGED
        )
        val counts = computePreviewCounts(effectivePreMerge, proposals)
        _scanState.update {
            it.copy(
                entryDate = draft.entryDate,
                payCommissionNow = draft.payCommissionNow,
                payCheckboxTouched = true,
                matchMode = matchMode,
                differentPersonPairs = combinedPairs,
                reviewEntries = syncedMatched,
                preMergeEntries = effectivePreMerge,
                mergeStepState = stepState,
                activeFilter = ScanReviewFilter.ALL,
                proposedMerges = proposals,
                mergePreviewCounts = counts,
                isMergePreviewOpen = false,
                lastMergeResultMessage = null,
                newMergeBannerPatientName = null,
                newMergeBannerRowCount = 0,
                selectedMergeRowIds = emptySet(),
                hasReadAtLeastOnce = true,
                savedDraftRowCount = matched.size,
                saveError = null
            )
        }
    }

    fun discardSavedScanDraft() {
        _scanState.update { it.copy(savedDraftRowCount = 0) }
        viewModelScope.launch {
            settingsStore.clearScanDraft()
        }
    }

    private fun rebuildMergedReviewRows() {
        val state = _scanState.value
        val activeDocs = activeDoctors.value.ifEmpty { doctors.value }
        val activeCatalog = activeTests.value.ifEmpty { tests.value }
        val prefsSnapshot = preferences.value
        val docAliases = prefsSnapshot.scanDoctorAliases
        val testAliases = prefsSnapshot.scanTestAliases
        val diffKeys = differentPersonKeysSet(state.differentPersonPairs)

        val useOfflineMatching = state.allPages.any { it.status == PageReadStatus.DONE && it.isOfflineRead } ||
            state.isOfflineMode

        fun convertPage(
            pages: List<RegisterPagePhoto>,
            pageType: RegisterPageType
        ): Pair<List<SourcePatientRow>, Map<String, List<String>>> {
            val sources = mutableListOf<SourcePatientRow>()
            val pageDroppedMap = mutableMapOf<String, List<String>>()
            pages.filter { it.status == PageReadStatus.DONE }.forEachIndexed { pageIdx, page ->
                val pageOffline = page.isOfflineRead || useOfflineMatching
                page.extractedRows.forEachIndexed { rowIdx, rawRow ->
                    val docMatch = RegisterMatcher.matchDoctor(
                        rawDoctorName = rawRow.doctorName,
                        doctors = activeDocs,
                        doctorAliases = docAliases,
                        isOfflineMode = pageOffline
                    )
                    val matchedTests = rawRow.tests.map { rawTest ->
                        val testMatch = RegisterMatcher.matchTest(
                            rawTestName = rawTest,
                            pageType = pageType,
                            catalogTests = activeCatalog,
                            testAliases = testAliases,
                            isOfflineMode = pageOffline
                        )
                        MatchedTestLine(
                            pageType = pageType,
                            rawTestName = rawTest,
                            matchResult = testMatch
                        )
                    }
                    val src = SourcePatientRow(
                        pageType = pageType,
                        pageIndex = pageIdx,
                        rawPatientName = rawRow.patientName,
                        rawAge = rawRow.age,
                        parsedAge = RegisterMerger.parseAgeInt(rawRow.age),
                        rawDoctorName = rawRow.doctorName,
                        doctorMatch = docMatch,
                        tests = matchedTests
                    )
                    sources.add(src)
                    val pageDropped = page.joinedDroppedTestNames.getOrNull(rowIdx).orEmpty()
                    if (pageDropped.isNotEmpty()) {
                        pageDroppedMap[src.sourceId] = pageDropped
                    }
                }
            }
            return sources to pageDroppedMap
        }

        val (rawUsgSources, usgPageDropped) = convertPage(state.usgPages, RegisterPageType.USG)
        val (rawPathSources, pathPageDropped) = convertPage(state.pathologyPages, RegisterPageType.PATHOLOGY)
        val usgDedupe = RegisterMerger.dedupeRows(rawUsgSources)
        val pathDedupe = RegisterMerger.dedupeRows(rawPathSources)
        val sameNameIds = usgDedupe.sameNameDifferentDetailsIds + pathDedupe.sameNameDifferentDetailsIds

        val preMergeRaw = (usgDedupe.rows + pathDedupe.rows).map { src ->
            val priorDropped = usgPageDropped[src.sourceId].orEmpty() +
                pathPageDropped[src.sourceId].orEmpty()
            val dedupeDropped = usgDedupe.droppedTestNamesBySourceId[src.sourceId].orEmpty() +
                pathDedupe.droppedTestNamesBySourceId[src.sourceId].orEmpty()
            val allDropped = (priorDropped + dedupeDropped).distinct()
            RegisterMerger.singleSourceToMerged(src).copy(
                sameNameCheck = src.sourceId in sameNameIds,
                removedDuplicateTestNames = allDropped
            )
        }
        val stepState = if (preMergeRaw.isEmpty()) {
            ScanMergeStepState.NONE
        } else {
            ScanMergeStepState.AWAITING_CHOICE
        }
        val matchedPreMerge = rematchScanRows(preMergeRaw, state.entryDate, stepState, state.matchMode, diffKeys)
        val proposals = computeProposals(matchedPreMerge, state.entryDate, state.matchMode, diffKeys)
        val counts = computePreviewCounts(matchedPreMerge, proposals)

        _scanState.update {
            it.copy(
                reviewEntries = matchedPreMerge,
                preMergeEntries = matchedPreMerge,
                mergeStepState = stepState,
                activeFilter = ScanReviewFilter.ALL,
                proposedMerges = proposals,
                mergePreviewCounts = counts,
                isMergePreviewOpen = false,
                lastMergeResultMessage = null,
                newMergeBannerPatientName = null,
                newMergeBannerRowCount = 0,
                selectedMergeRowIds = emptySet(),
                hasReadAtLeastOnce = true
            )
        }
        persistScanDraft()
    }

    fun openMergePreview() {
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val proposals = computeProposals(state.reviewEntries, state.entryDate, state.matchMode, diffKeys)
            state.copy(
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(state.preMergeEntries.ifEmpty { state.reviewEntries }, proposals),
                isMergePreviewOpen = true,
                previewDroppedCardNotices = emptyList(),
                previewSnackbar = null
            )
        }
    }

    fun closeMergePreview() {
        _scanState.update {
            it.copy(
                isMergePreviewOpen = false,
                previewDroppedCardNotices = emptyList(),
                previewSnackbar = null
            )
        }
    }

    fun dismissPreviewSnackbar() {
        _scanState.update { it.copy(previewSnackbar = null) }
    }

    fun undoPreviewSnackbar() {
        val action = _scanState.value.previewSnackbar?.undoAction ?: return
        when (action) {
            is PreviewUndoAction.RestoreRemovedTest -> {
                restoreRemovedTest(action.entryId, action.removedId)
            }
            is PreviewUndoAction.RemoveAddedTests -> {
                undoAddedTestsInMergePreview(action.addedRefs)
            }
        }
    }

    private fun preserveProposalCheckedState(
        oldProposals: List<ProposedMergeCard>,
        newProposals: List<ProposedMergeCard>
    ): List<ProposedMergeCard> {
        val checkedById = oldProposals.associate { it.proposalId to it.isChecked }
        return newProposals.map { card ->
            if (card.isMonthLocked) {
                card.copy(isChecked = false)
            } else {
                checkedById[card.proposalId]?.let { was -> card.copy(isChecked = was) } ?: card
            }
        }
    }

    private fun buildRemovedItemsForNotice(
        primary: MergedPatientEntry?,
        secondary: MergedPatientEntry?
    ): List<ProposedMergeTestItem> = buildList {
        primary?.removedTests?.forEach { rem ->
            add(
                ProposedMergeTestItem(
                    lineId = rem.line.lineId,
                    sourceEntryId = primary.id,
                    side = PreviewTestSide.LEFT,
                    pageType = rem.line.pageType,
                    testName = (rem.line.matchedTest?.name ?: rem.line.rawTestName).ifBlank { "Test" },
                    pricePaise = rem.line.entryPricePaise,
                    isRemoved = true,
                    removedId = rem.removedId
                )
            )
        }
        secondary?.removedTests?.forEach { rem ->
            add(
                ProposedMergeTestItem(
                    lineId = rem.line.lineId,
                    sourceEntryId = secondary.id,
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

    private fun refreshDroppedCardNotices(
        state: ScanRegisterUiState,
        newProposals: List<ProposedMergeCard>,
        entriesById: Map<String, MergedPatientEntry>,
        affectedEntryIds: Set<String>
    ): List<PreviewDroppedCardNotice> {
        if (!state.isMergePreviewOpen) return emptyList()
        val activeIds = newProposals.mapTo(HashSet()) { it.proposalId }
        val keptExisting = state.previewDroppedCardNotices.mapNotNull { notice ->
            if (notice.proposalId in activeIds) return@mapNotNull null
            val p = entriesById[notice.primaryEntryId] ?: return@mapNotNull null
            val s = notice.secondaryEntryId?.let { entriesById[it] }
            if (notice.type == ProposedMergeType.ACROSS_PAGES && s == null) return@mapNotNull null
            notice.copy(removedItems = buildRemovedItemsForNotice(p, s))
        }
        val keptIds = keptExisting.mapTo(HashSet()) { it.proposalId }
        val newlyDropped = state.proposedMerges.mapNotNull { card ->
            if (card.proposalId in activeIds || card.proposalId in keptIds) return@mapNotNull null
            val touched = card.primaryEntryId in affectedEntryIds ||
                (card.secondaryEntryId != null && card.secondaryEntryId in affectedEntryIds)
            if (!touched) return@mapNotNull null
            val p = entriesById[card.primaryEntryId] ?: return@mapNotNull null
            val s = card.secondaryEntryId?.let { entriesById[it] }
            if (card.type == ProposedMergeType.ACROSS_PAGES && s == null) return@mapNotNull null
            PreviewDroppedCardNotice(
                proposalId = card.proposalId,
                title = card.leftName.ifBlank { card.rightName }.ifBlank { "Patient" },
                type = card.type,
                primaryEntryId = card.primaryEntryId,
                secondaryEntryId = card.secondaryEntryId,
                targetExistingEntryId = card.targetExistingEntryId,
                targetSerialNo = card.targetSerialNo,
                removedItems = buildRemovedItemsForNotice(p, s)
            )
        }
        return keptExisting + newlyDropped
    }

    fun removeTestInMergePreview(sourceEntryId: String, lineId: String) {
        var didChange = false
        _scanState.update { state ->
            val target = state.reviewEntries.firstOrNull { it.id == sourceEntryId } ?: return@update state
            val removedPair = ScanMergePlanner.removeTestFromEntry(target, lineId) ?: return@update state
            didChange = true
            val (updatedEntry, record) = removedPair
            val revalidatedEntry = revalidateScannedEntryCommissions(updatedEntry)
            val updatedReview = state.reviewEntries.map { if (it.id == sourceEntryId) revalidatedEntry else it }
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val rematched = rematchScanRows(updatedReview, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
            val rawProposals = computeProposals(rematched, state.entryDate, state.matchMode, diffKeys)
            val proposals = preserveProposalCheckedState(state.proposedMerges, rawProposals)
            val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                reviewEntries = rematched,
                proposals = proposals,
                isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
            )
            val nextPreMerge = if (state.mergeStepState == ScanMergeStepState.MERGED && state.preMergeEntries.isNotEmpty()) {
                var syncedOne = false
                state.preMergeEntries.map { pm ->
                    if (!syncedOne && (pm.id == sourceEntryId ||
                            (record.sourceRowId != null && pm.sourceRows.any { it.sourceId == record.sourceRowId }) ||
                            pm.tests.any { it.lineId == lineId })
                    ) {
                        val pmRes = ScanMergePlanner.removeTestFromEntry(
                            entry = pm,
                            lineId = lineId,
                            removedIdOverride = record.removedId,
                            fallbackIdentityLine = record.line
                        )
                        if (pmRes != null) {
                            syncedOne = true
                            revalidateScannedEntryCommissions(pmRes.first)
                        } else pm
                    } else pm
                }
            } else {
                synced
            }
            val entriesById = synced.associateBy { it.id }
            state.copy(
                reviewEntries = synced,
                preMergeEntries = nextPreMerge,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(nextPreMerge.ifEmpty { synced }, proposals),
                previewDroppedCardNotices = refreshDroppedCardNotices(state, proposals, entriesById, setOf(sourceEntryId)),
                previewSnackbar = if (state.isMergePreviewOpen) {
                    PreviewUndoSnackbar(
                        message = "Test removed from scan row",
                        undoAction = PreviewUndoAction.RestoreRemovedTest(sourceEntryId, record.removedId)
                    )
                } else state.previewSnackbar,
                saveError = null
            )
        }
        if (didChange) persistScanDraft()
    }

    fun restoreRemovedTest(entryId: String, removedId: String) {
        var didChange = false
        _scanState.update { state ->
            val target = state.reviewEntries.firstOrNull { it.id == entryId && it.removedTests.any { r -> r.removedId == removedId } }
                ?: state.reviewEntries.firstOrNull { it.removedTests.any { r -> r.removedId == removedId } }
                ?: return@update state
            val restoredPair = ScanMergePlanner.restoreRemovedTestInEntry(target, removedId) ?: return@update state
            didChange = true
            val revalidatedEntry = revalidateScannedEntryCommissions(restoredPair.first)
            val updatedReview = state.reviewEntries.map { if (it.id == target.id) revalidatedEntry else it }
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val rematched = rematchScanRows(updatedReview, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
            val rawProposals = computeProposals(rematched, state.entryDate, state.matchMode, diffKeys)
            val proposals = preserveProposalCheckedState(state.proposedMerges, rawProposals)
            val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                reviewEntries = rematched,
                proposals = proposals,
                isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
            )
            val nextPreMerge = if (state.mergeStepState == ScanMergeStepState.MERGED && state.preMergeEntries.isNotEmpty()) {
                state.preMergeEntries.map { pm ->
                    if (pm.removedTests.any { it.removedId == removedId }) {
                        ScanMergePlanner.restoreRemovedTestInEntry(pm, removedId)
                            ?.let { revalidateScannedEntryCommissions(it.first) }
                            ?: pm
                    } else pm
                }
            } else {
                synced
            }
            val entriesById = synced.associateBy { it.id }
            val nextSnackbar = when (val act = state.previewSnackbar?.undoAction) {
                is PreviewUndoAction.RestoreRemovedTest -> if (act.removedId == removedId) null else state.previewSnackbar
                else -> state.previewSnackbar
            }
            state.copy(
                reviewEntries = synced,
                preMergeEntries = nextPreMerge,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(nextPreMerge.ifEmpty { synced }, proposals),
                previewDroppedCardNotices = refreshDroppedCardNotices(state, proposals, entriesById, emptySet()),
                previewSnackbar = nextSnackbar,
                saveError = null
            )
        }
        if (didChange) persistScanDraft()
    }

    fun addTestsInMergePreview(
        proposalId: String,
        primaryEntryId: String,
        secondaryEntryId: String?,
        targetExistingEntryId: String?,
        testsToAdd: List<TestCatalogEntity>
    ) {
        if (testsToAdd.isEmpty()) return
        var didChange = false
        _scanState.update { state ->
            val currentList = state.reviewEntries.toMutableList()
            val primary = currentList.firstOrNull { it.id == primaryEntryId } ?: return@update state
            val secondary = secondaryEntryId?.let { sid -> currentList.firstOrNull { it.id == sid } }
            val existingTarget = targetExistingEntryId?.let { eid -> entries.value.firstOrNull { it.entry.id == eid } }

            fun entryPageType(e: MergedPatientEntry?): RegisterPageType? =
                e?.sourceRows?.firstOrNull()?.pageType ?: e?.tests?.firstOrNull()?.pageType

            val usgEntryId = when {
                entryPageType(primary) == RegisterPageType.USG -> primary.id
                entryPageType(secondary) == RegisterPageType.USG -> secondary?.id
                else -> primary.id
            }
            val pathEntryId = when {
                entryPageType(primary) == RegisterPageType.PATHOLOGY -> primary.id
                entryPageType(secondary) == RegisterPageType.PATHOLOGY -> secondary?.id
                else -> secondary?.id ?: primary.id
            }

            val addedRefs = mutableListOf<Pair<String, String>>()
            val addedForPreMerge = mutableListOf<Triple<String, TestCatalogEntity, MatchedTestLine>>()
            val addedNames = mutableListOf<String>()
            val duplicateNames = mutableListOf<String>()

            for (test in testsToAdd) {
                if (existingTarget != null && ExistingEntryMatcher.isTestAlreadyPresent(
                        testId = test.id,
                        testName = test.name,
                        department = test.department,
                        existingTests = existingTarget.tests
                    )
                ) {
                    duplicateNames.add(test.name)
                    continue
                }
                val targetId = if (existingTarget != null) {
                    primary.id
                } else {
                    when (test.department) {
                        TestDepartment.USG -> usgEntryId ?: primary.id
                        TestDepartment.PATHOLOGY -> pathEntryId ?: primary.id
                        TestDepartment.XRAY -> primary.id
                    }
                }
                val idx = currentList.indexOfFirst { it.id == targetId }
                if (idx < 0) continue
                val res = ScanMergePlanner.addTestToEntry(currentList[idx], test, markAddedInPreview = true)
                if (res.addedLine != null) {
                    didChange = true
                    currentList[idx] = revalidateScannedEntryCommissions(res.entry)
                    addedRefs.add(targetId to res.addedLine.lineId)
                    addedForPreMerge.add(Triple(targetId, test, res.addedLine))
                    addedNames.add(test.name)
                } else if (res.alreadyPresentName != null) {
                    duplicateNames.add(res.alreadyPresentName)
                }
            }

            val distinctDups = duplicateNames.distinct()
            val snackbarMsg = when {
                addedNames.isNotEmpty() && distinctDups.isEmpty() ->
                    if (addedNames.size == 1) "Test added to scan row" else "${addedNames.size} tests added to scan row"
                addedNames.isNotEmpty() && distinctDups.isNotEmpty() ->
                    "${if (addedNames.size == 1) "Test added to scan row" else "${addedNames.size} tests added"}. Already in this row: ${distinctDups.joinToString(", ")}"
                distinctDups.isNotEmpty() ->
                    "Already in this row: ${distinctDups.joinToString(", ")}"
                else -> null
            }

            if (!didChange) {
                return@update if (snackbarMsg != null && state.isMergePreviewOpen) {
                    state.copy(previewSnackbar = PreviewUndoSnackbar(message = snackbarMsg, undoAction = null))
                } else state
            }

            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val rematched = rematchScanRows(currentList, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
            val rawProposals = computeProposals(rematched, state.entryDate, state.matchMode, diffKeys)
            val proposals = preserveProposalCheckedState(state.proposedMerges, rawProposals)
            val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                reviewEntries = rematched,
                proposals = proposals,
                isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
            )
            val nextPreMerge = if (state.mergeStepState == ScanMergeStepState.MERGED && state.preMergeEntries.isNotEmpty()) {
                var pmList = state.preMergeEntries
                addedForPreMerge.forEach { (tid, test, addedLine) ->
                    val reviewSourceIds = currentList.firstOrNull { it.id == tid }?.sourceRows?.map { it.sourceId }.orEmpty().toSet()
                    var syncedOne = false
                    pmList = pmList.map { pm ->
                        if (!syncedOne && (pm.id == tid || pm.sourceRows.any { it.sourceId in reviewSourceIds && it.pageType == addedLine.pageType })) {
                            syncedOne = true
                            revalidateScannedEntryCommissions(
                                ScanMergePlanner.addTestToEntry(pm, test, markAddedInPreview = true, existingLineOverride = addedLine).entry
                            )
                        } else pm
                    }
                }
                pmList
            } else {
                synced
            }
            val entriesById = synced.associateBy { it.id }
            state.copy(
                reviewEntries = synced,
                preMergeEntries = nextPreMerge,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(nextPreMerge.ifEmpty { synced }, proposals),
                previewDroppedCardNotices = refreshDroppedCardNotices(state, proposals, entriesById, emptySet()),
                previewSnackbar = if (state.isMergePreviewOpen && snackbarMsg != null) {
                    PreviewUndoSnackbar(
                        message = snackbarMsg,
                        undoAction = PreviewUndoAction.RemoveAddedTests(addedRefs)
                    )
                } else state.previewSnackbar,
                saveError = null
            )
        }
        if (didChange) persistScanDraft()
    }

    private fun undoAddedTestsInMergePreview(addedRefs: List<Pair<String, String>>) {
        if (addedRefs.isEmpty()) return
        var didChange = false
        _scanState.update { state ->
            val currentList = state.reviewEntries.toMutableList()
            val affectedIds = HashSet<String>()
            val removedLines = mutableListOf<Pair<String, MatchedTestLine>>()
            for ((entryId, lineId) in addedRefs) {
                val idx = currentList.indexOfFirst { it.id == entryId }
                if (idx < 0) continue
                val origLine = currentList[idx].tests.firstOrNull { it.lineId == lineId } ?: continue
                val updated = ScanMergePlanner.removeTestWithoutHistory(currentList[idx], lineId) ?: continue
                currentList[idx] = revalidateScannedEntryCommissions(updated)
                affectedIds.add(entryId)
                removedLines.add(entryId to origLine)
                didChange = true
            }
            if (!didChange) return@update state.copy(previewSnackbar = null)
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val rematched = rematchScanRows(currentList, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
            val rawProposals = computeProposals(rematched, state.entryDate, state.matchMode, diffKeys)
            val proposals = preserveProposalCheckedState(state.proposedMerges, rawProposals)
            val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                reviewEntries = rematched,
                proposals = proposals,
                isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
            )
            val nextPreMerge = if (state.mergeStepState == ScanMergeStepState.MERGED && state.preMergeEntries.isNotEmpty()) {
                var pmList = state.preMergeEntries
                removedLines.forEach { (eid, origLine) ->
                    pmList = pmList.map { pm ->
                        if (pm.id == eid || pm.tests.any { it.lineId == origLine.lineId }) {
                            ScanMergePlanner.removeTestWithoutHistory(pm, origLine.lineId, origLine)
                                ?.let(::revalidateScannedEntryCommissions) ?: pm
                        } else pm
                    }
                }
                pmList
            } else synced
            val entriesById = synced.associateBy { it.id }
            state.copy(
                reviewEntries = synced,
                preMergeEntries = nextPreMerge,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(nextPreMerge.ifEmpty { synced }, proposals),
                previewDroppedCardNotices = refreshDroppedCardNotices(state, proposals, entriesById, affectedIds),
                previewSnackbar = null,
                saveError = null
            )
        }
        if (didChange) persistScanDraft()
    }

    fun updateTestPriceInMergePreview(sourceEntryId: String, lineId: String, pricePaise: Long) {
        val safePrice = pricePaise.coerceAtLeast(0L)
        var didChange = false
        _scanState.update { state ->
            val target = state.reviewEntries.firstOrNull { it.id == sourceEntryId } ?: return@update state
            val origLine = target.tests.firstOrNull { it.lineId == lineId } ?: return@update state
            didChange = true
            val updatedEntry = revalidateScannedEntryCommissions(
                ScanMergePlanner.updateTestPriceInEntry(target, lineId, safePrice)
            )
            val updatedReview = state.reviewEntries.map { if (it.id == sourceEntryId) updatedEntry else it }
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val rawProposals = computeProposals(updatedReview, state.entryDate, state.matchMode, diffKeys)
            val proposals = preserveProposalCheckedState(state.proposedMerges, rawProposals)
            val nextPreMerge = if (state.mergeStepState == ScanMergeStepState.MERGED && state.preMergeEntries.isNotEmpty()) {
                state.preMergeEntries.map { pm ->
                    if (pm.id == sourceEntryId || pm.tests.any { it.lineId == lineId }) {
                        revalidateScannedEntryCommissions(
                            ScanMergePlanner.updateTestPriceInEntry(pm, lineId, safePrice, origLine)
                        )
                    } else pm
                }
            } else updatedReview
            state.copy(
                reviewEntries = updatedReview,
                preMergeEntries = nextPreMerge,
                proposedMerges = proposals,
                saveError = null
            )
        }
        if (didChange) persistScanDraft()
    }

    fun toggleProposedMergeChecked(proposalId: String) {
        _scanState.update { state ->
            state.copy(
                proposedMerges = state.proposedMerges.map { card ->
                    if (card.proposalId == proposalId) card.copy(isChecked = !card.isChecked) else card
                }
            )
        }
    }

    fun applySelectedMerges() {
        val state = _scanState.value
        val selected = state.proposedMerges
        if (selected.none { it.isChecked }) {
            _scanState.update { it.copy(isMergePreviewOpen = false) }
            return
        }
        val lockedKeys = lockedMonths.value.map { it.monthKey }.toSet()
        val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
        val result = ScanMergePlanner.applySelectedMerges(
            reviewEntries = state.reviewEntries,
            selectedProposals = selected,
            existingEntries = entries.value,
            entryDate = state.entryDate,
            lockedMonths = lockedKeys,
            autoMergeEnabled = preferences.value.autoMergeSamePatient,
            matchMode = state.matchMode,
            differentPersonKeys = diffKeys
        )
        val remainingProposals = computeProposals(result.entries, state.entryDate, state.matchMode, diffKeys)
        val nextStepState = if (result.mergedCount > 0) ScanMergeStepState.MERGED else state.mergeStepState
        val syncedEntries = ScanMergePlanner.syncUnsureCrossPageFlags(
            reviewEntries = result.entries,
            proposals = remainingProposals,
            isMergedPhase = nextStepState == ScanMergeStepState.MERGED
        )
        val preMerge = state.preMergeEntries.ifEmpty { state.reviewEntries }
        val resultMsg = if (result.mergedCount > 0) {
            "${result.mergedCount} merged: ${result.mergedNames.distinct().joinToString(", ")}"
        } else {
            state.lastMergeResultMessage
        }
        _scanState.update {
            it.copy(
                reviewEntries = syncedEntries,
                preMergeEntries = preMerge,
                mergeStepState = nextStepState,
                activeFilter = ScanReviewFilter.ALL,
                proposedMerges = remainingProposals,
                mergePreviewCounts = computePreviewCounts(preMerge, remainingProposals),
                isMergePreviewOpen = false,
                previewDroppedCardNotices = emptyList(),
                previewSnackbar = null,
                lastMergeResultMessage = resultMsg,
                newMergeBannerPatientName = null,
                newMergeBannerRowCount = 0,
                selectedMergeRowIds = emptySet(),
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun applyMergeAllMatches() {
        val state = _scanState.value
        val preMerge = state.preMergeEntries.ifEmpty { state.reviewEntries }
        if (preMerge.isEmpty()) return
        val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
        val proposals = computeProposals(preMerge, state.entryDate, state.matchMode, diffKeys)
        val lockedKeys = lockedMonths.value.map { it.monthKey }.toSet()
        val result = ScanMergePlanner.applySelectedMerges(
            reviewEntries = preMerge,
            selectedProposals = proposals,
            existingEntries = entries.value,
            entryDate = state.entryDate,
            lockedMonths = lockedKeys,
            autoMergeEnabled = preferences.value.autoMergeSamePatient,
            matchMode = state.matchMode,
            differentPersonKeys = diffKeys
        )
        val remaining = computeProposals(result.entries, state.entryDate, state.matchMode, diffKeys)
        val syncedEntries = ScanMergePlanner.syncUnsureCrossPageFlags(
            reviewEntries = result.entries,
            proposals = remaining,
            isMergedPhase = true
        )
        val resultMsg = if (result.mergedCount > 0) {
            "${result.mergedCount} merged: ${result.mergedNames.distinct().joinToString(", ")}"
        } else {
            null
        }
        _scanState.update {
            it.copy(
                reviewEntries = syncedEntries,
                preMergeEntries = preMerge,
                mergeStepState = ScanMergeStepState.MERGED,
                activeFilter = ScanReviewFilter.ALL,
                proposedMerges = remaining,
                mergePreviewCounts = computePreviewCounts(preMerge, remaining),
                isMergePreviewOpen = false,
                lastMergeResultMessage = resultMsg,
                newMergeBannerPatientName = null,
                newMergeBannerRowCount = 0,
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun skipMergeReviewAsIs() {
        val state = _scanState.value
        val sourceList = if (state.mergeStepState == ScanMergeStepState.MERGED && state.preMergeEntries.isNotEmpty()) {
            state.preMergeEntries
        } else {
            state.reviewEntries
        }
        val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
        val matched = rematchScanRows(sourceList, state.entryDate, ScanMergeStepState.SKIPPED_MERGE, state.matchMode, diffKeys)
        val proposals = computeProposals(matched, state.entryDate, state.matchMode, diffKeys)
        val counts = computePreviewCounts(matched, proposals)
        _scanState.update {
            it.copy(
                reviewEntries = matched,
                preMergeEntries = matched,
                mergeStepState = ScanMergeStepState.SKIPPED_MERGE,
                activeFilter = ScanReviewFilter.ALL,
                proposedMerges = proposals,
                mergePreviewCounts = counts,
                lastMergeResultMessage = null,
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun undoMergeAll() {
        val state = _scanState.value
        val preMergeSource = if (state.preMergeEntries.isNotEmpty()) {
            state.preMergeEntries
        } else {
            state.reviewEntries.flatMap { RegisterMerger.splitMergedEntry(it) }
        }
        if (preMergeSource.isEmpty()) return
        val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
        val restored = rematchScanRows(preMergeSource, state.entryDate, ScanMergeStepState.AWAITING_CHOICE, state.matchMode, diffKeys)
        val proposals = computeProposals(restored, state.entryDate, state.matchMode, diffKeys)
        val syncedRestored = ScanMergePlanner.syncUnsureCrossPageFlags(
            reviewEntries = restored,
            proposals = proposals,
            isMergedPhase = false
        )
        val counts = computePreviewCounts(syncedRestored, proposals)
        _scanState.update {
            it.copy(
                reviewEntries = syncedRestored,
                preMergeEntries = syncedRestored,
                mergeStepState = ScanMergeStepState.AWAITING_CHOICE,
                activeFilter = ScanReviewFilter.ALL,
                proposedMerges = proposals,
                mergePreviewCounts = counts,
                lastMergeResultMessage = null,
                selectedMergeRowIds = emptySet(),
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun setScanMatchMode(mode: ScanMatchMode) {
        if (_scanState.value.matchMode == mode) return
        viewModelScope.launch {
            settingsStore.setScanMatchMode(mode)
        }
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val rematched = if (state.reviewEntries.isNotEmpty()) {
                rematchScanRows(state.reviewEntries, state.entryDate, state.mergeStepState, mode, diffKeys)
            } else {
                state.reviewEntries
            }
            val rematchedPre = if (state.preMergeEntries.isNotEmpty()) {
                if (state.mergeStepState == ScanMergeStepState.MERGED) {
                    rematchScanRows(state.preMergeEntries, state.entryDate, ScanMergeStepState.AWAITING_CHOICE, mode, diffKeys)
                } else {
                    rematched
                }
            } else {
                rematched
            }
            val proposals = computeProposals(rematched, state.entryDate, mode, diffKeys)
            val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                reviewEntries = rematched,
                proposals = proposals,
                isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
            )
            state.copy(
                matchMode = mode,
                reviewEntries = synced,
                preMergeEntries = rematchedPre,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(rematchedPre.ifEmpty { synced }, proposals)
            )
        }
    }

    fun recheckMerges() {
        val state = _scanState.value
        val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
        val rematched = rematchScanRows(state.reviewEntries, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
        val proposals = computeProposals(rematched, state.entryDate, state.matchMode, diffKeys)
        val firstProp = proposals.firstOrNull()
        val syncedEntries = ScanMergePlanner.syncUnsureCrossPageFlags(
            reviewEntries = rematched,
            proposals = proposals,
            isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
        )
        _scanState.update {
            it.copy(
                reviewEntries = syncedEntries,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(it.preMergeEntries.ifEmpty { syncedEntries }, proposals),
                newMergeBannerPatientName = firstProp?.let { p -> p.leftName.ifBlank { p.rightName } },
                newMergeBannerRowCount = if (firstProp != null) 2 else 0
            )
        }
        if (proposals.isNotEmpty()) {
            emitMessage("${proposals.size} merge suggestion(s) found")
        } else {
            emitMessage("No new merges found")
        }
    }

    fun dismissNewMergeBanner() {
        _scanState.update { it.copy(newMergeBannerPatientName = null, newMergeBannerRowCount = 0) }
    }

    fun markDifferentPersonFromProposal(proposal: ProposedMergeCard) {
        val pair = DifferentPersonPair(
            pairKey = proposal.pairKey,
            displayLabel = proposal.differentPersonDisplayLabel
        )
        viewModelScope.launch {
            settingsStore.addDifferentPersonPair(pair)
        }
        _scanState.update { state ->
            val nextPairs = (state.differentPersonPairs + pair).distinctBy { it.pairKey }
            val diffKeys = differentPersonKeysSet(nextPairs)
            val rematched = rematchScanRows(state.reviewEntries, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
            val proposals = computeProposals(rematched, state.entryDate, state.matchMode, diffKeys)
            val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                reviewEntries = rematched,
                proposals = proposals,
                isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
            )
            state.copy(
                differentPersonPairs = nextPairs,
                reviewEntries = synced,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(state.preMergeEntries.ifEmpty { synced }, proposals)
            )
        }
        persistScanDraft()
    }

    fun markDifferentPersonFromRow(entryId: String) {
        val state = _scanState.value
        val target = state.reviewEntries.firstOrNull { it.id == entryId } ?: return
        val addedPairs = mutableListOf<DifferentPersonPair>()
        var updatedRows = state.reviewEntries

        if (target.canSplit && target.sourceRows.size >= 2) {
            for (i in target.sourceRows.indices) {
                for (j in i + 1 until target.sourceRows.size) {
                    val a = target.sourceRows[i]
                    val b = target.sourceRows[j]
                    val key = DifferentPersonPair.canonicalKey(
                        ScanMergePlanner.sourceSideKey(a),
                        ScanMergePlanner.sourceSideKey(b)
                    )
                    val label = "${a.rawPatientName.ifBlank { "Patient" }} (${a.pageType.name}) ≠ ${b.rawPatientName.ifBlank { "Patient" }} (${b.pageType.name})"
                    addedPairs.add(DifferentPersonPair(pairKey = key, displayLabel = label))
                }
            }
            updatedRows = state.reviewEntries.flatMap { row ->
                if (row.id == entryId) RegisterMerger.splitMergedEntry(row) else listOf(row)
            }
        } else {
            val cand = target.existingMatch.selectedCandidate
            if (cand != null) {
                val key = cand.pairKey.ifBlank {
                    DifferentPersonPair.canonicalKey(
                        ScanMergePlanner.entrySideKey(target),
                        ExistingEntryMatcher.existingSideIdentityKey(cand.targetEntry)
                    )
                }
                val label = "${target.patientName.ifBlank { "Patient" }} ≠ Serial #${cand.serialNo} ${cand.patientName}"
                addedPairs.add(DifferentPersonPair(pairKey = key, displayLabel = label))
                updatedRows = state.reviewEntries.map { row ->
                    if (row.id == entryId) {
                        row.copy(
                            mergeAction = ScanMergeAction.SAVE_AS_NEW,
                            mergeActionIsUserSelected = true,
                            mergeReason = null
                        )
                    } else {
                        row
                    }
                }
            }
        }

        if (addedPairs.isEmpty()) return
        viewModelScope.launch {
            addedPairs.forEach { settingsStore.addDifferentPersonPair(it) }
        }
        _scanState.update { cur ->
            val nextPairs = (cur.differentPersonPairs + addedPairs).distinctBy { it.pairKey }
            val diffKeys = differentPersonKeysSet(nextPairs)
            val rematched = rematchScanRows(updatedRows, cur.entryDate, cur.mergeStepState, cur.matchMode, diffKeys)
            val proposals = computeProposals(rematched, cur.entryDate, cur.matchMode, diffKeys)
            val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                reviewEntries = rematched,
                proposals = proposals,
                isMergedPhase = cur.mergeStepState == ScanMergeStepState.MERGED
            )
            cur.copy(
                differentPersonPairs = nextPairs,
                reviewEntries = synced,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(cur.preMergeEntries.ifEmpty { synced }, proposals),
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun toggleManualMergeRowSelection(entryId: String) {
        _scanState.update { state ->
            val next = if (entryId in state.selectedMergeRowIds) {
                state.selectedMergeRowIds - entryId
            } else {
                state.selectedMergeRowIds + entryId
            }
            state.copy(selectedMergeRowIds = next)
        }
    }

    fun clearManualMergeSelection() {
        _scanState.update { it.copy(selectedMergeRowIds = emptySet()) }
    }

    fun applyManualMerge(
        chosenName: String,
        chosenAge: String,
        chosenDoctorMatch: DoctorMatchResult,
        chosenRawDoctorName: String
    ) {
        _scanState.update { state ->
            if (state.selectedMergeRowIds.size < 2) return@update state
            val mergedList = ScanMergePlanner.mergeManualEntries(
                reviewEntries = state.reviewEntries,
                selectedIds = state.selectedMergeRowIds,
                chosenName = chosenName,
                chosenAge = chosenAge,
                chosenDoctorMatch = chosenDoctorMatch,
                chosenRawDoctorName = chosenRawDoctorName
            )
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val rematched = rematchScanRows(mergedList, state.entryDate, ScanMergeStepState.MERGED, state.matchMode, diffKeys)
            val proposals = computeProposals(rematched, state.entryDate, state.matchMode, diffKeys)
            val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                reviewEntries = rematched,
                proposals = proposals,
                isMergedPhase = true
            )
            val preMerge = state.preMergeEntries.ifEmpty { state.reviewEntries }
            state.copy(
                reviewEntries = synced,
                preMergeEntries = preMerge,
                mergeStepState = ScanMergeStepState.MERGED,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(preMerge, proposals),
                selectedMergeRowIds = emptySet(),
                lastMergeResultMessage = "1 merged: ${chosenName.ifBlank { "Patient" }}",
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun moveScannedTestToEntry(sourceEntryId: String, lineId: String, targetEntryId: String) {
        var feedbackMsg: String? = null
        _scanState.update { state ->
            val result = ScanMergePlanner.moveTestBetweenEntries(
                reviewEntries = state.reviewEntries,
                sourceEntryId = sourceEntryId,
                lineId = lineId,
                targetEntryId = targetEntryId
            ) ?: return@update state

            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val rematched = rematchScanRows(result.entries, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
            val proposals = computeProposals(rematched, state.entryDate, state.matchMode, diffKeys)
            val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                reviewEntries = rematched,
                proposals = proposals,
                isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
            )
            feedbackMsg = if (result.droppedAsDuplicate) {
                "1 repeated test removed: ${result.movedTestName}"
            } else {
                "Moved ${result.movedTestName}"
            }
            val nextPre = if (state.mergeStepState != ScanMergeStepState.MERGED) synced else state.preMergeEntries
            state.copy(
                reviewEntries = synced,
                preMergeEntries = nextPre,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(nextPre.ifEmpty { synced }, proposals),
                saveError = null
            )
        }
        feedbackMsg?.let { emitMessage(it) }
        persistScanDraft()
    }

    fun setScanReviewFilter(filter: ScanReviewFilter) {
        _scanState.update { it.copy(activeFilter = filter) }
    }

    private fun applyPreMergeSyncAndDetectNewMerges(
        state: ScanRegisterUiState,
        nextReviewEntries: List<MergedPatientEntry>,
        editedEntryId: String? = null
    ): ScanRegisterUiState {
        val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
        val oldProposalIds = state.proposedMerges.mapTo(HashSet()) { it.proposalId }
        val newProposals = computeProposals(nextReviewEntries, state.entryDate, state.matchMode, diffKeys)
        val syncedEntries = ScanMergePlanner.syncUnsureCrossPageFlags(
            reviewEntries = nextReviewEntries,
            proposals = newProposals,
            isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
        )
        val newlyUnlocked = newProposals.filter { it.proposalId !in oldProposalIds }
        val bannerProposal = if (editedEntryId != null) {
            newlyUnlocked.firstOrNull {
                it.primaryEntryId == editedEntryId || it.secondaryEntryId == editedEntryId
            } ?: newlyUnlocked.firstOrNull()
        } else {
            newlyUnlocked.firstOrNull()
        }
        val bannerName = bannerProposal?.let { it.leftName.ifBlank { it.rightName }.ifBlank { "Patient" } }
        val bannerRowCount = if (bannerProposal != null) 2 else state.newMergeBannerRowCount

        val nextPreMerge = if (state.mergeStepState == ScanMergeStepState.AWAITING_CHOICE ||
            state.mergeStepState == ScanMergeStepState.SKIPPED_MERGE
        ) {
            syncedEntries
        } else {
            state.preMergeEntries
        }
        return state.copy(
            reviewEntries = syncedEntries,
            preMergeEntries = nextPreMerge,
            proposedMerges = newProposals,
            mergePreviewCounts = computePreviewCounts(nextPreMerge.ifEmpty { syncedEntries }, newProposals),
            newMergeBannerPatientName = bannerName ?: state.newMergeBannerPatientName,
            newMergeBannerRowCount = if (bannerName != null) bannerRowCount else state.newMergeBannerRowCount,
            saveError = null
        )
    }

    fun updateScannedPatientName(entryId: String, name: String) {
        _scanState.update { state ->
            val updated = state.reviewEntries.map { entry ->
                if (entry.id == entryId) entry.copy(patientName = name) else entry
            }
            val rematched = rematchScanRows(updated, state.entryDate, state.mergeStepState, state.matchMode, differentPersonKeysSet(state.differentPersonPairs))
            applyPreMergeSyncAndDetectNewMerges(state, rematched, editedEntryId = entryId)
        }
        persistScanDraft()
    }

    fun updateScannedPatientAge(entryId: String, age: String) {
        val digitsOnly = age.filter { it.isDigit() }.take(3)
        _scanState.update { state ->
            val updated = state.reviewEntries.map { entry ->
                if (entry.id == entryId) entry.copy(age = digitsOnly) else entry
            }
            val rematched = rematchScanRows(updated, state.entryDate, state.mergeStepState, state.matchMode, differentPersonKeysSet(state.differentPersonPairs))
            applyPreMergeSyncAndDetectNewMerges(state, rematched, editedEntryId = entryId)
        }
        persistScanDraft()
    }

    fun updateScannedPatientGender(entryId: String, gender: Gender?) {
        _scanState.update { state ->
            state.copy(
                reviewEntries = state.reviewEntries.map { entry ->
                    if (entry.id == entryId) entry.copy(gender = gender) else entry
                }
            )
        }
        persistScanDraft()
    }

    fun updateScannedPatientMobile(entryId: String, mobile: String) {
        val cleaned = mobile.take(15)
        _scanState.update { state ->
            state.copy(
                reviewEntries = state.reviewEntries.map { entry ->
                    if (entry.id == entryId) entry.copy(patientMobile = cleaned) else entry
                },
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun setScannedMergeAction(entryId: String, action: ScanMergeAction?) {
        val lockedKeys = lockedMonths.value.map { it.monthKey }.toSet()
        val autoMerge = preferences.value.autoMergeSamePatient
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val applyDefault = state.mergeStepState == ScanMergeStepState.MERGED
            val updated = state.reviewEntries.map { entry ->
                if (entry.id != entryId) {
                    entry
                } else {
                    ExistingEntryMatcher.selectTargetAndAction(
                        row = entry,
                        existingEntries = entries.value,
                        entryDate = state.entryDate,
                        lockedMonths = lockedKeys,
                        targetEntryId = entry.existingMatch.selectedTargetEntryId,
                        action = action,
                        isUserActionSelection = action != null,
                        autoMergeEnabled = autoMerge,
                        applyDefaultAction = applyDefault,
                        matchMode = state.matchMode,
                        differentPersonKeys = diffKeys
                    )
                }
            }
            applyPreMergeSyncAndDetectNewMerges(state, updated)
        }
        persistScanDraft()
    }

    fun selectScannedMergeTarget(entryId: String, targetEntryId: String) {
        val lockedKeys = lockedMonths.value.map { it.monthKey }.toSet()
        val autoMerge = preferences.value.autoMergeSamePatient
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val applyDefault = state.mergeStepState == ScanMergeStepState.MERGED
            val updated = state.reviewEntries.map { entry ->
                if (entry.id != entryId) {
                    entry
                } else {
                    ExistingEntryMatcher.selectTargetAndAction(
                        row = entry,
                        existingEntries = entries.value,
                        entryDate = state.entryDate,
                        lockedMonths = lockedKeys,
                        targetEntryId = targetEntryId,
                        action = null,
                        isUserActionSelection = false,
                        autoMergeEnabled = autoMerge,
                        applyDefaultAction = applyDefault,
                        matchMode = state.matchMode,
                        differentPersonKeys = diffKeys
                    )
                }
            }
            applyPreMergeSyncAndDetectNewMerges(state, updated)
        }
        persistScanDraft()
    }

    fun mergeAllMatchedScanRows() {
        val lockedKeys = lockedMonths.value.map { it.monthKey }.toSet()
        val autoMerge = preferences.value.autoMergeSamePatient
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val updated = state.reviewEntries.map { entry ->
                val selected = entry.existingMatch.selectedCandidate
                if (entry.existingMatch.classification == ExistingMatchClassification.MERGE_CANDIDATE &&
                    selected != null &&
                    !selected.isMonthLocked &&
                    selected.newLineIds.isNotEmpty()
                ) {
                    ExistingEntryMatcher.selectTargetAndAction(
                        row = entry,
                        existingEntries = entries.value,
                        entryDate = state.entryDate,
                        lockedMonths = lockedKeys,
                        targetEntryId = selected.entryId,
                        action = ScanMergeAction.MERGE,
                        isUserActionSelection = true,
                        autoMergeEnabled = autoMerge,
                        matchMode = state.matchMode,
                        differentPersonKeys = diffKeys
                    )
                } else {
                    entry
                }
            }
            val proposals = computeProposals(updated, state.entryDate, state.matchMode, diffKeys)
            state.copy(
                reviewEntries = updated,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(state.preMergeEntries.ifEmpty { updated }, proposals),
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun skipAllDuplicateScanRows() {
        val lockedKeys = lockedMonths.value.map { it.monthKey }.toSet()
        val autoMerge = preferences.value.autoMergeSamePatient
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val updated = state.reviewEntries.map { entry ->
                if (entry.existingMatch.classification == ExistingMatchClassification.TRUE_DUPLICATE) {
                    ExistingEntryMatcher.selectTargetAndAction(
                        row = entry,
                        existingEntries = entries.value,
                        entryDate = state.entryDate,
                        lockedMonths = lockedKeys,
                        targetEntryId = entry.existingMatch.selectedTargetEntryId,
                        action = ScanMergeAction.SKIP,
                        isUserActionSelection = true,
                        autoMergeEnabled = autoMerge,
                        matchMode = state.matchMode,
                        differentPersonKeys = diffKeys
                    )
                } else {
                    entry
                }
            }
            state.copy(reviewEntries = updated, saveError = null)
        }
        persistScanDraft()
    }

    fun setScannedDoctor(entryId: String, doctor: DoctorEntity?) {
        val nextMatch = if (doctor == null) DoctorMatchResult.Self else DoctorMatchResult.Matched(doctor)
        val rawNameForAlias = _scanState.value.reviewEntries.firstOrNull { it.id == entryId }?.rawDoctorName.orEmpty()
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val updated = state.reviewEntries.map { entry ->
                if (entry.id == entryId) entry.copy(doctorMatch = nextMatch) else entry
            }
            val rematched = rematchScanRows(updated, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
            applyPreMergeSyncAndDetectNewMerges(state, rematched, editedEntryId = entryId)
        }
        if (rawNameForAlias.isNotBlank()) {
            viewModelScope.launch {
                settingsStore.saveScanDoctorAlias(
                    rawDoctorName = rawNameForAlias,
                    doctorIdOrSelf = doctor?.id ?: ScanDraftCodec.SELF_ALIAS_SENTINEL
                )
            }
        }
        persistScanDraft()
    }

    private fun revalidateScannedLineError(line: MatchedTestLine): MatchedTestLine {
        val safePrice = line.entryPricePaise.coerceAtLeast(0L)
        val newHasError = when {
            line.manualCommissionType == CommissionRateType.NONE &&
                line.manualCommissionInputText.isBlank() -> false
            line.manualCommissionInputText.isNotBlank() -> {
                val unit = if (line.manualCommissionType == CommissionRateType.NONE) {
                    CommissionRateType.FIXED
                } else {
                    line.manualCommissionType
                }
                val parsed = CommissionEngine.parseManualRateInput(line.manualCommissionInputText, unit)
                parsed == null || CommissionEngine.validateLineManualCommission(
                    pricePaise = safePrice,
                    manualType = unit,
                    manualValue = parsed
                ) != CommissionEngine.LineCommissionValidation.Valid
            }
            else -> CommissionEngine.validateLineManualCommission(
                pricePaise = safePrice,
                manualType = line.manualCommissionType,
                manualValue = line.manualCommissionValue
            ) != CommissionEngine.LineCommissionValidation.Valid
        }
        return line.copy(hasCommissionInputError = newHasError)
    }

    private fun revalidateScannedEntryCommissions(entry: MergedPatientEntry): MergedPatientEntry {
        val nextTests = entry.tests.map(::revalidateScannedLineError)
        return if (nextTests == entry.tests) entry else entry.copy(tests = nextTests)
    }

    fun updateScannedReceivedTotal(entryId: String, rawText: String) {
        val parsedPaise = if (rawText.isBlank()) null else MoneyUtils.parseRupeesToPaise(rawText)
        _scanState.update { state ->
            state.copy(
                reviewEntries = state.reviewEntries.map { entry ->
                    if (entry.id != entryId) {
                        entry
                    } else {
                        val updated = entry.copy(
                            receivedTotalText = rawText,
                            receivedTotalPaise = parsedPaise,
                            resplitNote = null
                        ).reapplyPriceAllocation(showResplitNoteIfActive = false)
                        revalidateScannedEntryCommissions(updated)
                    }
                },
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun updateScannedAllocationMode(entryId: String, mode: PriceAllocationMode) {
        _scanState.update { state ->
            state.copy(
                reviewEntries = state.reviewEntries.map { entry ->
                    if (entry.id != entryId) {
                        entry
                    } else {
                        val nextLocked = if (mode == PriceAllocationMode.PROPORTIONAL) emptySet() else entry.lockedLineIds
                        val updated = entry.copy(
                            allocationMode = mode,
                            lockedLineIds = nextLocked
                        ).reapplyPriceAllocation(showResplitNoteIfActive = false)
                        revalidateScannedEntryCommissions(updated)
                    }
                },
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun resetScannedPricesToList(entryId: String) {
        _scanState.update { state ->
            state.copy(
                reviewEntries = state.reviewEntries.map { entry ->
                    if (entry.id != entryId) {
                        entry
                    } else {
                        val resetTests = entry.tests.map { line ->
                            line.copy(
                                entryPricePaise = line.listPricePaise.coerceAtLeast(0L),
                                isPriceLocked = false
                            )
                        }
                        revalidateScannedEntryCommissions(
                            entry.copy(
                                tests = resetTests,
                                receivedTotalText = "",
                                receivedTotalPaise = null,
                                lockedLineIds = emptySet(),
                                resplitNote = null
                            )
                        )
                    }
                },
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun applyBulkDiscountPercentToAllScanRows(percentText: String) {
        val percent = percentText.trim().replace("%", "").toDoubleOrNull()
        if (percent == null || percent.isNaN() || percent < 0.0 || percent > 100.0) {
            emitMessage("Enter a valid discount % (0–100)")
            return
        }
        var appliedRows = 0
        _scanState.update { state ->
            state.copy(
                reviewEntries = state.reviewEntries.map { entry ->
                    if (entry.isSkippedAction || entry.linesEffectiveForSave.isEmpty()) {
                        entry
                    } else {
                        val listTotal = entry.linesEffectiveForSave.sumOf { it.listPricePaise.coerceAtLeast(0L) }
                        val targetPaise = PriceAllocator.applyBulkDiscountPercent(listTotal, percent)
                        if (targetPaise == null) {
                            entry
                        } else {
                            appliedRows++
                            val updated = entry.copy(
                                receivedTotalPaise = targetPaise,
                                receivedTotalText = MoneyUtils.paiseToEditableRupees(targetPaise),
                                allocationMode = PriceAllocationMode.PROPORTIONAL,
                                lockedLineIds = emptySet(),
                                resplitNote = null
                            ).reapplyPriceAllocation(showResplitNoteIfActive = false)
                            revalidateScannedEntryCommissions(updated)
                        }
                    }
                },
                saveError = null
            )
        }
        if (appliedRows > 0) {
            persistScanDraft()
            emitMessage("Applied ${percentText.trim().removeSuffix("%")}% discount to $appliedRows row(s)")
        }
    }

    fun updateScannedTestMatch(entryId: String, lineId: String, test: TestCatalogEntity) {
        val rawNameForAlias = _scanState.value.reviewEntries
            .firstOrNull { it.id == entryId }
            ?.tests?.firstOrNull { it.lineId == lineId }
            ?.rawTestName.orEmpty()
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val updated = state.reviewEntries.map { entry ->
                if (entry.id != entryId) entry else {
                    val replacedTests = entry.tests.map { line ->
                        if (line.lineId != lineId) line else {
                            line.copy(
                                matchResult = TestMatchResult.Matched(test),
                                matchedTest = test,
                                catalogPricePaise = test.defaultPricePaise,
                                entryPricePaise = test.defaultPricePaise,
                                listPricePaise = test.defaultPricePaise,
                                manualCommissionType = CommissionRateType.NONE,
                                manualCommissionValue = 0L,
                                manualCommissionInputText = "",
                                hasCommissionInputError = false
                            )
                        }
                    }
                    val reallocated = entry.copy(tests = replacedTests)
                        .reapplyPriceAllocation(showResplitNoteIfActive = entry.receivedTotalPaise != null)
                    revalidateScannedEntryCommissions(reallocated)
                }
            }
            val rematched = rematchScanRows(updated, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
            applyPreMergeSyncAndDetectNewMerges(state, rematched, editedEntryId = entryId)
        }
        if (rawNameForAlias.isNotBlank()) {
            viewModelScope.launch {
                settingsStore.saveScanTestAlias(rawNameForAlias, test.id)
            }
        }
        persistScanDraft()
    }

    fun updateScannedTestPrice(entryId: String, lineId: String, pricePaise: Long) {
        val safePrice = pricePaise.coerceAtLeast(0L)
        _scanState.update { state ->
            state.copy(
                reviewEntries = state.reviewEntries.map { entry ->
                    if (entry.id != entryId) entry else {
                        val isManualLockActive = entry.receivedTotalPaise != null &&
                            entry.allocationMode == PriceAllocationMode.MANUAL_LOCK
                        if (isManualLockActive) {
                            val updatedTests = entry.tests.map { line ->
                                if (line.lineId == lineId) {
                                    line.copy(entryPricePaise = safePrice, isPriceLocked = true)
                                } else {
                                    line
                                }
                            }
                            val reallocated = entry.copy(
                                tests = updatedTests,
                                lockedLineIds = entry.lockedLineIds + lineId
                            ).reapplyPriceAllocation(showResplitNoteIfActive = false)
                            revalidateScannedEntryCommissions(reallocated)
                        } else {
                            val updatedTests = entry.tests.map { line ->
                                if (line.lineId == lineId) {
                                    line.copy(
                                        listPricePaise = safePrice,
                                        entryPricePaise = safePrice,
                                        isPriceLocked = false
                                    )
                                } else {
                                    line.copy(
                                        entryPricePaise = line.listPricePaise.coerceAtLeast(0L),
                                        isPriceLocked = false
                                    )
                                }
                            }
                            revalidateScannedEntryCommissions(
                                entry.copy(
                                    tests = updatedTests,
                                    receivedTotalText = "",
                                    receivedTotalPaise = null,
                                    lockedLineIds = emptySet(),
                                    resplitNote = null
                                )
                            )
                        }
                    }
                },
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun updateScannedTestCommission(
        entryId: String,
        lineId: String,
        manualType: CommissionRateType,
        manualValue: Long,
        inputText: String,
        hasInputError: Boolean
    ) {
        _scanState.update { state ->
            state.copy(
                reviewEntries = state.reviewEntries.map { entry ->
                    if (entry.id != entryId) entry else {
                        entry.copy(
                            tests = entry.tests.map { line ->
                                if (line.lineId != lineId) line else {
                                    line.copy(
                                        manualCommissionType = manualType,
                                        manualCommissionValue = manualValue,
                                        manualCommissionInputText = inputText,
                                        hasCommissionInputError = hasInputError
                                    )
                                }
                            }
                        )
                    }
                },
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun resetScannedTestCommission(entryId: String, lineId: String) {
        updateScannedTestCommission(
            entryId = entryId,
            lineId = lineId,
            manualType = CommissionRateType.NONE,
            manualValue = 0L,
            inputText = "",
            hasInputError = false
        )
    }

    fun applyDoctorBulkCommission(
        doctorId: String,
        manualType: CommissionRateType,
        manualValue: Long,
        inputText: String
    ) {
        var updatedLineCount = 0
        _scanState.update { state ->
            state.copy(
                reviewEntries = state.reviewEntries.map { entry ->
                    val matchedDoc = (entry.doctorMatch as? DoctorMatchResult.Matched)?.doctor
                    if (matchedDoc?.id != doctorId) {
                        entry
                    } else {
                        entry.copy(
                            tests = entry.tests.map { line ->
                                if (line.matchedTest == null) {
                                    line
                                } else {
                                    updatedLineCount++
                                    if (manualType == CommissionRateType.NONE) {
                                        line.copy(
                                            manualCommissionType = CommissionRateType.NONE,
                                            manualCommissionValue = 0L,
                                            manualCommissionInputText = "",
                                            hasCommissionInputError = false
                                        )
                                    } else {
                                        val isValid = CommissionEngine.validateLineManualCommission(
                                            pricePaise = line.entryPricePaise,
                                            manualType = manualType,
                                            manualValue = manualValue
                                        ) == CommissionEngine.LineCommissionValidation.Valid
                                        line.copy(
                                            manualCommissionType = manualType,
                                            manualCommissionValue = manualValue,
                                            manualCommissionInputText = inputText,
                                            hasCommissionInputError = !isValid
                                        )
                                    }
                                }
                            }
                        )
                    }
                },
                saveError = null
            )
        }
        persistScanDraft()
        if (updatedLineCount > 0) {
            emitMessage("Updated $updatedLineCount test line(s)")
        }
    }

    fun addScannedTest(entryId: String, test: TestCatalogEntity) {
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val updated = state.reviewEntries.map { entry ->
                if (entry.id != entryId) {
                    entry
                } else {
                    val res = ScanMergePlanner.addTestToEntry(entry, test, markAddedInPreview = false)
                    revalidateScannedEntryCommissions(res.entry)
                }
            }
            val rematched = rematchScanRows(updated, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
            applyPreMergeSyncAndDetectNewMerges(state, rematched, editedEntryId = entryId)
        }
        persistScanDraft()
    }

    fun removeScannedTest(entryId: String, lineId: String) {
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val updated = state.reviewEntries.map { entry ->
                if (entry.id == entryId) {
                    val removed = ScanMergePlanner.removeTestFromEntry(entry, lineId)?.first ?: entry
                    revalidateScannedEntryCommissions(removed)
                } else {
                    entry
                }
            }
            val rematched = rematchScanRows(updated, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
            applyPreMergeSyncAndDetectNewMerges(state, rematched, editedEntryId = entryId)
        }
        persistScanDraft()
    }

    fun removeScannedEntry(entryId: String) {
        _scanState.update { state ->
            val remaining = state.reviewEntries.filterNot { it.id == entryId }
            val nextState = applyPreMergeSyncAndDetectNewMerges(state, remaining)
            nextState.copy(
                savedDraftRowCount = remaining.size,
                selectedMergeRowIds = state.selectedMergeRowIds - entryId
            )
        }
        if (_scanState.value.reviewEntries.isEmpty()) {
            viewModelScope.launch { settingsStore.clearScanDraft() }
        } else {
            persistScanDraft()
        }
    }

    fun splitScannedEntry(entryId: String) {
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val updated = mutableListOf<MergedPatientEntry>()
            state.reviewEntries.forEach { entry ->
                if (entry.id == entryId && entry.canSplit) {
                    updated.addAll(RegisterMerger.splitMergedEntry(entry))
                } else {
                    updated.add(entry)
                }
            }
            val rematched = rematchScanRows(updated, state.entryDate, state.mergeStepState, state.matchMode, diffKeys)
            val proposals = computeProposals(rematched, state.entryDate, state.matchMode, diffKeys)
            val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                reviewEntries = rematched,
                proposals = proposals,
                isMergedPhase = state.mergeStepState == ScanMergeStepState.MERGED
            )
            state.copy(
                reviewEntries = synced,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(state.preMergeEntries.ifEmpty { synced }, proposals),
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun mergeScannedEntries(sourceId: String, targetId: String) {
        if (sourceId == targetId) return
        _scanState.update { state ->
            val diffKeys = differentPersonKeysSet(state.differentPersonPairs)
            val source = state.reviewEntries.firstOrNull { it.id == sourceId } ?: return@update state
            val target = state.reviewEntries.firstOrNull { it.id == targetId } ?: return@update state
            val merged = RegisterMerger.mergeTwoEntries(
                primary = target,
                secondary = source,
                mergeReason = "Manual merge (2 rows)"
            )
            val nextList = state.reviewEntries.mapNotNull { entry ->
                when (entry.id) {
                    targetId -> merged
                    sourceId -> null
                    else -> entry
                }
            }
            val rematched = rematchScanRows(nextList, state.entryDate, ScanMergeStepState.MERGED, state.matchMode, diffKeys)
            val proposals = computeProposals(rematched, state.entryDate, state.matchMode, diffKeys)
            val synced = ScanMergePlanner.syncUnsureCrossPageFlags(
                reviewEntries = rematched,
                proposals = proposals,
                isMergedPhase = true
            )
            val preMerge = state.preMergeEntries.ifEmpty { state.reviewEntries }
            state.copy(
                reviewEntries = synced,
                preMergeEntries = preMerge,
                mergeStepState = ScanMergeStepState.MERGED,
                proposedMerges = proposals,
                mergePreviewCounts = computePreviewCounts(preMerge, proposals),
                lastMergeResultMessage = "1 merged: ${merged.patientName.ifBlank { "Patient" }}",
                saveError = null
            )
        }
        persistScanDraft()
    }

    fun mergeTestsIntoExistingEntry(
        request: EntryMergeRequest,
        onSuccess: (EntryMergeResult) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val result = repository.mergeTestsIntoExistingEntry(request)
                emitMessage(
                    if (result.autoPaidPaise > 0L) {
                        "Added ${result.addedTestsCount} test(s) • Auto-paid ${MoneyUtils.formatPaise(result.autoPaidPaise)}"
                    } else {
                        "Added ${result.addedTestsCount} test(s)"
                    }
                )
                onSuccess(result)
            } catch (e: MonthLockedException) {
                val msg = "Month ${e.monthKey} is locked and cannot be modified."
                emitMessage(msg)
                onError(msg)
            } catch (e: Exception) {
                val msg = e.message ?: "Failed to add tests"
                emitMessage(msg)
                onError(msg)
            }
        }
    }

    fun saveAllScannedEntries() {
        val state = _scanState.value
        if (!state.canSaveAll || state.isSaving) return

        val commSettingsSnapshot = commissionSettings.value
        val newRequests = mutableListOf<EntrySaveRequest>()
        val mergeRequests = mutableListOf<EntryMergeRequest>()
        var skippedCount = 0
        var finalSafetyDedupedCount = 0

        try {
            state.reviewEntries.forEach { row ->
                if (row.isSkippedAction) {
                    skippedCount++
                    return@forEach
                }
                if (row.unresolvedUnsureMatch || row.unresolvedCrossPageCheck) {
                    throw IllegalStateException("Resolve all Check rows before saving")
                }
                val doctorId = when (val dm = row.doctorMatch) {
                    is DoctorMatchResult.Matched -> dm.doctor.id
                    DoctorMatchResult.Self -> null
                    is DoctorMatchResult.ChooseDoctor,
                    is DoctorMatchResult.NotMatched -> throw IllegalStateException("Resolve all doctors first")
                }
                val allocResult = row.allocationResult()
                if (allocResult.hasError) {
                    throw IllegalStateException(allocResult.errorMessage ?: "Fix price split error first")
                }
                val dedupedEffective = RegisterMerger.dedupeTests(row.linesEffectiveForSave)
                finalSafetyDedupedCount += dedupedEffective.droppedCount
                val effectiveLines = dedupedEffective.tests
                if (effectiveLines.isEmpty()) {
                    throw IllegalStateException("Add or resolve tests first")
                }
                val finalAlloc = PriceAllocator.allocateTotal(
                    lines = effectiveLines.map { line ->
                        com.example.domain.AllocationLineInput(
                            lineId = line.lineId,
                            listPricePaise = line.listPricePaise.coerceAtLeast(0L),
                            lockedPricePaise = if (row.allocationMode == PriceAllocationMode.MANUAL_LOCK &&
                                (line.lineId in row.lockedLineIds || line.isPriceLocked)
                            ) {
                                line.entryPricePaise.coerceAtLeast(0L)
                            } else {
                                null
                            }
                        )
                    },
                    receivedPaise = row.receivedTotalPaise,
                    mode = row.allocationMode,
                    lockedLineIds = row.lockedLineIds
                )
                if (finalAlloc.hasError) {
                    throw IllegalStateException(finalAlloc.errorMessage ?: "Fix price split error first")
                }
                val testDrafts = effectiveLines.map { line ->
                    val matched = line.matchedTest ?: throw IllegalStateException("Resolve all tests first")
                    val adjustedPricePaise = (finalAlloc.adjustedPricesByLineId[line.lineId] ?: line.entryPricePaise)
                        .coerceAtLeast(0L)
                    if (doctorId != null && line.manualCommissionType != CommissionRateType.NONE) {
                        val valid = CommissionEngine.validateLineManualCommission(
                            pricePaise = adjustedPricePaise,
                            manualType = line.manualCommissionType,
                            manualValue = line.manualCommissionValue
                        ) == CommissionEngine.LineCommissionValidation.Valid
                        if (!valid || line.hasCommissionInputError) {
                            throw IllegalStateException("Fix invalid commission on ${matched.name}")
                        }
                    } else if (doctorId != null && line.hasInvalidCommission) {
                        throw IllegalStateException("Fix invalid commission on ${matched.name}")
                    }
                    val effectiveType = if (doctorId == null) CommissionRateType.NONE else line.manualCommissionType
                    val effectiveValue = if (doctorId == null) 0L else line.manualCommissionValue
                    EntryTestDraft(
                        draftId = line.lineId,
                        testId = matched.id,
                        testName = matched.name,
                        category = matched.category,
                        level = matched.level,
                        department = matched.department,
                        catalogPricePaise = line.catalogPricePaise,
                        entryPricePaise = adjustedPricePaise,
                        listPricePaise = line.listPricePaise.coerceAtLeast(0L),
                        manualCommissionType = effectiveType,
                        manualCommissionValue = effectiveValue
                    )
                }
                val hasPriceAdj = row.receivedTotalPaise != null || testDrafts.any { it.listPricePaise != it.entryPricePaise }
                val priceAdjInfo = if (hasPriceAdj) {
                    PriceAdjustmentAuditInfo(
                        listTotalPaise = finalAlloc.listTotalPaise,
                        receivedTotalPaise = finalAlloc.receivedTotalPaise ?: testDrafts.sumOf { it.entryPricePaise },
                        allocationMode = row.allocationMode
                    )
                } else {
                    null
                }

                if (row.isMergeAction) {
                    val target = row.existingMatch.selectedCandidate
                        ?: throw IllegalStateException("Select an existing entry to merge into")
                    if (target.isMonthLocked) {
                        throw IllegalStateException("Month locked, save as new or skip")
                    }
                    mergeRequests.add(
                        EntryMergeRequest(
                            targetEntryId = target.entryId,
                            addedTests = testDrafts,
                            incomingGender = row.gender,
                            incomingMobile = row.patientMobile,
                            payCommissionNow = state.payCommissionNow,
                            autoPayMethod = commSettingsSnapshot.autoPayMethod,
                            priceAdjustment = priceAdjInfo
                        )
                    )
                } else {
                    newRequests.add(
                        EntrySaveRequest(
                            existingEntryId = null,
                            entryDate = state.entryDate,
                            patientName = row.patientName.trim(),
                            patientAge = RegisterMerger.parseAgeInt(row.age),
                            patientGender = row.gender ?: Gender.OTHER,
                            patientMobile = row.patientMobile.trim(),
                            doctorId = doctorId,
                            tests = testDrafts,
                            discountPaise = 0L,
                            manualOverrideType = CommissionRateType.NONE,
                            manualOverrideValue = 0L,
                            notes = "",
                            payCommissionNow = state.payCommissionNow,
                            autoPayMethod = commSettingsSnapshot.autoPayMethod,
                            priceAdjustment = priceAdjInfo
                        )
                    )
                }
            }
        } catch (e: Exception) {
            _scanState.update { it.copy(saveError = e.message ?: "Resolve issues before saving") }
            return
        }

        if (newRequests.isEmpty() && mergeRequests.isEmpty()) return

        val repeatedRemovedTotal = state.repeatedTestsRemovedCount + finalSafetyDedupedCount
        viewModelScope.launch {
            _scanState.update { it.copy(isSaving = true, saveError = null) }
            try {
                val batchResult = repository.saveAndMergeScannedEntriesAtomic(
                    ScanBatchSaveRequest(
                        newEntries = newRequests,
                        mergeEntries = mergeRequests
                    )
                )
                state.allPages.forEach { deleteTempScanUriIfOwned(it.uriString) }
                settingsStore.clearScanDraft()
                val summary = ScanSaveSummary(
                    newCount = batchResult.newCount,
                    mergedCount = batchResult.mergedCount,
                    skippedCount = skippedCount + batchResult.skippedCount,
                    repeatedTestsRemovedCount = repeatedRemovedTotal
                )
                _scanState.update {
                    ScanRegisterUiState(
                        entryDate = it.entryDate,
                        isDateValid = it.isDateValid,
                        isOfflineMode = it.isOfflineMode,
                        matchMode = it.matchMode,
                        differentPersonPairs = it.differentPersonPairs,
                        savedSummary = summary,
                        payCommissionNow = commSettingsSnapshot.autoPayOnEntrySave,
                        savedDraftRowCount = 0
                    )
                }
                persistScanUrisToSavedState()
                emitMessage("${summary.newCount} new, ${summary.mergedCount} merged, ${summary.skippedCount} skipped, ${summary.repeatedTestsRemovedCount} repeated tests removed")
            } catch (e: MonthLockedException) {
                _scanState.update {
                    it.copy(
                        isSaving = false,
                        saveError = "Month ${e.monthKey} is locked. Unlock it first."
                    )
                }
            } catch (e: Exception) {
                _scanState.update {
                    it.copy(
                        isSaving = false,
                        saveError = e.message ?: "Failed to save scanned entries"
                    )
                }
            }
        }
    }

    fun dismissScanSavedDialog() {
        _scanState.update { it.copy(savedSummary = null) }
    }

    fun clearScanSession() {
        scanPagesJob?.cancel()
        _scanState.value.allPages.forEach { deleteTempScanUriIfOwned(it.uriString) }
        val autoPayDefault = commissionSettings.value.autoPayOnEntrySave
        val keepOffline = _scanState.value.isOfflineMode
        val keepMode = _scanState.value.matchMode
        val keepPairs = _scanState.value.differentPersonPairs
        _scanState.value = ScanRegisterUiState(
            isOfflineMode = keepOffline,
            matchMode = keepMode,
            differentPersonPairs = keepPairs,
            payCommissionNow = autoPayDefault,
            savedDraftRowCount = 0
        )
        persistScanUrisToSavedState()
        viewModelScope.launch { settingsStore.clearScanDraft() }
    }

    private fun restoreSavedScanPhotosIfNeeded() {
        val current = _scanState.value
        if (current.usgPages.isNotEmpty() || current.pathologyPages.isNotEmpty()) return
        val savedUsg = savedStateHandle.get<ArrayList<String>>(KEY_SCAN_USG_URIS).orEmpty()
        val savedPath = savedStateHandle.get<ArrayList<String>>(KEY_SCAN_PATHOLOGY_URIS).orEmpty()
        if (savedUsg.isEmpty() && savedPath.isEmpty()) return
        _scanState.update { state ->
            state.copy(
                usgPages = savedUsg.map { uriStr ->
                    RegisterPagePhoto(
                        id = UUID.randomUUID().toString(),
                        uriString = uriStr,
                        pageType = RegisterPageType.USG
                    )
                },
                pathologyPages = savedPath.map { uriStr ->
                    RegisterPagePhoto(
                        id = UUID.randomUUID().toString(),
                        uriString = uriStr,
                        pageType = RegisterPageType.PATHOLOGY
                    )
                }
            )
        }
    }

    private fun persistScanUrisToSavedState() {
        val current = _scanState.value
        savedStateHandle[KEY_SCAN_USG_URIS] = ArrayList(current.usgPages.map { it.uriString })
        savedStateHandle[KEY_SCAN_PATHOLOGY_URIS] = ArrayList(current.pathologyPages.map { it.uriString })
    }

    private fun deleteTempScanUriIfOwned(uriString: String) {
        runCatching {
            val uri = Uri.parse(uriString)
            val seg = uri.lastPathSegment ?: return@runCatching
            if (uri.authority == "${BuildConfig.APPLICATION_ID}.fileprovider" &&
                (uriString.contains("/scan/") || uriString.contains("scan_temp"))
            ) {
                val scanFile = File(File(app.cacheDir, "scan"), seg)
                if (scanFile.exists()) {
                    scanFile.delete()
                }
                val legacyFile = File(File(app.cacheDir, "scan_temp"), seg)
                if (legacyFile.exists()) {
                    legacyFile.delete()
                }
            }
        }
    }

    companion object {
        private const val KEY_SCAN_PENDING_CAMERA_URI = "scan_pending_camera_uri"
        private const val KEY_SCAN_PENDING_CAMERA_TYPE = "scan_pending_camera_type"
        private const val KEY_SCAN_PENDING_GALLERY_TYPE = "scan_pending_gallery_type"
        private const val KEY_SCAN_USG_URIS = "scan_usg_uris"
        private const val KEY_SCAN_PATHOLOGY_URIS = "scan_pathology_uris"
    }
}
