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
import com.example.data.model.CommissionRateType
import com.example.data.model.Gender
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.repository.EntrySaveRequest
import com.example.data.repository.EntryTestDraft
import com.example.domain.CommissionEngine
import com.example.domain.DateUtils
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.MoneyUtils
import com.example.ui.LabViewModel
import com.example.ui.components.DateInputField
import com.example.ui.components.DepartmentBadge
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SearchableDoctorPickerDialog
import com.example.ui.components.SearchableTestPickerDialog
import com.example.ui.theme.JetBrainsMono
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
    val existingHasActiveAutoPayment = remember(editingEntryId, payments) {
        if (editingEntryId == null) false
        else {
            val reversedIds = payments.mapNotNull { it.reversedPaymentId }.toHashSet()
            payments.any {
                it.entryId == editingEntryId &&
                    it.source == PaymentSource.AUTO &&
                    !it.isReversal &&
                    it.amountPaise > 0L &&
                    !reversedIds.contains(it.id)
            }
        }
    }

    var initialized by remember { mutableStateOf(false) }
    var patientName by remember { mutableStateOf("") }
    var patientAge by remember { mutableStateOf("") }
    var patientGender by remember { mutableStateOf(Gender.MALE) }
    var patientMobile by remember { mutableStateOf("") }
    var entryDate by remember { mutableStateOf(DateUtils.todayIso()) }
    var selectedDoctorId by remember { mutableStateOf<String?>(null) }
    var selectedTests by remember { mutableStateOf<List<EntryTestDraft>>(emptyList()) }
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
            selectedTests = existingEntry.tests.map { t ->
                EntryTestDraft(
                    draftId = t.id,
                    testId = t.testId,
                    testName = t.testNameSnapshot,
                    category = t.categorySnapshot,
                    department = t.departmentSnapshot,
                    level = t.levelSnapshot,
                    catalogPricePaise = t.catalogPricePaise,
                    entryPricePaise = t.entryPricePaise
                )
            }
            suppressSuggestions = true
            discountText = MoneyUtils.paiseToEditableRupees(e.discountPaise)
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

    val discountPaise = MoneyUtils.parseRupeesToPaise(discountText) ?: 0L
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
                    originalPricePaise = it.entryPricePaise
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
    val patientSuggestions = remember(entries, patientName, nameFocused, suppressSuggestions) {
        if (!nameFocused || suppressSuggestions || patientName.trim().isEmpty()) {
            emptyList()
        } else {
            DoctorCommissionCalculator.suggestPatients(entries, patientName, limit = 6)
        }
    }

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
                    val lineComm = lineResultById[line.draftId]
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
                                    }
                                    val sub = buildString {
                                        append(line.category)
                                        if (line.department == TestDepartment.USG) {
                                            append(" • ${line.level.name}")
                                        }
                                        append(" • Catalog: ${MoneyUtils.formatPaise(line.catalogPricePaise)}")
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        selectedTests = selectedTests.filterNot { it.draftId == line.draftId }
                                        isDirty = true
                                    }
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove test")
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedTextField(
                                    value = priceText,
                                    onValueChange = { txt ->
                                        priceText = txt
                                        val parsed = MoneyUtils.parseRupeesToPaise(txt)
                                        if (parsed != null && parsed >= 0L) {
                                            selectedTests = selectedTests.map {
                                                if (it.draftId == line.draftId) it.copy(entryPricePaise = parsed) else it
                                            }
                                            isDirty = true
                                        }
                                    },
                                    label = { Text(str(R.string.price_rs)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "Comm: ${MoneyUtils.formatPaise(lineComm?.commissionPaise ?: 0L)}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = lineComm?.sourceRule?.name ?: "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Discount & Manual Commission Override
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

            item {
                Column {
                    Text(
                        text = str(R.string.manual_commission_override),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            CommissionRateType.NONE to str(R.string.override_auto),
                            CommissionRateType.PERCENT to str(R.string.override_percent),
                            CommissionRateType.FIXED to str(R.string.override_fixed)
                        ).forEach { (type, label) ->
                            FilterChip(
                                selected = overrideType == type,
                                onClick = { overrideType = type; isDirty = true },
                                label = { Text(label) }
                            )
                        }
                    }
                    if (overrideType != CommissionRateType.NONE) {
                        Spacer(modifier = Modifier.height(8.dp))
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
                            modifier = Modifier.fillMaxWidth()
                        )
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
                        SummaryLine(str(R.string.original_total), MoneyUtils.formatPaise(liveCommission.totalOriginalPricePaise))
                        SummaryLine(str(R.string.discount_rs), "-${MoneyUtils.formatPaise(liveCommission.discountPaise)}")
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

            item {
                Button(
                    onClick = {
                        when {
                            isMonthLocked -> errorMessage = "This month is locked."
                            !isDateValid -> errorMessage = "Please enter a valid date (DD/MM/YYYY)."
                            patientName.isBlank() -> errorMessage = "Please enter patient name."
                            selectedTests.isEmpty() -> errorMessage = "Please add at least one test."
                            else -> {
                                errorMessage = null
                                viewModel.savePatientEntry(
                                    request = EntrySaveRequest(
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
                                        autoPayMethod = settings.autoPayMethod
                                    ),
                                    onSuccess = { result ->
                                        isDirty = false
                                        if (result.autoPaidPaise > 0L) {
                                            viewModel.emitMessage(
                                                "Entry saved. Commission ${MoneyUtils.formatPaise(result.autoPaidPaise)} paid to ${result.details.entry.doctorNameSnapshot}"
                                            )
                                        } else {
                                            viewModel.emitMessage("Saved Serial #${result.details.entry.serialNo}")
                                        }
                                        onSaved()
                                    },
                                    onError = { err -> errorMessage = err }
                                )
                            }
                        }
                    },
                    enabled = isDateValid && !isMonthLocked,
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
                selectedTests = selectedTests + EntryTestDraft(
                    draftId = UUID.randomUUID().toString(),
                    testId = catalog.id,
                    testName = catalog.name,
                    category = catalog.category,
                    department = catalog.department,
                    level = catalog.level,
                    catalogPricePaise = catalog.defaultPricePaise,
                    entryPricePaise = catalog.defaultPricePaise
                )
                isDirty = true
                showTestPicker = false
            },
            onDismiss = { showTestPicker = false }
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
