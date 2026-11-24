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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Percent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.TestLevel
import com.example.domain.MoneyUtils
import com.example.ui.LabViewModel
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.str

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestsCatalogScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val tests by viewModel.tests.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    var editingTest by remember { mutableStateOf<TestCatalogEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.tests_catalog), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAdd = true },
                modifier = Modifier.testTag("add_test_catalog_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = str(R.string.add_test_catalog))
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedButton(
                onClick = { viewModel.loadStandardUsgTests() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("load_standard_usg_btn")
            ) {
                Icon(Icons.Outlined.DownloadForOffline, contentDescription = str(R.string.load_standard_usg))
                Spacer(modifier = Modifier.width(8.dp))
                Text(str(R.string.load_standard_usg))
            }

            if (tests.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyStateCard(
                        icon = Icons.Outlined.MedicalServices,
                        title = "No USG tests in catalog",
                        subtitle = "Tap above to load 18 standard Medico Ultrasound tests in 1 tap.",
                        actionLabel = str(R.string.load_standard_usg),
                        onAction = { viewModel.loadStandardUsgTests() }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(tests, key = { it.id }) { test ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(test.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = "${test.category} • ${test.level.name}" +
                                            if (!test.isActive) " • Inactive" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = MoneyUtils.formatPaise(test.defaultPricePaise),
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold
                                )
                                IconButton(onClick = { editingTest = test }) {
                                    Icon(Icons.Outlined.Edit, contentDescription = str(R.string.edit_test_catalog))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd || editingTest != null) {
        TestEditorDialog(
            initial = editingTest,
            onSave = {
                viewModel.saveTest(it)
                showAdd = false
                editingTest = null
            },
            onDismiss = {
                showAdd = false
                editingTest = null
            }
        )
    }
}

@Composable
private fun TestEditorDialog(
    initial: TestCatalogEntity?,
    onSave: (TestCatalogEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var category by remember { mutableStateOf(initial?.category ?: "Ultrasound") }
    var priceText by remember { mutableStateOf(MoneyUtils.paiseToEditableRupees(initial?.defaultPricePaise ?: 800_00L)) }
    var level by remember { mutableStateOf(initial?.level ?: TestLevel.NORMAL) }
    var isActive by remember { mutableStateOf(initial?.isActive ?: true) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) str(R.string.add_test_catalog) else str(R.string.edit_test_catalog)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!error.isNullOrBlank()) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(str(R.string.test_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text(str(R.string.test_category)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it },
                    label = { Text(str(R.string.price_rs)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(str(R.string.test_level), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = level == TestLevel.NORMAL,
                        onClick = { level = TestLevel.NORMAL },
                        label = { Text(str(R.string.level_normal)) }
                    )
                    FilterChip(
                        selected = level == TestLevel.LEVEL_2,
                        onClick = { level = TestLevel.LEVEL_2 },
                        label = { Text(str(R.string.level_2)) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(str(R.string.active_status))
                    Switch(checked = isActive, onCheckedChange = { isActive = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) {
                    error = "Test name required"
                    return@Button
                }
                val paise = MoneyUtils.parseRupeesToPaise(priceText) ?: -1L
                if (paise < 0L) {
                    error = "Invalid price"
                    return@Button
                }
                val entity = (initial ?: TestCatalogEntity(name = name, defaultPricePaise = paise)).copy(
                    name = name.trim(),
                    category = category.trim().ifBlank { "Ultrasound" },
                    defaultPricePaise = paise,
                    level = level,
                    isActive = isActive
                )
                onSave(entity)
            }) { Text(str(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpecialRatesScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val rates by viewModel.doctorTestRates.collectAsStateWithLifecycle()
    val doctors by viewModel.doctors.collectAsStateWithLifecycle()
    val tests by viewModel.tests.collectAsStateWithLifecycle()

    val docMap = remember(doctors) { doctors.associateBy { it.id } }
    val testMap = remember(tests) { tests.associateBy { it.id } }
    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.special_rates_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) {
                Icon(Icons.Filled.Add, contentDescription = "Add Special Rate")
            }
        }
    ) { innerPadding ->
        if (rates.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(20.dp),
                verticalArrangement = Arrangement.Center
            ) {
                EmptyStateCard(
                    icon = Icons.Outlined.Percent,
                    title = "No Doctor + Test special rates",
                    subtitle = "Special rates override doctor defaults and test levels.",
                    actionLabel = "Add Special Rate",
                    onAction = { showAdd = true }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(rates, key = { it.id }) { rate ->
                    val docName = docMap[rate.doctorId]?.name ?: "Doctor"
                    val testName = testMap[rate.testId]?.name ?: "Test"
                    val valTxt = if (rate.commissionType == CommissionRateType.PERCENT) {
                        MoneyUtils.bpsToPercentString(rate.commissionValue)
                    } else {
                        MoneyUtils.formatPaise(rate.commissionValue)
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(docName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(testName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(valTxt, fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { viewModel.deleteDoctorTestRate(rate.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete Rate")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var docId by remember { mutableStateOf(doctors.firstOrNull()?.id ?: "") }
        var testId by remember { mutableStateOf(tests.firstOrNull()?.id ?: "") }
        var docExpanded by remember { mutableStateOf(false) }
        var testExpanded by remember { mutableStateOf(false) }
        var rateType by remember { mutableStateOf(CommissionRateType.PERCENT) }
        var valText by remember { mutableStateOf("40") }

        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text(str(R.string.special_rates_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExposedDropdownMenuBox(expanded = docExpanded, onExpandedChange = { docExpanded = it }) {
                        OutlinedTextField(
                            value = docMap[docId]?.name ?: "Select Doctor",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Doctor") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = docExpanded) },
                            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(expanded = docExpanded, onDismissRequest = { docExpanded = false }) {
                            doctors.forEach { d ->
                                DropdownMenuItem(text = { Text(d.name) }, onClick = { docId = d.id; docExpanded = false })
                            }
                        }
                    }
                    ExposedDropdownMenuBox(expanded = testExpanded, onExpandedChange = { testExpanded = it }) {
                        OutlinedTextField(
                            value = testMap[testId]?.name ?: "Select Test",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Test") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = testExpanded) },
                            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(expanded = testExpanded, onDismissRequest = { testExpanded = false }) {
                            tests.forEach { t ->
                                DropdownMenuItem(text = { Text(t.name) }, onClick = { testId = t.id; testExpanded = false })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = rateType == CommissionRateType.PERCENT,
                            onClick = { rateType = CommissionRateType.PERCENT },
                            label = { Text(str(R.string.override_percent)) }
                        )
                        FilterChip(
                            selected = rateType == CommissionRateType.FIXED,
                            onClick = { rateType = CommissionRateType.FIXED },
                            label = { Text(str(R.string.override_fixed)) }
                        )
                    }
                    OutlinedTextField(
                        value = valText,
                        onValueChange = { valText = it },
                        label = { Text(if (rateType == CommissionRateType.PERCENT) "Percent %" else "Fixed ₹") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = docId.isNotBlank() && testId.isNotBlank(),
                    onClick = {
                        val value = if (rateType == CommissionRateType.PERCENT) {
                            (MoneyUtils.parsePercentToBps(valText) ?: 0).toLong()
                        } else {
                            MoneyUtils.parseRupeesToPaise(valText) ?: 0L
                        }
                        viewModel.saveDoctorTestRate(docId, testId, rateType, value)
                        showAdd = false
                    }
                ) { Text(str(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) { Text(str(R.string.cancel)) }
            }
        )
    }
}
