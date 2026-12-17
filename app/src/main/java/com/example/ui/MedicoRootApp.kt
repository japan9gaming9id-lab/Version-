package com.example.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.People
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.data.model.DepartmentFilter
import com.example.domain.DateRangePreset
import com.example.domain.MoneyUtils
import com.example.ui.screens.AllDoctorsCommissionScreen
import com.example.ui.screens.AppLockGateScreen
import com.example.ui.screens.AppLockSettingsScreen
import com.example.ui.screens.AuditLogScreen
import com.example.ui.screens.BackupRestoreScreen
import com.example.ui.screens.CheckLedgerScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DoctorCommissionScreen
import com.example.ui.screens.DoctorDebugScreen
import com.example.ui.screens.DoctorDetailScreen
import com.example.ui.screens.DoctorsScreen
import com.example.ui.screens.EntriesScreen
import com.example.ui.screens.MergeDuplicateEntriesScreen
import com.example.ui.screens.MonthLockScreen
import com.example.ui.screens.MoreMenuScreen
import com.example.ui.screens.MoreRoutes
import com.example.ui.screens.NormalizeAutoPaymentsScreen
import com.example.ui.screens.PatientEntryScreen
import com.example.ui.screens.PaymentsScreen
import com.example.ui.screens.RemoveDuplicatesScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.ScanMergePreviewRouteScreen
import com.example.ui.screens.ScanRegisterScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SpecialRatesScreen
import com.example.ui.screens.TestsCatalogScreen
import com.example.ui.theme.MedicoTheme
import com.example.ui.theme.ProvideAppLanguage
import com.example.ui.theme.str

private data class TopLevelTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private object AppRoutes {
    const val TAB_DASHBOARD = "tab_dashboard"
    const val TAB_ENTRIES = "tab_entries"
    const val TAB_DOCTORS = "tab_doctors"
    const val TAB_PAYMENTS = "tab_payments"
    const val TAB_MORE = "tab_more"
    const val PATIENT_ENTRY_NEW = "patient_entry_new"
    const val PATIENT_ENTRY_EDIT = "patient_entry_edit/{entryId}"
    const val DOCTOR_DETAIL = "doctor_detail/{doctorId}?tab={tab}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicoRootApp(viewModel: LabViewModel) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val isLocked by viewModel.isAppLocked.collectAsStateWithLifecycle()
    val dashboardState by viewModel.dashboardState.collectAsStateWithLifecycle()
    val showAutoNormalizePrompt by viewModel.showAutoNormalizePrompt.collectAsStateWithLifecycle()
    val normalizeAutoPreview by viewModel.normalizeAutoPreview.collectAsStateWithLifecycle()
    val isNormalizingAuto by viewModel.isNormalizingAuto.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        launch {
            viewModel.events.collect { message ->
                snackbarHostState.showSnackbar(message)
            }
        }
        var activeActionSnackJob: Job? = null
        var activeActionTimerJob: Job? = null
        launch {
            viewModel.actionEvents.collect { evt ->
                activeActionTimerJob?.cancel()
                activeActionSnackJob?.cancel()
                snackbarHostState.currentSnackbarData?.dismiss()
                activeActionSnackJob = launch {
                    val result = snackbarHostState.showSnackbar(
                        message = evt.message,
                        actionLabel = evt.actionLabel,
                        duration = if (evt.autoDismissMillis != null) SnackbarDuration.Indefinite else SnackbarDuration.Long
                    )
                    activeActionTimerJob?.cancel()
                    if (result == SnackbarResult.ActionPerformed) {
                        if (evt.undoDeleteAuditLogIds.isNotEmpty()) {
                            viewModel.undoDeletedEntries(evt.undoDeleteAuditLogIds)
                        } else if (evt.openUri != null) {
                            viewModel.markIgnoreNextLock()
                            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(evt.openUri, evt.mimeType)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(viewIntent, evt.actionLabel ?: "Open"))
                            }.onFailure { err ->
                                viewModel.emitMessage("Unable to open file: ${err.message ?: "No viewer app found"}")
                            }
                        }
                    }
                }
                if (evt.autoDismissMillis != null) {
                    activeActionTimerJob = launch {
                        delay(evt.autoDismissMillis)
                        snackbarHostState.currentSnackbarData?.dismiss()
                    }
                }
            }
        }
    }

    MedicoTheme(themeMode = prefs.themeMode) {
        ProvideAppLanguage(language = prefs.language) {
            if (isLocked) {
                AppLockGateScreen(viewModel = viewModel)
            } else {
                val navController = rememberNavController()
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = backStackEntry?.destination?.route ?: AppRoutes.TAB_DASHBOARD

                val tabs = listOf(
                    TopLevelTab(AppRoutes.TAB_DASHBOARD, R.string.nav_dashboard, Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
                    TopLevelTab(AppRoutes.TAB_ENTRIES, R.string.nav_entries, Icons.AutoMirrored.Filled.ReceiptLong, Icons.AutoMirrored.Outlined.ReceiptLong),
                    TopLevelTab(AppRoutes.TAB_DOCTORS, R.string.nav_doctors, Icons.Filled.People, Icons.Outlined.People),
                    TopLevelTab(AppRoutes.TAB_PAYMENTS, R.string.nav_payments, Icons.Filled.AccountBalanceWallet, Icons.Outlined.AccountBalanceWallet),
                    TopLevelTab(AppRoutes.TAB_MORE, R.string.nav_more, Icons.Filled.MoreHoriz, Icons.Outlined.MoreHoriz)
                )
                val showTopLevelChrome = tabs.any { it.route == currentRoute }
                val isMergePreviewRoute = currentRoute == MoreRoutes.SCAN_MERGE_PREVIEW

                val navigateTab: (String) -> Unit = { route ->
                    navController.navigate(route) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useRail = maxWidth >= 600.dp

                    Row(modifier = Modifier.fillMaxSize()) {
                        if (useRail && showTopLevelChrome) {
                            NavigationRail {
                                tabs.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navigateTab(tab.route) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = str(tab.labelRes)
                                            )
                                        },
                                        label = { Text(str(tab.labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        modifier = Modifier.testTag("nav_${tab.route}")
                                    )
                                }
                            }
                        }

                        Scaffold(
                            contentWindowInsets = if (isMergePreviewRoute) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
                            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                            topBar = {
                                if (showTopLevelChrome) {
                                    val title = when (currentRoute) {
                                        AppRoutes.TAB_DASHBOARD -> str(R.string.lab_brand_name)
                                        AppRoutes.TAB_ENTRIES -> str(R.string.entries_title)
                                        AppRoutes.TAB_DOCTORS -> str(R.string.doctors_title)
                                        AppRoutes.TAB_PAYMENTS -> str(R.string.payments_title)
                                        AppRoutes.TAB_MORE -> str(R.string.more_title)
                                        else -> str(R.string.app_name)
                                    }
                                    TopAppBar(
                                        title = { Text(title, fontWeight = FontWeight.Bold) }
                                    )
                                }
                            },
                            bottomBar = {
                                if (!useRail && showTopLevelChrome) {
                                    NavigationBar {
                                        tabs.forEach { tab ->
                                            val selected = currentRoute == tab.route
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { navigateTab(tab.route) },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = str(tab.labelRes)
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = str(tab.labelRes),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                },
                                                modifier = Modifier.testTag("nav_${tab.route}")
                                            )
                                        }
                                    }
                                }
                            }
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(if (isMergePreviewRoute) Modifier else Modifier.padding(innerPadding))
                            ) {
                                NavHost(
                                    navController = navController,
                                    startDestination = AppRoutes.TAB_DASHBOARD
                                ) {
                                    composable(AppRoutes.TAB_DASHBOARD) {
                                        DashboardScreen(
                                            state = dashboardState,
                                            onNewEntry = { navController.navigate(AppRoutes.PATIENT_ENTRY_NEW) },
                                            onOpenDoctorCommission = { navController.navigate(MoreRoutes.DOCTOR_COMMISSION) },
                                            onOpenAllDoctorsCommission = { navController.navigate(MoreRoutes.ALL_DOCTORS_COMMISSION) },
                                            onOpenScanRegister = { navController.navigate(MoreRoutes.SCAN_REGISTER_PAGES) },
                                            onOpenBackup = { navController.navigate(MoreRoutes.BACKUP_RESTORE) },
                                            onOpenDoctorDetail = { docId -> navController.navigate("doctor_detail/${Uri.encode(docId)}?tab=0") },
                                            onOpenDoctorLedger = { docId -> navController.navigate("doctor_detail/${Uri.encode(docId)}?tab=1") },
                                            onOpenEntries = { navigateTab(AppRoutes.TAB_ENTRIES) }
                                        )
                                    }
                                    composable(AppRoutes.TAB_ENTRIES) {
                                        EntriesScreen(
                                            viewModel = viewModel,
                                            onNewEntry = { navController.navigate(AppRoutes.PATIENT_ENTRY_NEW) },
                                            onEditEntry = { entryId -> navController.navigate("patient_entry_edit/$entryId") }
                                        )
                                    }
                                    composable(AppRoutes.TAB_DOCTORS) {
                                        DoctorsScreen(
                                            viewModel = viewModel,
                                            onOpenDoctorDetail = { docId -> navController.navigate("doctor_detail/${Uri.encode(docId)}?tab=0") },
                                            onOpenDoctorCommission = { navController.navigate(MoreRoutes.DOCTOR_COMMISSION) },
                                            onOpenAllDoctorsCommission = { navController.navigate(MoreRoutes.ALL_DOCTORS_COMMISSION) }
                                        )
                                    }
                                    composable(AppRoutes.TAB_PAYMENTS) {
                                        PaymentsScreen(
                                            viewModel = viewModel,
                                            onOpenDoctorLedger = { docId -> navController.navigate("doctor_detail/${Uri.encode(docId)}?tab=1") }
                                        )
                                    }
                                    composable(AppRoutes.TAB_MORE) {
                                        MoreMenuScreen(
                                            viewModel = viewModel,
                                            onNavigate = { route -> navController.navigate(route) }
                                        )
                                    }

                                    composable(AppRoutes.PATIENT_ENTRY_NEW) {
                                        PatientEntryScreen(
                                            viewModel = viewModel,
                                            editingEntryId = null,
                                            onBack = { navController.popBackStack() },
                                            onSaved = { navController.popBackStack() }
                                        )
                                    }
                                    composable(
                                        route = AppRoutes.PATIENT_ENTRY_EDIT,
                                        arguments = listOf(navArgument("entryId") { type = NavType.StringType })
                                    ) { entry ->
                                        val entryId = entry.arguments?.getString("entryId")
                                        PatientEntryScreen(
                                            viewModel = viewModel,
                                            editingEntryId = entryId,
                                            onBack = { navController.popBackStack() },
                                            onSaved = { navController.popBackStack() }
                                        )
                                    }
                                    composable(
                                        route = AppRoutes.DOCTOR_DETAIL,
                                        arguments = listOf(
                                            navArgument("doctorId") { type = NavType.StringType },
                                            navArgument("tab") { type = NavType.IntType; defaultValue = 0 }
                                        )
                                    ) { entry ->
                                        val doctorId = entry.arguments?.getString("doctorId") ?: ""
                                        val tab = entry.arguments?.getInt("tab") ?: 0
                                        DoctorDetailScreen(
                                            doctorId = doctorId,
                                            viewModel = viewModel,
                                            initialTab = tab,
                                            onOpenCheckLedger = { docId ->
                                                navController.navigate("${MoreRoutes.CHECK_LEDGER}?doctorId=${Uri.encode(docId)}")
                                            },
                                            onEditEntry = { entryId -> navController.navigate("patient_entry_edit/$entryId") },
                                            onBack = { navController.popBackStack() }
                                        )
                                    }

                                    composable(
                                        route = "${MoreRoutes.DOCTOR_COMMISSION}?doctorId={doctorId}&fromDate={fromDate}&toDate={toDate}&preset={preset}&department={department}",
                                        arguments = listOf(
                                            navArgument("doctorId") { type = NavType.StringType; nullable = true; defaultValue = null },
                                            navArgument("fromDate") { type = NavType.StringType; nullable = true; defaultValue = null },
                                            navArgument("toDate") { type = NavType.StringType; nullable = true; defaultValue = null },
                                            navArgument("preset") { type = NavType.StringType; nullable = true; defaultValue = null },
                                            navArgument("department") { type = NavType.StringType; nullable = true; defaultValue = null }
                                        )
                                    ) { entry ->
                                        val doctorId = entry.arguments?.getString("doctorId")
                                        val fromDateArg = entry.arguments?.getString("fromDate")
                                        val toDateArg = entry.arguments?.getString("toDate")
                                        val presetArg = entry.arguments?.getString("preset")?.let {
                                            runCatching { DateRangePreset.valueOf(it) }.getOrNull()
                                        }
                                        val deptArg = entry.arguments?.getString("department")?.let {
                                            runCatching { DepartmentFilter.valueOf(it) }.getOrNull()
                                        }
                                        DoctorCommissionScreen(
                                            viewModel = viewModel,
                                            initialDoctorId = doctorId,
                                            initialFromDate = fromDateArg,
                                            initialToDate = toDateArg,
                                            initialPreset = presetArg,
                                            initialDepartment = deptArg,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                    composable(MoreRoutes.ALL_DOCTORS_COMMISSION) {
                                        AllDoctorsCommissionScreen(
                                            viewModel = viewModel,
                                            onOpenDoctorCommission = { docId, from, to, preset, dept ->
                                                val encodedDocId = Uri.encode(docId)
                                                val encodedFrom = Uri.encode(from)
                                                val encodedTo = Uri.encode(to)
                                                navController.navigate(
                                                    "${MoreRoutes.DOCTOR_COMMISSION}?doctorId=$encodedDocId&fromDate=$encodedFrom&toDate=$encodedTo&preset=${preset.name}&department=${dept.name}"
                                                )
                                            },
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                    composable(MoreRoutes.SCAN_REGISTER_PAGES) {
                                        ScanRegisterScreen(
                                            viewModel = viewModel,
                                            onNavigateToSettings = { navController.navigate(MoreRoutes.SETTINGS) },
                                            onOpenEntries = { navigateTab(AppRoutes.TAB_ENTRIES) },
                                            onOpenMergePreview = {
                                                if (navController.currentDestination?.route != MoreRoutes.SCAN_MERGE_PREVIEW) {
                                                    navController.navigate(MoreRoutes.SCAN_MERGE_PREVIEW)
                                                }
                                            },
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                    composable(MoreRoutes.SCAN_MERGE_PREVIEW) {
                                        ScanMergePreviewRouteScreen(
                                            viewModel = viewModel,
                                            onClose = {
                                                if (navController.currentDestination?.route == MoreRoutes.SCAN_MERGE_PREVIEW) {
                                                    navController.popBackStack()
                                                }
                                            }
                                        )
                                    }
                                    composable(MoreRoutes.TESTS_CATALOG) {
                                        TestsCatalogScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                    composable(MoreRoutes.SPECIAL_RATES) {
                                        SpecialRatesScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                    composable(MoreRoutes.REPORTS) {
                                        ReportsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                    composable(MoreRoutes.BACKUP_RESTORE) {
                                        BackupRestoreScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                    composable(MoreRoutes.MONTH_LOCK) {
                                        MonthLockScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                    composable(MoreRoutes.APP_LOCK) {
                                        AppLockSettingsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                    composable(MoreRoutes.AUDIT_LOG) {
                                        AuditLogScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                    composable(MoreRoutes.SETTINGS) {
                                        SettingsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                    composable(MoreRoutes.REMOVE_DUPLICATES) {
                                        RemoveDuplicatesScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                    composable(MoreRoutes.MERGE_DUPLICATE_ENTRIES) {
                                        MergeDuplicateEntriesScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                    composable(
                                        route = "${MoreRoutes.CHECK_LEDGER}?doctorId={doctorId}",
                                        arguments = listOf(
                                            navArgument("doctorId") { type = NavType.StringType; nullable = true; defaultValue = null }
                                        )
                                    ) { entry ->
                                        val doctorIdFilter = entry.arguments?.getString("doctorId")
                                        CheckLedgerScreen(
                                            viewModel = viewModel,
                                            doctorIdFilter = doctorIdFilter,
                                            onOpenDoctorLedger = { docId ->
                                                navController.navigate("doctor_detail/${Uri.encode(docId)}?tab=1")
                                            },
                                            onOpenMergeDuplicates = {
                                                navController.navigate(MoreRoutes.MERGE_DUPLICATE_ENTRIES)
                                            },
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                    composable(MoreRoutes.NORMALIZE_AUTO_PAYMENTS) {
                                        NormalizeAutoPaymentsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                    composable(MoreRoutes.DOCTOR_DEBUG) {
                                        DoctorDebugScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                                    }
                                }
                            }
                        }
                    }

                    val normPreview = normalizeAutoPreview
                    if (showAutoNormalizePrompt && normPreview != null && normPreview.hasAnyActionable) {
                        AlertDialog(
                            onDismissRequest = { if (!isNormalizingAuto) viewModel.dismissAutoNormalizePrompt() },
                            title = { Text(str(R.string.normalize_auto_title)) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        str(
                                            R.string.normalize_auto_confirm_msg_fmt,
                                            normPreview.autoPaymentsToFixCount,
                                            normPreview.orphanAutoToRemoveCount,
                                            normPreview.oldAutoReversalsToRemoveCount,
                                            MoneyUtils.formatPendingOrOverpaid(normPreview.totalPendingBeforePaise, compact = false),
                                            MoneyUtils.formatPendingOrOverpaid(normPreview.totalPendingAfterPaise, compact = false)
                                        )
                                    )
                                }
                            },
                            confirmButton = {
                                Button(
                                    enabled = !isNormalizingAuto,
                                    onClick = { viewModel.runNormalizeAutoPayments() },
                                    modifier = Modifier.testTag("startup_normalize_confirm_btn")
                                ) {
                                    Text(str(R.string.normalize_auto_now))
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    enabled = !isNormalizingAuto,
                                    onClick = { viewModel.dismissAutoNormalizePrompt() },
                                    modifier = Modifier.testTag("startup_normalize_dismiss_btn")
                                ) {
                                    Text(str(R.string.normalize_auto_dismiss))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
