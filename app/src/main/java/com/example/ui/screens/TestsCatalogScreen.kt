package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Percent
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.DepartmentFilter
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.domain.DoctorCommissionCalculator
import com.example.domain.MoneyUtils
import com.example.ui.LabViewModel
import com.example.ui.components.CommissionUnitToggle
import com.example.ui.components.DepartmentBadge
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SearchableDoctorPickerDialog
import com.example.ui.components.SearchableTestPickerDialog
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
    var deptFilter by remember { mutableStateOf(DepartmentFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var editingTest by remember { mutableStateOf<TestCatalogEntity?>(null) }
    var showReplaceConfirm by remember { mutableStateOf(false) }

    val filteredTests = remember(tests, deptFilter, searchQuery) {
        tests.filter { t ->
            val deptOk = when (deptFilter) {
                DepartmentFilter.ALL -> true
                DepartmentFilter.USG -> t.department == TestDepartment.USG
                DepartmentFilter.PATHOLOGY -> t.department == TestDepartment.PATHOLOGY
                DepartmentFilter.XRAY -> t.department == TestDepartment.XRAY
            }
            deptOk && DoctorCommissionCalculator.matchesTestQuery(t, searchQuery)
        }
    }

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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showReplaceConfirm = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("load_standard_replace_all_btn")
                ) {
                    Icon(Icons.Outlined.DownloadForOffline, contentDescription = str(R.string.load_standard_replace_all), modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.load_standard_replace_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = str(R.string.sample_prices_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(str(R.string.search_test_hint)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                val allCount = tests.size
                val pathCount = tests.count { it.department == TestDepartment.PATHOLOGY }
                val xrayCount = tests.count { it.department == TestDepartment.XRAY }
                val usgCount = tests.count { it.department == TestDepartment.USG }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = deptFilter == DepartmentFilter.ALL,
                        onClick = { deptFilter = DepartmentFilter.ALL },
                        label = { Text("${str(R.string.dept_all)} ($allCount)") },
                        modifier = Modifier.testTag("catalog_tab_all")
                    )
                    FilterChip(
                        selected = deptFilter == DepartmentFilter.PATHOLOGY,
                        onClick = { deptFilter = DepartmentFilter.PATHOLOGY },
                        label = { Text("${str(R.string.dept_pathology)} ($pathCount)") },
                        modifier = Modifier.testTag("catalog_tab_pathology")
                    )
                    FilterChip(
                        selected = deptFilter == DepartmentFilter.XRAY,
                        onClick = { deptFilter = DepartmentFilter.XRAY },
                        label = { Text("${str(R.string.dept_xray)} ($xrayCount)") },
                        modifier = Modifier.testTag("catalog_tab_xray")
                    )
                    FilterChip(
                        selected = deptFilter == DepartmentFilter.USG,
                        onClick = { deptFilter = DepartmentFilter.USG },
                        label = { Text("${str(R.string.dept_usg)} ($usgCount)") },
                        modifier = Modifier.testTag("catalog_tab_usg")
                    )
                }
            }

            if (filteredTests.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyStateCard(
                        icon = Icons.Outlined.MedicalServices,
                        title = if (tests.isEmpty()) "No tests in catalog" else str(R.string.no_result),
                        subtitle = if (tests.isEmpty()) str(R.string.sample_prices_note) else null,
                        actionLabel = str(R.string.load_standard_replace_all),
                        onAction = { showReplaceConfirm = true }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredTests, key = { it.id }) { test ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingTest = test }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = test.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        DepartmentBadge(department = test.department)
                                    }
                                    val meta = buildString {
                                        append(test.category)
                                        if (test.department == TestDepartment.USG) {
                                            append(" • ${test.level.name}")
                                        }
                                        if (!test.isActive) {
                                            append(" • ${str(R.string.inactive_status)}")
                                        }
                                    }
                                    Text(
                                        text = meta,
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

    if (showReplaceConfirm) {
        AlertDialog(
            onDismissRequest = { showReplaceConfirm = false },
            title = { Text(str(R.string.load_standard_replace_title)) },
            text = { Text(str(R.string.load_standard_replace_msg)) },
            confirmButton = {
                Button(onClick = {
                    showReplaceConfirm = false
                    viewModel.replaceCatalogWithStandardTests()
                }) { Text(str(R.string.replace_confirm_action)) }
            },
            dismissButton = {
                TextButton(onClick = { showReplaceConfirm = false }) { Text(str(R.string.cancel)) }
            }
        )
    }

    if (showAdd || editingTest != null) {
        val defaultDept = when (deptFilter) {
            DepartmentFilter.PATHOLOGY -> TestDepartment.PATHOLOGY
            DepartmentFilter.XRAY -> TestDepartment.XRAY
            else -> TestDepartment.USG
        }
        TestEditorDialog(
            initial = editingTest,
            defaultDepartment = defaultDept,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TestEditorDialog(
    initial: TestCatalogEntity?,
    defaultDepartment: TestDepartment,
    onSave: (TestCatalogEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var department by remember { mutableStateOf(initial?.department ?: defaultDepartment) }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    val initialDept = initial?.department ?: defaultDepartment
    var category by remember {
        mutableStateOf(
            initial?.category ?: when (initialDept) {
                TestDepartment.PATHOLOGY -> "Pathology"
                TestDepartment.XRAY -> "X-Ray"
                TestDepartment.USG -> "Ultrasound"
            }
        )
    }
    var priceText by remember { mutableStateOf(MoneyUtils.paiseToEditableRupees(initial?.defaultPricePaise ?: 500_00L)) }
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
                Text(str(R.string.test_department), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = department == TestDepartment.USG,
                        onClick = {
                            department = TestDepartment.USG
                            if (category == "Pathology" || category == "X-Ray") category = "Ultrasound"
                        },
                        label = { Text(str(R.string.dept_usg)) }
                    )
                    FilterChip(
                        selected = department == TestDepartment.PATHOLOGY,
                        onClick = {
                            department = TestDepartment.PATHOLOGY
                            level = TestLevel.NORMAL
                            if (category == "Ultrasound" || category == "X-Ray") category = "Pathology"
                        },
                        label = { Text(str(R.string.dept_pathology)) }
                    )
                    FilterChip(
                        selected = department == TestDepartment.XRAY,
                        onClick = {
                            department = TestDepartment.XRAY
                            level = TestLevel.NORMAL
                            if (category == "Ultrasound" || category == "Pathology") category = "X-Ray"
                        },
                        label = { Text(str(R.string.dept_xray)) }
                    )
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
                if (department == TestDepartment.USG) {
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
                val defaultCat = when (department) {
                    TestDepartment.PATHOLOGY -> "Pathology"
                    TestDepartment.XRAY -> "X-Ray"
                    TestDepartment.USG -> "Ultrasound"
                }
                val entity = (initial ?: TestCatalogEntity(name = name, defaultPricePaise = paise)).copy(
                    name = name.trim(),
                    category = category.trim().ifBlank { defaultCat },
                    department = department,
                    defaultPricePaise = paise,
                    level = if (department == TestDepartment.USG) level else TestLevel.NORMAL,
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
                    val test = testMap[rate.testId]
                    val testName = test?.name ?: "Test"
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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(testName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (test != null) {
                                        DepartmentBadge(department = test.department)
                                    }
                                }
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
        var showDoctorPicker by remember { mutableStateOf(false) }
        var showTestPicker by remember { mutableStateOf(false) }
        var rateType by remember { mutableStateOf(CommissionRateType.PERCENT) }
        var valText by remember { mutableStateOf("40") }

        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text(str(R.string.special_rates_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = docMap[docId]?.name ?: str(R.string.select_doctor),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(str(R.string.select_doctor)) },
                            trailingIcon = {
                                Icon(Icons.Outlined.Search, contentDescription = str(R.string.select_doctor))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable { showDoctorPicker = true }
                        )
                    }
                    androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = testMap[testId]?.name ?: str(R.string.pick_test),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(str(R.string.pick_test)) },
                            trailingIcon = {
                                Icon(Icons.Outlined.Search, contentDescription = str(R.string.pick_test))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable { showTestPicker = true }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = valText,
                            onValueChange = { valText = it },
                            label = { Text(if (rateType == CommissionRateType.PERCENT) "Percent %" else "Fixed ₹") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("special_rate_value_input")
                        )
                        CommissionUnitToggle(
                            selectedType = rateType,
                            onSelectType = { rateType = it },
                            testTagPrefix = "special_rate_unit"
                        )
                    }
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

        if (showDoctorPicker) {
            SearchableDoctorPickerDialog(
                doctors = doctors,
                allowSelf = false,
                onSelectDoctor = { d ->
                    if (d != null) docId = d.id
                    showDoctorPicker = false
                },
                onDismiss = { showDoctorPicker = false }
            )
        }

        if (showTestPicker) {
            SearchableTestPickerDialog(
                tests = tests,
                onReplaceStandardTests = { viewModel.replaceCatalogWithStandardTests() },
                onSelect = { t ->
                    testId = t.id
                    showTestPicker = false
                },
                onDismiss = { showTestPicker = false }
            )
        }
    }
}
