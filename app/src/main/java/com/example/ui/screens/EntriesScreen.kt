package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.domain.DateUtils
import com.example.domain.PatientLedgerPlanner
import com.example.ui.LabViewModel
import com.example.ui.components.AddTestsToEntryDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.EntryActionRowCard
import com.example.ui.components.EntrySelectionBar
import com.example.ui.components.MultiDeleteEntriesDialog
import com.example.ui.components.ReceiptDetailSheet
import com.example.ui.components.SearchableDoctorPickerDialog
import com.example.ui.components.SingleDeleteEntryDialog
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
    val payments by viewModel.payments.collectAsStateWithLifecycle()
    val isDeletingEntries by viewModel.isDeletingEntries.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var selectedDoctorId by remember { mutableStateOf<String?>(null) }
    var selectedDateFilter by remember { mutableStateOf<String?>(null) }
    var showDoctorMenu by remember { mutableStateOf(false) }
    var showDateMenu by remember { mutableStateOf(false) }

    var selectedEntry by remember { mutableStateOf<PatientEntryWithDetails?>(null) }
    var confirmDeleteEntry by remember { mutableStateOf<PatientEntryWithDetails?>(null) }
    var addTestsTargetEntryId by remember { mutableStateOf<String?>(null) }

    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedEntryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showMultiDeleteConfirm by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    val availableDates = remember(entries) {
        entries.map { it.entry.entryDate }.distinct().sortedDescending()
    }
    val lockedMonthSet = remember(lockedMonths) { lockedMonths.map { it.monthKey }.toHashSet() }
    val doctorById = remember(doctors) { doctors.associateBy { it.id } }
    val autoCls = remember(payments) { PatientLedgerPlanner.classifyAutoPayments(payments) }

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

    val selectableIds = remember(filteredEntries, lockedMonthSet) {
        filteredEntries
            .filter { !lockedMonthSet.contains(DateUtils.monthKeyOf(it.entry.entryDate)) }
            .mapTo(HashSet()) { it.entry.id }
    }
    val effectiveSelectedIds = remember(selectedEntryIds, selectableIds) {
        selectedEntryIds.intersect(selectableIds)
    }

    BackHandler(enabled = isSelectionMode) {
        isSelectionMode = false
        selectedEntryIds = emptySet()
    }

    val hasActiveFilters = searchQuery.isNotBlank() || selectedDoctorId != null || selectedDateFilter != null

    Column(modifier = modifier.fillMaxSize()) {
        if (isSelectionMode) {
            EntrySelectionBar(
                selectedCount = effectiveSelectedIds.size,
                isDeleting = isDeletingEntries,
                onClose = {
                    isSelectionMode = false
                    selectedEntryIds = emptySet()
                },
                onSelectAll = {
                    selectedEntryIds = selectableIds
                },
                onDeleteSelected = {
                    if (effectiveSelectedIds.isNotEmpty()) {
                        showMultiDeleteConfirm = true
                    }
                }
            )
        }

        if (isDeletingEntries) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("entries_deleting_indicator")
            )
        }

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
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("entries_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredEntries, key = { it.entry.id }) { item ->
                    val isLocked = lockedMonthSet.contains(DateUtils.monthKeyOf(item.entry.entryDate))
                    val entryDocName = if (item.entry.doctorId == null) {
                        str(R.string.self_no_doctor)
                    } else {
                        doctorById[item.entry.doctorId]?.name
                            ?: item.entry.doctorNameSnapshot.takeIf { it.isNotBlank() && it != "Self / No Doctor" }
                            ?: "Doctor"
                    }
                    val testsSummary = item.tests.joinToString(", ") { it.testNameSnapshot }
                    val isRowSelected = effectiveSelectedIds.contains(item.entry.id)

                    EntryActionRowCard(
                        item = item,
                        subtitleLine1 = "${item.entry.entryDate} • $entryDocName",
                        subtitleLine2 = testsSummary,
                        isLocked = isLocked,
                        isSelectionMode = isSelectionMode,
                        isSelected = isRowSelected,
                        onClick = {
                            if (isSelectionMode) {
                                if (!isLocked) {
                                    selectedEntryIds = if (isRowSelected) {
                                        effectiveSelectedIds - item.entry.id
                                    } else {
                                        effectiveSelectedIds + item.entry.id
                                    }
                                }
                            } else {
                                selectedEntry = item
                            }
                        },
                        onLongClick = {
                            if (!isLocked) {
                                isSelectionMode = true
                                selectedEntryIds = setOf(item.entry.id)
                            }
                        },
                        onDeleteClick = {
                            confirmDeleteEntry = item
                        },
                        cardTestTag = "entry_card_${item.entry.serialNo}",
                        trashTestTag = "entry_delete_btn_${item.entry.serialNo}",
                        lockTestTag = "entry_locked_icon_${item.entry.serialNo}",
                        checkboxTestTag = "entry_select_checkbox_${item.entry.serialNo}"
                    )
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
        SingleDeleteEntryDialog(
            item = item,
            hasActiveAutoPayment = autoCls.activeAutoEntryIds.contains(item.entry.id),
            onConfirm = {
                viewModel.deletePatientEntry(item.entry.id)
                confirmDeleteEntry = null
                selectedEntry = null
            },
            onDismiss = { confirmDeleteEntry = null }
        )
    }

    if (showMultiDeleteConfirm) {
        val targetItems = filteredEntries.filter { effectiveSelectedIds.contains(it.entry.id) }
        if (targetItems.isEmpty()) {
            showMultiDeleteConfirm = false
        } else {
            MultiDeleteEntriesDialog(
                items = targetItems,
                hasAnyAutoPayment = targetItems.any { autoCls.activeAutoEntryIds.contains(it.entry.id) },
                onConfirm = {
                    showMultiDeleteConfirm = false
                    viewModel.deletePatientEntries(targetItems.map { it.entry.id }) {
                        isSelectionMode = false
                        selectedEntryIds = emptySet()
                    }
                },
                onDismiss = { showMultiDeleteConfirm = false }
            )
        }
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
