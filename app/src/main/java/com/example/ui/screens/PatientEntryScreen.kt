package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionSource
import com.example.data.model.Gender
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.repository.EntrySaveRequest
import com.example.data.repository.EntryTestDraft
import com.example.data.repository.PatientEntrySaveOutcome
import com.example.data.repository.PriceAdjustmentAuditInfo
import com.example.domain.AllocationLineInput
import com.example.domain.AllocationResult
import com.example.domain.CommissionEngine
import com.example.domain.DateUtils
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.ExistingEntryMatcher
import com.example.domain.MoneyUtils
import com.example.domain.NewEntryFormExistingMatch
import com.example.domain.PatientLedgerPlanner
import com.example.domain.PriceAllocationMode
import com.example.domain.PriceAllocator
import com.example.ui.LabViewModel
import com.example.ui.components.AddTestsToEntryDialog
import com.example.ui.components.CommissionUnitToggle
import com.example.ui.components.DateInputField
import com.example.ui.components.DepartmentBadge
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ManualCommissionBadge
import com.example.ui.components.PriceAllocationPanel
import com.example.ui.components.PricePreviewLine
import com.example.ui.components.SearchableDoctorPickerDialog
import com.example.ui.components.SearchableTestPickerDialog
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.str
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PatientEntryScreen(
    viewModel: LabViewModel,
    editingEntryId: String?,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val activeDoctors by viewModel.activeDoctors.collectAsStateWithLifecycle()
    val allDoctors by viewModel.doctors.collectAsStateWithLifecycle()
    val activeTests by viewModel.activeTests.collectAsStateWithLifecycle()
    val rates by viewModel.doctorTestRates.collectAsStateWithLifecycle()
    val settings by viewModel.commissionSettings.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val payments by viewModel.payments.collectAsStateWithLifecycle()
    val lockedMonths by viewModel.lockedMonths.collectAsStateWithLifecycle()

    val existingEntry = remember(editingEntryId, entries) {
        editingEntryId?.let { id -> entries.firstOrNull { it.entry.id == id } }
    }
    val existingAutoState = remember(editingEntryId, payments) {
        if (editingEntryId == null) {
            false to 0L
        } else {
            val autoCls = PatientLedgerPlanner.classifyAutoPayments(payments)
            val isActive = autoCls.activeAutoEntryIds.contains(editingEntryId)
            val amt = if (isActive) {
                payments.filter { it.entryId == editingEntryId && autoCls.isAutoRelated(it) }
                    .sumOf { it.amountPaise }
                    .coerceAtLeast(0L)
            } else {
                0L
            }
            isActive to amt
        }
    }
    val existingHasActiveAutoPayment = existingAutoState.first
    val existingAutoPaidPaise = existingAutoState.second

    var initialized by remember { mutableStateOf(false) }
    var patientName by remember { mutableStateOf("") }
    var patientAge by remember { mutableStateOf("") }
    var patientGender by remember { mutableStateOf(Gender.MALE) }
    var patientMobile by remember { mutableStateOf("") }
    var entryDate by remember { mutableStateOf(DateUtils.todayIso()) }
    var selectedDoctorId by remember { mutableStateOf<String?>(null) }
    var selectedTests by remember { mutableStateOf<List<EntryTestDraft>>(emptyList()) }
    var lineCommInputs by remember { mutableStateOf<Map<String, Pair<CommissionRateType, String>>>(emptyMap()) }
    var receivedTotalText by remember { mutableStateOf("") }
    var allocationMode by remember { mutableStateOf(PriceAllocationMode.PROPORTIONAL) }
    var lockedLineIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var resplitNote by remember { mutableStateOf<String?>(null) }
    var discountText by remember { mutableStateOf("0") }
    var overrideType by remember { mutableStateOf(CommissionRateType.NONE) }
    var overrideValueText by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var payCommissionNow by remember { mutableStateOf(settings.autoPayOnEntrySave) }
    var payCheckboxTouched by remember { mutableStateOf(false) }
    var isDirty by remember { mutableStateOf(false) }

    var showTestPicker by remember { mutableStateOf(false) }
    var showDoctorPicker by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var nameFocused by remember { mutableStateOf(false) }
    var suppressSuggestions by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var serialPreview by remember { mutableStateOf(1) }
    var isDateValid by remember { mutableStateOf(true) }
    var dismissedSameDayEntryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var addTestsTargetEntry by remember { mutableStateOf<PatientEntryWithDetails?>(null) }
    var pendingMergeChoiceMatches by remember { mutableStateOf<List<NewEntryFormExistingMatch>?>(null) }
    var selectedChoiceTargetId by remember { mutableStateOf<String?>(null) }
    var pendingSaveRequest by remember { mutableStateOf<EntrySaveRequest?>(null) }
    var pendingZeroConfirmRequest by remember { mutableStateOf<Pair<EntrySaveRequest, Boolean>?>(null) }

    LaunchedEffect(settings.autoPayOnEntrySave, editingEntryId, existingHasActiveAutoPayment) {
        if (!payCheckboxTouched) {
            payCommissionNow = if (editingEntryId == null) {
                settings.autoPayOnEntrySave
            } else {
                settings.autoPayOnEntrySave && existingHasActiveAutoPayment
            }
        }
    }

    val lockedMonthSet = remember(lockedMonths) {
        lockedMonths.map { it.monthKey }.toSet()
    }

    LaunchedEffect(existingEntry) {
        if (!initialized && existingEntry != null) {
            val e = existingEntry.entry
            patientName = e.patientName
            patientAge = e.patientAge?.toString() ?: ""
            patientGender = e.patientGender
            patientMobile = e.patientMobile
            entryDate = e.entryDate
            selectedDoctorId = e.doctorId
            val commByTestId = existingEntry.commissions.associateBy { it.entryTestId }
            val loadedInputs = LinkedHashMap<String, Pair<CommissionRateType, String>>()
            selectedTests = existingEntry.tests.map { t ->
                val c = commByTestId[t.id]
                val isPerLineManual = c != null && c.commissionSource == CommissionSource.MANUAL
                val mType = if (isPerLineManual) c.rateType else CommissionRateType.NONE
                val mVal = if (isPerLineManual) c.rateValue else 0L
                if (isPerLineManual && mType != CommissionRateType.NONE) {
                    val textVal = when (mType) {
                        CommissionRateType.FIXED -> MoneyUtils.paiseToEditableRupees(mVal)
                        CommissionRateType.PERCENT -> MoneyUtils.bpsToEditablePercent(mVal.toInt())
                        CommissionRateType.NONE -> ""
                    }
                    loadedInputs[t.id] = mType to textVal
                }
                EntryTestDraft(
                    draftId = t.id,
                    testId = t.testId,
                    testName = t.testNameSnapshot,
                    category = t.categorySnapshot,
                    department = t.departmentSnapshot,
                    level = t.levelSnapshot,
                    catalogPricePaise = t.catalogPricePaise,
                    entryPricePaise = t.entryPricePaise,
                    listPricePaise = t.listPricePaise,
                    manualCommissionType = mType,
                    manualCommissionValue = mVal
                )
            }
            lineCommInputs = loadedInputs
            val hasAdjustedPrices = existingEntry.tests.any { it.listPricePaise != it.entryPricePaise }
            if (hasAdjustedPrices && e.discountPaise == 0L) {
                receivedTotalText = MoneyUtils.paiseToEditableRupees(e.finalCollectedPaise)
                discountText = "0"
            } else {
                receivedTotalText = ""
                discountText = MoneyUtils.paiseToEditableRupees(e.discountPaise)
            }
            allocationMode = PriceAllocationMode.PROPORTIONAL
            lockedLineIds = emptySet()
            resplitNote = null
            suppressSuggestions = true
            overrideType = e.manualOverrideType
            overrideValueText = when (e.manualOverrideType) {
                CommissionRateType.NONE -> ""
                CommissionRateType.PERCENT -> MoneyUtils.bpsToEditablePercent(e.manualOverrideValue.toInt())
                CommissionRateType.FIXED -> MoneyUtils.paiseToEditableRupees(e.manualOverrideValue)
            }
            notes = e.notes
            serialPreview = e.serialNo
            initialized = true
        } else if (!initialized && editingEntryId == null) {
            initialized = true
        }
    }

    LaunchedEffect(entryDate, isDateValid, entries) {
        if (!isDateValid) return@LaunchedEffect
        if (existingEntry != null && existingEntry.entry.entryDate == entryDate) {
            serialPreview = existingEntry.entry.serialNo
        } else {
            serialPreview = viewModel.previewNextSerial(entryDate)
        }
    }

    val isMonthLocked = remember(entryDate, lockedMonthSet) {
        lockedMonthSet.contains(DateUtils.monthKeyOf(entryDate))
    }

    val selectedDoctor: DoctorEntity? = remember(selectedDoctorId, allDoctors) {
        selectedDoctorId?.let { id -> allDoctors.firstOrNull { it.id == id } }
    }

    val doctorRatesMap = remember(selectedDoctorId, rates) {
        if (selectedDoctorId == null) emptyMap()
        else rates.filter { it.doctorId == selectedDoctorId }.associateBy { it.testId }
    }

    val parsedReceivedPaise = remember(receivedTotalText) {
        if (receivedTotalText.isBlank()) null else MoneyUtils.parseRupeesToPaise(receivedTotalText)
    }
    val allocationResult = remember(selectedTests, receivedTotalText, parsedReceivedPaise, allocationMode, lockedLineIds) {
        if (receivedTotalText.isNotBlank() && parsedReceivedPaise == null) {
            AllocationResult(
                listTotalPaise = selectedTests.sumOf { it.listPricePaise.coerceAtLeast(0L) },
                receivedTotalPaise = null,
                adjustedTotalPaise = selectedTests.sumOf { it.entryPricePaise.coerceAtLeast(0L) },
                discountPaise = 0L,
                overchargePaise = 0L,
                adjustedPricesByLineId = selectedTests.associate { it.draftId to it.entryPricePaise },
                lockedLineIds = if (allocationMode == PriceAllocationMode.MANUAL_LOCK) lockedLineIds else emptySet(),
                errorMessage = "Enter a valid amount",
                warningMessage = null
            )
        } else {
            PriceAllocator.allocateTotal(
                lines = selectedTests.map { line ->
                    AllocationLineInput(
                        lineId = line.draftId,
                        listPricePaise = line.listPricePaise.coerceAtLeast(0L),
                        lockedPricePaise = if (allocationMode == PriceAllocationMode.MANUAL_LOCK && line.draftId in lockedLineIds) {
                            line.entryPricePaise.coerceAtLeast(0L)
                        } else {
                            null
                        }
                    )
                },
                receivedPaise = parsedReceivedPaise,
                mode = allocationMode,
                lockedLineIds = lockedLineIds
            )
        }
    }

    val applyAllocationUpdate: (List<EntryTestDraft>, String, PriceAllocationMode, Set<String>, Boolean) -> Unit =
        { nextTests, nextRecText, nextMode, nextLocked, showResplitNote ->
            val validIds = nextTests.map { it.draftId }.toSet()
            val cleanedLocked = if (nextMode == PriceAllocationMode.MANUAL_LOCK) nextLocked.intersect(validIds) else emptySet()
            val parsedRec = if (nextRecText.isBlank()) null else MoneyUtils.parseRupeesToPaise(nextRecText)
            if (nextRecText.isBlank()) {
                selectedTests = nextTests.map { it.copy(entryPricePaise = it.listPricePaise.coerceAtLeast(0L)) }
                lockedLineIds = emptySet()
                resplitNote = null
            } else if (parsedRec == null) {
                selectedTests = nextTests
                lockedLineIds = cleanedLocked
                resplitNote = null
            } else {
                val res = PriceAllocator.allocateTotal(
                    lines = nextTests.map { l ->
                        AllocationLineInput(
                            lineId = l.draftId,
                            listPricePaise = l.listPricePaise.coerceAtLeast(0L),
                            lockedPricePaise = if (nextMode == PriceAllocationMode.MANUAL_LOCK && l.draftId in cleanedLocked) {
                                l.entryPricePaise.coerceAtLeast(0L)
                            } else {
                                null
                            }
                        )
                    },
                    receivedPaise = parsedRec,
                    mode = nextMode,
                    lockedLineIds = cleanedLocked
                )
                selectedTests = nextTests.map { l ->
                    l.copy(entryPricePaise = res.adjustedPricesByLineId[l.draftId] ?: l.entryPricePaise)
                }
                lockedLineIds = res.lockedLineIds
                resplitNote = if (showResplitNote && !res.hasError) {
                    "Total kept at ${MoneyUtils.formatPaise(parsedRec)}, prices re-split"
                } else {
                    null
                }
            }
        }

    val discountPaise = if (receivedTotalText.isNotBlank()) 0L else (MoneyUtils.parseRupeesToPaise(discountText) ?: 0L)
    val overrideValue = when (overrideType) {
        CommissionRateType.NONE -> 0L
        CommissionRateType.PERCENT -> (MoneyUtils.parsePercentToBps(overrideValueText) ?: 0).toLong()
        CommissionRateType.FIXED -> MoneyUtils.parseRupeesToPaise(overrideValueText) ?: 0L
    }

    val liveCommission = remember(selectedDoctor, selectedTests, discountPaise, overrideType, overrideValue, doctorRatesMap, settings) {
        CommissionEngine.calculateEntryCommissions(
            doctor = selectedDoctor,
            lines = selectedTests.map {
                CommissionEngine.TestLineInput(
                    tempLineId = it.draftId,
                    testId = it.testId,
                    testName = it.testName,
                    department = it.department,
                    level = it.level,
                    originalPricePaise = it.entryPricePaise,
                    manualCommissionType = it.manualCommissionType,
                    manualCommissionValue = it.manualCommissionValue
                )
            },
            discountPaise = discountPaise,
            manualOverrideType = overrideType,
            manualOverrideValue = overrideValue,
            doctorTestRates = doctorRatesMap,
            settings = settings
        )
    }
    val lineResultById = remember(liveCommission) {
        liveCommission.lineResults.associateBy { it.tempLineId }
    }
    val errExceedsPrice = str(R.string.commission_exceeds_price_error)
    val errNegative = str(R.string.commission_negative_error)
    val errInvalid = str(R.string.commission_invalid_error)
    val lineErrorsById = remember(selectedDoctor, selectedTests, lineCommInputs, errExceedsPrice, errNegative, errInvalid) {
        if (selectedDoctor == null) {
            emptyMap()
        } else {
            selectedTests.associate { line ->
                val pair = lineCommInputs[line.draftId]
                val unit = pair?.first ?: CommissionRateType.FIXED
                val rawText = pair?.second ?: ""
                val msg: String? = if (rawText.isBlank()) {
                    null
                } else {
                    val parsed = CommissionEngine.parseManualRateInput(rawText, unit)
                    if (parsed == null) {
                        errInvalid
                    } else {
                        when (CommissionEngine.validateLineManualCommission(line.entryPricePaise, unit, parsed)) {
                            CommissionEngine.LineCommissionValidation.Valid -> null
                            CommissionEngine.LineCommissionValidation.Negative -> errNegative
                            is CommissionEngine.LineCommissionValidation.ExceedsPrice -> errExceedsPrice
                        }
                    }
                }
                line.draftId to msg
            }
        }
    }
    val firstLineError = lineErrorsById.values.firstOrNull { !it.isNullOrBlank() }
    val patientSuggestions = remember(entries, patientName, nameFocused, suppressSuggestions) {
        if (!nameFocused || suppressSuggestions || patientName.trim().isEmpty()) {
            emptyList()
        } else {
            DoctorCommissionCalculator.suggestPatients(entries, patientName, limit = 6)
        }
    }

    val sameDayMatch = remember(
        editingEntryId,
        isMonthLocked,
        isDateValid,
        entries,
        patientName,
        patientAge,
        selectedDoctorId,
        entryDate
    ) {
        if (editingEntryId != null || isMonthLocked || !isDateValid || patientName.isBlank()) {
            null
        } else {
            ExistingEntryMatcher.findMatchesForNewEntryForm(
                patientName = patientName,
                patientAge = patientAge.toIntOrNull(),
                doctorId = selectedDoctorId,
                entryDate = entryDate,
                existingEntries = entries
            ).firstOrNull()
        }
    }
    val visibleSameDayMatch = remember(sameDayMatch, dismissedSameDayEntryIds) {
        sameDayMatch?.takeIf { it.targetEntry.entry.id !in dismissedSameDayEntryIds }
    }
    val msgMergedFmt = str(R.string.new_entry_merged_fmt)
    val msgMergedWithSkippedFmt = str(R.string.new_entry_merged_with_skipped_fmt)
    val msgAlreadyEnteredFmt = str(R.string.new_entry_already_entered_fmt)

    val handleBack = {
        if (isDirty) showDiscardDialog = true else onBack()
    }

    BackHandler(onBack = handleBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (editingEntryId == null) str(R.string.patient_entry_title) else str(R.string.edit_entry_title),
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = handleBack, modifier = Modifier.testTag("entry_back_btn")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Text(
                            text = "${str(R.string.serial_preview)}$serialPreview",
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isMonthLocked) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.Lock,
                                contentDescription = "Month Locked",
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = str(R.string.month_locked_banner),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage!!,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            item {
                DateInputField(
                    label = str(R.string.entry_date),
                    dateIso = entryDate,
                    onDateSelected = {
                        entryDate = it
                        isDirty = true
                    },
                    allowFutureDates = false,
                    lockedMonthKeys = lockedMonthSet,
                    showTodayButton = true,
                    onValidityChange = { isDateValid = it },
                    onUserModified = { isDirty = true },
                    testTagPrefix = "patient_entry_date"
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = patientName,
                        onValueChange = {
                            patientName = it
                            suppressSuggestions = false
                            isDirty = true
                        },
                        label = { Text(str(R.string.patient_name)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { state -> nameFocused = state.isFocused }
                            .testTag("patient_name_input")
                    )
                    if (patientSuggestions.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 3.dp,
                            shadowElevation = 2.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("patient_suggestions_card")
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text(
                                    text = str(R.string.previous_patients_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                                patientSuggestions.forEachIndexed { idx, sug ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                patientName = sug.patientName
                                                patientAge = sug.patientAge?.toString() ?: ""
                                                patientGender = sug.patientGender
                                                patientMobile = sug.patientMobile
                                                suppressSuggestions = true
                                                isDirty = true
                                            }
                                            .padding(horizontal = 6.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.History,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = sug.patientName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            val meta = listOfNotNull(
                                                sug.patientAge?.let { "$it yrs" },
                                                sug.patientGender.name,
                                                sug.patientMobile.ifBlank { null }
                                            ).joinToString(" • ")
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (idx < patientSuggestions.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = patientAge,
                        onValueChange = { if (it.all(Char::isDigit) && it.length <= 3) { patientAge = it; isDirty = true } },
                        label = { Text(str(R.string.patient_age)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(0.35f)
                    )
                    OutlinedTextField(
                        value = patientMobile,
                        onValueChange = { if (it.length <= 15) { patientMobile = it; isDirty = true } },
                        label = { Text(str(R.string.patient_mobile)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.weight(0.65f)
                    )
                }
            }

            item {
                Column {
                    Text(
                        text = str(R.string.patient_gender),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Gender.MALE to str(R.string.gender_male),
                            Gender.FEMALE to str(R.string.gender_female),
                            Gender.OTHER to str(R.string.gender_other)
                        ).forEach { (g, label) ->
                            FilterChip(
                                selected = patientGender == g,
                                onClick = { patientGender = g; isDirty = true },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            // Searchable Referring Doctor Picker (Active only + Self / No Doctor pinned at top)
            item {
                val displayDoc = selectedDoctor?.let { doc ->
                    if (doc.clinic.isNotBlank()) "${doc.name} • ${doc.clinic}" else doc.name
                } ?: str(R.string.self_no_doctor)
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = displayDoc,
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text(str(R.string.referring_doctor)) },
                        trailingIcon = {
                            Icon(Icons.Outlined.Search, contentDescription = str(R.string.select_doctor))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("doctor_picker_field")
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable { showDoctorPicker = true }
                    )
                }
            }

            if (visibleSameDayMatch != null) {
                item {
                    val matchedEntry = visibleSameDayMatch.targetEntry
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MedicoAmberTertiary.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("new_entry_same_patient_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = str(R.string.new_entry_same_patient_banner_fmt, matchedEntry.entry.serialNo),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${matchedEntry.entry.patientName} • ${matchedEntry.tests.joinToString(", ") { it.testNameSnapshot }} • ${MoneyUtils.formatPaise(matchedEntry.entry.finalCollectedPaise)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { addTestsTargetEntry = matchedEntry },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("new_entry_add_to_serial_btn")
                                ) {
                                    Text(str(R.string.new_entry_add_to_serial_fmt, matchedEntry.entry.serialNo))
                                }
                                OutlinedButton(
                                    onClick = {
                                        dismissedSameDayEntryIds = dismissedSameDayEntryIds + matchedEntry.entry.id
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("new_entry_create_new_btn")
                                ) {
                                    Text(str(R.string.new_entry_create_new_btn))
                                }
                            }
                        }
                    }
                }
            }

            // Tests Performed Header + Add Test Button
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = str(R.string.tests_performed),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedButton(
                        onClick = { showTestPicker = true },
                        modifier = Modifier.testTag("add_test_to_entry_btn")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = str(R.string.add_test), modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(str(R.string.add_test).removePrefix("+ "))
                    }
                }
            }

            if (selectedTests.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Outlined.MedicalServices,
                        title = str(R.string.pick_test),
                        actionLabel = str(R.string.add_test),
                        onAction = { showTestPicker = true }
                    )
                }
            } else {
                items(selectedTests, key = { it.draftId }) { line ->
                    var priceText by remember(line.draftId) {
                        mutableStateOf(MoneyUtils.paiseToEditableRupees(line.entryPricePaise))
                    }
                    LaunchedEffect(line.entryPricePaise) {
                        val currentParsed = MoneyUtils.parseRupeesToPaise(priceText)
                        if (currentParsed != line.entryPricePaise) {
                            priceText = MoneyUtils.paiseToEditableRupees(line.entryPricePaise)
                        }
                    }
                    val lineComm = lineResultById[line.draftId]
                    val currentPair = lineCommInputs[line.draftId]
                    val commUnit = currentPair?.first
                        ?: if (line.manualCommissionType == CommissionRateType.PERCENT) CommissionRateType.PERCENT else CommissionRateType.FIXED
                    val commText = currentPair?.second ?: ""
                    val lineError = lineErrorsById[line.draftId]
                    val isSelfDoctor = selectedDoctor == null
                    val isManualActive = !isSelfDoctor && lineComm?.commissionSource == CommissionSource.MANUAL
                    val autoHintPaise = lineComm?.autoCommissionPaise ?: 0L
                    val isLineLocked = allocationMode == PriceAllocationMode.MANUAL_LOCK && line.draftId in lockedLineIds

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = line.testName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        DepartmentBadge(department = line.department)
                                        if (isManualActive) {
                                            ManualCommissionBadge()
                                        }
                                        if (isLineLocked) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.primaryContainer
                                            ) {
                                                Text(
                                                    text = str(R.string.price_locked_tag),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    val sub = buildString {
                                        append(line.category)
                                        if (line.department == TestDepartment.USG) {
                                            append(" • ${line.level.name}")
                                        }
                                        append(" • Catalog: ${MoneyUtils.formatPaise(line.catalogPricePaise)}")
                                        if (line.listPricePaise != line.entryPricePaise) {
                                            append(" • List: ${MoneyUtils.formatPaise(line.listPricePaise)}")
                                        }
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val remaining = selectedTests.filterNot { it.draftId == line.draftId }
                                        lineCommInputs = lineCommInputs - line.draftId
                                        applyAllocationUpdate(
                                            remaining,
                                            receivedTotalText,
                                            allocationMode,
                                            lockedLineIds - line.draftId,
                                            receivedTotalText.isNotBlank()
                                        )
                                        isDirty = true
                                    }
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove test")
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = priceText,
                                    onValueChange = { txt ->
                                        priceText = txt
                                        val parsed = MoneyUtils.parseRupeesToPaise(txt)
                                        if (parsed != null && parsed >= 0L) {
                                            if (parsedReceivedPaise != null && allocationMode == PriceAllocationMode.MANUAL_LOCK) {
                                                val updated = selectedTests.map {
                                                    if (it.draftId == line.draftId) it.copy(entryPricePaise = parsed) else it
                                                }
                                                applyAllocationUpdate(
                                                    updated,
                                                    receivedTotalText,
                                                    PriceAllocationMode.MANUAL_LOCK,
                                                    lockedLineIds + line.draftId,
                                                    false
                                                )
                                            } else {
                                                val updated = selectedTests.map {
                                                    if (it.draftId == line.draftId) {
                                                        it.copy(listPricePaise = parsed, entryPricePaise = parsed)
                                                    } else {
                                                        it.copy(entryPricePaise = it.listPricePaise.coerceAtLeast(0L))
                                                    }
                                                }
                                                receivedTotalText = ""
                                                lockedLineIds = emptySet()
                                                resplitNote = null
                                                selectedTests = updated
                                            }
                                            isDirty = true
                                        }
                                    },
                                    label = { Text(str(R.string.price_rs)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(0.95f)
                                        .testTag("entry_test_price_${line.draftId}")
                                )
                                OutlinedTextField(
                                    value = if (isSelfDoctor) "" else commText,
                                    onValueChange = { txt ->
                                        lineCommInputs = lineCommInputs + (line.draftId to (commUnit to txt))
                                        if (txt.isBlank()) {
                                            selectedTests = selectedTests.map {
                                                if (it.draftId == line.draftId) {
                                                    it.copy(
                                                        manualCommissionType = CommissionRateType.NONE,
                                                        manualCommissionValue = 0L
                                                    )
                                                } else it
                                            }
                                        } else {
                                            val parsedVal = CommissionEngine.parseManualRateInput(txt, commUnit)
                                            if (parsedVal != null &&
                                                CommissionEngine.validateLineManualCommission(line.entryPricePaise, commUnit, parsedVal) ==
                                                CommissionEngine.LineCommissionValidation.Valid
                                            ) {
                                                selectedTests = selectedTests.map {
                                                    if (it.draftId == line.draftId) {
                                                        it.copy(
                                                            manualCommissionType = commUnit,
                                                            manualCommissionValue = parsedVal
                                                        )
                                                    } else it
                                                }
                                            }
                                        }
                                        isDirty = true
                                    },
                                    enabled = !isSelfDoctor,
                                    isError = lineError != null,
                                    label = {
                                        Text(
                                            if (commUnit == CommissionRateType.PERCENT) "${str(R.string.commission_label)} (%)"
                                            else "${str(R.string.commission_label)} (₹)"
                                        )
                                    },
                                    placeholder = {
                                        Text(
                                            text = if (isSelfDoctor) {
                                                "₹0"
                                            } else {
                                                str(R.string.auto_commission_hint_fmt, MoneyUtils.formatPaise(autoHintPaise))
                                            },
                                            maxLines = 1
                                        )
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1.15f)
                                        .testTag("entry_test_comm_${line.draftId}")
                                )
                                CommissionUnitToggle(
                                    selectedType = commUnit,
                                    enabled = !isSelfDoctor,
                                    onSelectType = { newUnit ->
                                        if (newUnit == commUnit) return@CommissionUnitToggle
                                        if (commText.isBlank()) {
                                            lineCommInputs = lineCommInputs + (line.draftId to (newUnit to ""))
                                        } else {
                                            val oldParsed = CommissionEngine.parseManualRateInput(commText, commUnit)
                                            val currentPaise = if (oldParsed != null && oldParsed >= 0L) {
                                                CommissionEngine.computeManualLineCommissionPaise(line.entryPricePaise, commUnit, oldParsed)
                                            } else null
                                            val convertedText = when {
                                                currentPaise == null -> ""
                                                newUnit == CommissionRateType.FIXED ->
                                                    MoneyUtils.paiseToEditableRupees(currentPaise)
                                                newUnit == CommissionRateType.PERCENT -> {
                                                    if (line.entryPricePaise > 0L) {
                                                        val bps = ((currentPaise * 10000L + line.entryPricePaise / 2L) / line.entryPricePaise).toInt()
                                                        MoneyUtils.bpsToEditablePercent(bps)
                                                    } else "0"
                                                }
                                                else -> ""
                                            }
                                            val nextVal = if (convertedText.isNotBlank()) {
                                                CommissionEngine.parseManualRateInput(convertedText, newUnit) ?: 0L
                                            } else 0L
                                            lineCommInputs = lineCommInputs + (line.draftId to (newUnit to convertedText))
                                            selectedTests = selectedTests.map {
                                                if (it.draftId == line.draftId) {
                                                    if (convertedText.isBlank()) {
                                                        it.copy(manualCommissionType = CommissionRateType.NONE, manualCommissionValue = 0L)
                                                    } else {
                                                        it.copy(manualCommissionType = newUnit, manualCommissionValue = nextVal)
                                                    }
                                                } else it
                                            }
                                        }
                                        isDirty = true
                                    },
                                    testTagPrefix = "entry_test_unit_${line.draftId}",
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                            if (lineError != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = lineError,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.testTag("entry_test_comm_error_${line.draftId}")
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "${str(R.string.commission_label)}: ${MoneyUtils.formatPaise(lineComm?.commissionPaise ?: 0L)}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = if (isSelfDoctor) {
                                            str(R.string.self_no_doctor)
                                        } else {
                                            val autoText = str(R.string.auto_commission_hint_fmt, MoneyUtils.formatPaise(autoHintPaise))
                                            "${lineComm?.sourceRule?.name ?: ""} • $autoText"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!isSelfDoctor && (commText.isNotBlank() || line.manualCommissionType != CommissionRateType.NONE)) {
                                    TextButton(
                                        onClick = {
                                            lineCommInputs = lineCommInputs + (line.draftId to (commUnit to ""))
                                            selectedTests = selectedTests.map {
                                                if (it.draftId == line.draftId) {
                                                    it.copy(
                                                        manualCommissionType = CommissionRateType.NONE,
                                                        manualCommissionValue = 0L
                                                    )
                                                } else it
                                            }
                                            isDirty = true
                                        },
                                        modifier = Modifier.testTag("entry_test_reset_auto_${line.draftId}")
                                    ) {
                                        Text(str(R.string.reset_to_auto), style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Total Amount Received (Auto-split) & Discount
            if (selectedTests.isNotEmpty()) {
                item {
                    PriceAllocationPanel(
                        previewLines = selectedTests.map { l ->
                            PricePreviewLine(
                                lineId = l.draftId,
                                testName = l.testName,
                                listPricePaise = l.listPricePaise.coerceAtLeast(0L),
                                adjustedPricePaise = l.entryPricePaise.coerceAtLeast(0L),
                                isLocked = allocationMode == PriceAllocationMode.MANUAL_LOCK && l.draftId in lockedLineIds
                            )
                        },
                        allocationResult = allocationResult,
                        receivedTotalText = receivedTotalText,
                        allocationMode = allocationMode,
                        totalCommissionPaise = liveCommission.totalCommissionPaise,
                        resplitNote = resplitNote,
                        testTagPrefix = "entry_alloc",
                        onReceivedTotalTextChange = { raw ->
                            receivedTotalText = raw
                            resplitNote = null
                            applyAllocationUpdate(selectedTests, raw, allocationMode, lockedLineIds, false)
                            isDirty = true
                        },
                        onAllocationModeChange = { nextMode ->
                            allocationMode = nextMode
                            val nextLocked = if (nextMode == PriceAllocationMode.PROPORTIONAL) emptySet() else lockedLineIds
                            applyAllocationUpdate(selectedTests, receivedTotalText, nextMode, nextLocked, false)
                            isDirty = true
                        },
                        onResetToListPrices = {
                            receivedTotalText = ""
                            lockedLineIds = emptySet()
                            resplitNote = null
                            selectedTests = selectedTests.map {
                                it.copy(entryPricePaise = it.listPricePaise.coerceAtLeast(0L))
                            }
                            isDirty = true
                        }
                    )
                }
            }

            if (receivedTotalText.isBlank()) {
                item {
                    OutlinedTextField(
                        value = discountText,
                        onValueChange = { discountText = it; isDirty = true },
                        label = { Text(str(R.string.discount_rs)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = str(R.string.manual_commission_override),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = overrideType == CommissionRateType.NONE,
                            onClick = { overrideType = CommissionRateType.NONE; isDirty = true },
                            label = { Text(str(R.string.override_auto)) }
                        )
                        FilterChip(
                            selected = overrideType != CommissionRateType.NONE,
                            onClick = {
                                if (overrideType == CommissionRateType.NONE) {
                                    overrideType = CommissionRateType.FIXED
                                    isDirty = true
                                }
                            },
                            label = { Text(str(R.string.commission_label)) }
                        )
                    }
                    if (overrideType != CommissionRateType.NONE) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = overrideValueText,
                                onValueChange = { overrideValueText = it; isDirty = true },
                                label = {
                                    Text(
                                        if (overrideType == CommissionRateType.PERCENT) "Commission %"
                                        else "Fixed Commission (₹)"
                                    )
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("entry_override_value_input")
                            )
                            CommissionUnitToggle(
                                selectedType = overrideType,
                                onSelectType = { overrideType = it; isDirty = true },
                                testTagPrefix = "entry_override_unit"
                            )
                        }
                    }
                }
            }

            // Live Totals Card
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val summaryOriginalPaise = if (allocationResult.isActive) {
                            allocationResult.listTotalPaise
                        } else {
                            liveCommission.totalOriginalPricePaise
                        }
                        val summaryDiscountPaise = if (allocationResult.isActive) {
                            allocationResult.discountPaise
                        } else {
                            liveCommission.discountPaise
                        }
                        SummaryLine(str(R.string.original_total), MoneyUtils.formatPaise(summaryOriginalPaise))
                        SummaryLine(str(R.string.discount_rs), "-${MoneyUtils.formatPaise(summaryDiscountPaise)}")
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        SummaryLine(str(R.string.final_collected), MoneyUtils.formatPaise(liveCommission.finalCollectedPaise), bold = true)
                        SummaryLine(
                            str(R.string.total_commission),
                            MoneyUtils.formatPaise(liveCommission.totalCommissionPaise),
                            bold = true,
                            highlight = true
                        )
                    }
                }
            }

            item {
                val canAutoPay = settings.autoPayOnEntrySave
                val checked = canAutoPay && payCommissionNow
                val willAutoPay = checked && selectedDoctor != null && liveCommission.totalCommissionPaise > 0L
                val reasonText = when {
                    !canAutoPay -> str(R.string.reason_auto_pay_off)
                    !payCommissionNow -> str(R.string.reason_pay_now_unchecked)
                    selectedDoctor == null -> str(R.string.reason_self_doctor)
                    else -> str(R.string.reason_zero_commission)
                }
                val paymentStatusText = if (editingEntryId != null) {
                    when {
                        existingHasActiveAutoPayment && willAutoPay && existingAutoPaidPaise != liveCommission.totalCommissionPaise ->
                            str(
                                R.string.payment_info_auto_sync_diff_fmt,
                                MoneyUtils.formatPaise(existingAutoPaidPaise),
                                MoneyUtils.formatPaise(liveCommission.totalCommissionPaise)
                            )
                        existingHasActiveAutoPayment && willAutoPay ->
                            str(R.string.payment_info_auto_sync_unchanged_fmt, MoneyUtils.formatPaise(existingAutoPaidPaise))
                        existingHasActiveAutoPayment ->
                            str(R.string.payment_info_auto_remove_fmt, MoneyUtils.formatPaise(existingAutoPaidPaise))
                        willAutoPay ->
                            str(R.string.payment_info_will_record_fmt, MoneyUtils.formatPaise(liveCommission.totalCommissionPaise))
                        else ->
                            str(R.string.payment_info_no_auto_pay_fmt, reasonText)
                    }
                } else {
                    if (willAutoPay) {
                        str(R.string.payment_info_will_record_fmt, MoneyUtils.formatPaise(liveCommission.totalCommissionPaise))
                    } else {
                        str(R.string.payment_info_no_auto_pay_fmt, reasonText)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("entry_payment_info_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AccountBalanceWallet,
                                contentDescription = str(R.string.payment_info_title),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = str(R.string.payment_info_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = paymentStatusText,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = canAutoPay) {
                                payCommissionNow = !payCommissionNow
                                payCheckboxTouched = true
                                isDirty = true
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                enabled = canAutoPay,
                                onCheckedChange = { isChecked ->
                                    payCommissionNow = isChecked
                                    payCheckboxTouched = true
                                    isDirty = true
                                },
                                modifier = Modifier.testTag("pay_commission_now_checkbox")
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = str(R.string.pay_commission_now),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = if (canAutoPay) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (canAutoPay) {
                                        "${str(R.string.auto_pay_method)}: ${settings.autoPayMethod.name}"
                                    } else {
                                        str(R.string.auto_pay_off_in_settings)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item {
                val submitEntryRequest: (EntrySaveRequest, Boolean) -> Unit = { req, bypassAuto ->
                    viewModel.saveOrAutoMergePatientEntry(
                        request = req,
                        bypassAutoMerge = bypassAuto,
                        onOutcome = { outcome ->
                            when (outcome) {
                                is PatientEntrySaveOutcome.SavedNew -> {
                                    val result = outcome.result
                                    isDirty = false
                                    if (result.autoPaidPaise > 0L) {
                                        viewModel.emitMessage(
                                            "Entry saved. Commission ${MoneyUtils.formatPaise(result.autoPaidPaise)} paid to ${result.details.entry.doctorNameSnapshot}"
                                        )
                                    } else {
                                        viewModel.emitMessage("Saved Serial #${result.details.entry.serialNo}")
                                    }
                                    onSaved()
                                }
                                is PatientEntrySaveOutcome.Merged -> {
                                    val res = outcome.result
                                    isDirty = false
                                    val addedJoined = res.addedTestNames.joinToString(", ")
                                    val msg = if (res.skippedTestNames.isNotEmpty()) {
                                        String.format(
                                            msgMergedWithSkippedFmt,
                                            res.targetSerialNo,
                                            addedJoined,
                                            res.skippedTestNames.joinToString(", ")
                                        )
                                    } else {
                                        String.format(msgMergedFmt, res.targetSerialNo, addedJoined)
                                    }
                                    viewModel.emitMessage(msg)
                                    onSaved()
                                }
                                is PatientEntrySaveOutcome.AlreadyEntered -> {
                                    isDirty = false
                                    viewModel.emitMessage(
                                        String.format(msgAlreadyEnteredFmt, outcome.targetEntry.entry.serialNo)
                                    )
                                    onSaved()
                                }
                                is PatientEntrySaveOutcome.NeedsMergeChoice -> {
                                    pendingSaveRequest = req
                                    selectedChoiceTargetId = if (outcome.candidates.size == 1) {
                                        outcome.candidates.first().targetEntry.entry.id
                                    } else {
                                        null
                                    }
                                    pendingMergeChoiceMatches = outcome.candidates
                                }
                            }
                        },
                        onError = { err -> errorMessage = err }
                    )
                }

                Button(
                    onClick = {
                        when {
                            isMonthLocked -> errorMessage = "This month is locked."
                            !isDateValid -> errorMessage = "Please enter a valid date (DD/MM/YYYY)."
                            patientName.isBlank() -> errorMessage = "Please enter patient name."
                            selectedTests.isEmpty() -> errorMessage = "Please add at least one test."
                            allocationResult.hasError -> errorMessage = allocationResult.errorMessage
                            firstLineError != null -> errorMessage = firstLineError
                            else -> {
                                errorMessage = null
                                val hasPriceAdj = receivedTotalText.isNotBlank() ||
                                    selectedTests.any { it.listPricePaise != it.entryPricePaise }
                                val priceAdjInfo = if (hasPriceAdj) {
                                    PriceAdjustmentAuditInfo(
                                        listTotalPaise = allocationResult.listTotalPaise,
                                        receivedTotalPaise = parsedReceivedPaise ?: selectedTests.sumOf { it.entryPricePaise },
                                        allocationMode = allocationMode
                                    )
                                } else {
                                    null
                                }
                                val request = EntrySaveRequest(
                                    existingEntryId = editingEntryId,
                                    entryDate = entryDate,
                                    patientName = patientName,
                                    patientAge = patientAge.toIntOrNull(),
                                    patientGender = patientGender,
                                    patientMobile = patientMobile,
                                    doctorId = selectedDoctorId,
                                    tests = selectedTests,
                                    discountPaise = discountPaise,
                                    manualOverrideType = overrideType,
                                    manualOverrideValue = overrideValue,
                                    notes = notes,
                                    payCommissionNow = settings.autoPayOnEntrySave && payCommissionNow,
                                    autoPayMethod = settings.autoPayMethod,
                                    priceAdjustment = priceAdjInfo
                                )
                                val bypassForDismissed = visibleSameDayMatch == null && sameDayMatch != null
                                if (parsedReceivedPaise == 0L) {
                                    pendingZeroConfirmRequest = request to bypassForDismissed
                                } else {
                                    submitEntryRequest(request, bypassForDismissed)
                                }
                            }
                        }
                    },
                    enabled = isDateValid && !isMonthLocked && firstLineError == null && !allocationResult.hasError,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("save_patient_entry_btn")
                ) {
                    Text(str(R.string.save_entry), fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showDoctorPicker) {
        SearchableDoctorPickerDialog(
            doctors = activeDoctors,
            allowSelf = true,
            onSelectDoctor = { doc ->
                selectedDoctorId = doc?.id
                isDirty = true
                showDoctorPicker = false
            },
            onDismiss = { showDoctorPicker = false }
        )
    }

    if (showTestPicker) {
        SearchableTestPickerDialog(
            tests = activeTests,
            onReplaceStandardTests = { viewModel.replaceCatalogWithStandardTests() },
            onSelect = { catalog ->
                val newDraft = EntryTestDraft(
                    draftId = UUID.randomUUID().toString(),
                    testId = catalog.id,
                    testName = catalog.name,
                    category = catalog.category,
                    department = catalog.department,
                    level = catalog.level,
                    catalogPricePaise = catalog.defaultPricePaise,
                    entryPricePaise = catalog.defaultPricePaise,
                    listPricePaise = catalog.defaultPricePaise
                )
                applyAllocationUpdate(
                    selectedTests + newDraft,
                    receivedTotalText,
                    allocationMode,
                    lockedLineIds,
                    receivedTotalText.isNotBlank()
                )
                isDirty = true
                showTestPicker = false
            },
            onDismiss = { showTestPicker = false }
        )
    }

    if (addTestsTargetEntry != null) {
        val target = addTestsTargetEntry!!
        val targetDoc = target.entry.doctorId?.let { id -> allDoctors.firstOrNull { it.id == id } }
        val targetDocRates = remember(targetDoc, rates) {
            if (targetDoc == null) emptyMap()
            else rates.filter { it.doctorId == targetDoc.id }.associateBy { it.testId }
        }
        AddTestsToEntryDialog(
            targetEntry = target,
            doctor = targetDoc,
            activeTests = activeTests,
            doctorRates = targetDocRates,
            settings = settings,
            initialTests = selectedTests,
            onReplaceStandardTests = { viewModel.replaceCatalogWithStandardTests() },
            onConfirmMerge = { req ->
                viewModel.mergeTestsIntoExistingEntry(
                    request = req.copy(
                        incomingGender = patientGender,
                        incomingMobile = patientMobile
                    ),
                    onSuccess = {
                        addTestsTargetEntry = null
                        isDirty = false
                        onSaved()
                    },
                    onError = { err ->
                        addTestsTargetEntry = null
                        errorMessage = err
                    }
                )
            },
            onDismiss = { addTestsTargetEntry = null }
        )
    }

    if (pendingMergeChoiceMatches != null && pendingSaveRequest != null) {
        val matches = pendingMergeChoiceMatches!!
        val req = pendingSaveRequest!!
        val selectedMatch = selectedChoiceTargetId?.let { tid ->
            matches.firstOrNull { it.targetEntry.entry.id == tid }
        }
        AlertDialog(
            onDismissRequest = {
                pendingMergeChoiceMatches = null
                selectedChoiceTargetId = null
            },
            title = { Text(str(R.string.merge_choice_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = str(R.string.merge_choice_dialog_msg_fmt, matches.size),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (matches.size > 1) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            matches.forEach { m ->
                                val testsSummary = m.targetEntry.tests.joinToString(", ") { it.testNameSnapshot }.ifBlank { "-" }
                                FilterChip(
                                    selected = m.targetEntry.entry.id == selectedChoiceTargetId,
                                    onClick = { selectedChoiceTargetId = m.targetEntry.entry.id },
                                    label = {
                                        Text("#${m.targetEntry.entry.serialNo} • $testsSummary • ${MoneyUtils.formatPaise(m.targetEntry.entry.finalCollectedPaise)}")
                                    },
                                    modifier = Modifier.testTag("merge_choice_chip_${m.targetEntry.entry.serialNo}")
                                )
                            }
                        }
                    }
                    if (selectedMatch != null) {
                        val e = selectedMatch.targetEntry
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "#${e.entry.serialNo} • ${e.entry.patientName}" +
                                        (e.entry.patientAge?.let { " ($it)" } ?: ""),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${e.tests.joinToString(", ") { it.testNameSnapshot }} • ${MoneyUtils.formatPaise(e.entry.finalCollectedPaise)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (selectedMatch.isUnsure) {
                                    Text(
                                        text = str(R.string.scan_unsure_resolve_hint),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = {
                                pendingMergeChoiceMatches = null
                                selectedChoiceTargetId = null
                                pendingSaveRequest = null
                            },
                            modifier = Modifier.testTag("merge_choice_skip_btn")
                        ) {
                            Text(str(R.string.scan_action_skip))
                        }
                        OutlinedButton(
                            onClick = {
                                pendingMergeChoiceMatches = null
                                selectedChoiceTargetId = null
                                pendingSaveRequest = null
                                viewModel.saveOrAutoMergePatientEntry(
                                    request = req,
                                    bypassAutoMerge = true,
                                    onOutcome = { outcome ->
                                        if (outcome is PatientEntrySaveOutcome.SavedNew) {
                                            isDirty = false
                                            viewModel.emitMessage("Saved Serial #${outcome.result.details.entry.serialNo}")
                                            onSaved()
                                        }
                                    },
                                    onError = { err -> errorMessage = err }
                                )
                            },
                            modifier = Modifier.testTag("merge_choice_save_new_btn")
                        ) {
                            Text(str(R.string.scan_action_save_new))
                        }
                    }
                    Button(
                        enabled = selectedChoiceTargetId != null,
                        onClick = {
                            val targetId = selectedChoiceTargetId ?: return@Button
                            pendingMergeChoiceMatches = null
                            selectedChoiceTargetId = null
                            pendingSaveRequest = null
                            viewModel.saveOrAutoMergePatientEntry(
                                request = req,
                                explicitMergeTargetEntryId = targetId,
                                onOutcome = { outcome ->
                                    when (outcome) {
                                        is PatientEntrySaveOutcome.Merged -> {
                                            val res = outcome.result
                                            isDirty = false
                                            val addedJoined = res.addedTestNames.joinToString(", ")
                                            val msg = if (res.skippedTestNames.isNotEmpty()) {
                                                String.format(
                                                    msgMergedWithSkippedFmt,
                                                    res.targetSerialNo,
                                                    addedJoined,
                                                    res.skippedTestNames.joinToString(", ")
                                                )
                                            } else {
                                                String.format(msgMergedFmt, res.targetSerialNo, addedJoined)
                                            }
                                            viewModel.emitMessage(msg)
                                            onSaved()
                                        }
                                        is PatientEntrySaveOutcome.AlreadyEntered -> {
                                            isDirty = false
                                            viewModel.emitMessage(
                                                String.format(msgAlreadyEnteredFmt, outcome.targetEntry.entry.serialNo)
                                            )
                                            onSaved()
                                        }
                                        else -> Unit
                                    }
                                },
                                onError = { err -> errorMessage = err }
                            )
                        },
                        modifier = Modifier.testTag("merge_choice_merge_btn")
                    ) {
                        Text(str(R.string.scan_action_merge_existing))
                    }
                }
            }
        )
    }

    val zeroPending = pendingZeroConfirmRequest
    if (zeroPending != null) {
        AlertDialog(
            onDismissRequest = { pendingZeroConfirmRequest = null },
            title = { Text(str(R.string.zero_received_confirm_title)) },
            text = { Text(str(R.string.zero_received_confirm_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingZeroConfirmRequest = null
                        val (req, bypassAuto) = zeroPending
                        viewModel.saveOrAutoMergePatientEntry(
                            request = req,
                            bypassAutoMerge = bypassAuto,
                            onOutcome = { outcome ->
                                when (outcome) {
                                    is PatientEntrySaveOutcome.SavedNew -> {
                                        isDirty = false
                                        viewModel.emitMessage("Saved Serial #${outcome.result.details.entry.serialNo}")
                                        onSaved()
                                    }
                                    is PatientEntrySaveOutcome.Merged -> {
                                        val res = outcome.result
                                        isDirty = false
                                        val addedJoined = res.addedTestNames.joinToString(", ")
                                        val msg = if (res.skippedTestNames.isNotEmpty()) {
                                            String.format(
                                                msgMergedWithSkippedFmt,
                                                res.targetSerialNo,
                                                addedJoined,
                                                res.skippedTestNames.joinToString(", ")
                                            )
                                        } else {
                                            String.format(msgMergedFmt, res.targetSerialNo, addedJoined)
                                        }
                                        viewModel.emitMessage(msg)
                                        onSaved()
                                    }
                                    is PatientEntrySaveOutcome.AlreadyEntered -> {
                                        isDirty = false
                                        viewModel.emitMessage(
                                            String.format(msgAlreadyEnteredFmt, outcome.targetEntry.entry.serialNo)
                                        )
                                        onSaved()
                                    }
                                    is PatientEntrySaveOutcome.NeedsMergeChoice -> {
                                        pendingSaveRequest = req
                                        selectedChoiceTargetId = if (outcome.candidates.size == 1) {
                                            outcome.candidates.first().targetEntry.entry.id
                                        } else {
                                            null
                                        }
                                        pendingMergeChoiceMatches = outcome.candidates
                                    }
                                }
                            },
                            onError = { err -> errorMessage = err }
                        )
                    },
                    modifier = Modifier.testTag("confirm_zero_received_btn")
                ) { Text(str(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingZeroConfirmRequest = null }) {
                    Text(str(R.string.cancel))
                }
            }
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(str(R.string.unsaved_changes_title)) },
            text = { Text(str(R.string.unsaved_changes_msg)) },
            confirmButton = {
                TextButton(onClick = { showDiscardDialog = false; onBack() }) {
                    Text(str(R.string.discard), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(str(R.string.keep_editing))
                }
            }
        )
    }
}

@Composable
private fun SummaryLine(label: String, value: String, bold: Boolean = false, highlight: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = JetBrainsMono,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}
