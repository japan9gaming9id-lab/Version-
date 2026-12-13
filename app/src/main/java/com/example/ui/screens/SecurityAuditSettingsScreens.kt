package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.CommissionRateType
import com.example.data.model.PaymentMethod
import com.example.domain.DateUtils
import com.example.domain.MoneyUtils
import com.example.scan.GeminiConnectionTestState
import com.example.ui.LabViewModel
import com.example.ui.components.CommissionUnitToggle
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.PinConfirmDialog
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.str
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val commSettings by viewModel.commissionSettings.collectAsStateWithLifecycle()
    val testConnState by viewModel.geminiTestConnectionState.collectAsStateWithLifecycle()
    val availableModelsState by viewModel.availableModelsState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val copiedToastText = str(R.string.scan_copied_details)

    var normalUnit by remember(commSettings) {
        mutableStateOf(
            if (commSettings.normalCommissionType == CommissionRateType.FIXED) CommissionRateType.FIXED
            else CommissionRateType.PERCENT
        )
    }
    var normalPct by remember(commSettings) { mutableStateOf(MoneyUtils.bpsToEditablePercent(commSettings.normalPercentBps)) }
    var normalFixed by remember(commSettings) {
        mutableStateOf(if (commSettings.normalFixedPaise > 0L) MoneyUtils.paiseToEditableRupees(commSettings.normalFixedPaise) else "0")
    }

    var level2Unit by remember(commSettings) {
        mutableStateOf(
            if (commSettings.level2CommissionType == CommissionRateType.FIXED) CommissionRateType.FIXED
            else CommissionRateType.PERCENT
        )
    }
    var level2Pct by remember(commSettings) { mutableStateOf(MoneyUtils.bpsToEditablePercent(commSettings.level2PercentBps)) }
    var level2Fixed by remember(commSettings) {
        mutableStateOf(if (commSettings.level2FixedPaise > 0L) MoneyUtils.paiseToEditableRupees(commSettings.level2FixedPaise) else "0")
    }

    var pathologyUnit by remember(commSettings) {
        mutableStateOf(
            if (commSettings.pathologyCommissionType == CommissionRateType.FIXED) CommissionRateType.FIXED
            else CommissionRateType.PERCENT
        )
    }
    var pathologyPct by remember(commSettings) { mutableStateOf(MoneyUtils.bpsToEditablePercent(commSettings.pathologyPercentBps)) }
    var pathologyFixed by remember(commSettings) {
        mutableStateOf(if (commSettings.pathologyFixedPaise > 0L) MoneyUtils.paiseToEditableRupees(commSettings.pathologyFixedPaise) else "0")
    }

    var xrayUnit by remember(commSettings) {
        mutableStateOf(
            if (commSettings.xrayCommissionType == CommissionRateType.FIXED) CommissionRateType.FIXED
            else CommissionRateType.PERCENT
        )
    }
    var xrayPct by remember(commSettings) { mutableStateOf(MoneyUtils.bpsToEditablePercent(commSettings.xrayPercentBps)) }
    var xrayFixed by remember(commSettings) {
        mutableStateOf(if (commSettings.xrayFixedPaise > 0L) MoneyUtils.paiseToEditableRupees(commSettings.xrayFixedPaise) else "0")
    }

    var globalUnit by remember(commSettings) {
        mutableStateOf(
            if (commSettings.globalCommissionType == CommissionRateType.FIXED) CommissionRateType.FIXED
            else CommissionRateType.PERCENT
        )
    }
    var globalPct by remember(commSettings) { mutableStateOf(MoneyUtils.bpsToEditablePercent(commSettings.globalPercentBps)) }
    var globalFixed by remember(commSettings) {
        mutableStateOf(if (commSettings.globalFixedPaise > 0L) MoneyUtils.paiseToEditableRupees(commSettings.globalFixedPaise) else "0")
    }

    var geminiApiKeyInput by remember(prefs.geminiApiKey) { mutableStateOf(prefs.geminiApiKey) }
    var geminiModelInput by remember(prefs.geminiModel) { mutableStateOf(prefs.geminiModel) }
    var geminiFallbackModelInput by remember(prefs.geminiFallbackModel) { mutableStateOf(prefs.geminiFallbackModel) }
    var showGeminiApiKey by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.settings_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Default Commission Rates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        SettingsCommissionRateRow(
                            title = str(R.string.normal_level_pct),
                            unit = normalUnit,
                            value = if (normalUnit == CommissionRateType.FIXED) normalFixed else normalPct,
                            onValueChange = { txt ->
                                if (normalUnit == CommissionRateType.FIXED) normalFixed = txt else normalPct = txt
                            },
                            onUnitChange = { normalUnit = it },
                            inputTag = "settings_normal_input",
                            unitTagPrefix = "settings_normal_unit"
                        )
                        SettingsCommissionRateRow(
                            title = str(R.string.level2_pct),
                            unit = level2Unit,
                            value = if (level2Unit == CommissionRateType.FIXED) level2Fixed else level2Pct,
                            onValueChange = { txt ->
                                if (level2Unit == CommissionRateType.FIXED) level2Fixed = txt else level2Pct = txt
                            },
                            onUnitChange = { level2Unit = it },
                            inputTag = "settings_level2_input",
                            unitTagPrefix = "settings_level2_unit"
                        )
                        SettingsCommissionRateRow(
                            title = str(R.string.pathology_pct),
                            unit = pathologyUnit,
                            value = if (pathologyUnit == CommissionRateType.FIXED) pathologyFixed else pathologyPct,
                            onValueChange = { txt ->
                                if (pathologyUnit == CommissionRateType.FIXED) pathologyFixed = txt else pathologyPct = txt
                            },
                            onUnitChange = { pathologyUnit = it },
                            inputTag = "settings_pathology_pct_input",
                            unitTagPrefix = "settings_pathology_unit"
                        )
                        SettingsCommissionRateRow(
                            title = str(R.string.xray_pct),
                            unit = xrayUnit,
                            value = if (xrayUnit == CommissionRateType.FIXED) xrayFixed else xrayPct,
                            onValueChange = { txt ->
                                if (xrayUnit == CommissionRateType.FIXED) xrayFixed = txt else xrayPct = txt
                            },
                            onUnitChange = { xrayUnit = it },
                            inputTag = "settings_xray_pct_input",
                            unitTagPrefix = "settings_xray_unit"
                        )
                        SettingsCommissionRateRow(
                            title = str(R.string.global_pct),
                            unit = globalUnit,
                            value = if (globalUnit == CommissionRateType.FIXED) globalFixed else globalPct,
                            onValueChange = { txt ->
                                if (globalUnit == CommissionRateType.FIXED) globalFixed = txt else globalPct = txt
                            },
                            onUnitChange = { globalUnit = it },
                            inputTag = "settings_global_input",
                            unitTagPrefix = "settings_global_unit"
                        )
                        Button(
                            onClick = {
                                val nBps = MoneyUtils.parsePercentToBps(normalPct) ?: 5000
                                val l2Bps = MoneyUtils.parsePercentToBps(level2Pct) ?: 3000
                                val pBps = MoneyUtils.parsePercentToBps(pathologyPct) ?: 3000
                                val xBps = MoneyUtils.parsePercentToBps(xrayPct) ?: 3000
                                val gBps = MoneyUtils.parsePercentToBps(globalPct) ?: 4000

                                val nFix = (MoneyUtils.parseRupeesToPaise(normalFixed) ?: 0L).coerceAtLeast(0L)
                                val l2Fix = (MoneyUtils.parseRupeesToPaise(level2Fixed) ?: 0L).coerceAtLeast(0L)
                                val pFix = (MoneyUtils.parseRupeesToPaise(pathologyFixed) ?: 0L).coerceAtLeast(0L)
                                val xFix = (MoneyUtils.parseRupeesToPaise(xrayFixed) ?: 0L).coerceAtLeast(0L)
                                val gFix = (MoneyUtils.parseRupeesToPaise(globalFixed) ?: 0L).coerceAtLeast(0L)

                                viewModel.updateCommissionSettings(
                                    normalBps = nBps,
                                    level2Bps = l2Bps,
                                    globalBps = gBps,
                                    pathologyBps = pBps,
                                    xrayBps = xBps,
                                    normalCommissionType = normalUnit,
                                    normalFixedPaise = nFix,
                                    level2CommissionType = level2Unit,
                                    level2FixedPaise = l2Fix,
                                    globalCommissionType = globalUnit,
                                    globalFixedPaise = gFix,
                                    pathologyCommissionType = pathologyUnit,
                                    pathologyFixedPaise = pFix,
                                    xrayCommissionType = xrayUnit,
                                    xrayFixedPaise = xFix
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_save_comm_rates_btn")
                        ) { Text(str(R.string.save)) }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(str(R.string.auto_pay_settings_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = str(R.string.auto_pay_on_entry_save),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f).padding(end = 12.dp)
                            )
                            Switch(
                                checked = commSettings.autoPayOnEntrySave,
                                onCheckedChange = { enabled ->
                                    viewModel.updateAutoPaySettings(enabled, commSettings.autoPayMethod)
                                },
                                modifier = Modifier.testTag("settings_auto_pay_switch")
                            )
                        }
                        Text(
                            text = str(R.string.auto_pay_method),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                PaymentMethod.CASH to str(R.string.method_cash),
                                PaymentMethod.UPI to str(R.string.method_upi),
                                PaymentMethod.BANK to str(R.string.method_bank),
                                PaymentMethod.CHEQUE to str(R.string.method_cheque)
                            ).forEach { (method, label) ->
                                FilterChip(
                                    selected = commSettings.autoPayMethod == method,
                                    onClick = {
                                        viewModel.updateAutoPaySettings(commSettings.autoPayOnEntrySave, method)
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("settings_auto_pay_method_${method.name}")
                                )
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = str(R.string.auto_merge_same_patient_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = str(R.string.auto_merge_same_patient_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.autoMergeSamePatient,
                            onCheckedChange = { enabled ->
                                viewModel.setAutoMergeSamePatient(enabled)
                            },
                            modifier = Modifier.testTag("settings_auto_merge_switch")
                        )
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = str(R.string.renumber_serials_after_delete_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = str(R.string.renumber_serials_after_delete_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = commSettings.renumberSerialsAfterDelete,
                            onCheckedChange = { enabled ->
                                viewModel.updateRenumberSerialsAfterDelete(enabled)
                            },
                            modifier = Modifier.testTag("settings_renumber_serials_switch")
                        )
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(str(R.string.theme_mode), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                ThemeMode.LIGHT to str(R.string.theme_light),
                                ThemeMode.DARK to str(R.string.theme_dark),
                                ThemeMode.SYSTEM to str(R.string.theme_system)
                            ).forEach { (mode, label) ->
                                FilterChip(
                                    selected = prefs.themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) },
                                    label = { Text(label) }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Text(str(R.string.language_label), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = prefs.language == AppLanguage.ENGLISH,
                                onClick = { viewModel.setLanguage(AppLanguage.ENGLISH) },
                                label = { Text(str(R.string.lang_english)) }
                            )
                            FilterChip(
                                selected = prefs.language == AppLanguage.HINDI,
                                onClick = { viewModel.setLanguage(AppLanguage.HINDI) },
                                label = { Text(str(R.string.lang_hindi)) }
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = str(R.string.gemini_settings_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = str(R.string.scan_internet_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = geminiApiKeyInput,
                            onValueChange = {
                                geminiApiKeyInput = it
                                viewModel.resetGeminiConnectionTest()
                            },
                            label = { Text(str(R.string.gemini_api_key)) },
                            visualTransformation = if (showGeminiApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showGeminiApiKey = !showGeminiApiKey }) {
                                    Icon(
                                        imageVector = if (showGeminiApiKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = str(R.string.gemini_api_key)
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_gemini_api_key_input")
                        )
                        OutlinedTextField(
                            value = geminiModelInput,
                            onValueChange = {
                                geminiModelInput = it
                                viewModel.resetGeminiConnectionTest()
                            },
                            label = { Text(str(R.string.gemini_model_name)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_gemini_model_input")
                        )
                        OutlinedTextField(
                            value = geminiFallbackModelInput,
                            onValueChange = { geminiFallbackModelInput = it },
                            label = { Text(str(R.string.gemini_fallback_model_name)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_gemini_fallback_model_input")
                        )
                        Button(
                            onClick = {
                                viewModel.setGeminiSettings(
                                    geminiApiKeyInput,
                                    geminiModelInput,
                                    geminiFallbackModelInput
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_save_gemini_btn")
                        ) {
                            Text(str(R.string.save))
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.testGeminiConnection(geminiApiKeyInput, geminiModelInput)
                                },
                                enabled = testConnState !is GeminiConnectionTestState.Testing,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_test_gemini_connection_btn")
                            ) {
                                if (testConnState is GeminiConnectionTestState.Testing) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(str(R.string.gemini_testing_connection))
                                } else {
                                    Icon(Icons.Outlined.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(str(R.string.gemini_test_connection))
                                }
                            }
                            OutlinedButton(
                                onClick = { viewModel.loadAvailableGeminiModels(geminiApiKeyInput) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_load_gemini_models_btn")
                            ) {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(str(R.string.gemini_load_models))
                            }
                        }

                        when (val conn = testConnState) {
                            GeminiConnectionTestState.Idle,
                            GeminiConnectionTestState.Testing -> Unit
                            is GeminiConnectionTestState.Success -> {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MedicoEmerald.copy(alpha = 0.14f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_gemini_test_success")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "HTTP 200 • ${conn.modelUsed}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                            color = MedicoEmerald
                                        )
                                        Text(
                                            text = conn.replyText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                            is GeminiConnectionTestState.Failure -> {
                                val detail = conn.errorDetail
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_gemini_test_failure")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = detail.summary,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        if (detail.httpStatus != null || detail.errorStatus.isNotBlank()) {
                                            Text(
                                                text = listOfNotNull(
                                                    detail.httpStatus?.let { "HTTP $it" },
                                                    detail.errorStatus.takeIf { it.isNotBlank() }
                                                ).joinToString(" • "),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMono,
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                        if (detail.modelUsed.isNotBlank()) {
                                            Text(
                                                text = str(R.string.scan_model_used_fmt, detail.modelUsed),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMono,
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                        if (!detail.retryDelay.isNullOrBlank()) {
                                            Text(
                                                text = "retryDelay: ${detail.retryDelay}",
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
                                                }
                                            ) {
                                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(str(R.string.scan_copy_details))
                                            }
                                            if (detail.isModelNotFoundError) {
                                                OutlinedButton(
                                                    onClick = { viewModel.loadAvailableGeminiModels(geminiApiKeyInput) }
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

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = str(R.string.scan_memory_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = str(
                                R.string.scan_memory_count_fmt,
                                prefs.scanDoctorAliases.size,
                                prefs.scanTestAliases.size
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("settings_scan_memory_count")
                        )
                        Text(
                            text = str(
                                R.string.scan_memory_diff_people_fmt,
                                prefs.scanDifferentPersonPairs.size
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("settings_scan_memory_diff_count")
                        )
                        prefs.scanDifferentPersonPairs.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = pair.displayLabel.ifBlank { pair.pairKey },
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { viewModel.removeDifferentPersonPair(pair.pairKey) },
                                    modifier = Modifier.testTag("settings_forget_diff_pair_${pair.pairKey}")
                                ) {
                                    Text(str(R.string.scan_memory_remove_pair))
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { viewModel.clearScanMemory() },
                            enabled = prefs.learnedAliasCount > 0,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_clear_scan_memory_btn")
                        ) {
                            Text(str(R.string.scan_clear_memory))
                        }
                    }
                }
            }
        }
    }

    AvailableGeminiModelsDialog(
        state = availableModelsState,
        currentModel = geminiModelInput,
        onSelectModel = { picked ->
            geminiModelInput = picked
            viewModel.selectAvailableGeminiModel(picked)
        },
        onCopiedDetails = { viewModel.emitMessage(copiedToastText) },
        onDismiss = { viewModel.dismissAvailableGeminiModels() }
    )
}

@Composable
private fun SettingsCommissionRateRow(
    title: String,
    unit: CommissionRateType,
    value: String,
    onValueChange: (String) -> Unit,
    onUnitChange: (CommissionRateType) -> Unit,
    inputTag: String,
    unitTagPrefix: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = {
                Text(
                    text = if (unit == CommissionRateType.FIXED) {
                        "$title — ${str(R.string.settings_fixed_rs_label)}"
                    } else {
                        "$title — ${str(R.string.settings_percent_label)}"
                    }
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier
                .weight(1f)
                .testTag(inputTag)
        )
        CommissionUnitToggle(
            selectedType = unit,
            onSelectType = onUnitChange,
            testTagPrefix = unitTagPrefix
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthLockScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val lockedMonths by viewModel.lockedMonths.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val lockedSet = remember(lockedMonths) { lockedMonths.map { it.monthKey }.toHashSet() }
    val months = viewModel.recentMonthKeys()

    var pendingUnlockMonth by remember { mutableStateOf<String?>(null) }
    var pinError by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.month_lock_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(months, key = { it }) { mk ->
                val isLocked = lockedSet.contains(mk)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                                contentDescription = mk,
                                tint = if (isLocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(DateUtils.formatMonthKey(mk), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(mk, style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMono)
                            }
                        }
                        if (isLocked) {
                            OutlinedButton(onClick = {
                                if (prefs.hasPinConfigured) {
                                    pinError = null
                                    pendingUnlockMonth = mk
                                } else {
                                    viewModel.unlockMonthWithPin(mk, "") {}
                                }
                            }) { Text("Unlock") }
                        } else {
                            Button(onClick = { viewModel.lockMonth(mk) }) { Text("Lock") }
                        }
                    }
                }
            }
        }
    }

    pendingUnlockMonth?.let { mk ->
        PinConfirmDialog(
            title = "Unlock $mk",
            subtitle = "Enter your App Lock PIN to unlock this month.",
            errorText = pinError,
            onConfirmPin = { pin ->
                viewModel.unlockMonthWithPin(mk, pin) { ok ->
                    if (ok) {
                        pendingUnlockMonth = null
                    } else {
                        pinError = "Incorrect PIN"
                    }
                }
            },
            onDismiss = { pendingUnlockMonth = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditLogScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val logs by viewModel.auditLogs.collectAsStateWithLifecycle()
    var expandedId by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.audit_log_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        if (logs.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(20.dp),
                verticalArrangement = Arrangement.Center
            ) {
                EmptyStateCard(icon = Icons.Outlined.History, title = "No audit events recorded yet")
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(logs, key = { it.id }) { log ->
                    val ts = remember(log.createdAt) {
                        SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault()).format(Date(log.createdAt))
                    }
                    val expanded = expandedId == log.id
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandedId = if (expanded) null else log.id }
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = log.action.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Text(ts, style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMono)
                            }
                            Text(log.summary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            if (expanded) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = log.snapshotJson,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMono,
                                        modifier = Modifier.padding(8.dp)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppLockSettingsScreen(
    viewModel: LabViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    var pin by remember { mutableStateOf("") }
    var question by remember(prefs.securityQuestion) {
        mutableStateOf(prefs.securityQuestion.ifBlank { "What is your lab city?" })
    }
    var answer by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val biometricSupported = remember(context) {
        BiometricManager.from(context).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
        ) == BiometricManager.BIOMETRIC_SUCCESS
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(R.string.app_lock_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Enable App Lock", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Switch(
                                checked = prefs.appLockEnabled,
                                enabled = prefs.hasPinConfigured,
                                onCheckedChange = { viewModel.setAppLockEnabled(it) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (biometricSupported) "Enable Biometric Unlock" else "Biometric unavailable on device",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(
                                checked = prefs.biometricEnabled,
                                enabled = biometricSupported && prefs.hasPinConfigured,
                                onCheckedChange = { viewModel.setBiometricEnabled(it) }
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(str(R.string.set_pin), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (!errorMsg.isNullOrBlank()) {
                            Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                            label = { Text("New PIN (4–6 digits)") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = question,
                            onValueChange = { question = it },
                            label = { Text(str(R.string.security_question)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = answer,
                            onValueChange = { answer = it },
                            label = { Text(str(R.string.security_answer)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                when {
                                    pin.length !in 4..6 -> errorMsg = "PIN must be 4 to 6 digits"
                                    question.isBlank() || answer.isBlank() -> errorMsg = "Security question and answer required"
                                    else -> {
                                        errorMsg = null
                                        viewModel.setupPinAndSecurity(pin, question, answer)
                                        pin = ""
                                        answer = ""
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(str(R.string.save)) }
                    }
                }
            }
        }
    }
}

@Composable
fun AppLockGateScreen(
    viewModel: LabViewModel
) {
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    var pin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var showForgotDialog by remember { mutableStateOf(false) }

    val launchBiometric = remember(context) {
        {
            val activity = context as? FragmentActivity
            if (activity != null) {
                val executor = ContextCompat.getMainExecutor(activity)
                val prompt = BiometricPrompt(
                    activity,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            viewModel.unlockWithBiometricSuccess()
                        }
                    }
                )
                val promptInfo = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(context.getString(R.string.lab_brand_name))
                    .setSubtitle(context.getString(R.string.enter_pin_subtitle))
                    .setNegativeButtonText(context.getString(R.string.cancel))
                    .build()
                prompt.authenticate(promptInfo)
            }
        }
    }

    LaunchedEffect(prefs.biometricEnabled) {
        if (prefs.biometricEnabled) {
            launchBiometric()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = "Locked",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp)
                )
                Text(str(R.string.enter_pin_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    str(R.string.enter_pin_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = pin,
                    onValueChange = {
                        if (it.length <= 6 && it.all(Char::isDigit)) {
                            pin = it
                            errorText = null
                        }
                    },
                    label = { Text("PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    isError = !errorText.isNullOrBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_lock_pin_input")
                )
                if (!errorText.isNullOrBlank()) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                Button(
                    onClick = {
                        if (!viewModel.verifyAndUnlockWithPin(pin)) {
                            errorText = "Incorrect PIN"
                        } else {
                            pin = ""
                        }
                    },
                    enabled = pin.length in 4..6,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(str(R.string.verify_pin)) }

                if (prefs.biometricEnabled) {
                    OutlinedButton(
                        onClick = launchBiometric,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Fingerprint, contentDescription = str(R.string.unlock_biometric))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(str(R.string.unlock_biometric))
                    }
                }

                if (prefs.securityQuestion.isNotBlank()) {
                    TextButton(onClick = { showForgotDialog = true }) {
                        Text(str(R.string.forgot_pin))
                    }
                }
            }
        }
    }

    if (showForgotDialog) {
        var answer by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        var resetError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showForgotDialog = false },
            title = { Text(str(R.string.forgot_pin)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(prefs.securityQuestion, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = answer,
                        onValueChange = { answer = it },
                        label = { Text(str(R.string.security_answer)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPin = it },
                        label = { Text("New PIN (4–6 digits)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!resetError.isNullOrBlank()) {
                        Text(resetError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = answer.isNotBlank() && newPin.length in 4..6,
                    onClick = {
                        viewModel.resetPinWithSecurityAnswer(answer, newPin) { ok ->
                            if (ok) showForgotDialog = false
                            else resetError = "Incorrect security answer"
                        }
                    }
                ) { Text(str(R.string.reset_pin_btn)) }
            },
            dismissButton = {
                TextButton(onClick = { showForgotDialog = false }) { Text(str(R.string.cancel)) }
            }
        )
    }
}
