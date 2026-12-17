package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Merge
import androidx.compose.material.icons.outlined.Percent
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.LabViewModel
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.str

data class MoreRouteItem(
    val route: String,
    val titleRes: Int,
    val subtitleRes: Int,
    val icon: ImageVector
)

object MoreRoutes {
    const val DOCTOR_COMMISSION = "doctor_commission"
    const val ALL_DOCTORS_COMMISSION = "all_doctors_commission"
    const val SCAN_REGISTER_PAGES = "scan_register_pages"
    const val SCAN_MERGE_PREVIEW = "scan_merge_preview"
    const val TESTS_CATALOG = "tests_catalog"
    const val SPECIAL_RATES = "special_rates"
    const val REPORTS = "reports"
    const val BACKUP_RESTORE = "backup_restore"
    const val MONTH_LOCK = "month_lock"
    const val APP_LOCK = "app_lock"
    const val AUDIT_LOG = "audit_log"
    const val SETTINGS = "settings"
    const val REMOVE_DUPLICATES = "remove_duplicates"
    const val MERGE_DUPLICATE_ENTRIES = "merge_duplicate_entries"
    const val CHECK_LEDGER = "check_ledger"
    const val NORMALIZE_AUTO_PAYMENTS = "normalize_auto_payments"
    const val DOCTOR_DEBUG = "doctor_debug"
}

@Composable
fun MoreMenuScreen(
    viewModel: LabViewModel,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    val items = listOf(
        MoreRouteItem(MoreRoutes.DOCTOR_COMMISSION, R.string.doctor_commission_title, R.string.doctor_commission_sub, Icons.AutoMirrored.Outlined.ReceiptLong),
        MoreRouteItem(MoreRoutes.ALL_DOCTORS_COMMISSION, R.string.all_doctors_commission_title, R.string.all_doctors_commission_sub, Icons.Outlined.Groups),
        MoreRouteItem(MoreRoutes.SCAN_REGISTER_PAGES, R.string.scan_register_pages_title, R.string.scan_register_pages_sub, Icons.Outlined.DocumentScanner),
        MoreRouteItem(MoreRoutes.CHECK_LEDGER, R.string.check_ledger_title, R.string.check_ledger_sub, Icons.AutoMirrored.Outlined.FactCheck),
        MoreRouteItem(MoreRoutes.NORMALIZE_AUTO_PAYMENTS, R.string.normalize_auto_title, R.string.normalize_auto_sub, Icons.Outlined.AutoFixHigh),
        MoreRouteItem(MoreRoutes.MERGE_DUPLICATE_ENTRIES, R.string.merge_duplicate_entries_title, R.string.merge_duplicate_entries_sub, Icons.Outlined.Merge),
        MoreRouteItem(MoreRoutes.TESTS_CATALOG, R.string.tests_catalog, R.string.tests_catalog_sub, Icons.Outlined.MedicalServices),
        MoreRouteItem(MoreRoutes.SPECIAL_RATES, R.string.special_rates_title, R.string.special_rates_sub, Icons.Outlined.Percent),
        MoreRouteItem(MoreRoutes.REPORTS, R.string.reports_title, R.string.reports_sub, Icons.Outlined.Assessment),
        MoreRouteItem(MoreRoutes.BACKUP_RESTORE, R.string.backup_restore_title, R.string.backup_restore_sub, Icons.Outlined.Backup),
        MoreRouteItem(MoreRoutes.MONTH_LOCK, R.string.month_lock_title, R.string.month_lock_sub, Icons.Outlined.EventBusy),
        MoreRouteItem(MoreRoutes.APP_LOCK, R.string.app_lock_title, R.string.app_lock_sub, Icons.Outlined.Fingerprint),
        MoreRouteItem(MoreRoutes.AUDIT_LOG, R.string.audit_log_title, R.string.audit_log_sub, Icons.Outlined.History),
        MoreRouteItem(MoreRoutes.SETTINGS, R.string.settings_title, R.string.settings_sub, Icons.Outlined.Settings),
        MoreRouteItem(MoreRoutes.REMOVE_DUPLICATES, R.string.remove_duplicates_title, R.string.remove_duplicates_sub, Icons.Outlined.CleaningServices),
        MoreRouteItem(MoreRoutes.DOCTOR_DEBUG, R.string.doctor_debug_title, R.string.doctor_debug_sub, Icons.Outlined.BugReport)
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Quick Live Language Switcher Card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            Icons.Outlined.Language,
                            contentDescription = str(R.string.language_label),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = str(R.string.language_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = prefs.language == AppLanguage.ENGLISH,
                            onClick = { viewModel.setLanguage(AppLanguage.ENGLISH) },
                            label = { Text("EN") },
                            modifier = Modifier.testTag("lang_en_chip")
                        )
                        FilterChip(
                            selected = prefs.language == AppLanguage.HINDI,
                            onClick = { viewModel.setLanguage(AppLanguage.HINDI) },
                            label = { Text("हिन्दी") },
                            modifier = Modifier.testTag("lang_hi_chip")
                        )
                    }
                }
            }
        }

        items(items, key = { it.route }) { item ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(item.route) }
                    .testTag("more_item_${item.route}")
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = str(item.titleRes),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(9.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(str(item.titleRes), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            str(item.subtitleRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
