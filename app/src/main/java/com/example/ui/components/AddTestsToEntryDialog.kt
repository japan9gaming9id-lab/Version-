package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.repository.EntryMergeRequest
import com.example.data.repository.EntryTestDraft
import com.example.data.repository.PriceAdjustmentAuditInfo
import com.example.domain.AllocationLineInput
import com.example.domain.AllocationResult
import com.example.domain.CommissionEngine
import com.example.domain.ExistingEntryMatcher
import com.example.domain.MoneyUtils
import com.example.domain.PriceAllocationMode
import com.example.domain.PriceAllocator
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str
import java.util.UUID

@Composable
fun AddTestsToEntryDialog(
    targetEntry: PatientEntryWithDetails,
    doctor: DoctorEntity?,
    activeTests: List<TestCatalogEntity>,
    doctorRates: Map<String, DoctorTestRateEntity>,
    settings: CommissionSettingsEntity,
    initialTests: List<EntryTestDraft> = emptyList(),
    onReplaceStandardTests: () -> Unit,
    onConfirmMerge: (EntryMergeRequest) -> Unit,
    onDismiss: () -> Unit
) {
    var addedTests by remember(targetEntry.entry.id) { mutableStateOf(initialTests) }
    var lineCommInputs by remember(targetEntry.entry.id) {
        mutableStateOf(
            initialTests.associate { t ->
                val txt = when (t.manualCommissionType) {
                    CommissionRateType.FIXED -> MoneyUtils.paiseToEditableRupees(t.manualCommissionValue)
                    CommissionRateType.PERCENT -> MoneyUtils.bpsToEditablePercent(t.manualCommissionValue.toInt())
                    CommissionRateType.NONE -> ""
                }
                val unit = if (t.manualCommissionType == CommissionRateType.NONE) CommissionRateType.FIXED else t.manualCommissionType
                t.draftId to (unit to txt)
            }
        )
    }
    var receivedTotalText by remember(targetEntry.entry.id) { mutableStateOf("") }
    var allocationMode by remember(targetEntry.entry.id) { mutableStateOf(PriceAllocationMode.PROPORTIONAL) }
    var lockedLineIds by remember(targetEntry.entry.id) { mutableStateOf<Set<String>>(emptySet()) }
    var resplitNote by remember(targetEntry.entry.id) { mutableStateOf<String?>(null) }
    var pendingZeroConfirm by remember { mutableStateOf<EntryMergeRequest?>(null) }
    var payCommissionNow by remember(targetEntry.entry.id, settings.autoPayOnEntrySave) {
        mutableStateOf(settings.autoPayOnEntrySave && doctor != null)
    }
    var showTestPicker by remember { mutableStateOf(false) }

    val isSelfDoctor = doctor == null
    val overrideType = if (targetEntry.entry.manualOverrideType == CommissionRateType.FIXED) {
        CommissionRateType.NONE
    } else {
        targetEntry.entry.manualOverrideType
    }
    val overrideValue = if (targetEntry.entry.manualOverrideType == CommissionRateType.FIXED) {
        0L
    } else {
        targetEntry.entry.manualOverrideValue
    }

    val newTestsOnly = remember(addedTests, targetEntry) {
        addedTests.filter { line ->
            !ExistingEntryMatcher.isTestAlreadyPresent(
                testId = line.testId,
                testName = line.testName,
                department = line.department,
                existingTests = targetEntry.tests,
                allowPathologyXrayFallback = false
            )
        }
    }

    val parsedReceivedPaise = remember(receivedTotalText) {
        if (receivedTotalText.isBlank()) null else MoneyUtils.parseRupeesToPaise(receivedTotalText)
    }
    val allocationResult = remember(newTestsOnly, receivedTotalText, parsedReceivedPaise, allocationMode, lockedLineIds) {
        if (receivedTotalText.isNotBlank() && parsedReceivedPaise == null) {
            AllocationResult(
                listTotalPaise = newTestsOnly.sumOf { it.listPricePaise.coerceAtLeast(0L) },
                receivedTotalPaise = null,
                adjustedTotalPaise = newTestsOnly.sumOf { it.entryPricePaise.coerceAtLeast(0L) },
                discountPaise = 0L,
                overchargePaise = 0L,
                adjustedPricesByLineId = newTestsOnly.associate { it.draftId to it.entryPricePaise },
                lockedLineIds = if (allocationMode == PriceAllocationMode.MANUAL_LOCK) lockedLineIds else emptySet(),
                errorMessage = "Enter a valid amount",
                warningMessage = null
            )
        } else {
            PriceAllocator.allocateTotal(
                lines = newTestsOnly.map { l ->
                    AllocationLineInput(
                        lineId = l.draftId,
                        listPricePaise = l.listPricePaise.coerceAtLeast(0L),
                        lockedPricePaise = if (allocationMode == PriceAllocationMode.MANUAL_LOCK && l.draftId in lockedLineIds) {
                            l.entryPricePaise.coerceAtLeast(0L)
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
        { nextAll, nextRecText, nextMode, nextLocked, showResplitNote ->
            val nextNewOnly = nextAll.filter { line ->
                !ExistingEntryMatcher.isTestAlreadyPresent(
                    testId = line.testId,
                    testName = line.testName,
                    department = line.department,
                    existingTests = targetEntry.tests,
                    allowPathologyXrayFallback = false
                )
            }
            val validIds = nextNewOnly.map { it.draftId }.toSet()
            val cleanedLocked = if (nextMode == PriceAllocationMode.MANUAL_LOCK) nextLocked.intersect(validIds) else emptySet()
            val parsedRec = if (nextRecText.isBlank()) null else MoneyUtils.parseRupeesToPaise(nextRecText)
            if (nextRecText.isBlank()) {
                addedTests = nextAll.map { it.copy(entryPricePaise = it.listPricePaise.coerceAtLeast(0L)) }
                lockedLineIds = emptySet()
                resplitNote = null
            } else if (parsedRec == null) {
                addedTests = nextAll
                lockedLineIds = cleanedLocked
                resplitNote = null
            } else {
                val res = PriceAllocator.allocateTotal(
                    lines = nextNewOnly.map { l ->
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
                addedTests = nextAll.map { l ->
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

    val addedCommissionResult = remember(doctor, newTestsOnly, doctorRates, settings, overrideType, overrideValue) {
        CommissionEngine.calculateEntryCommissions(
            doctor = doctor,
            lines = newTestsOnly.map {
                CommissionEngine.TestLineInput(
                    tempLineId = it.draftId,
                    testId = it.testId,
                    testName = it.testName,
                    level = it.level,
                    originalPricePaise = it.entryPricePaise,
                    department = it.department,
                    manualCommissionType = it.manualCommissionType,
                    manualCommissionValue = it.manualCommissionValue
                )
            },
            discountPaise = 0L,
            manualOverrideType = overrideType,
            manualOverrideValue = overrideValue,
            doctorTestRates = doctorRates,
            settings = settings
        )
    }
    val lineResultById = remember(addedCommissionResult) {
        addedCommissionResult.lineResults.associateBy { it.tempLineId }
    }

    val errExceedsPrice = str(R.string.commission_exceeds_price_error)
    val errNegative = str(R.string.commission_negative_error)
    val errInvalid = str(R.string.commission_invalid_error)
    val lineErrorsById = remember(isSelfDoctor, newTestsOnly, lineCommInputs, errExceedsPrice, errNegative, errInvalid) {
        if (isSelfDoctor) {
            emptyMap()
        } else {
            newTestsOnly.associate { line ->
                val pair = lineCommInputs[line.draftId]
                val unit = pair?.first ?: CommissionRateType.FIXED
                val raw = pair?.second ?: ""
                val msg = if (raw.isBlank()) {
                    null
                } else {
                    val parsed = CommissionEngine.parseManualRateInput(raw, unit)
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
    val hasValidationError = lineErrorsById.values.any { !it.isNullOrBlank() }

    val afterTestCount = targetEntry.tests.size + newTestsOnly.size
    val afterTotalPaise = (
        (targetEntry.entry.totalOriginalPricePaise + addedCommissionResult.totalOriginalPricePaise) -
            targetEntry.entry.discountPaise
        ).coerceAtLeast(0L)
    val afterCommissionPaise = targetEntry.entry.totalCommissionPaise + addedCommissionResult.totalCommissionPaise

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = str(R.string.add_tests_to_serial_fmt, targetEntry.entry.serialNo),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${targetEntry.entry.patientName} • ${doctor?.name ?: str(R.string.self_no_doctor)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (targetEntry.tests.isNotEmpty()) {
                    Text(
                        text = str(
                            R.string.add_tests_existing_count_fmt,
                            targetEntry.tests.size,
                            targetEntry.tests.joinToString(", ") { it.testNameSnapshot }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedButton(
                    onClick = { showTestPicker = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_tests_dialog_pick_btn")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.add_test).removePrefix("+ "))
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(addedTests, key = { it.draftId }) { line ->
                        val lineComm = lineResultById[line.draftId]
                        val commPair = lineCommInputs[line.draftId]
                        val commUnit = commPair?.first ?: CommissionRateType.FIXED
                        val commText = commPair?.second ?: ""
                        val autoHintPaise = lineComm?.autoCommissionPaise ?: 0L
                        val lineErr = lineErrorsById[line.draftId]
                        val isDuplicateInExisting = ExistingEntryMatcher.isTestAlreadyPresent(
                            testId = line.testId,
                            testName = line.testName,
                            department = line.department,
                            existingTests = targetEntry.tests,
                            allowPathologyXrayFallback = false
                        )

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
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
                                        Text(
                                            text = line.testName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        DepartmentBadge(department = line.department)
                                    }
                                    IconButton(
                                        onClick = {
                                            val remaining = addedTests.filterNot { it.draftId == line.draftId }
                                            lineCommInputs = lineCommInputs - line.draftId
                                            applyAllocationUpdate(
                                                remaining,
                                                receivedTotalText,
                                                allocationMode,
                                                lockedLineIds - line.draftId,
                                                receivedTotalText.isNotBlank()
                                            )
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = str(R.string.delete_action),
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                if (isDuplicateInExisting) {
                                    Text(
                                        text = str(R.string.add_tests_duplicate_hint),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    var priceText by remember(line.draftId) {
                                        mutableStateOf(MoneyUtils.paiseToEditableRupees(line.entryPricePaise))
                                    }
                                    LaunchedEffect(line.entryPricePaise) {
                                        val cur = MoneyUtils.parseRupeesToPaise(priceText)
                                        if (cur != line.entryPricePaise) {
                                            priceText = MoneyUtils.paiseToEditableRupees(line.entryPricePaise)
                                        }
                                    }
                                    OutlinedTextField(
                                        value = priceText,
                                        onValueChange = { txt ->
                                            priceText = txt
                                            val newPaise = (MoneyUtils.parseRupeesToPaise(txt) ?: 0L).coerceAtLeast(0L)
                                            if (parsedReceivedPaise != null && allocationMode == PriceAllocationMode.MANUAL_LOCK) {
                                                val updated = addedTests.map {
                                                    if (it.draftId == line.draftId) it.copy(entryPricePaise = newPaise) else it
                                                }
                                                applyAllocationUpdate(
                                                    updated,
                                                    receivedTotalText,
                                                    PriceAllocationMode.MANUAL_LOCK,
                                                    lockedLineIds + line.draftId,
                                                    false
                                                )
                                            } else {
                                                addedTests = addedTests.map {
                                                    if (it.draftId == line.draftId) {
                                                        it.copy(listPricePaise = newPaise, entryPricePaise = newPaise)
                                                    } else {
                                                        it.copy(entryPricePaise = it.listPricePaise.coerceAtLeast(0L))
                                                    }
                                                }
                                                receivedTotalText = ""
                                                lockedLineIds = emptySet()
                                                resplitNote = null
                                            }
                                        },
                                        label = { Text(str(R.string.price_rs)) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("add_tests_price_${line.draftId}")
                                    )

                                    OutlinedTextField(
                                        value = commText,
                                        onValueChange = { txt ->
                                            lineCommInputs = lineCommInputs + (line.draftId to (commUnit to txt))
                                            val parsedVal = if (txt.isBlank()) {
                                                null
                                            } else {
                                                CommissionEngine.parseManualRateInput(txt, commUnit)
                                            }
                                            addedTests = addedTests.map {
                                                if (it.draftId == line.draftId) {
                                                    if (txt.isBlank() || parsedVal == null) {
                                                        it.copy(
                                                            manualCommissionType = CommissionRateType.NONE,
                                                            manualCommissionValue = 0L
                                                        )
                                                    } else {
                                                        it.copy(
                                                            manualCommissionType = commUnit,
                                                            manualCommissionValue = parsedVal
                                                        )
                                                    }
                                                } else {
                                                    it
                                                }
                                            }
                                        },
                                        enabled = !isSelfDoctor,
                                        isError = lineErr != null,
                                        label = { Text(str(R.string.commission_label)) },
                                        placeholder = { Text(MoneyUtils.paiseToEditableRupees(autoHintPaise)) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("add_tests_comm_${line.draftId}")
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
                                                    CommissionEngine.computeManualLineCommissionPaise(
                                                        line.entryPricePaise,
                                                        commUnit,
                                                        oldParsed
                                                    )
                                                } else null
                                                val converted = when {
                                                    currentPaise == null -> ""
                                                    newUnit == CommissionRateType.FIXED -> MoneyUtils.paiseToEditableRupees(currentPaise)
                                                    newUnit == CommissionRateType.PERCENT -> if (line.entryPricePaise > 0L) {
                                                        val bps = ((currentPaise * 10000L + line.entryPricePaise / 2L) / line.entryPricePaise).toInt()
                                                        MoneyUtils.bpsToEditablePercent(bps)
                                                    } else "0"
                                                    else -> ""
                                                }
                                                val nextVal = if (converted.isNotBlank()) {
                                                    CommissionEngine.parseManualRateInput(converted, newUnit) ?: 0L
                                                } else 0L
                                                lineCommInputs = lineCommInputs + (line.draftId to (newUnit to converted))
                                                addedTests = addedTests.map {
                                                    if (it.draftId == line.draftId) {
                                                        if (converted.isBlank()) {
                                                            it.copy(manualCommissionType = CommissionRateType.NONE, manualCommissionValue = 0L)
                                                        } else {
                                                            it.copy(manualCommissionType = newUnit, manualCommissionValue = nextVal)
                                                        }
                                                    } else it
                                                }
                                            }
                                        },
                                        testTagPrefix = "add_tests_unit_${line.draftId}",
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }

                                if (lineErr != null) {
                                    Text(
                                        text = lineErr,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isSelfDoctor) {
                                            str(R.string.self_no_doctor)
                                        } else {
                                            "${str(R.string.commission_label)}: ${MoneyUtils.formatPaise(lineComm?.commissionPaise ?: 0L)} (${str(R.string.auto_commission_hint_fmt, MoneyUtils.formatPaise(autoHintPaise))})"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMono,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (!isSelfDoctor && (commText.isNotBlank() || line.manualCommissionType != CommissionRateType.NONE)) {
                                        TextButton(
                                            onClick = {
                                                lineCommInputs = lineCommInputs + (line.draftId to (commUnit to ""))
                                                addedTests = addedTests.map {
                                                    if (it.draftId == line.draftId) {
                                                        it.copy(
                                                            manualCommissionType = CommissionRateType.NONE,
                                                            manualCommissionValue = 0L
                                                        )
                                                    } else it
                                                }
                                            }
                                        ) {
                                            Text(str(R.string.reset_to_auto), style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (newTestsOnly.isNotEmpty()) {
                    PriceAllocationPanel(
                        previewLines = newTestsOnly.map { l ->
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
                        totalCommissionPaise = addedCommissionResult.totalCommissionPaise,
                        resplitNote = resplitNote,
                        testTagPrefix = "add_tests_alloc",
                        onReceivedTotalTextChange = { raw ->
                            receivedTotalText = raw
                            resplitNote = null
                            applyAllocationUpdate(addedTests, raw, allocationMode, lockedLineIds, false)
                        },
                        onAllocationModeChange = { nextMode ->
                            allocationMode = nextMode
                            val nextLocked = if (nextMode == PriceAllocationMode.PROPORTIONAL) emptySet() else lockedLineIds
                            applyAllocationUpdate(addedTests, receivedTotalText, nextMode, nextLocked, false)
                        },
                        onResetToListPrices = {
                            receivedTotalText = ""
                            lockedLineIds = emptySet()
                            resplitNote = null
                            addedTests = addedTests.map {
                                it.copy(entryPricePaise = it.listPricePaise.coerceAtLeast(0L))
                            }
                        }
                    )
                }

                if (addedTests.isNotEmpty()) {
                    HorizontalDivider()
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MedicoEmerald.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = str(
                                R.string.scan_after_merge_fmt,
                                afterTestCount,
                                MoneyUtils.formatPaise(afterTotalPaise),
                                MoneyUtils.formatPaise(afterCommissionPaise)
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.SemiBold,
                            color = MedicoEmerald,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    if (!isSelfDoctor && settings.autoPayOnEntrySave) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Checkbox(
                                checked = payCommissionNow,
                                onCheckedChange = { payCommissionNow = it }
                            )
                            Text(
                                text = str(R.string.pay_commission_now),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(str(R.string.cancel))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        enabled = newTestsOnly.isNotEmpty() && !hasValidationError && !allocationResult.hasError,
                        onClick = {
                            val hasAdj = receivedTotalText.isNotBlank() ||
                                newTestsOnly.any { it.listPricePaise != it.entryPricePaise }
                            val req = EntryMergeRequest(
                                targetEntryId = targetEntry.entry.id,
                                addedTests = newTestsOnly,
                                payCommissionNow = settings.autoPayOnEntrySave && payCommissionNow,
                                autoPayMethod = settings.autoPayMethod,
                                priceAdjustment = if (hasAdj) {
                                    PriceAdjustmentAuditInfo(
                                        listTotalPaise = allocationResult.listTotalPaise,
                                        receivedTotalPaise = parsedReceivedPaise ?: newTestsOnly.sumOf { it.entryPricePaise },
                                        allocationMode = allocationMode
                                    )
                                } else {
                                    null
                                }
                            )
                            if (parsedReceivedPaise == 0L) {
                                pendingZeroConfirm = req
                            } else {
                                onConfirmMerge(req)
                            }
                        },
                        modifier = Modifier.testTag("add_tests_confirm_btn")
                    ) {
                        Text(str(R.string.add_tests_confirm))
                    }
                }
            }
        }
    }

    val zeroReq = pendingZeroConfirm
    if (zeroReq != null) {
        AlertDialog(
            onDismissRequest = { pendingZeroConfirm = null },
            title = { Text(str(R.string.zero_received_confirm_title)) },
            text = { Text(str(R.string.zero_received_confirm_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingZeroConfirm = null
                        onConfirmMerge(zeroReq)
                    },
                    modifier = Modifier.testTag("add_tests_zero_confirm_btn")
                ) { Text(str(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingZeroConfirm = null }) {
                    Text(str(R.string.cancel))
                }
            }
        )
    }

    if (showTestPicker) {
        SearchableTestPickerDialog(
            tests = activeTests,
            onReplaceStandardTests = onReplaceStandardTests,
            onSelect = { catalog ->
                val newDraft = EntryTestDraft(
                    draftId = UUID.randomUUID().toString(),
                    testId = catalog.id,
                    testName = catalog.name,
                    category = catalog.category,
                    level = catalog.level,
                    department = catalog.department,
                    catalogPricePaise = catalog.defaultPricePaise,
                    entryPricePaise = catalog.defaultPricePaise,
                    listPricePaise = catalog.defaultPricePaise
                )
                applyAllocationUpdate(
                    addedTests + newDraft,
                    receivedTotalText,
                    allocationMode,
                    lockedLineIds,
                    receivedTotalText.isNotBlank()
                )
                showTestPicker = false
            },
            onDismiss = { showTestPicker = false }
        )
    }
}
