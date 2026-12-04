package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.model.CommissionSource
import com.example.data.model.TestDepartment
import com.example.domain.DateUtils
import com.example.domain.MoneyUtils
import com.example.ui.LabViewModel
import com.example.ui.components.AddTestsToEntryDialog
import com.example.ui.components.DepartmentBadge
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ManualCommissionBadge
import com.example.ui.components.SearchableDoctorPickerDialog
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.str

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntriesScreen(
    viewModel: LabViewModel,
    onNewEntry: () -> Unit,
    onEditEntry: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val doctors by viewModel.doctors.collectAsStateWithLifecycle()
    val activeTests by viewModel.activeTests.collectAsStateWithLifecycle()
    val doctorRates by viewModel.doctorTestRates.collectAsStateWithLifecycle()
    val commSettings by viewModel.commissionSettings.collectAsStateWithLifecycle()
    val lockedMonths by viewModel.lockedMonths.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var selectedDoctorId by remember { mutableStateOf<String?>(null) }
    var selectedDateFilter by remember { mutableStateOf<String?>(null) }
    var showDoctorMenu by remember { mutableStateOf(false) }
    var showDateMenu by remember { mutableStateOf(false) }

    var selectedEntry by remember { mutableStateOf<PatientEntryWithDetails?>(null) }
    var confirmDeleteEntry by remember { mutableStateOf<PatientEntryWithDetails?>(null) }
    var addTestsTargetEntryId by remember { mutableStateOf<String?>(null) }

    val availableDates = remember(entries) {
        entries.map { it.entry.entryDate }.distinct().sortedDescending()
    }
    val lockedMonthSet = remember(lockedMonths) { lockedMonths.map { it.monthKey }.toHashSet() }
    val doctorById = remember(doctors) { doctors.associateBy { it.id } }

    val filteredEntries = remember(entries, searchQuery, selectedDoctorId, selectedDateFilter) {
        entries.filter { item ->
            val q = searchQuery.trim()
            val matchesQuery = q.isEmpty() ||
                item.entry.patientName.contains(q, ignoreCase = true) ||
                item.entry.doctorNameSnapshot.contains(q, ignoreCase = true) ||
                item.entry.serialNo.toString() == q ||
                "#${item.entry.serialNo}" == q ||
                item.entry.patientMobile.contains(q)
            val matchesDoc = selectedDoctorId == null || item.entry.doctorId == selectedDoctorId
            val matchesDate = selectedDateFilter == null || item.entry.entryDate == selectedDateFilter
            matchesQuery && matchesDoc && matchesDate
        }
    }

    val hasActiveFilters = searchQuery.isNotBlank() || selectedDoctorId != null || selectedDateFilter != null

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(str(R.string.search_entries_hint)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search") },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("entries_search_input")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = selectedDoctorId != null,
                    onClick = { showDoctorMenu = true },
                    label = {
                        val docName = doctors.firstOrNull { it.id == selectedDoctorId }?.let { d ->
                            if (d.clinic.isNotBlank()) "${d.name} (${d.clinic})" else d.name
                        } ?: str(R.string.filter_all_doctors)
                        Text(docName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                )

                FilterChip(
                    selected = selectedDateFilter != null,
                    onClick = { showDateMenu = true },
                    label = { Text(selectedDateFilter ?: str(R.string.filter_date)) }
                )
                DropdownMenu(expanded = showDateMenu, onDismissRequest = { showDateMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("All Dates") },
                        onClick = { selectedDateFilter = null; showDateMenu = false }
                    )
                    availableDates.forEach { dt ->
                        DropdownMenuItem(
                            text = { Text(dt) },
                            onClick = { selectedDateFilter = dt; showDateMenu = false }
                        )
                    }
                }

                if (hasActiveFilters) {
                    TextButton(
                        onClick = {
                            searchQuery = ""
                            selectedDoctorId = null
                            selectedDateFilter = null
                        },
                        modifier = Modifier.testTag("clear_filters_btn")
                    ) {
                        Text(str(R.string.clear_filters))
                    }
                }
            }
        }

        if (filteredEntries.isEmpty()) {
            BoxEmptyWrapper {
                EmptyStateCard(
                    icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                    title = str(R.string.no_entries_found),
                    actionLabel = if (hasActiveFilters) str(R.string.clear_filters) else str(R.string.new_entry),
                    onAction = {
                        if (hasActiveFilters) {
                            searchQuery = ""
                            selectedDoctorId = null
                            selectedDateFilter = null
                        } else {
                            onNewEntry()
                        }
                    }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredEntries, key = { it.entry.id }) { item ->
                    val isLocked = lockedMonthSet.contains(DateUtils.monthKeyOf(item.entry.entryDate))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedEntry = item }
                            .testTag("entry_card_${item.entry.serialNo}")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "#${item.entry.serialNo}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = item.entry.patientName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isLocked) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Icon(
                                            Icons.Outlined.Lock,
                                            contentDescription = "Locked",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.height(14.dp)
                                        )
                                    }
                                }
                                val entryDocName = if (item.entry.doctorId == null) {
                                    str(R.string.self_no_doctor)
                                } else {
                                    doctorById[item.entry.doctorId]?.name
                                        ?: item.entry.doctorNameSnapshot.takeIf { it.isNotBlank() && it != "Self / No Doctor" }
                                        ?: "Doctor"
                                }
                                Text(
                                    text = "${item.entry.entryDate} • $entryDocName",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.tests.joinToString(", ") { it.testNameSnapshot },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = MoneyUtils.formatPaise(item.entry.finalCollectedPaise),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Comm ${MoneyUtils.formatPaise(item.entry.totalCommissionPaise)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMono,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val activeSheetEntry = remember(selectedEntry, entries) {
        selectedEntry?.let { sel -> entries.firstOrNull { it.entry.id == sel.entry.id } ?: sel }
    }
    activeSheetEntry?.let { item ->
        val isMonthLocked = lockedMonthSet.contains(DateUtils.monthKeyOf(item.entry.entryDate))
        ModalBottomSheet(onDismissRequest = { selectedEntry = null }) {
            val sheetDocName = if (item.entry.doctorId == null) {
                str(R.string.self_no_doctor)
            } else {
                doctorById[item.entry.doctorId]?.name
                    ?: item.entry.doctorNameSnapshot.takeIf { it.isNotBlank() && it != "Self / No Doctor" }
                    ?: "Doctor"
            }
            ReceiptDetailSheet(
                item = item,
                resolvedDoctorName = sheetDocName,
                isMonthLocked = isMonthLocked,
                onAddTests = {
                    addTestsTargetEntryId = item.entry.id
                },
                onEdit = {
                    selectedEntry = null
                    onEditEntry(item.entry.id)
                },
                onDelete = {
                    confirmDeleteEntry = item
                }
            )
        }
    }

    val addTestsTarget = remember(addTestsTargetEntryId, entries) {
        addTestsTargetEntryId?.let { id -> entries.firstOrNull { it.entry.id == id } }
    }
    if (addTestsTarget != null) {
        val targetDoc = addTestsTarget.entry.doctorId?.let { doctorById[it] }
        val targetDocRates = remember(targetDoc, doctorRates) {
            if (targetDoc == null) emptyMap()
            else doctorRates.filter { it.doctorId == targetDoc.id }.associateBy { it.testId }
        }
        AddTestsToEntryDialog(
            targetEntry = addTestsTarget,
            doctor = targetDoc,
            activeTests = activeTests,
            doctorRates = targetDocRates,
            settings = commSettings,
            onReplaceStandardTests = { viewModel.replaceCatalogWithStandardTests() },
            onConfirmMerge = { req ->
                viewModel.mergeTestsIntoExistingEntry(
                    request = req,
                    onSuccess = {
                        addTestsTargetEntryId = null
                    }
                )
            },
            onDismiss = { addTestsTargetEntryId = null }
        )
    }

    confirmDeleteEntry?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDeleteEntry = null },
            title = { Text(str(R.string.delete_entry)) },
            text = { Text(str(R.string.delete_entry_confirm)) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        viewModel.deletePatientEntry(item.entry.id)
                        confirmDeleteEntry = null
                        selectedEntry = null
                    }
                ) { Text(str(R.string.delete_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteEntry = null }) { Text(str(R.string.cancel)) }
            }
        )
    }

    if (showDoctorMenu) {
        SearchableDoctorPickerDialog(
            doctors = doctors,
            allowSelf = false,
            neutralOptionLabel = str(R.string.filter_all_doctors),
            onSelectDoctor = { doc ->
                selectedDoctorId = doc?.id
                showDoctorMenu = false
            },
            onDismiss = { showDoctorMenu = false }
        )
    }
}

@Composable
private fun ReceiptDetailSheet(
    item: PatientEntryWithDetails,
    resolvedDoctorName: String,
    isMonthLocked: Boolean,
    onAddTests: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val commByTestId = remember(item) { item.commissions.associateBy { it.entryTestId } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = str(R.string.lab_brand_name).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${str(R.string.entry_receipt)} • #${item.entry.serialNo}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = DateUtils.formatDisplayDate(item.entry.entryDate),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMono
            )
        }

        HorizontalDivider()

        Text(
            text = "${item.entry.patientName} (${item.entry.patientAge?.let { "$it yrs, " } ?: ""}${item.entry.patientGender.name})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        if (item.entry.patientMobile.isNotBlank()) {
            Text("Mobile: ${item.entry.patientMobile}", style = MaterialTheme.typography.bodySmall)
        }
        Text(
            text = "${str(R.string.referring_doctor)}: $resolvedDoctorName",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider()

        item.tests.forEach { t ->
            val comm = commByTestId[t.id]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            t.testNameSnapshot,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        DepartmentBadge(department = t.departmentSnapshot)
                    }
                    val detailSub = buildString {
                        if (t.departmentSnapshot == TestDepartment.USG) {
                            append("${t.levelSnapshot.name} • ")
                        }
                        append(comm?.sourceRule?.name ?: "")
                    }
                    Text(
                        text = detailSub,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        MoneyUtils.formatPaise(t.entryPricePaise),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = JetBrainsMono
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "Comm ${MoneyUtils.formatPaise(comm?.commissionPaise ?: 0L)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMono,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (comm?.commissionSource == CommissionSource.MANUAL) {
                            ManualCommissionBadge()
                        }
                    }
                }
            }
        }

        HorizontalDivider()

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(str(R.string.original_total), style = MaterialTheme.typography.bodySmall)
            Text(MoneyUtils.formatPaise(item.entry.totalOriginalPricePaise), fontFamily = JetBrainsMono)
        }
        if (item.entry.discountPaise > 0L) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(str(R.string.discount_rs), style = MaterialTheme.typography.bodySmall)
                Text("-${MoneyUtils.formatPaise(item.entry.discountPaise)}", fontFamily = JetBrainsMono)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(str(R.string.final_collected), fontWeight = FontWeight.Bold)
            Text(MoneyUtils.formatPaise(item.entry.finalCollectedPaise), fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(str(R.string.total_commission), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(
                MoneyUtils.formatPaise(item.entry.totalCommissionPaise),
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (isMonthLocked) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = str(R.string.month_locked_banner),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onAddTests,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("entry_detail_add_tests_btn")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = str(R.string.add_tests_action))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.add_tests_action))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onEdit,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = str(R.string.edit_action))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(str(R.string.edit_action))
                    }
                    Button(
                        onClick = onDelete,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = str(R.string.delete_action))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(str(R.string.delete_action))
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxEmptyWrapper(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.Center
    ) {
        content()
    }
}
