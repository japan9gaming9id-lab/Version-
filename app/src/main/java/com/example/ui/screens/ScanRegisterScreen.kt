package com.example.ui.screens

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Merge
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.model.CommissionRateType
import com.example.domain.AfterMergePreview
import com.example.domain.CommissionEngine
import com.example.domain.DateUtils
import com.example.domain.DoctorMatchResult
import com.example.domain.ExistingEntryMatcher
import com.example.domain.ExistingMatchClassification
import com.example.domain.MergedPatientEntry
import com.example.domain.MoneyUtils
import com.example.domain.RegisterPageType
import com.example.scan.GeminiRawReplyInfo
import com.example.scan.RegisterPagePhoto
import com.example.scan.ScanAttemptStatus
import com.example.scan.ScanMergeStepState
import com.example.scan.ScanReviewFilter
import com.example.ui.LabViewModel
import com.example.ui.components.DateInputField
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SearchableDoctorPickerDialog
import com.example.ui.components.SearchableTestPickerDialog
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str

private data class PreviewAddTestTarget(
    val proposalId: String,
    val primaryEntryId: String,
    val secondaryEntryId: String?,
    val targetExistingEntryId: String?
)

private fun MergedPatientEntry.shouldAutoExpand(): Boolean {
    if (isSkippedAction) return false
    return hasProblem ||
        needsCheck ||
        sameNameCheck ||
        existingMatch.classification == ExistingMatchClassification.UNSURE ||
        doctorMatch is DoctorMatchResult.NotMatched ||
        doctorMatch is DoctorMatchResult.ChooseDoctor ||
        tests.any { !it.isMatched }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanRegisterScreen(
    viewModel: LabViewModel,
    onNavigateToSettings: () -> Unit,
    onOpenEntries: () -> Unit,
    onBack: () -> Unit,
    onOpenMergePreview: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val copiedToastText = str(R.string.scan_copied_details)
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val availableModelsState by viewModel.availableModelsState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val activeDoctors by viewModel.activeDoctors.collectAsStateWithLifecycle()
    val allDoctors by viewModel.doctors.collectAsStateWithLifecycle()
    val activeTests by viewModel.activeTests.collectAsStateWithLifecycle()
    val rates by viewModel.doctorTestRates.collectAsStateWithLifecycle()
    val commSettings by viewModel.commissionSettings.collectAsStateWithLifecycle()
    val lockedMonths by viewModel.lockedMonths.collectAsStateWithLifecycle()

    val lockedMonthSet = remember(lockedMonths) { lockedMonths.map { it.monthKey }.toSet() }
    val pickerDoctors = remember(activeDoctors, allDoctors) { activeDoctors.ifEmpty { allDoctors } }
    val ratesByDoctor = remember(rates) {
        rates.groupBy { it.doctorId }.mapValues { (_, list) -> list.associateBy { it.testId } }
    }

    var doctorPickerEntryId by remember { mutableStateOf<String?>(null) }
    var testPickerTarget by remember { mutableStateOf<Pair<String, String?>?>(null) } // (entryId, lineId or null for Add)
    var mergeSourceEntryId by remember { mutableStateOf<String?>(null) }
    var moveTestTarget by remember { mutableStateOf<Pair<String, String>?>(null) } // (entryId, lineId)
    var showManualMergeDialog by remember { mutableStateOf(false) }
    var bulkCommDoctor by remember { mutableStateOf<DoctorEntity?>(null) }
    var showSaveConfirmDialog by remember { mutableStateOf(false) }
    var bulkDiscountPercentText by remember { mutableStateOf("") }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var viewingRawReply by remember { mutableStateOf<GeminiRawReplyInfo?>(null) }
    var croppingPhoto by remember { mutableStateOf<RegisterPagePhoto?>(null) }
    var manualColumnSetupTarget by remember { mutableStateOf<Pair<RegisterPageType, RegisterPagePhoto?>?>(null) }

    var expandAllRows by remember { mutableStateOf(false) }
    var expandedEntryId by remember { mutableStateOf<String?>(null) }
    var userCollapsedProblemIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(scanState.reviewEntries) {
        val currentIds = scanState.reviewEntries.map { it.id }.toSet()
        if (expandedEntryId != null && expandedEntryId !in currentIds) {
            expandedEntryId = null
        }
        val pruned = userCollapsedProblemIds.intersect(currentIds)
        if (pruned.size != userCollapsedProblemIds.size) {
            userCollapsedProblemIds = pruned
        }
    }

    LaunchedEffect(scanState.isMergePreviewOpen, onOpenMergePreview) {
        if (scanState.isMergePreviewOpen && onOpenMergePreview != null) {
            onOpenMergePreview()
        }
    }

    if (scanState.isMergePreviewOpen && onOpenMergePreview == null) {
        ScanMergePreviewRouteScreen(
            viewModel = viewModel,
            onClose = {}
        )
        return
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        viewModel.onCameraCaptureResult(success)
    }

    val pickPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        viewModel.onGalleryPickResult(uris)
    }

    val pickFallbackGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        viewModel.onGalleryPickResult(uris)
    }

    val launchCamera: (RegisterPageType) -> Unit = { pageType ->
        val uri = viewModel.prepareCameraCapture(pageType)
        if (uri != null) {
            try {
                takePictureLauncher.launch(uri)
            } catch (_: ActivityNotFoundException) {
                viewModel.onCameraCaptureResult(false)
                viewModel.emitMessage("Camera app unavailable")
            } catch (e: Exception) {
                viewModel.onCameraCaptureResult(false)
                viewModel.emitMessage("Camera error: ${e.message ?: e::class.java.simpleName}")
            }
        }
    }

    val launchGallery: (RegisterPageType) -> Unit = { pageType ->
        viewModel.prepareGalleryPick(pageType)
        val usePhotoPicker = ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)
        if (usePhotoPicker) {
            try {
                pickPhotoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            } catch (_: Exception) {
                try {
                    pickFallbackGalleryLauncher.launch("image/*")
                } catch (_: Exception) {
                    viewModel.onGalleryPickResult(emptyList())
                }
            }
        } else {
            try {
                pickFallbackGalleryLauncher.launch("image/*")
            } catch (_: Exception) {
                viewModel.onGalleryPickResult(emptyList())
            }
        }
    }

    val handleBack: () -> Unit = {
        if (scanState.hasUnsavedReviewData) {
            showDiscardDialog = true
        } else {
            viewModel.cancelScanReading()
            onBack()
        }
    }

    BackHandler(onBack = handleBack)

    val rowPreviews: Map<String, CommissionEngine.EntryCommissionResult> = remember(
        scanState.reviewEntries,
        ratesByDoctor,
        commSettings
    ) {
        scanState.reviewEntries.associate { entry ->
            val doc: DoctorEntity? = (entry.doctorMatch as? DoctorMatchResult.Matched)?.doctor
            val docRates: Map<String, DoctorTestRateEntity> =
                if (doc != null) ratesByDoctor[doc.id].orEmpty() else emptyMap()
            val lines = entry.linesEffectiveForSave.mapNotNull { line ->
                val test = line.matchedTest ?: return@mapNotNull null
                CommissionEngine.TestLineInput(
                    tempLineId = line.lineId,
                    testId = test.id,
                    testName = test.name,
                    level = test.level,
                    originalPricePaise = line.entryPricePaise,
                    department = test.department,
                    manualCommissionType = line.manualCommissionType,
                    manualCommissionValue = line.manualCommissionValue
                )
            }
            entry.id to CommissionEngine.calculateEntryCommissions(
                doctor = doc,
                lines = lines,
                discountPaise = 0L,
                manualOverrideType = CommissionRateType.NONE,
                manualOverrideValue = 0L,
                doctorTestRates = docRates,
                settings = commSettings
            )
        }
    }

    val afterMergePreviews: Map<String, AfterMergePreview?> = remember(
        scanState.reviewEntries,
        allDoctors,
        rates,
        commSettings
    ) {
        scanState.reviewEntries.associate { entry ->
            val candidate = entry.existingMatch.selectedCandidate
            val preview = if (candidate != null) {
                ExistingEntryMatcher.computeAfterMergePreview(
                    row = entry,
                    candidate = candidate,
                    action = entry.mergeAction,
                    doctors = allDoctors,
                    doctorTestRates = rates,
                    commissionSettings = commSettings
                )
            } else {
                null
            }
            entry.id to preview
        }
    }

    val grandBilledPaise = scanState.reviewEntries.sumOf { entry ->
        when {
            entry.isSkippedAction -> 0L
            entry.isMergeAction -> afterMergePreviews[entry.id]?.addedAmountPaise ?: 0L
            else -> rowPreviews[entry.id]?.finalCollectedPaise ?: 0L
        }
    }
    val grandCommissionPaise = scanState.reviewEntries.sumOf { entry ->
        when {
            entry.isSkippedAction -> 0L
            entry.isMergeAction -> afterMergePreviews[entry.id]?.addedCommissionPaise ?: 0L
            else -> rowPreviews[entry.id]?.totalCommissionPaise ?: 0L
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = str(R.string.scan_register_pages_title),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = handleBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (scanState.reviewEntries.isNotEmpty()) {
                        val allExpanded = expandAllRows || scanState.reviewEntries.all { row ->
                            expandedEntryId == row.id || (row.shouldAutoExpand() && row.id !in userCollapsedProblemIds)
                        }
                        TextButton(
                            onClick = {
                                if (allExpanded) {
                                    expandAllRows = false
                                    expandedEntryId = null
                                    userCollapsedProblemIds = scanState.reviewEntries
                                        .filter { it.shouldAutoExpand() }
                                        .map { it.id }
                                        .toSet()
                                } else {
                                    expandAllRows = true
                                    userCollapsedProblemIds = emptySet()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.testTag("scan_toggle_expand_all_btn")
                        ) {
                            Text(
                                text = if (allExpanded) str(R.string.scan_collapse_all) else str(R.string.scan_expand_all),
                                maxLines = 1
                            )
                        }
                    }
                    if (scanState.hasPages || scanState.reviewEntries.isNotEmpty()) {
                        TextButton(
                            onClick = { viewModel.clearScanSession() },
                            enabled = !scanState.isReading && !scanState.isSaving,
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text(str(R.string.scan_clear_pages), maxLines = 1)
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (scanState.reviewEntries.isNotEmpty()) {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (scanState.problemRowCount > 0) {
                            Text(
                                text = str(R.string.scan_problem_rows_fmt, scanState.problemRowCount),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (!scanState.saveError.isNullOrBlank()) {
                            Text(
                                text = scanState.saveError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Button(
                            onClick = { showSaveConfirmDialog = true },
                            enabled = scanState.canSaveAll,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("scan_save_all_btn")
                        ) {
                            if (scanState.isSaving) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(str(R.string.scan_saving_entries))
                            } else {
                                Icon(Icons.Outlined.CloudUpload, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = str(R.string.scan_save_all_fmt, scanState.actionableCount),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("scan_register_list"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Scan Mode Switch: Offline (no internet, default) / Online (Gemini)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = scanState.isOfflineMode,
                        onClick = { viewModel.setScanOfflineMode(true) },
                        enabled = !scanState.isReading,
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.WifiOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(str(R.string.scan_mode_offline), maxLines = 1) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("scan_mode_offline_btn")
                    )
                    FilterChip(
                        selected = !scanState.isOfflineMode,
                        onClick = { viewModel.setScanOfflineMode(false) },
                        enabled = !scanState.isReading,
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.Cloud,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(str(R.string.scan_mode_online), maxLines = 1) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("scan_mode_online_btn")
                    )
                }
            }

            // Mode info note (Offline hides Gemini disclaimer & API key warning)
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            if (scanState.isOfflineMode) Icons.Outlined.WifiOff else Icons.Outlined.DocumentScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = if (scanState.isOfflineMode) {
                                str(R.string.scan_offline_note)
                            } else {
                                str(R.string.scan_internet_note)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            // Missing API Key Warning (Online Gemini mode only)
            if (!scanState.isOfflineMode && prefs.geminiApiKey.isBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Outlined.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = str(R.string.scan_add_api_key_msg),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = onNavigateToSettings,
                                modifier = Modifier.testTag("scan_open_settings_btn")
                            ) {
                                Text(str(R.string.scan_open_settings))
                            }
                        }
                    }
                }
            }

            // Resume previous draft banner
            if (scanState.hasSavedDraft) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scan_resume_draft_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = str(R.string.scan_resume_draft_fmt, scanState.savedDraftRowCount),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { viewModel.resumeSavedScanDraft() },
                                    modifier = Modifier.testTag("scan_resume_draft_btn")
                                ) {
                                    Text(str(R.string.scan_resume_btn))
                                }
                                OutlinedButton(
                                    onClick = { viewModel.discardSavedScanDraft() },
                                    modifier = Modifier.testTag("scan_discard_draft_btn")
                                ) {
                                    Text(str(R.string.discard))
                                }
                            }
                        }
                    }
                }
            }

            // Duplicate photo added twice warning
            val dupPhotoWarn = scanState.duplicatePhotoWarning
            if (!dupPhotoWarn.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scan_duplicate_photo_warning")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = str(R.string.scan_duplicate_photo_warning),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            TextButton(onClick = { viewModel.dismissDuplicatePhotoWarning() }) {
                                Text(str(R.string.close))
                            }
                        }
                    }
                }
            }

            // Entry Date Picker (shared for all entries)
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        DateInputField(
                            label = str(R.string.entry_date),
                            dateIso = scanState.entryDate,
                            onDateSelected = { viewModel.setScanEntryDate(it) },
                            allowFutureDates = false,
                            lockedMonthKeys = lockedMonthSet,
                            showTodayButton = true,
                            onValidityChange = { viewModel.setScanDateValid(it) },
                            testTagPrefix = "scan_date_input"
                        )
                    }
                }
            }

            // USG Page(s) Upload Section
            item {
                ScanPageSectionCard(
                    title = str(R.string.scan_usg_pages),
                    pageType = RegisterPageType.USG,
                    pages = scanState.usgPages,
                    isOfflineMode = scanState.isOfflineMode,
                    isReading = scanState.isReading,
                    onCameraClick = { launchCamera(RegisterPageType.USG) },
                    onGalleryClick = { launchGallery(RegisterPageType.USG) },
                    onRotate90 = { viewModel.rotateScanPhoto90(it) },
                    onCropPhoto = { croppingPhoto = it },
                    onAdjustColumns = { sample ->
                        manualColumnSetupTarget = RegisterPageType.USG to sample
                    },
                    onToggleSplitPage = { viewModel.toggleScanPhotoSplitPage(it) },
                    onEnableSplitAndRetry = { viewModel.enableSplitPageAndRetry(it) },
                    onViewRawReply = { viewingRawReply = it },
                    onRemovePage = { viewModel.removeScanPhoto(it) },
                    onRetryPage = { viewModel.startReadScanPages(retryOnlyPageId = it) },
                    onLoadAvailableModels = { viewModel.loadAvailableGeminiModels() },
                    onCopiedDetails = { viewModel.emitMessage(copiedToastText) },
                    tagPrefix = "scan_usg"
                )
            }

            // Pathology Page(s) Upload Section
            item {
                ScanPageSectionCard(
                    title = str(R.string.scan_pathology_pages),
                    pageType = RegisterPageType.PATHOLOGY,
                    pages = scanState.pathologyPages,
                    isOfflineMode = scanState.isOfflineMode,
                    isReading = scanState.isReading,
                    onCameraClick = { launchCamera(RegisterPageType.PATHOLOGY) },
                    onGalleryClick = { launchGallery(RegisterPageType.PATHOLOGY) },
                    onRotate90 = { viewModel.rotateScanPhoto90(it) },
                    onCropPhoto = { croppingPhoto = it },
                    onAdjustColumns = { sample ->
                        manualColumnSetupTarget = RegisterPageType.PATHOLOGY to sample
                    },
                    onToggleSplitPage = { viewModel.toggleScanPhotoSplitPage(it) },
                    onEnableSplitAndRetry = { viewModel.enableSplitPageAndRetry(it) },
                    onViewRawReply = { viewingRawReply = it },
                    onRemovePage = { viewModel.removeScanPhoto(it) },
                    onRetryPage = { viewModel.startReadScanPages(retryOnlyPageId = it) },
                    onLoadAvailableModels = { viewModel.loadAvailableGeminiModels() },
                    onCopiedDetails = { viewModel.emitMessage(copiedToastText) },
                    tagPrefix = "scan_path"
                )
            }

            // Read Pages / Progress & Cancel
            item {
                if (scanState.isReading) {
                    val statusSubtitle = when (val status = scanState.readingAttemptStatus) {
                        is ScanAttemptStatus.Retrying ->
                            "${str(R.string.scan_retrying_busy_fmt, status.attempt, status.maxAttempts)} (${status.model})"
                        is ScanAttemptStatus.RetryingMaxTokens ->
                            str(R.string.scan_retrying_max_tokens_fmt, status.maxOutputTokens)
                        is ScanAttemptStatus.TryingFallback ->
                            str(R.string.scan_trying_fallback_fmt, status.fallbackModel)
                        is ScanAttemptStatus.SplitPart ->
                            "Split page part ${status.partIndex} of ${status.partTotal}..."
                        null -> null
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (scanState.readingIsOffline) {
                                            str(
                                                R.string.scan_reading_offline_progress_fmt,
                                                scanState.readingCurrent.coerceAtLeast(1),
                                                scanState.readingTotal.coerceAtLeast(1)
                                            )
                                        } else {
                                            str(
                                                R.string.scan_reading_progress_fmt,
                                                scanState.readingCurrent.coerceAtLeast(1),
                                                scanState.readingTotal.coerceAtLeast(1)
                                            )
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (!statusSubtitle.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = statusSubtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.testTag("scan_retry_status_text")
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = { viewModel.cancelScanReading() },
                                    modifier = Modifier.testTag("scan_cancel_reading_btn")
                                ) {
                                    Text(str(R.string.cancel))
                                }
                            }
                            LinearProgressIndicator(
                                progress = {
                                    if (scanState.readingTotal > 0) {
                                        scanState.readingCurrent.toFloat() / scanState.readingTotal.toFloat()
                                    } else {
                                        0f
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                } else {
                    Button(
                        onClick = { viewModel.startReadScanPages() },
                        enabled = scanState.hasPages &&
                            (scanState.isOfflineMode || prefs.geminiApiKey.isNotBlank()) &&
                            !scanState.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("scan_read_pages_btn")
                    ) {
                        Icon(Icons.Outlined.DocumentScanner, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(str(R.string.scan_read_pages), fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Failed Pages Banner (if any)
            if (scanState.failedPages.isNotEmpty() && !scanState.isReading) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            scanState.failedPages.forEach { failed ->
                                val pageNumber = when (failed.pageType) {
                                    RegisterPageType.USG -> scanState.usgPages.indexOfFirst { it.id == failed.id } + 1
                                    RegisterPageType.PATHOLOGY -> scanState.pathologyPages.indexOfFirst { it.id == failed.id } + 1
                                }.coerceAtLeast(1)
                                val detail = failed.errorDetail
                                val displayError = detail?.summary ?: failed.errorMessage ?: "Failed"
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                Icons.Outlined.WarningAmber,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "${failed.pageType.name} #$pageNumber: $displayError",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                        TextButton(
                                            onClick = { viewModel.startReadScanPages(retryOnlyPageId = failed.id) }
                                        ) {
                                            Text(str(R.string.scan_retry_page))
                                        }
                                    }
                                    if (detail != null) {
                                        val metaLine = listOfNotNull(
                                            detail.modelUsed.takeIf { it.isNotBlank() }?.let { str(R.string.scan_model_used_fmt, it) },
                                            detail.imageSizeKb.takeIf { it > 0 }?.let { str(R.string.scan_image_size_fmt, it) },
                                            detail.retryDelay?.takeIf { it.isNotBlank() }?.let { "retryDelay: $it" }
                                        ).joinToString(" • ")
                                        if (metaLine.isNotBlank()) {
                                            Text(
                                                text = metaLine,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMono,
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                        if (detail.errorMessage.isNotBlank()) {
                                            Text(
                                                text = detail.errorMessage,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(detail.toCopyableText()))
                                                    viewModel.emitMessage(copiedToastText)
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Icon(
                                                    Icons.Outlined.ContentCopy,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(str(R.string.scan_copy_details))
                                            }
                                            val failedRaw = detail.rawReplyInfo
                                            if (failedRaw != null) {
                                                OutlinedButton(
                                                    onClick = { viewingRawReply = failedRaw }
                                                ) {
                                                    Text(str(R.string.scan_view_raw_reply))
                                                }
                                            }
                                            if (detail.isTruncatedError && !failed.splitPage) {
                                                OutlinedButton(
                                                    onClick = { viewModel.enableSplitPageAndRetry(failed.id) }
                                                ) {
                                                    Text(str(R.string.scan_split_page))
                                                }
                                            }
                                            if (detail.isModelNotFoundError) {
                                                OutlinedButton(
                                                    onClick = { viewModel.loadAvailableGeminiModels() }
                                                ) {
                                                    Text(str(R.string.gemini_load_models))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Empty State OR Review Section
            if (scanState.reviewEntries.isEmpty() && !scanState.isReading) {
                item {
                    val emptySubtitle = if (scanState.hasReadAtLeastOnce) {
                        val firstErr = scanState.failedPages.firstOrNull()
                        val firstErrSummary = firstErr?.errorDetail?.summary ?: firstErr?.errorMessage
                        if (scanState.failedPages.isNotEmpty() && scanState.readDonePageCount == 0 && !firstErrSummary.isNullOrBlank()) {
                            str(R.string.scan_read_failed_banner_fmt, scanState.failedPages.size, firstErrSummary)
                        } else if (scanState.readDonePageCount > 0) {
                            str(R.string.scan_zero_rows_banner, scanState.readDonePageCount)
                        } else {
                            str(R.string.no_entries_found)
                        }
                    } else {
                        str(R.string.scan_empty_review)
                    }
                    EmptyStateCard(
                        icon = Icons.Outlined.DocumentScanner,
                        title = str(R.string.scan_review_title),
                        subtitle = emptySubtitle
                    )
                }
            } else if (scanState.reviewEntries.isNotEmpty()) {
                // Merge Preview Header Card on top of review, BEFORE the patient list
                item {
                    ScanMergeHeaderCard(
                        scanState = scanState,
                        onOpenMergePreview = { viewModel.openMergePreview() },
                        onRecheckMerges = { viewModel.recheckMerges() },
                        onUndoMergeAll = { viewModel.undoMergeAll() },
                        onMatchModeChange = { viewModel.setScanMatchMode(it) },
                        onDismissNewMergeBanner = { viewModel.dismissNewMergeBanner() }
                    )
                }

                if (scanState.isManualSelectionMode) {
                    item {
                        ManualMergeBar(
                            selectedCount = scanState.selectedMergeRowIds.size,
                            onMergeSelected = { showManualMergeDialog = true },
                            onCancel = { viewModel.clearManualMergeSelection() }
                        )
                    }
                }

                // Review Summary & Payment Card
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${str(R.string.scan_review_title)} (${scanState.reviewEntries.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = str(
                                    R.string.scan_merged_not_merged_counter_fmt,
                                    scanState.mergedCount,
                                    scanState.notMergedCount
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.testTag("scan_merged_counter_text")
                            )
                            Text(
                                text = str(
                                    R.string.scan_rows_count_fmt,
                                    scanState.totalReadRows,
                                    scanState.reviewEntries.size
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = JetBrainsMono,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.testTag("scan_rows_count_text")
                            )
                            Text(
                                text = str(
                                    R.string.scan_save_summary_v2_fmt,
                                    scanState.newEntryCount,
                                    scanState.mergeEntryCount,
                                    scanState.skipEntryCount,
                                    scanState.repeatedTestsRemovedCount
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.testTag("scan_merge_summary_text")
                            )
                            if (scanState.mergeStepState == ScanMergeStepState.MERGED &&
                                scanState.hasPendingDuplicates
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.skipAllDuplicateScanRows() },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("scan_bulk_skip_dups_btn")
                                ) {
                                    Text(str(R.string.scan_bulk_skip_duplicates), maxLines = 1)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = bulkDiscountPercentText,
                                    onValueChange = { bulkDiscountPercentText = it },
                                    label = { Text(str(R.string.apply_discount_all_rows_label)) },
                                    placeholder = { Text("10") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("scan_bulk_discount_input")
                                )
                                OutlinedButton(
                                    onClick = { viewModel.applyBulkDiscountPercentToAllScanRows(bulkDiscountPercentText) },
                                    enabled = bulkDiscountPercentText.isNotBlank(),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("scan_bulk_discount_apply_btn")
                                ) {
                                    Text(str(R.string.apply_btn), maxLines = 1)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${str(R.string.total_billed)}: ${MoneyUtils.formatPaise(grandBilledPaise)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${str(R.string.total_commission)}: ${MoneyUtils.formatPaise(grandCommissionPaise)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    color = MedicoEmerald
                                )
                            }
                            if (commSettings.autoPayOnEntrySave) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Checkbox(
                                        checked = scanState.payCommissionNow,
                                        onCheckedChange = { viewModel.setScanPayCommissionNow(it) }
                                    )
                                    Text(
                                        text = str(R.string.scan_pay_commission_now),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                            val scanWillAutoPay = commSettings.autoPayOnEntrySave && scanState.payCommissionNow && grandCommissionPaise > 0L
                            val scanPayInfoText = if (scanWillAutoPay) {
                                str(R.string.payment_info_will_record_fmt, MoneyUtils.formatPaise(grandCommissionPaise))
                            } else {
                                val reason = when {
                                    !commSettings.autoPayOnEntrySave -> str(R.string.reason_auto_pay_off)
                                    !scanState.payCommissionNow -> str(R.string.reason_pay_now_unchecked)
                                    scanState.actionableCount == 0 -> str(R.string.reason_row_skipped)
                                    else -> str(R.string.reason_zero_commission)
                                }
                                str(R.string.payment_info_no_auto_pay_fmt, reason)
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("scan_payment_info_card")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AccountBalanceWallet,
                                        contentDescription = str(R.string.payment_info_title),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "${str(R.string.payment_info_title)}: $scanPayInfoText",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                // Filter Chips Row above the patient list
                item {
                    val filterOptions = listOf(
                        ScanReviewFilter.ALL to str(R.string.scan_filter_all),
                        ScanReviewFilter.MERGED to str(R.string.scan_filter_merged),
                        ScanReviewFilter.NOT_MERGED to str(R.string.scan_filter_not_merged),
                        ScanReviewFilter.CHECK to str(R.string.scan_filter_check),
                        ScanReviewFilter.ALREADY_ENTERED to str(R.string.scan_filter_already_entered)
                    )
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scan_filter_chips_row"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filterOptions, key = { it.first.name }) { (filter, label) ->
                            val count = scanState.countForFilter(filter)
                            FilterChip(
                                selected = scanState.activeFilter == filter,
                                onClick = { viewModel.setScanReviewFilter(filter) },
                                label = { Text("$label ($count)", maxLines = 1) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("scan_filter_${filter.name}")
                            )
                        }
                    }
                }

                val filteredEntries = scanState.filteredReviewEntries
                if (filteredEntries.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = str(R.string.scan_filter_empty_msg),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                TextButton(onClick = { viewModel.setScanReviewFilter(ScanReviewFilter.ALL) }) {
                                    Text(str(R.string.scan_filter_show_all))
                                }
                            }
                        }
                    }
                }

                itemsIndexed(filteredEntries, key = { _, row -> row.id }) { _, row ->
                    val originalIdx = scanState.reviewEntries.indexOfFirst { it.id == row.id }.coerceAtLeast(0)
                    val isRowProblem = row.shouldAutoExpand()
                    val isRowExpanded = expandAllRows ||
                        expandedEntryId == row.id ||
                        (isRowProblem && row.id !in userCollapsedProblemIds)
                    ScanPatientReviewCard(
                        index = originalIdx,
                        entry = row,
                        totalRowCount = scanState.reviewEntries.size,
                        previewResult = rowPreviews[row.id] ?: CommissionEngine.EntryCommissionResult(
                            totalOriginalPricePaise = 0L,
                            discountPaise = 0L,
                            finalCollectedPaise = 0L,
                            totalCommissionPaise = 0L,
                            lineResults = emptyList()
                        ),
                        afterMergePreview = afterMergePreviews[row.id],
                        isExpanded = isRowExpanded,
                        onToggleExpand = {
                            if (isRowExpanded) {
                                expandAllRows = false
                                if (expandedEntryId == row.id) expandedEntryId = null
                                if (isRowProblem) userCollapsedProblemIds = userCollapsedProblemIds + row.id
                            } else {
                                expandedEntryId = row.id
                                userCollapsedProblemIds = userCollapsedProblemIds - row.id
                            }
                        },
                        isSelectionMode = scanState.isManualSelectionMode,
                        isSelected = row.id in scanState.selectedMergeRowIds,
                        onLongPressRow = { viewModel.toggleManualMergeRowSelection(row.id) },
                        onToggleRowSelected = { viewModel.toggleManualMergeRowSelection(row.id) },
                        onNameChange = { viewModel.updateScannedPatientName(row.id, it) },
                        onAgeChange = { viewModel.updateScannedPatientAge(row.id, it) },
                        onMobileChange = { viewModel.updateScannedPatientMobile(row.id, it) },
                        onGenderChange = { viewModel.updateScannedPatientGender(row.id, it) },
                        onSelectCandidateDoctor = { viewModel.setScannedDoctor(row.id, it) },
                        onOpenDoctorPicker = { doctorPickerEntryId = row.id },
                        onSetBulkCommissionForDoctor = { doc -> bulkCommDoctor = doc },
                        onSelectTargetEntry = { targetId -> viewModel.selectScannedMergeTarget(row.id, targetId) },
                        onSelectMergeAction = { action -> viewModel.setScannedMergeAction(row.id, action) },
                        onSelectCandidateTest = { lineId, pickedTest ->
                            viewModel.updateScannedTestMatch(row.id, lineId, pickedTest)
                        },
                        onPickTestForLine = { lineId -> testPickerTarget = row.id to lineId },
                        onTestPriceChange = { lineId, paise ->
                            viewModel.updateScannedTestPrice(row.id, lineId, paise)
                        },
                        onManualCommissionChange = { lineId, mType, mVal, rawTxt, hasErr ->
                            viewModel.updateScannedTestCommission(row.id, lineId, mType, mVal, rawTxt, hasErr)
                        },
                        onResetCommissionToAuto = { lineId ->
                            viewModel.resetScannedTestCommission(row.id, lineId)
                        },
                        onRemoveTestLine = { lineId -> viewModel.removeScannedTest(row.id, lineId) },
                        onMoveTestClick = { lineId -> moveTestTarget = row.id to lineId },
                        onAddTestClick = { testPickerTarget = row.id to null },
                        onSplitClick = { viewModel.splitScannedEntry(row.id) },
                        onDifferentPersonClick = { viewModel.markDifferentPersonFromRow(row.id) },
                        onMergeClick = { mergeSourceEntryId = row.id },
                        onRemoveRowClick = { viewModel.removeScannedEntry(row.id) },
                        onReceivedTotalChange = { raw -> viewModel.updateScannedReceivedTotal(row.id, raw) },
                        onAllocationModeChange = { mode -> viewModel.updateScannedAllocationMode(row.id, mode) },
                        onResetToListPrices = { viewModel.resetScannedPricesToList(row.id) },
                        onRestoreRemovedTest = { removedId -> viewModel.restoreRemovedTest(row.id, removedId) }
                    )
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    // Doctor Picker Dialog (with Self / No Doctor option)
    if (doctorPickerEntryId != null) {
        val targetId = doctorPickerEntryId!!
        SearchableDoctorPickerDialog(
            doctors = pickerDoctors,
            allowSelf = true,
            onSelectDoctor = { picked ->
                viewModel.setScannedDoctor(targetId, picked)
                doctorPickerEntryId = null
            },
            onDismiss = { doctorPickerEntryId = null }
        )
    }

    // Test Picker Dialog (fix Not matched or Add Test)
    if (testPickerTarget != null) {
        val (entryId, lineId) = testPickerTarget!!
        SearchableTestPickerDialog(
            tests = activeTests,
            onReplaceStandardTests = { viewModel.replaceCatalogWithStandardTests() },
            onSelect = { test ->
                if (lineId == null) {
                    viewModel.addScannedTest(entryId, test)
                } else {
                    viewModel.updateScannedTestMatch(entryId, lineId, test)
                }
                testPickerTarget = null
            },
            onDismiss = { testPickerTarget = null }
        )
    }

    // Merge Target Dialog
    val mergeSource: MergedPatientEntry? = mergeSourceEntryId?.let { srcId ->
        scanState.reviewEntries.firstOrNull { it.id == srcId }
    }
    if (mergeSource != null) {
        val targets = scanState.reviewEntries.filterNot { it.id == mergeSource.id }
        if (targets.isNotEmpty()) {
            MergeTargetPickerDialog(
                sourceEntry = mergeSource,
                candidates = targets,
                onPickTarget = { targetId ->
                    viewModel.mergeScannedEntries(sourceId = mergeSource.id, targetId = targetId)
                    mergeSourceEntryId = null
                },
                onDismiss = { mergeSourceEntryId = null }
            )
        } else {
            mergeSourceEntryId = null
        }
    }

    // Save Confirmation Dialog
    if (showSaveConfirmDialog) {
        val formattedDate = DateUtils.formatDisplayDate(scanState.entryDate)
        AlertDialog(
            onDismissRequest = { showSaveConfirmDialog = false },
            title = { Text(str(R.string.scan_save_confirm_title)) },
            text = {
                val zeroRowsCount = scanState.reviewEntries.count {
                    !it.isSkippedAction && it.receivedTotalPaise == 0L
                }
                val baseSummary = str(
                    R.string.scan_save_confirm_summary_v2_fmt,
                    scanState.newEntryCount,
                    scanState.mergeEntryCount,
                    scanState.skipEntryCount,
                    scanState.repeatedTestsRemovedCount,
                    formattedDate
                )
                val fullText = if (zeroRowsCount > 0) {
                    "$baseSummary\n\n${str(R.string.scan_zero_received_confirm_msg_fmt, zeroRowsCount)}"
                } else {
                    baseSummary
                }
                Text(fullText)
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSaveConfirmDialog = false
                        viewModel.saveAllScannedEntries()
                    }
                ) { Text(str(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveConfirmDialog = false }) { Text(str(R.string.cancel)) }
            }
        )
    }

    // Saved Success Dialog with button to open Entries list
    val savedSummary = scanState.savedSummary
    if (savedSummary != null) {
        val summaryLine = str(
            R.string.scan_save_summary_v2_fmt,
            savedSummary.newCount,
            savedSummary.mergedCount,
            savedSummary.skippedCount,
            savedSummary.repeatedTestsRemovedCount
        )
        AlertDialog(
            onDismissRequest = { viewModel.dismissScanSavedDialog() },
            title = { Text(str(R.string.scan_saved_success_fmt, savedSummary.newCount + savedSummary.mergedCount)) },
            text = {
                Text(summaryLine)
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissScanSavedDialog()
                        onOpenEntries()
                    },
                    modifier = Modifier.testTag("scan_open_entries_btn")
                ) { Text(str(R.string.scan_open_entries)) }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissScanSavedDialog() }) {
                    Text(str(R.string.close))
                }
            }
        )
    }

    // Unsaved-changes Back Confirmation Dialog
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(str(R.string.scan_discard_title)) },
            text = { Text(str(R.string.scan_discard_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        viewModel.clearScanSession()
                        onBack()
                    }
                ) { Text(str(R.string.discard)) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(str(R.string.keep_editing))
                }
            }
        )
    }

    val activeRawReply = viewingRawReply
    if (activeRawReply != null) {
        RawGeminiReplyDialog(
            rawReplyInfo = activeRawReply,
            onCopiedDetails = { viewModel.emitMessage(copiedToastText) },
            onDismiss = { viewingRawReply = null }
        )
    }

    AvailableGeminiModelsDialog(
        state = availableModelsState,
        currentModel = prefs.geminiModel,
        onSelectModel = { picked -> viewModel.selectAvailableGeminiModel(picked) },
        onCopiedDetails = { viewModel.emitMessage(copiedToastText) },
        onDismiss = { viewModel.dismissAvailableGeminiModels() }
    )

    val activeBulkDoctor = bulkCommDoctor
    if (activeBulkDoctor != null) {
        SetDoctorBulkCommissionDialog(
            doctor = activeBulkDoctor,
            onApply = { mType, mVal, rawTxt ->
                viewModel.applyDoctorBulkCommission(
                    doctorId = activeBulkDoctor.id,
                    manualType = mType,
                    manualValue = mVal,
                    inputText = rawTxt
                )
            },
            onResetAllToAuto = {
                viewModel.applyDoctorBulkCommission(
                    doctorId = activeBulkDoctor.id,
                    manualType = CommissionRateType.NONE,
                    manualValue = 0L,
                    inputText = ""
                )
            },
            onDismiss = { bulkCommDoctor = null }
        )
    }

    val activeCropPhoto = croppingPhoto
    if (activeCropPhoto != null) {
        RegisterCropDialog(
            photo = activeCropPhoto,
            onSaveCrop = { newCrop ->
                viewModel.updateScanPhotoCrop(activeCropPhoto.id, newCrop)
                croppingPhoto = null
            },
            onDismiss = { croppingPhoto = null }
        )
    }

    val firstTimeColType = scanState.activeColumnSetupType
    if (firstTimeColType != null) {
        val sampleForType = when (firstTimeColType) {
            RegisterPageType.USG -> scanState.usgPages.firstOrNull()
            RegisterPageType.PATHOLOGY -> scanState.pathologyPages.firstOrNull()
        }
        ColumnDividerSetupDialog(
            pageType = firstTimeColType,
            initialDividers = prefs.columnDividersFor(firstTimeColType),
            samplePhoto = sampleForType,
            isFirstTimeBeforeRead = true,
            onConfirm = { divs ->
                viewModel.confirmFirstTimeColumnDividers(firstTimeColType, divs)
            },
            onResetDefaults = {
                viewModel.resetScanColumnDividers(firstTimeColType)
            },
            onDismiss = {
                viewModel.dismissColumnSetupQueue()
            }
        )
    } else {
        val manualTarget = manualColumnSetupTarget
        if (manualTarget != null) {
            val (colType, clickedSample) = manualTarget
            val sampleForType = clickedSample ?: when (colType) {
                RegisterPageType.USG -> scanState.usgPages.firstOrNull()
                RegisterPageType.PATHOLOGY -> scanState.pathologyPages.firstOrNull()
            }
            ColumnDividerSetupDialog(
                pageType = colType,
                initialDividers = prefs.columnDividersFor(colType),
                samplePhoto = sampleForType,
                isFirstTimeBeforeRead = false,
                onConfirm = { divs ->
                    manualColumnSetupTarget = null
                    viewModel.saveManualColumnDividers(
                        pageType = colType,
                        dividers = divs,
                        reReadPageId = clickedSample?.id
                    )
                },
                onResetDefaults = {
                    viewModel.resetScanColumnDividers(colType)
                },
                onDismiss = {
                    manualColumnSetupTarget = null
                }
            )
        }
    }

    if (showManualMergeDialog) {
        val selectedRows = scanState.reviewEntries.filter { it.id in scanState.selectedMergeRowIds }
        if (selectedRows.size >= 2) {
            ManualMergeConfirmDialog(
                selectedRows = selectedRows,
                onConfirm = { name, age, docMatch, rawDoc ->
                    showManualMergeDialog = false
                    viewModel.applyManualMerge(name, age, docMatch, rawDoc)
                },
                onDismiss = { showManualMergeDialog = false }
            )
        } else {
            showManualMergeDialog = false
        }
    }

    val activeMoveTarget = moveTestTarget
    if (activeMoveTarget != null) {
        val (srcEntryId, lineId) = activeMoveTarget
        val srcEntry = scanState.reviewEntries.firstOrNull { it.id == srcEntryId }
        val moveCandidates = scanState.reviewEntries.filterNot { it.id == srcEntryId }
        if (srcEntry != null && moveCandidates.isNotEmpty()) {
            MoveTestTargetDialog(
                sourceEntry = srcEntry,
                candidates = moveCandidates,
                onPickTarget = { targetId ->
                    viewModel.moveScannedTestToEntry(srcEntryId, lineId, targetId)
                    moveTestTarget = null
                },
                onDismiss = { moveTestTarget = null }
            )
        } else {
            moveTestTarget = null
        }
    }
}

@Composable
fun ScanMergePreviewRouteScreen(
    viewModel: LabViewModel,
    onClose: () -> Unit
) {
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val activeTests by viewModel.activeTests.collectAsStateWithLifecycle()
    var previewAddTestTarget by remember { mutableStateOf<PreviewAddTestTarget?>(null) }

    MergePreviewScreen(
        proposals = scanState.proposedMerges,
        droppedCardNotices = scanState.previewDroppedCardNotices,
        previewSnackbar = scanState.previewSnackbar,
        onToggleChecked = { viewModel.toggleProposedMergeChecked(it) },
        onMarkDifferentPerson = { viewModel.markDifferentPersonFromProposal(it) },
        onRemoveTest = { sourceEntryId, lineId ->
            viewModel.removeTestInMergePreview(sourceEntryId, lineId)
        },
        onUndoRemovedTest = { sourceEntryId, removedId ->
            viewModel.restoreRemovedTest(sourceEntryId, removedId)
        },
        onAddTestClick = { proposalId, primaryId, secondaryId, existingId ->
            previewAddTestTarget = PreviewAddTestTarget(
                proposalId = proposalId,
                primaryEntryId = primaryId,
                secondaryEntryId = secondaryId,
                targetExistingEntryId = existingId
            )
        },
        onAddedTestPriceChange = { sourceEntryId, lineId, pricePaise ->
            viewModel.updateTestPriceInMergePreview(sourceEntryId, lineId, pricePaise)
        },
        onUndoSnackbar = { viewModel.undoPreviewSnackbar() },
        onDismissSnackbar = { viewModel.dismissPreviewSnackbar() },
        onMergeSelected = {
            viewModel.applySelectedMerges()
            onClose()
        },
        onDismiss = {
            viewModel.closeMergePreview()
            onClose()
        }
    )

    val activePreviewAdd = previewAddTestTarget
    if (activePreviewAdd != null) {
        MultiSelectTestPickerDialog(
            tests = activeTests,
            onConfirm = { picked ->
                previewAddTestTarget = null
                viewModel.addTestsInMergePreview(
                    proposalId = activePreviewAdd.proposalId,
                    primaryEntryId = activePreviewAdd.primaryEntryId,
                    secondaryEntryId = activePreviewAdd.secondaryEntryId,
                    targetExistingEntryId = activePreviewAdd.targetExistingEntryId,
                    testsToAdd = picked
                )
            },
            onDismiss = { previewAddTestTarget = null }
        )
    }
}
