package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.TestCatalogEntity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.widthIn
import com.example.data.model.CommissionRateType
import com.example.data.model.DepartmentFilter
import com.example.data.model.TestDepartment
import com.example.domain.DateInputError
import com.example.domain.DateUtils
import com.example.domain.DateValidationResult
import com.example.domain.DepartmentSplitSummary
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.MoneyUtils
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun LoadingStateBox(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = str(R.string.loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedButton(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun DepartmentBadge(
    department: TestDepartment,
    modifier: Modifier = Modifier
) {
    val bg = when (department) {
        TestDepartment.USG -> MaterialTheme.colorScheme.primaryContainer
        TestDepartment.PATHOLOGY -> MaterialTheme.colorScheme.secondaryContainer
        TestDepartment.XRAY -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val fg = when (department) {
        TestDepartment.USG -> MaterialTheme.colorScheme.onPrimaryContainer
        TestDepartment.PATHOLOGY -> MaterialTheme.colorScheme.onSecondaryContainer
        TestDepartment.XRAY -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    val label = when (department) {
        TestDepartment.USG -> str(R.string.dept_usg)
        TestDepartment.PATHOLOGY -> str(R.string.dept_pathology)
        TestDepartment.XRAY -> str(R.string.dept_xray)
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bg,
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun DepartmentSplitCard(
    split: DepartmentSplitSummary,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = str(R.string.department_split),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DeptSplitMiniBox(
                    title = str(R.string.dept_usg),
                    testCount = split.usgTestCount,
                    billedPaise = split.usgBilledPaise,
                    commPaise = split.usgCommissionPaise,
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                DeptSplitMiniBox(
                    title = str(R.string.dept_pathology),
                    testCount = split.pathologyTestCount,
                    billedPaise = split.pathologyBilledPaise,
                    commPaise = split.pathologyCommissionPaise,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                DeptSplitMiniBox(
                    title = str(R.string.dept_xray),
                    testCount = split.xrayTestCount,
                    billedPaise = split.xrayBilledPaise,
                    commPaise = split.xrayCommissionPaise,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                    accentColor = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun DeptSplitMiniBox(
    title: String,
    testCount: Int,
    billedPaise: Long,
    commPaise: Long,
    containerColor: androidx.compose.ui.graphics.Color,
    accentColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = "$testCount ${str(R.string.total_tests)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = MoneyUtils.formatPaise(billedPaise),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMono,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = MoneyUtils.formatPaise(commPaise),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SearchableDoctorPickerDialog(
    doctors: List<DoctorEntity>,
    allowSelf: Boolean,
    pendingByDoctorId: Map<String, Long> = emptyMap(),
    neutralOptionLabel: String? = null,
    onSelectDoctor: (DoctorEntity?) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(120)
        runCatching { focusRequester.requestFocus() }
        keyboardController?.show()
    }

    val filtered = remember(doctors, query) {
        doctors
            .filter { DoctorCommissionCalculator.matchesDoctorQuery(it, query) }
            .sortedWith(
                compareBy<DoctorEntity> { it.name.trim().lowercase() }
                    .thenBy { it.clinic.trim().lowercase() }
            )
    }
    val topLabel = neutralOptionLabel ?: if (allowSelf) str(R.string.self_no_doctor) else null
    val showTopOption = topLabel != null && (
        query.isBlank() ||
            topLabel.contains(query.trim(), ignoreCase = true) ||
            (allowSelf && "self".contains(query.trim(), ignoreCase = true))
        )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .imePadding(),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 320.dp, max = 560.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = str(R.string.select_doctor),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = str(R.string.close))
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(str(R.string.search_doctors_hint)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search") },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("doctor_picker_search_input")
                )

                if (topLabel != null && query.isBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        onClick = { onSelectDoctor(null) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("doctor_picker_self_option")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Outlined.PersonOutline, contentDescription = topLabel)
                            Text(
                                text = topLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                val hasAny = filtered.isNotEmpty() || (topLabel != null && query.isNotBlank() && showTopOption)
                if (!hasAny) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyStateCard(
                            icon = Icons.Outlined.SearchOff,
                            title = str(R.string.no_result)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (topLabel != null && query.isNotBlank() && showTopOption) {
                            item(key = "self_match") {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    onClick = { onSelectDoctor(null) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(Icons.Outlined.PersonOutline, contentDescription = topLabel)
                                        Text(topLabel, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        items(filtered, key = { it.id }) { doc ->
                            val duePaise = pendingByDoctorId[doc.id]
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                onClick = { onSelectDoctor(doc) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = doc.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (!doc.isActive) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant
                                                ) {
                                                    Text(
                                                        text = str(R.string.inactive_status),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                        }
                                        val sub = listOf(doc.clinic, doc.phone).filter { it.isNotBlank() }.joinToString(" • ")
                                        if (sub.isNotBlank()) {
                                            Text(
                                                text = sub,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (duePaise != null) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = MoneyUtils.formatBalanceCell(duePaise, compact = true),
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (duePaise > 0L) MedicoAmberTertiary else MedicoEmerald
                                        )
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

@Composable
fun SearchableTestPickerDialog(
    tests: List<TestCatalogEntity>,
    onReplaceStandardTests: (() -> Unit)? = null,
    onSelect: (TestCatalogEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var deptFilter by remember { mutableStateOf(DepartmentFilter.ALL) }
    var showReplaceConfirm by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(120)
        runCatching { focusRequester.requestFocus() }
        keyboardController?.show()
    }

    val filtered = remember(tests, query, deptFilter) {
        tests.filter { t ->
            val matchDept = when (deptFilter) {
                DepartmentFilter.ALL -> true
                DepartmentFilter.USG -> t.department == TestDepartment.USG
                DepartmentFilter.PATHOLOGY -> t.department == TestDepartment.PATHOLOGY
                DepartmentFilter.XRAY -> t.department == TestDepartment.XRAY
            }
            matchDept && DoctorCommissionCalculator.matchesTestQuery(t, query)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .imePadding(),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 340.dp, max = 580.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = str(R.string.pick_test),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = str(R.string.close))
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(str(R.string.search_test_hint)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search") },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("test_picker_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        DepartmentFilter.ALL to str(R.string.dept_all),
                        DepartmentFilter.PATHOLOGY to str(R.string.dept_pathology),
                        DepartmentFilter.XRAY to str(R.string.dept_xray),
                        DepartmentFilter.USG to str(R.string.dept_usg)
                    ).forEach { (df, label) ->
                        FilterChip(
                            selected = deptFilter == df,
                            onClick = { deptFilter = df },
                            label = { Text(label) }
                        )
                    }
                }

                if (tests.isEmpty() && onReplaceStandardTests != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        EmptyStateCard(
                            icon = Icons.Outlined.SearchOff,
                            title = str(R.string.no_result)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { showReplaceConfirm = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(str(R.string.load_standard_replace_all))
                        }
                    }
                } else if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyStateCard(
                            icon = Icons.Outlined.SearchOff,
                            title = str(R.string.no_result)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.id }) { test ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                onClick = { onSelect(test) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = test.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            DepartmentBadge(department = test.department)
                                        }
                                        val detail = if (test.department == TestDepartment.USG) {
                                            "${test.category} • ${test.level.name}"
                                        } else {
                                            test.category
                                        }
                                        Text(
                                            text = detail,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = MoneyUtils.formatPaise(test.defaultPricePaise),
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showReplaceConfirm && onReplaceStandardTests != null) {
        AlertDialog(
            onDismissRequest = { showReplaceConfirm = false },
            title = { Text(str(R.string.load_standard_replace_title)) },
            text = { Text(str(R.string.load_standard_replace_msg)) },
            confirmButton = {
                Button(onClick = {
                    showReplaceConfirm = false
                    onReplaceStandardTests()
                }) {
                    Text(str(R.string.replace_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showReplaceConfirm = false }) {
                    Text(str(R.string.cancel))
                }
            }
        )
    }
}

class DateDdMmYyyyVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = DateUtils.filterDateDigits(text.text)
        val formatted = DateUtils.formatDateDigitsForDisplay(raw)
        val len = raw.length
        val offsetMapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                val o = offset.coerceIn(0, len)
                val t = when {
                    o <= 1 -> o
                    o == 2 -> if (len > 2) 3 else 2
                    o == 3 -> 4
                    o == 4 -> if (len > 4) 6 else 5
                    else -> o + 2
                }
                return t.coerceIn(0, formatted.length)
            }

            override fun transformedToOriginal(offset: Int): Int {
                val t = offset.coerceIn(0, formatted.length)
                val o = when {
                    t <= 2 -> t
                    t <= 5 -> t - 1
                    else -> t - 2
                }
                return o.coerceIn(0, len)
            }
        }
        return TransformedText(AnnotatedString(formatted), offsetMapping)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateInputField(
    label: String,
    dateIso: String,
    onDateSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    allowFutureDates: Boolean = true,
    lockedMonthKeys: Set<String> = emptySet(),
    showTodayButton: Boolean = false,
    onValidityChange: (Boolean) -> Unit = {},
    onUserModified: () -> Unit = {},
    testTagPrefix: String = "date_input"
) {
    var digits by remember { mutableStateOf(DateUtils.isoToDdMmYyyyDigits(dateIso)) }
    var showPicker by remember { mutableStateOf(false) }
    val dateVisualTransformation = remember { DateDdMmYyyyVisualTransformation() }

    LaunchedEffect(dateIso) {
        val incomingDigits = DateUtils.isoToDdMmYyyyDigits(dateIso)
        val currentIso = (DateUtils.validateDateDigits(digits, allowFutureDates = true) as? DateValidationResult.Valid)?.isoDate
        if (incomingDigits.isNotEmpty() && dateIso != currentIso) {
            digits = incomingDigits
        }
    }

    val validation = remember(digits, allowFutureDates, lockedMonthKeys) {
        DateUtils.validateDateDigits(
            digitsInput = digits,
            allowFutureDates = allowFutureDates,
            lockedMonthKeys = lockedMonthKeys
        )
    }
    val errorText: String? = when (validation) {
        is DateValidationResult.Valid -> null
        is DateValidationResult.Invalid -> when (validation.error) {
            DateInputError.INCOMPLETE -> str(R.string.date_error_incomplete)
            DateInputError.INVALID_DATE -> str(R.string.date_error_invalid)
            DateInputError.FUTURE_DATE -> str(R.string.date_error_future)
            DateInputError.MONTH_LOCKED -> str(R.string.date_error_month_locked)
        }
    }

    LaunchedEffect(validation) {
        onValidityChange(validation is DateValidationResult.Valid)
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = digits,
            onValueChange = { raw ->
                val nextDigits = DateUtils.filterDateDigits(raw)
                if (nextDigits != digits) {
                    digits = nextDigits
                    onUserModified()
                    val calendarResult = DateUtils.validateDateDigits(
                        digitsInput = nextDigits,
                        allowFutureDates = allowFutureDates,
                        lockedMonthKeys = emptySet()
                    )
                    if (calendarResult is DateValidationResult.Valid) {
                        onDateSelected(calendarResult.isoDate)
                    }
                }
            },
            label = { Text(label) },
            placeholder = { Text("DD/MM/YYYY") },
            singleLine = true,
            isError = errorText != null,
            supportingText = errorText?.let { err -> { Text(err) } },
            visualTransformation = dateVisualTransformation,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            trailingIcon = {
                IconButton(
                    onClick = { showPicker = true },
                    modifier = Modifier.testTag("${testTagPrefix}_calendar_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarMonth,
                        contentDescription = label
                    )
                }
            },
            modifier = Modifier
                .weight(1f)
                .testTag(testTagPrefix)
        )
        if (showTodayButton) {
            FilledTonalButton(
                onClick = {
                    val todayIso = DateUtils.todayIso()
                    digits = DateUtils.isoToDdMmYyyyDigits(todayIso)
                    onUserModified()
                    onDateSelected(todayIso)
                },
                modifier = Modifier
                    .padding(top = 6.dp)
                    .heightIn(min = 48.dp)
                    .testTag("${testTagPrefix}_today_btn")
            ) {
                Text(str(R.string.preset_today), maxLines = 1)
            }
        }
    }

    if (showPicker) {
        val activeLocalDate = when (val res = DateUtils.validateDateDigits(digits, allowFutureDates = true)) {
            is DateValidationResult.Valid -> res.localDate
            else -> runCatching { LocalDate.parse(dateIso) }.getOrNull() ?: LocalDate.now()
        }
        val initialMillis = remember(showPicker, activeLocalDate) {
            activeLocalDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            selectableDates = if (allowFutureDates) {
                DatePickerDefaults.AllDates
            } else {
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                        val pickedDate = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()
                        return !pickedDate.isAfter(LocalDate.now())
                    }
                }
            }
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { millis ->
                            val picked = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .format(DateTimeFormatter.ISO_LOCAL_DATE)
                            digits = DateUtils.isoToDdMmYyyyDigits(picked)
                            onUserModified()
                            onDateSelected(picked)
                        }
                        showPicker = false
                    }
                ) { Text(str(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text(str(R.string.cancel)) }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
fun PdfPreviewDialog(
    pdfFile: File,
    onBeforeShare: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val bitmaps = remember(pdfFile) { renderPdfPagesToBitmaps(pdfFile) }
    DisposableEffect(bitmaps) {
        onDispose { bitmaps.forEach { it.recycle() } }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = str(R.string.pdf_preview_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            onBeforeShare()
                            shareFileViaProvider(context, pdfFile, "application/pdf") { err ->
                                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            }
                        }) {
                            Icon(Icons.Outlined.Share, contentDescription = str(R.string.share_pdf), modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(str(R.string.share_pdf))
                        }
                        TextButton(onClick = onDismiss) {
                            Text(str(R.string.close))
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(bitmaps) { idx, bmp ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            shadowElevation = 3.dp,
                            color = androidx.compose.ui.graphics.Color.White
                        ) {
                            Column {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Page ${idx + 1}",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 240.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun renderPdfPagesToBitmaps(file: File): List<Bitmap> {
    val result = mutableListOf<Bitmap>()
    var pfd: ParcelFileDescriptor? = null
    var renderer: PdfRenderer? = null
    try {
        pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        renderer = PdfRenderer(pfd)
        for (i in 0 until renderer.pageCount) {
            val page = renderer.openPage(i)
            val width = (page.width * 2).coerceAtLeast(595)
            val height = (page.height * 2).coerceAtLeast(842)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()
            result.add(bitmap)
        }
    } catch (_: Exception) {
    } finally {
        runCatching { renderer?.close() }
        runCatching { pfd?.close() }
    }
    return result
}

fun shareFileViaProvider(
    context: Context,
    file: File,
    mimeType: String,
    onError: ((String) -> Unit)? = null
) {
    try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share"))
    } catch (e: Exception) {
        val msg = "Share failed: ${e.message ?: "Unable to share file"}"
        if (onError != null) onError(msg) else Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
    }
}

@Composable
fun PinConfirmDialog(
    title: String,
    subtitle: String,
    errorText: String?,
    onConfirmPin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 6 && it.all { ch -> ch.isDigit() }) pin = it },
                    label = { Text("PIN (4-6 digits)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    isError = !errorText.isNullOrBlank(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (!errorText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = errorText,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirmPin(pin) }, enabled = pin.length in 4..6) {
                Text(str(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) }
        }
    )
}

@Composable
fun CommissionUnitToggle(
    selectedType: CommissionRateType,
    onSelectType: (CommissionRateType) -> Unit,
    enabled: Boolean = true,
    testTagPrefix: String = "comm_unit",
    modifier: Modifier = Modifier
) {
    val activeType = if (selectedType == CommissionRateType.PERCENT) {
        CommissionRateType.PERCENT
    } else {
        CommissionRateType.FIXED
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(
            CommissionRateType.FIXED to "₹",
            CommissionRateType.PERCENT to "%"
        ).forEach { (type, label) ->
            val selected = activeType == type
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = when {
                    !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    selected -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = when {
                        !enabled -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        selected -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.outlineVariant
                    }
                ),
                onClick = { if (enabled) onSelectType(type) },
                enabled = enabled,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 44.dp)
                    .testTag("${testTagPrefix}_${type.name}")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = JetBrainsMono,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            selected -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun ManualCommissionBadge(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MedicoAmberTertiary.copy(alpha = 0.18f),
        modifier = modifier.testTag("manual_commission_badge")
    ) {
        Text(
            text = str(R.string.badge_manual),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MedicoAmberTertiary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
