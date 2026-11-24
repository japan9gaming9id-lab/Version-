package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.Gender
import com.example.data.repository.EntrySaveRequest
import com.example.data.repository.EntryTestDraft
import com.example.domain.CommissionEngine
import com.example.domain.DateUtils
import com.example.domain.MoneyUtils
import com.example.ui.LabViewModel
import com.example.ui.components.DatePickerField
import com.example.ui.components.EmptyStateCard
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
    val lockedMonths by viewModel.lockedMonths.collectAsStateWithLifecycle()

    val existingEntry = remember(editingEntryId, entries) {
        editingEntryId?.let { id -> entries.firstOrNull { it.entry.id == id } }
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
    var isDirty by remember { mutableStateOf(false) }

    var showTestPicker by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var serialPreview by remember { mutableStateOf(1) }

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
                    level = t.levelSnapshot,
                    catalogPricePaise = t.catalogPricePaise,
                    entryPricePaise = t.entryPricePaise
                )
            }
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

    LaunchedEffect(entryDate, entries) {
        if (existingEntry != null && existingEntry.entry.entryDate == entryDate) {
            serialPreview = existingEntry.entry.serialNo
        } else {
            serialPreview = viewModel.previewNextSerial(entryDate)
        }
    }

    val isMonthLocked = remember(entryDate, lockedMonths) {
        val mk = DateUtils.monthKeyOf(entryDate)
        lockedMonths.any { it.monthKey == mk }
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
                DatePickerField(
                    label = str(R.string.entry_date),
                    dateIso = entryDate,
                    onDateSelected = {
                        entryDate = it
                        isDirty = true
                    }
                )
            }

            item {
                OutlinedTextField(
                    value = patientName,
                    onValueChange = { patientName = it; isDirty = true },
                    label = { Text(str(R.string.patient_name)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("patient_name_input")
                )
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

            // Referring Doctor Picker (Active only + Self / No Doctor)
            item {
                var expanded by remember { mutableStateOf(false) }
                val displayDoc = selectedDoctor?.name ?: str(R.string.self_no_doctor)
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = it }
                ) {
                    OutlinedTextField(
                        value = displayDoc,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(str(R.string.referring_doctor)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .testTag("doctor_picker_field")
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(str(R.string.self_no_doctor), fontWeight = FontWeight.SemiBold) },
                            onClick = {
                                selectedDoctorId = null
                                isDirty = true
                                expanded = false
                            }
                        )
                        activeDoctors.forEach { doc ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(doc.name, fontWeight = FontWeight.Medium)
                                        if (doc.clinic.isNotBlank()) {
                                            Text(doc.clinic, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                },
                                onClick = {
                                    selectedDoctorId = doc.id
                                    isDirty = true
                                    expanded = false
                                }
                            )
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
                                    Text(line.testName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "${line.category} • ${line.level.name} • Catalog: ${MoneyUtils.formatPaise(line.catalogPricePaise)}",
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
                Button(
                    onClick = {
                        when {
                            patientName.isBlank() -> errorMessage = "Please enter patient name."
                            selectedTests.isEmpty() -> errorMessage = "Please add at least one USG test."
                            isMonthLocked -> errorMessage = "Month is locked."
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
                                        notes = notes
                                    ),
                                    onSuccess = { saved ->
                                        isDirty = false
                                        viewModel.emitMessage("Saved Serial #${saved.entry.serialNo}")
                                        onSaved()
                                    },
                                    onError = { err -> errorMessage = err }
                                )
                            }
                        }
                    },
                    enabled = !isMonthLocked,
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

    if (showTestPicker) {
        TestPickerDialog(
            tests = activeTests,
            onLoadPresets = { viewModel.loadStandardUsgTests() },
            onSelect = { catalog ->
                selectedTests = selectedTests + EntryTestDraft(
                    draftId = UUID.randomUUID().toString(),
                    testId = catalog.id,
                    testName = catalog.name,
                    category = catalog.category,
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

@Composable
private fun TestPickerDialog(
    tests: List<TestCatalogEntity>,
    onLoadPresets: () -> Unit,
    onSelect: (TestCatalogEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(tests, query) {
        if (query.isBlank()) tests
        else tests.filter {
            it.name.contains(query, ignoreCase = true) ||
                it.category.contains(query, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.pick_test)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search USG test…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (tests.isEmpty()) {
                    Text(
                        text = "No tests in catalog yet.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = onLoadPresets) {
                        Text(str(R.string.load_standard_usg))
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.id }) { test ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                onClick = { onSelect(test) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(test.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${test.category} • ${test.level.name}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        MoneyUtils.formatPaise(test.defaultPricePaise),
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(str(R.string.close)) }
        }
    )
}
